<?php

namespace App\Services;

use App\Exceptions\TmdbException;
use App\Models\Country;
use App\Models\Genre;
use App\Models\Language;
use App\Models\Movie;
use App\Models\MovieCountry;
use App\Models\MovieGenre;
use App\Models\MovieLanguage;
use App\Models\MoviePerson;
use App\Models\MovieProductionHouse;
use App\Models\Person;
use App\Models\ProductionHouse;
use App\Support\MediaPath;
use Illuminate\Http\Client\Pool;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\Storage;

/**
 * Writes normalized TMDB data into the existing Movie model.
 *
 * Rules enforced here:
 *  - import() creates a brand-new movie (draft) with its metadata, cast/crew,
 *    images and release track. Service rows and age ratings are NEVER set.
 *  - sync() only fills fields/relations that are still empty; existing admin
 *    data is never overwritten.
 *  - Neither path calls StreamingSyncService, so no service is auto-created
 *    from the imported release track.
 */
class TmdbMovieSyncService
{
    /** Strict dHash distance for treating two images as the same artwork. */
    private const HASH_MAX_DISTANCE = 4;

    public function __construct(private TmdbService $tmdb)
    {
    }

    /**
     * @param  array<string,mixed>  $details  Normalized payload from TmdbService::getMovieDetails()
     */
    public function import(array $details, string $status = 'draft'): Movie
    {
        $tmdbId = (int) ($details['tmdb_id'] ?? 0);
        if ($tmdbId <= 0) {
            throw new TmdbException('ID film TMDB tidak valid.');
        }

        $existing = Movie::where('tmdb_id', $tmdbId)->first();
        if ($existing) {
            throw new TmdbException('Film "' . $existing->title . '" sudah pernah diimpor dari TMDB.');
        }

        $movie = DB::transaction(function () use ($details, $tmdbId, $status) {
            $title = trim((string) ($details['title'] ?? ''));
            if ($title === '') {
                $title = trim((string) ($details['original_title'] ?? ''));
            }

            $movie = Movie::create([
                'tmdb_id' => $tmdbId,
                'title' => $title !== '' ? $title : 'Tanpa Judul',
                'original_title' => trim((string) ($details['original_title'] ?? '')) ?: null,
                'release_year' => $this->resolveReleaseYear($details),
                'duration' => !empty($details['runtime']) ? (int) $details['runtime'] : null,
                'synopsis' => (string) ($details['overview'] ?? ''),
                'trailer_url' => $details['trailer_url'] ?? null,
                'status' => in_array($status, ['draft', 'published'], true) ? $status : 'draft',
                // age_rating / lsf_rating intentionally left empty for the admin.
            ]);

            $this->attachGenres($movie, $details['genres'] ?? []);
            $this->attachCountries($movie, $details['countries'] ?? []);
            $this->attachLanguages($movie, $details['languages'] ?? []);
            $this->attachProductionHouses($movie, $details['production_houses'] ?? []);
            $this->attachPeople($movie, $details);
            $this->insertReleases($movie, $details['release_track'] ?? []);

            return $movie;
        });

        // Store every TMDB poster and every no-language backdrop as media
        // options (remote URL, no per-image download) so hundreds of images
        // never time out the request.
        $this->attachTmdbImages($movie, $details, isImport: true);

        // Fetch cast/director biographies after the DB transaction so slow
        // person requests never hold a transaction open.
        $this->fillBiographies($movie, $details);

        return $movie->fresh();
    }

    /**
     * Fill only empty fields/relations on an existing movie.
     *
     * @param  array<string,mixed>  $details
     * @return string[]  Human-readable labels of the fields that were filled.
     */
    public function sync(Movie $movie, array $details, bool $includeMedia = true): array
    {
        // Image hashing/checking may download many small thumbnails.
        @set_time_limit(300);

        $tmdbId = (int) ($details['tmdb_id'] ?? 0);
        if ($tmdbId <= 0) {
            throw new TmdbException('ID film TMDB tidak valid.');
        }

        if (empty($movie->tmdb_id)) {
            $taken = Movie::where('tmdb_id', $tmdbId)
                ->where('id', '!=', $movie->id)
                ->first();
            if ($taken) {
                throw new TmdbException('Film TMDB ini sudah tertaut ke "' . $taken->title . '".');
            }
        }

        $filled = [];
        $updates = [];

        if (empty($movie->tmdb_id)) {
            $updates['tmdb_id'] = $tmdbId;
            $filled[] = 'TMDB ID';
        }

        $title = trim((string) ($details['title'] ?? ''));
        if (blank($movie->title) && $title !== '') {
            $updates['title'] = $title;
            $filled[] = 'Judul';
        }

        $originalTitle = trim((string) ($details['original_title'] ?? ''));
        if (blank($movie->original_title) && $originalTitle !== '') {
            $updates['original_title'] = $originalTitle;
            $filled[] = 'Judul asli';
        }

        if (empty($movie->release_year) && !empty($details['release_year'])) {
            $updates['release_year'] = (int) $details['release_year'];
            $filled[] = 'Tahun rilis';
        }

        if (($movie->duration === null || $movie->duration === '') && !empty($details['runtime'])) {
            $updates['duration'] = (int) $details['runtime'];
            $filled[] = 'Durasi';
        }

        $overview = trim((string) ($details['overview'] ?? ''));
        if (blank($movie->synopsis) && $overview !== '') {
            $updates['synopsis'] = $overview;
            $filled[] = 'Sinopsis';
        }

        $trailerUrl = $details['trailer_url'] ?? null;
        if (blank($movie->trailer_url) && $trailerUrl) {
            $updates['trailer_url'] = $trailerUrl;
            $filled[] = 'Trailer';
        }

        if (!empty($updates)) {
            $movie->update($updates);
        }

        if (!$movie->movieGenres()->exists() && !empty($details['genres'])) {
            $this->attachGenres($movie, $details['genres']);
            $filled[] = 'Genre';
        }

        if (!$movie->movieCountries()->exists() && !empty($details['countries'])) {
            $this->attachCountries($movie, $details['countries']);
            $filled[] = 'Negara';
        }

        if (!$movie->movieLanguages()->exists() && !empty($details['languages'])) {
            $this->attachLanguages($movie, $details['languages']);
            $filled[] = 'Bahasa';
        }

        if (!$movie->movieProductionHouses()->exists() && !empty($details['production_houses'])) {
            $this->attachProductionHouses($movie, $details['production_houses']);
            $filled[] = 'Production house';
        }

        // Cast/crew sync is additive: existing links stay untouched, only
        // TMDB people not linked to this film yet are appended.
        $addedDirectors = 0;
        if (!empty($details['directors'])) {
            $addedDirectors = $this->attachDirectors($movie, $details['directors']);
            if ($addedDirectors > 0) {
                $filled[] = 'Sutradara (' . $addedDirectors . ' baru)';
            }
        }

        $addedCast = 0;
        if (!empty($details['cast'])) {
            $addedCast = $this->attachCast($movie, $details['cast']);
            if ($addedCast > 0) {
                $filled[] = 'Cast (' . $addedCast . ' baru)';
            }
        }

        // TMDB imports made before photo support have empty person photos.
        // Backfill only the empty ones; existing photos are never overwritten.
        $photosFilled = $this->backfillExistingPhotos($movie, $details);
        if ($photosFilled > 0) {
            $filled[] = 'Foto cast/crew (' . $photosFilled . ')';
        }

        // Same for biographies: only fill persons whose bio is still empty.
        $biosFilled = $this->fillBiographies($movie, $details);
        if ($biosFilled > 0) {
            $filled[] = 'Biografi cast/crew (' . $biosFilled . ')';
        }

        // Release track is additive too: keep existing rows, append dates that
        // are not in the table yet (unique index + insertOrIgnore dedupes).
        if (!empty($details['release_track'])) {
            $beforeReleases = $movie->movieReleases()->count();
            $this->insertReleases($movie, $details['release_track']);
            $addedReleases = $movie->movieReleases()->count() - $beforeReleases;
            if ($addedReleases > 0) {
                $filled[] = 'Track rilis (' . $addedReleases . ' baru)';
            }
        }

        if ($includeMedia) {
            $mediaResult = $this->attachTmdbImages($movie, $details, isImport: false);
            foreach (['poster' => 'Poster', 'backdrop' => 'Backdrop'] as $type => $label) {
                $row = $mediaResult[$type] ?? ['added' => 0, 'skipped' => 0, 'linked' => 0];
                $filled[] = sprintf(
                    '%s: %d ditambah, %d dilewati, %d ditautkan',
                    $label,
                    $row['added'],
                    $row['skipped'],
                    $row['linked']
                );
            }
            if (!empty($mediaResult['duplicates'])) {
                $filled[] = 'Duplikat ditemukan (tidak dihapus): ' . implode('; ', $mediaResult['duplicates']);
            }
        }

        return $filled;
    }

    private function resolveReleaseYear(array $details): int
    {
        if (!empty($details['release_year'])) {
            return (int) $details['release_year'];
        }

        $releaseDate = (string) ($details['release_date'] ?? '');
        if (preg_match('/^(\d{4})/', $releaseDate, $m)) {
            return (int) $m[1];
        }

        foreach (($details['release_track'] ?? []) as $release) {
            if (!empty($release['release_date']) && preg_match('/^(\d{4})/', (string) $release['release_date'], $m)) {
                return (int) $m[1];
            }
        }

        return (int) date('Y');
    }

    /**
     * @param  string[]  $names
     */
    private function attachGenres(Movie $movie, array $names): void
    {
        foreach ($names as $name) {
            $name = trim((string) $name);
            if ($name === '') {
                continue;
            }

            $genre = Genre::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
            if (!$genre) {
                try {
                    $genre = Genre::create(['name' => $name]);
                } catch (\Illuminate\Database\QueryException) {
                    $genre = Genre::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
                }
            }

            if (!$genre) {
                continue;
            }

            MovieGenre::firstOrCreate([
                'movie_id' => $movie->id,
                'genre_id' => $genre->id,
            ]);
        }
    }

    /**
     * @param  array<int,array{code:?string,name:string}>  $countries
     */
    private function attachCountries(Movie $movie, array $countries): void
    {
        foreach ($countries as $item) {
            $code = strtoupper(trim((string) ($item['code'] ?? '')));
            $name = trim((string) ($item['name'] ?? ''));
            if ($code === '' && $name === '') {
                continue;
            }

            $country = null;
            if ($code !== '') {
                $country = Country::whereRaw('UPPER(code) = ?', [$code])->first();
            }
            if (!$country && $name !== '') {
                $country = Country::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
            }
            if (!$country && $name !== '') {
                try {
                    $country = Country::create([
                        'name' => $name,
                        'code' => $code !== '' ? $code : null,
                    ]);
                } catch (\Throwable) {
                    $country = $code !== ''
                        ? Country::whereRaw('UPPER(code) = ?', [$code])->first()
                        : null;
                    if (!$country && $name !== '') {
                        $country = Country::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
                    }
                }
            }

            if (!$country) {
                continue;
            }

            MovieCountry::firstOrCreate([
                'movie_id' => $movie->id,
                'country_id' => $country->id,
            ]);
        }
    }

    /**
     * @param  array<int,array{code:?string,name:string}>  $languages
     */
    private function attachLanguages(Movie $movie, array $languages): void
    {
        foreach ($languages as $item) {
            $name = trim((string) ($item['name'] ?? ''));
            if ($name === '') {
                continue;
            }

            $language = Language::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
            if (!$language) {
                try {
                    $language = Language::create(['name' => $name]);
                } catch (\Throwable) {
                    $language = Language::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
                }
            }

            if (!$language) {
                continue;
            }

            MovieLanguage::firstOrCreate([
                'movie_id' => $movie->id,
                'language_id' => $language->id,
            ]);
        }
    }

    /**
     * @param  array<int,array{name:string}>  $houses
     */
    private function attachProductionHouses(Movie $movie, array $houses): void
    {
        foreach ($houses as $item) {
            $name = trim((string) ($item['name'] ?? ''));
            if ($name === '') {
                continue;
            }

            $house = ProductionHouse::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
            if (!$house) {
                try {
                    $house = ProductionHouse::create(['name' => $name]);
                } catch (\Throwable) {
                    $house = ProductionHouse::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
                }
            }

            if (!$house) {
                continue;
            }

            MovieProductionHouse::firstOrCreate([
                'movie_id' => $movie->id,
                'production_house_id' => $house->id,
            ]);
        }
    }

    private function attachPeople(Movie $movie, array $details): void
    {
        $this->attachDirectors($movie, $details['directors'] ?? []);
        $this->attachCast($movie, $details['cast'] ?? []);
    }

    private function attachDirectors(Movie $movie, array $directors): int
    {
        $order = (int) $movie->moviePersons()->max('order_index');
        $existingIds = [];
        $existingNames = [];
        $existingDirectors = $movie->moviePersons()
            ->where('role_type', 'crew')
            ->where('job', 'Director')
            ->with('person')
            ->get();
        foreach ($existingDirectors as $row) {
            $existingIds[(int) $row->person_id] = true;
            if ($row->person) {
                $existingNames[mb_strtolower(trim((string) $row->person->full_name))] = true;
            }
        }

        $added = 0;
        foreach ($directors as $director) {
            $name = trim((string) ($director['name'] ?? ''));
            if ($name === '') {
                continue;
            }
            $nameKey = mb_strtolower($name);
            if (isset($existingNames[$nameKey])) {
                continue;
            }
            $person = $this->findOrCreatePerson(
                $name,
                'Director',
                $this->profilePhotoUrl($director['profile_path'] ?? null)
            );
            if (!$person || isset($existingIds[(int) $person->id])) {
                continue;
            }
            MoviePerson::create([
                'movie_id' => $movie->id,
                'person_id' => $person->id,
                'role_type' => 'crew',
                'job' => 'Director',
                'order_index' => ++$order,
            ]);
            $existingIds[(int) $person->id] = true;
            $existingNames[$nameKey] = true;
            $added++;
        }

        return $added;
    }

    private function attachCast(Movie $movie, array $cast): int
    {
        $order = (int) $movie->moviePersons()->max('order_index');
        $existingPersonIds = [];
        $existingNames = [];
        $existingCast = $movie->cast()->with('person')->get();
        foreach ($existingCast as $row) {
            $existingPersonIds[(int) $row->person_id] = true;
            if ($row->person) {
                $existingNames[mb_strtolower(trim((string) $row->person->full_name))] = true;
            }
        }

        $added = 0;
        foreach ($cast as $member) {
            $name = trim((string) ($member['name'] ?? ''));
            if ($name === '') {
                continue;
            }
            $nameKey = mb_strtolower($name);
            if (isset($existingNames[$nameKey])) {
                continue;
            }
            $person = $this->findOrCreatePerson(
                $name,
                'Actor',
                $this->profilePhotoUrl($member['profile_path'] ?? null)
            );
            if (!$person || isset($existingPersonIds[(int) $person->id])) {
                continue;
            }
            MoviePerson::create([
                'movie_id' => $movie->id,
                'person_id' => $person->id,
                'role_type' => 'cast',
                'character_name' => trim((string) ($member['character'] ?? '')) ?: null,
                'order_index' => ++$order,
            ]);
            $existingPersonIds[(int) $person->id] = true;
            $existingNames[$nameKey] = true;
            $added++;
        }

        return $added;
    }

    private function findOrCreatePerson(string $name, string $primaryRole, ?string $photoUrl = null): ?Person
    {
        $person = Person::whereRaw('LOWER(full_name) = ?', [mb_strtolower($name)])
            ->where('primary_role', $primaryRole)
            ->first();

        if ($person) {
            // Fill an empty photo only; a manually uploaded photo stays intact.
            if ($photoUrl && blank($person->photo_path)) {
                $person->photo_path = $photoUrl;
                $person->save();
            }

            return $person;
        }

        try {
            return Person::create([
                'full_name' => $name,
                'primary_role' => $primaryRole,
                'photo_path' => $photoUrl,
            ]);
        } catch (\Throwable) {
            $person = Person::whereRaw('LOWER(full_name) = ?', [mb_strtolower($name)])
                ->where('primary_role', $primaryRole)
                ->first();

            if ($person && $photoUrl && blank($person->photo_path)) {
                $person->photo_path = $photoUrl;
                $person->save();
            }

            return $person;
        }
    }

    private function profilePhotoUrl(?string $profilePath): ?string
    {
        if (!$profilePath) {
            return null;
        }

        return $this->tmdb->imageUrl($profilePath, 'w185');
    }

    /**
     * Fill missing photos on cast/director rows already linked to this movie.
     * Matches by person name against the current TMDB credits payload.
     */
    private function backfillExistingPhotos(Movie $movie, array $details): int
    {
        $photosByName = [];

        foreach (($details['directors'] ?? []) as $director) {
            $name = mb_strtolower(trim((string) ($director['name'] ?? '')));
            $url = $this->profilePhotoUrl($director['profile_path'] ?? null);
            if ($name !== '' && $url) {
                $photosByName[$name] = $url;
            }
        }

        foreach (($details['cast'] ?? []) as $member) {
            $name = mb_strtolower(trim((string) ($member['name'] ?? '')));
            $url = $this->profilePhotoUrl($member['profile_path'] ?? null);
            if ($name !== '' && $url) {
                $photosByName[$name] = $url;
            }
        }

        if (empty($photosByName)) {
            return 0;
        }

        $updated = 0;
        $moviePersons = $movie->moviePersons()->with('person')->get();
        foreach ($moviePersons as $moviePerson) {
            $person = $moviePerson->person;
            if (!$person || filled($person->photo_path)) {
                continue;
            }

            $key = mb_strtolower(trim((string) $person->full_name));
            if (!isset($photosByName[$key])) {
                continue;
            }

            $person->photo_path = $photosByName[$key];
            $person->save();
            $updated++;
        }

        return $updated;
    }

    /**
     * Fetch TMDB biographies for cast/director persons linked to this movie
     * whose bio is currently empty. Existing biographies are never overwritten.
     */
    private function fillBiographies(Movie $movie, array $details): int
    {
        $tmdbIdByName = [];
        foreach (($details['directors'] ?? []) as $director) {
            $name = mb_strtolower(trim((string) ($director['name'] ?? '')));
            $id = (int) ($director['tmdb_person_id'] ?? 0);
            if ($name !== '' && $id > 0) {
                $tmdbIdByName[$name] = $id;
            }
        }
        foreach (($details['cast'] ?? []) as $member) {
            $name = mb_strtolower(trim((string) ($member['name'] ?? '')));
            $id = (int) ($member['tmdb_person_id'] ?? 0);
            if ($name !== '' && $id > 0) {
                $tmdbIdByName[$name] = $id;
            }
        }

        if (empty($tmdbIdByName)) {
            return 0;
        }

        $targets = []; // person_id => tmdb person id
        $moviePersons = $movie->moviePersons()->with('person')->get();
        foreach ($moviePersons as $moviePerson) {
            $person = $moviePerson->person;
            if (!$person || filled($person->bio)) {
                continue;
            }
            $key = mb_strtolower(trim((string) $person->full_name));
            if (isset($tmdbIdByName[$key])) {
                $targets[(int) $person->id] = $tmdbIdByName[$key];
            }
        }

        if (empty($targets)) {
            return 0;
        }

        $bios = $this->tmdb->getPersonBiographies(array_values(array_unique(array_values($targets))));
        if (empty($bios)) {
            return 0;
        }

        $updated = 0;
        $persons = Person::whereIn('id', array_keys($targets))->get();
        foreach ($persons as $person) {
            $tmdbId = $targets[(int) $person->id] ?? 0;
            $bio = $bios[$tmdbId] ?? null;
            if ($bio && blank($person->bio)) {
                $person->bio = $bio;
                $person->save();
                $updated++;
            }
        }

        return $updated;
    }

    private function insertReleases(Movie $movie, array $releases): void
    {
        $rows = [];
        $now = now();
        foreach ($releases as $release) {
            $type = $release['type'] ?? null;
            $date = $release['release_date'] ?? null;
            if (!in_array($type, ['premiere', 'theatrical', 'streaming'], true)) {
                continue;
            }
            if (!$date || !preg_match('/^\d{4}-\d{2}-\d{2}$/', (string) $date)) {
                continue;
            }
            $countryCode = strtoupper(trim((string) ($release['country_code'] ?? '')));
            $countryCode = strlen($countryCode) === 2 ? $countryCode : null;
            $name = $type === 'theatrical' ? null : (trim((string) ($release['name'] ?? '')) ?: null);

            $key = $type . '|' . ($countryCode ?? '') . '|' . ($name ?? '') . '|' . $date;
            // Movie release table also has a unique index; de-dup here first.
            $rows[$key] = [
                'movie_id' => $movie->id,
                'type' => $type,
                'country_code' => $countryCode,
                'name' => $name,
                'release_date' => $date,
                'created_at' => $now,
                'updated_at' => $now,
            ];
        }

        if (!empty($rows)) {
            foreach (array_chunk(array_values($rows), 100) as $chunk) {
                $movie->movieReleases()->insertOrIgnore($chunk);
            }
        }
    }

    /**
     * Persist all TMDB posters/backdrops into the existing movie_media options.
     *
     * Import (isImport=true): every image is inserted and the TMDB default
     * poster/backdrop becomes the film's primary artwork.
     *
     * Sync (isImport=false): only images not present yet are appended as
     * non-default options; existing rows, primary artwork and old images are
     * never modified or deleted.
     *
     * @return array{poster:int,backdrop:int}  number of newly inserted rows
     */
    private function attachTmdbImages(Movie $movie, array $details, bool $isImport): array
    {
        $images = $details['images'] ?? [];
        $groups = [
            'poster' => is_array($images['posters'] ?? null) ? $images['posters'] : [],
            'backdrop' => is_array($images['backdrops'] ?? null) ? $images['backdrops'] : [],
        ];

        // Safety fallback only when the payload has no images section at all.
        if (!array_key_exists('images', $details)) {
            if (empty($groups['poster']) && !empty($details['poster_path'])) {
                $groups['poster'][] = [
                    'file_path' => $details['poster_path'],
                    'url' => $this->tmdb->imageUrl($details['poster_path'], 'w500'),
                    'is_default' => true,
                ];
            }
            if (empty($groups['backdrop']) && !empty($details['backdrop_path'])) {
                $groups['backdrop'][] = [
                    'file_path' => $details['backdrop_path'],
                    'url' => $this->tmdb->imageUrl($details['backdrop_path'], 'w780'),
                    'is_default' => true,
                ];
            }
        }

        $existingKeys = [];
        $hashIndex = ['poster' => [], 'backdrop' => []];
        $duplicates = [];

        if (!$isImport) {
            $rows = $movie->movieMedia()->get(['id', 'media_type', 'media_path', 'tmdb_path', 'image_hash']);

            // Backfill dHash for older manually uploaded images.
            foreach ($rows as $row) {
                if (!empty($row->image_hash)) {
                    continue;
                }
                $hash = $this->dHashForMediaPath((string) $row->media_path);
                if ($hash !== null) {
                    $row->image_hash = $hash;
                    DB::table('movie_media')
                        ->where('id', $row->id)
                        ->whereNull('image_hash')
                        ->update(['image_hash' => $hash]);
                }
            }

            $hashGroups = ['poster' => [], 'backdrop' => []];
            foreach ($rows as $row) {
                $existingKeys[$row->media_type . '|' . $this->mediaKey($row->media_path)] = true;
                if (!empty($row->tmdb_path)) {
                    $existingKeys[$row->media_type . '|tmdb:' . $this->normalizeTmdbPath((string) $row->tmdb_path)] = true;
                }
                if (!empty($row->image_hash)) {
                    $hashIndex[$row->media_type][] = [
                        'id' => (int) $row->id,
                        'hash' => (string) $row->image_hash,
                    ];
                    $hashGroups[$row->media_type][$row->image_hash][] = (int) $row->id;
                }
            }

            // Existing duplicates are reported only — never auto-deleted.
            foreach ($hashGroups as $type => $groupsByHash) {
                foreach ($groupsByHash as $ids) {
                    if (count($ids) > 1) {
                        $duplicates[] = $type . ' #' . implode(', #', $ids);
                    }
                }
            }
        }

        $summary = [
            'poster' => ['added' => 0, 'skipped' => 0, 'linked' => 0],
            'backdrop' => ['added' => 0, 'skipped' => 0, 'linked' => 0],
            'duplicates' => $duplicates,
        ];
        $newRows = [];
        $now = now();
        $defaultPaths = [];

        // Batch-download small thumbnails once (in chunks) when hashing is
        // available, instead of one-by-one HTTP requests per candidate.
        $gdAvailable = extension_loaded('gd') && function_exists('imagecreatefromstring');
        $candidateHashes = ['poster' => [], 'backdrop' => []];
        if (!$isImport && $gdAvailable) {
            $requests = ['poster' => [], 'backdrop' => []];
            foreach ($groups as $type => $items) {
                foreach ($items as $item) {
                    $tmdbPath = $this->normalizeTmdbPath((string) ($item['file_path'] ?? ''));
                    if ($tmdbPath === '') {
                        continue;
                    }
                    $mediaPath = trim((string) ($item['url'] ?? ''));
                    if ($mediaPath === '') {
                        $mediaPath = $this->tmdb->imageUrl($tmdbPath, $type === 'poster' ? 'w500' : 'w780') ?? '';
                    }
                    if ($mediaPath === '') {
                        continue;
                    }
                    $key = $type . '|' . $this->mediaKey($mediaPath);
                    $tmdbKey = $type . '|tmdb:' . $tmdbPath;
                    if (isset($existingKeys[$key]) || isset($existingKeys[$tmdbKey])) {
                        continue;
                    }
                    $url = $this->tmdb->imageUrl($tmdbPath, $type === 'poster' ? 'w92' : 'w300');
                    if ($url) {
                        $requests[$type][$tmdbPath] = $url;
                    }
                }
            }

            foreach ($requests as $type => $map) {
                foreach (array_chunk($map, 20, true) as $chunk) {
                    $responses = Http::pool(function (Pool $pool) use ($chunk) {
                        foreach ($chunk as $tmdbPath => $url) {
                            $pool->as($tmdbPath)->timeout(15)->get($url);
                        }
                        return $pool;
                    });
                    foreach ($chunk as $tmdbPath => $url) {
                        $response = $responses[$tmdbPath] ?? null;
                        if ($response instanceof \Illuminate\Http\Client\Response && $response->successful()) {
                            $hash = $this->dHashFromBytes($response->body());
                            if ($hash !== null) {
                                $candidateHashes[$type][$tmdbPath] = $hash;
                            }
                        }
                    }
                }
            }
        }

        foreach ($groups as $type => $items) {
            $defaultIndex = null;
            // Import only picks a primary poster; backdrops stay as options until
            // an admin chooses one, so the film never gets an automatic backdrop.
            if ($isImport && $type !== 'backdrop') {
                foreach ($items as $idx => $item) {
                    if (!empty($item['is_default'])) {
                        $defaultIndex = $idx;
                        break;
                    }
                }
                if ($defaultIndex === null && !empty($items)) {
                    $defaultIndex = 0;
                }
            }

            foreach ($items as $idx => $item) {
                $tmdbPath = $this->normalizeTmdbPath((string) ($item['file_path'] ?? ''));
                $mediaPath = trim((string) ($item['url'] ?? ''));
                if ($mediaPath === '') {
                    $mediaPath = $this->tmdb->imageUrl($tmdbPath ?: null, $type === 'poster' ? 'w500' : 'w780') ?? '';
                }
                if ($mediaPath === '') {
                    continue;
                }

                $markedDefault = $isImport && $defaultIndex === $idx;
                if ($isImport && $markedDefault) {
                    $defaultPaths[$type] = $mediaPath;
                }

                $key = $type . '|' . $this->mediaKey($mediaPath);
                $tmdbKey = $tmdbPath !== '' ? $type . '|tmdb:' . $tmdbPath : null;

                if (!$isImport) {
                    if (isset($existingKeys[$key]) || ($tmdbKey !== null && isset($existingKeys[$tmdbKey]))) {
                        $summary[$type]['skipped']++;
                        continue;
                    }

                    $candidateHash = $tmdbPath !== ''
                        ? ($candidateHashes[$type][$tmdbPath] ?? null)
                        : null;
                    if ($candidateHash !== null && !empty($hashIndex[$type])) {
                        $matchId = $this->findBestHashMatch($candidateHash, $hashIndex[$type]);
                        if ($matchId !== null) {
                            DB::table('movie_media')
                                ->where('id', $matchId)
                                ->where(function ($q) {
                                    $q->whereNull('tmdb_path')->orWhere('tmdb_path', '');
                                })
                                ->update(['tmdb_path' => $tmdbPath]);
                            DB::table('movie_media')
                                ->where('id', $matchId)
                                ->whereNull('image_hash')
                                ->update(['image_hash' => $candidateHash]);
                            if ($tmdbKey !== null) {
                                $existingKeys[$tmdbKey] = true;
                            }
                            $existingKeys[$key] = true;
                            $hashIndex[$type][] = ['id' => $matchId, 'hash' => $candidateHash];
                            $summary[$type]['linked']++;
                            continue;
                        }
                    }

                    $hashForRow = $candidateHash;
                } else {
                    if (isset($existingKeys[$key])) {
                        continue;
                    }
                    $hashForRow = null;
                }

                $existingKeys[$key] = true;
                if ($tmdbKey !== null) {
                    $existingKeys[$tmdbKey] = true;
                }

                $newRows[] = [
                    'movie_id' => $movie->id,
                    'media_type' => $type,
                    'media_path' => $mediaPath,
                    'tmdb_path' => $tmdbPath !== '' ? $tmdbPath : null,
                    'image_hash' => $hashForRow,
                    'is_default' => $markedDefault ? 1 : 0,
                    'created_at' => $now,
                ];
                $summary[$type]['added']++;
            }
        }

        foreach (array_chunk($newRows, 100) as $chunk) {
            DB::table('movie_media')->insert($chunk);
        }

        if ($isImport && !empty($defaultPaths)) {
            $updates = [];
            if (!empty($defaultPaths['poster'])) {
                $updates['default_poster_path'] = $defaultPaths['poster'];
            }
            if (!empty($defaultPaths['backdrop'])) {
                $updates['default_backdrop_path'] = $defaultPaths['backdrop'];
            }
            if (!empty($updates)) {
                $movie->update($updates);
            }
        }

        return $summary;
    }

    /** Normalize a TMDB file path to the leading-slash form. */
    private function normalizeTmdbPath(string $path): string
    {
        $path = trim($path);
        if ($path === '') {
            return '';
        }
        if (preg_match('#/t/p/[^/]+/(.+)$#', $path, $m)) {
            return '/' . ltrim($m[1], '/');
        }
        return '/' . ltrim($path, '/');
    }

    private function dHashForMediaPath(string $mediaPath): ?string
    {
        $mediaPath = trim($mediaPath);
        if ($mediaPath === '') {
            return null;
        }
        // Never download or decode when GD is unavailable.
        if (!extension_loaded('gd') || !function_exists('imagecreatefromstring')) {
            return null;
        }

        if (MediaPath::isRemote($mediaPath)) {
            try {
                $response = Http::timeout(15)->get($mediaPath);
                if ($response->successful() && $response->body() !== '') {
                    return $this->dHashFromBytes($response->body());
                }
            } catch (\Throwable) {
            }

            return null;
        }

        $relative = ltrim($mediaPath, '/');
        if (str_starts_with($relative, 'storage/')) {
            $relative = substr($relative, 8);
        }

        $candidates = [
            Storage::disk('public')->path($relative),
            public_path($relative),
            public_path('storage/' . $relative),
        ];

        foreach ($candidates as $candidate) {
            if (is_file($candidate)) {
                $bytes = @file_get_contents($candidate);
                if ($bytes !== false && $bytes !== '') {
                    return $this->dHashFromBytes($bytes);
                }
            }
        }

        return null;
    }

    private function dHashForTmdb(string $tmdbPath, string $type): ?string
    {
        if (!extension_loaded('gd') || !function_exists('imagecreatefromstring')) {
            return null;
        }
        $url = $this->tmdb->imageUrl($tmdbPath, $type === 'poster' ? 'w92' : 'w300');
        if (!$url) {
            return null;
        }

        try {
            $response = Http::timeout(15)->get($url);
            if ($response->successful() && $response->body() !== '') {
                return $this->dHashFromBytes($response->body());
            }
        } catch (\Throwable) {
        }

        return null;
    }

    /** GD-based 64-bit difference hash (9x8 grayscale, 16 hex chars). */
    private function dHashFromBytes(string $bytes): ?string
    {
        if (!extension_loaded('gd') || !function_exists('imagecreatefromstring')) {
            return null;
        }

        $image = @imagecreatefromstring($bytes);
        if ($image === false) {
            return null;
        }

        $width = imagesx($image);
        $height = imagesy($image);
        if ($width <= 0 || $height <= 0) {
            imagedestroy($image);
            return null;
        }

        $resized = imagecreatetruecolor(9, 8);
        if ($resized === false) {
            imagedestroy($image);
            return null;
        }
        imagecopyresampled($resized, $image, 0, 0, 0, 0, 9, 8, $width, $height);
        imagedestroy($image);

        $bits = '';
        for ($y = 0; $y < 8; $y++) {
            $previous = null;
            for ($x = 0; $x < 9; $x++) {
                $rgb = imagecolorat($resized, $x, $y);
                $r = ($rgb >> 16) & 0xFF;
                $g = ($rgb >> 8) & 0xFF;
                $b = $rgb & 0xFF;
                $luminance = (299 * $r + 587 * $g + 114 * $b) / 1000;
                if ($previous !== null) {
                    $bits .= $luminance >= $previous ? '1' : '0';
                }
                $previous = $luminance;
            }
        }
        imagedestroy($resized);

        if (strlen($bits) < 64) {
            return null;
        }

        $hex = '';
        for ($i = 0; $i < 64; $i += 4) {
            $hex .= dechex(bindec(substr($bits, $i, 4)));
        }

        return $hex;
    }

    /** @param array<int,array{id:int,hash:string}> $hashes */
    private function findBestHashMatch(string $hash, array $hashes): ?int
    {
        $bestId = null;
        $bestDistance = PHP_INT_MAX;

        foreach ($hashes as $row) {
            $distance = $this->hammingDistance($hash, $row['hash']);
            if ($distance < $bestDistance) {
                $bestDistance = $distance;
                $bestId = (int) $row['id'];
            }
        }

        return ($bestId !== null && $bestDistance <= self::HASH_MAX_DISTANCE) ? $bestId : null;
    }

    private function hammingDistance(string $a, string $b): int
    {
        if (strlen($a) !== strlen($b)) {
            return PHP_INT_MAX;
        }

        $distance = 0;
        for ($i = 0; $i < strlen($a); $i++) {
            $x = hexdec($a[$i]) ^ hexdec($b[$i]);
            if ($x !== 0) {
                $distance += substr_count(decbin($x), '1');
            }
        }

        return $distance;
    }

    /**
     * Canonical key for de-duplication. TMDB URLs at different sizes share the
     * same file path (e.g. /abc.jpg), so they collapse to one key.
     */
    private function mediaKey(string $path): string
    {
        $path = trim($path);
        if (preg_match('#/t/p/[^/]+/(.+)$#', $path, $m)) {
            return 'tmdb:' . $m[1];
        }

        return 'raw:' . $path;
    }
}
