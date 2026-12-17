<?php

namespace App\Services;

use App\Exceptions\TmdbException;
use Illuminate\Http\Client\ConnectionException;
use Illuminate\Http\Client\Pool;
use Illuminate\Http\Client\Response;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\Storage;
use Illuminate\Support\Str;

/**
 * Backend-only TMDB (The Movie Database) client.
 *
 * The API key is read from services.tmdb.api_key (TMDB_API_KEY in .env) and
 * never leaves the server: the browser only talks to our admin endpoints.
 */
class TmdbService
{
    private const IMAGE_BASE_URL = 'https://image.tmdb.org/t/p/';

    /** TMDB release_dates type => movie_releases.type */
    private const RELEASE_TYPE_MAP = [
        1 => 'premiere',
        3 => 'theatrical',
        4 => 'streaming',
    ];

    private string $apiKey;
    private string $baseUrl;
    private string $language;

    public function __construct()
    {
        $this->apiKey = trim((string) config('services.tmdb.api_key', ''));
        $this->baseUrl = rtrim((string) config('services.tmdb.base_url', 'https://api.themoviedb.org/3'), '/');
        $this->language = (string) config('services.tmdb.language', 'en-US');
    }

    /**
     * @return array{page:int,total_pages:int,results:array<int,array<string,mixed>>}
     */
    public function searchMovies(string $query, int $page = 1): array
    {
        $query = trim($query);
        if ($query === '') {
            return ['page' => 1, 'total_pages' => 0, 'results' => []];
        }

        $data = $this->request('/search/movie', [
            'query' => $query,
            'include_adult' => 'false',
            'page' => max(1, $page),
        ]);

        return [
            'page' => (int) ($data['page'] ?? 1),
            'total_pages' => (int) ($data['total_pages'] ?? 0),
            'results' => array_map(
                fn ($row) => $this->normalizeSearchResult($row),
                is_array($data['results'] ?? null) ? $data['results'] : []
            ),
        ];
    }

    /**
     * Full movie payload used by preview, import and sync.
     *
     * @return array<string,mixed>
     */
    public function getMovieDetails(int $tmdbId): array
    {
        $data = $this->request('/movie/' . $tmdbId, [
            'append_to_response' => 'credits,videos,release_dates',
        ]);

        // All images from /movie/{id}/images — no language query/filter at all
        // (sending language=... would make TMDB return only that language).
        $imagesData = $this->request('/movie/' . $tmdbId . '/images', [], false);
        $posterImages = $this->normalizeImages(
            is_array($imagesData['posters'] ?? null) ? $imagesData['posters'] : [],
            'poster',
            $data['poster_path'] ?? null
        );
        $backdropImages = $this->normalizeImages(
            is_array($imagesData['backdrops'] ?? null) ? $imagesData['backdrops'] : [],
            'backdrop',
            $data['backdrop_path'] ?? null,
            onlyNoLanguage: true
        );
        $defaultPoster = $this->defaultImage($posterImages, $data['poster_path'] ?? null);
        $defaultBackdrop = $this->defaultImage($backdropImages, $data['backdrop_path'] ?? null);

        $releaseDate = $this->cleanDate($data['release_date'] ?? null);
        $releaseTrack = $this->normalizeReleaseTrack($data);

        $year = null;
        if ($releaseDate !== null) {
            $year = (int) substr($releaseDate, 0, 4);
        }
        if (!$year && !empty($releaseTrack)) {
            $dates = array_filter(array_column($releaseTrack, 'release_date'));
            sort($dates);
            if (!empty($dates)) {
                $year = (int) substr($dates[0], 0, 4);
            }
        }

        $genres = [];
        foreach (($data['genres'] ?? []) as $genre) {
            $name = trim((string) ($genre['name'] ?? ''));
            if ($name !== '') {
                $genres[] = $name;
            }
        }

        $directors = [];
        $seenDirectors = [];
        foreach (($data['credits']['crew'] ?? []) as $crew) {
            if (strcasecmp((string) ($crew['job'] ?? ''), 'Director') !== 0) {
                continue;
            }
            $name = trim((string) ($crew['name'] ?? ''));
            $key = mb_strtolower($name);
            if ($name === '' || isset($seenDirectors[$key])) {
                continue;
            }
            $seenDirectors[$key] = true;
            $directors[] = [
                'tmdb_person_id' => isset($crew['id']) ? (int) $crew['id'] : null,
                'name' => $name,
                'profile_path' => $crew['profile_path'] ?? null,
            ];
        }

        $cast = [];
        foreach (array_slice($data['credits']['cast'] ?? [], 0, 15) as $member) {
            $name = trim((string) ($member['name'] ?? ''));
            if ($name === '') {
                continue;
            }
            $cast[] = [
                'tmdb_person_id' => isset($member['id']) ? (int) $member['id'] : null,
                'name' => $name,
                'character' => trim((string) ($member['character'] ?? '')),
                'profile_path' => $member['profile_path'] ?? null,
            ];
        }

        $countries = [];
        $seenCountries = [];
        foreach (($data['production_countries'] ?? []) as $country) {
            $code = strtoupper(trim((string) ($country['iso_3166_1'] ?? '')));
            $name = trim((string) ($country['name'] ?? ''));
            if ($code === '' && $name === '') {
                continue;
            }
            $key = $code !== '' ? $code : mb_strtolower($name);
            if (isset($seenCountries[$key])) {
                continue;
            }
            $seenCountries[$key] = true;
            $countries[] = ['code' => $code ?: null, 'name' => $name];
        }

        $languages = [];
        $seenLanguages = [];
        foreach (($data['spoken_languages'] ?? []) as $language) {
            $name = trim((string) ($language['english_name'] ?? ''));
            if ($name === '') {
                $name = trim((string) ($language['name'] ?? ''));
            }
            $code = strtolower(trim((string) ($language['iso_639_1'] ?? '')));
            if ($name === '') {
                continue;
            }
            $key = mb_strtolower($name);
            if (isset($seenLanguages[$key])) {
                continue;
            }
            $seenLanguages[$key] = true;
            $languages[] = ['code' => $code ?: null, 'name' => $name];
        }

        $productionHouses = [];
        $seenProductionHouses = [];
        foreach (($data['production_companies'] ?? []) as $company) {
            $name = trim((string) ($company['name'] ?? ''));
            if ($name === '') {
                continue;
            }
            $key = mb_strtolower($name);
            if (isset($seenProductionHouses[$key])) {
                continue;
            }
            $seenProductionHouses[$key] = true;
            $productionHouses[] = ['name' => $name];
        }

        $originalCountry = $countries[0]['code'] ?? null;

        return [
            'tmdb_id' => (int) ($data['id'] ?? $tmdbId),
            'title' => trim((string) ($data['title'] ?? '')),
            'original_title' => trim((string) ($data['original_title'] ?? '')),
            'overview' => trim((string) ($data['overview'] ?? '')),
            'runtime' => !empty($data['runtime']) ? (int) $data['runtime'] : null,
            'release_date' => $releaseDate,
            'release_year' => $year,
            'poster_path' => $data['poster_path'] ?? null,
            'backdrop_path' => $data['backdrop_path'] ?? null,
            'poster_url' => $defaultPoster['url'] ?? $this->imageUrl($data['poster_path'] ?? null, 'w500'),
            'backdrop_url' => $defaultBackdrop['url'] ?? $this->imageUrl($data['backdrop_path'] ?? null, 'w780'),
            'images' => [
                'posters' => $posterImages,
                'backdrops' => $backdropImages,
            ],
            'poster_count' => count($posterImages),
            'backdrop_count' => count($backdropImages),
            'trailer_url' => $this->pickTrailerUrl($data['videos']['results'] ?? []),
            'genres' => array_values(array_unique($genres)),
            'directors' => $directors,
            'cast' => $cast,
            'original_country' => $originalCountry,
            'original_language' => $data['original_language'] ?? null,
            'release_track' => $releaseTrack,
            'countries' => $countries,
            'languages' => $languages,
            'production_houses' => $productionHouses,
            'production_countries' => array_values(array_filter(array_map(
                fn ($c) => strtoupper(trim((string) ($c['iso_3166_1'] ?? ''))),
                is_array($data['production_countries'] ?? null) ? $data['production_countries'] : []
            ))),
        ];
    }

    /**
     * Fetch biographies for several TMDB person ids concurrently.
     * Optional enrichment: failures are skipped and never break import/sync.
     *
     * @param  array<int,int|string>  $personIds
     * @return array<int,string>  tmdb person id => biography
     */
    public function getPersonBiographies(array $personIds): array
    {
        $ids = array_values(array_unique(array_filter(array_map('intval', $personIds))));
        if (empty($ids) || $this->apiKey === '') {
            return [];
        }

        try {
            $responses = Http::pool(function (Pool $pool) use ($ids) {
                foreach ($ids as $id) {
                    $pool->as((string) $id)
                        ->timeout(15)
                        ->acceptJson()
                        ->withUserAgent('Moview/1.0')
                        ->get($this->baseUrl . '/person/' . $id, [
                            'api_key' => $this->apiKey,
                            'language' => $this->language,
                        ]);
                }
            });

            $bios = [];
            foreach ($responses as $key => $response) {
                if (!$response instanceof Response || !$response->successful()) {
                    continue;
                }
                $biography = trim((string) ($response->json('biography') ?? ''));
                if ($biography !== '') {
                    $bios[(int) $key] = $biography;
                }
            }

            return $bios;
        } catch (\Throwable) {
            return [];
        }
    }

    /**
     * Download a TMDB image to the public storage disk.
     * Returns the relative storage path, or null when the download fails.
     */
    public function downloadImage(?string $tmdbPath, string $directory, string $size = 'w500'): ?string
    {
        if (!$tmdbPath) {
            return null;
        }

        try {
            $url = $this->imageUrl($tmdbPath, $size);
            if (!$url) {
                return null;
            }

            $response = Http::timeout(30)->get($url);
            if (!$response->successful() || $response->body() === '') {
                return null;
            }

            $extension = strtolower(pathinfo((string) parse_url($tmdbPath, PHP_URL_PATH), PATHINFO_EXTENSION));
            if (!in_array($extension, ['jpg', 'jpeg', 'png', 'webp'], true)) {
                $extension = 'jpg';
            }

            $path = trim($directory, '/') . '/' . Str::random(40) . '.' . $extension;
            Storage::disk('public')->put($path, $response->body());

            return $path;
        } catch (\Throwable) {
            return null;
        }
    }

    public function imageUrl(?string $path, string $size = 'w500'): ?string
    {
        if (!$path) {
            return null;
        }

        return self::IMAGE_BASE_URL . $size . '/' . ltrim($path, '/');
    }

    /**
     * Normalize one image collection from /movie/{id}/images.
     * Posters keep every language; backdrops only keep no-language images.
     * Width, height and vote score are never used as filters.
     *
     * @return array<int,array{file_path:string,url:string,width:?int,height:?int,language:?string,is_default:bool}>
     */
    private function normalizeImages(array $items, string $type, ?string $defaultPath, bool $onlyNoLanguage = false): array
    {
        $size = $type === 'poster' ? 'w500' : 'w780';
        $defaultPath = $defaultPath ?: null;
        $seen = [];
        $rows = [];
        $defaultPathFound = false;
        $defaultPathIsNoLanguage = true;

        foreach ($items as $item) {
            $filePath = trim((string) ($item['file_path'] ?? ''));
            if ($filePath === '') {
                continue;
            }
            if (!str_starts_with($filePath, '/')) {
                $filePath = '/' . $filePath;
            }

            $language = $item['iso_639_1'] ?? null;
            $language = is_string($language) ? trim($language) : $language;
            $isNoLanguage = $language === null || $language === '';

            if ($defaultPath !== null && $filePath === $defaultPath) {
                $defaultPathFound = true;
                $defaultPathIsNoLanguage = $isNoLanguage;
            }

            if ($onlyNoLanguage && !$isNoLanguage) {
                continue;
            }
            if (isset($seen[$filePath])) {
                continue;
            }
            $seen[$filePath] = true;

            $rows[] = [
                'file_path' => $filePath,
                'url' => $this->imageUrl($filePath, $size),
                'width' => isset($item['width']) ? (int) $item['width'] : null,
                'height' => isset($item['height']) ? (int) $item['height'] : null,
                'language' => $isNoLanguage ? null : $language,
                'is_default' => $defaultPath !== null && $filePath === $defaultPath,
            ];
        }

        // For no-language-only backdrops, the default path must also be a
        // no-language image (or already present in the filtered list).
        if ($onlyNoLanguage && $defaultPath !== null
            && (!$defaultPathFound || !$defaultPathIsNoLanguage)) {
            $defaultPath = null;
        }

        // The main poster_path/backdrop_path from the details endpoint is the
        // TMDB default. Add it when the images endpoint did not include it.
        if ($defaultPath && !isset($seen[$defaultPath])) {
            array_unshift($rows, [
                'file_path' => $defaultPath,
                'url' => $this->imageUrl($defaultPath, $size),
                'width' => null,
                'height' => null,
                'language' => null,
                'is_default' => true,
            ]);
        }

        return $rows;
    }

    private function defaultImage(array $images, ?string $defaultPath): ?array
    {
        foreach ($images as $image) {
            if (!empty($image['is_default'])) {
                return $image;
            }
        }
        if ($defaultPath) {
            foreach ($images as $image) {
                if (($image['file_path'] ?? null) === $defaultPath) {
                    return $image;
                }
            }
        }

        return $images[0] ?? null;
    }

    /**
     * @return array<string,mixed>
     */
    private function normalizeSearchResult(array $row): array
    {
        $releaseDate = $this->cleanDate($row['release_date'] ?? null);

        return [
            'tmdb_id' => (int) ($row['id'] ?? 0),
            'title' => trim((string) ($row['title'] ?? '')),
            'original_title' => trim((string) ($row['original_title'] ?? '')),
            'release_date' => $releaseDate,
            'release_year' => $releaseDate ? (int) substr($releaseDate, 0, 4) : null,
            'poster_path' => $row['poster_path'] ?? null,
            'poster_url' => $this->imageUrl($row['poster_path'] ?? null, 'w500'),
            'overview' => trim((string) ($row['overview'] ?? '')),
        ];
    }

    /**
     * Maps TMDB release_dates to movie_releases rows:
     *  - type 1 -> premiere, type 3 -> theatrical, type 4 -> streaming
     *  - types 2 (limited), 5 (physical), 6 (TV) are ignored
     *  - ALL countries and ALL dates for those types are included (no per-type
     *    country trimming).
     *
     * @return array<int,array{type:string,country_code:string,name:?string,release_date:string}>
     */
    private function normalizeReleaseTrack(array $data): array
    {
        $results = $data['release_dates']['results'] ?? [];
        if (!is_array($results) || empty($results)) {
            return [];
        }

        $rows = [];
        foreach ($results as $entry) {
            $code = strtoupper(trim((string) ($entry['iso_3166_1'] ?? '')));
            if ($code === '') {
                continue;
            }

            foreach (($entry['release_dates'] ?? []) as $rd) {
                $type = (int) ($rd['type'] ?? 0);
                if (!isset(self::RELEASE_TYPE_MAP[$type])) {
                    continue;
                }

                $date = $this->cleanDate($rd['release_date'] ?? null);
                if (!$date) {
                    continue;
                }

                $mappedType = self::RELEASE_TYPE_MAP[$type];
                $note = trim((string) ($rd['note'] ?? ''));
                $name = $mappedType === 'theatrical'
                    ? null
                    : ($note !== '' ? mb_substr($note, 0, 255) : null);

                $row = [
                    'type' => $mappedType,
                    'country_code' => $code,
                    'name' => $name,
                    'release_date' => $date,
                ];
                $key = $row['type'] . '|' . $row['country_code'] . '|' . ($row['name'] ?? '') . '|' . $row['release_date'];
                if (!isset($rows[$key])) {
                    $rows[$key] = $row;
                }
            }
        }

        $track = array_values($rows);
        usort($track, function ($a, $b) {
            return [$a['release_date'], $a['type'], $a['country_code']]
                <=> [$b['release_date'], $b['type'], $b['country_code']];
        });

        return $track;
    }

    private function pickTrailerUrl(array $videos): ?string
    {
        $candidates = [];
        foreach ($videos as $video) {
            if (strcasecmp((string) ($video['site'] ?? ''), 'YouTube') !== 0) {
                continue;
            }
            $key = trim((string) ($video['key'] ?? ''));
            if ($key === '') {
                continue;
            }

            $type = (string) ($video['type'] ?? '');
            $official = !empty($video['official']);
            if ($type === 'Trailer') {
                $priority = $official ? 0 : 1;
            } elseif ($type === 'Teaser') {
                $priority = $official ? 2 : 3;
            } else {
                continue;
            }

            $candidates[] = ['priority' => $priority, 'url' => 'https://www.youtube.com/watch?v=' . $key];
        }

        if (empty($candidates)) {
            return null;
        }

        usort($candidates, fn ($a, $b) => $a['priority'] <=> $b['priority']);

        return $candidates[0]['url'];
    }

    private function cleanDate($value): ?string
    {
        $value = trim((string) ($value ?? ''));
        if ($value === '') {
            return null;
        }
        $value = substr($value, 0, 10);

        return preg_match('/^\d{4}-\d{2}-\d{2}$/', $value) ? $value : null;
    }

    /**
     * @return array<string,mixed>
     */
    private function request(string $path, array $params = [], bool $withLanguage = true): array
    {
        if ($this->apiKey === '') {
            throw new TmdbException('TMDB API key belum diatur. Tambahkan TMDB_API_KEY di file .env server lalu muat ulang konfigurasi.');
        }

        $query = ['api_key' => $this->apiKey];
        if ($withLanguage) {
            $query['language'] = $this->language;
        }
        $query = array_merge($query, $params);

        try {
            $response = Http::timeout(20)
                ->acceptJson()
                ->withUserAgent('Moview/1.0')
                ->get($this->baseUrl . $path, $query);
        } catch (ConnectionException $e) {
            throw new TmdbException('Tidak dapat terhubung ke TMDB. Periksa koneksi internet server lalu coba lagi.', 0, $e);
        } catch (\Throwable $e) {
            throw new TmdbException('Terjadi kendala saat menghubungi TMDB. Coba lagi beberapa saat.', 0, $e);
        }

        if ($response->status() === 401) {
            throw new TmdbException('TMDB API key tidak valid atau sudah kedaluwarsa.');
        }
        if ($response->status() === 404) {
            throw new TmdbException('Data film tidak ditemukan di TMDB.');
        }
        if ($response->status() === 429) {
            throw new TmdbException('Terlalu banyak permintaan ke TMDB. Tunggu sebentar lalu coba lagi.');
        }
        if ($response->serverError()) {
            throw new TmdbException('Server TMDB sedang mengalami gangguan. Coba lagi beberapa saat.');
        }
        if (!$response->successful()) {
            $message = $response->json('status_message');
            throw new TmdbException('Gagal mengambil data dari TMDB' . ($message ? ': ' . $message : '.'));
        }

        $json = $response->json();
        if (!is_array($json)) {
            throw new TmdbException('Respons TMDB tidak bisa dibaca. Coba lagi.');
        }

        return $json;
    }
}
