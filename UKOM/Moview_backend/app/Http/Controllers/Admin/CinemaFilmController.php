<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\Cinema;
use App\Models\FilmProgram;
use App\Models\Movie;
use App\Models\MovieRelease;
use App\Models\MovieService;
use App\Models\Service;
use App\Support\AgeRating;
use Illuminate\Http\Request;
use Illuminate\Pagination\LengthAwarePaginator;
use Illuminate\Pagination\Paginator;
use Illuminate\Support\Facades\DB;
use Illuminate\Validation\Rule;

/**
 * "Film Bioskop" admin page: inline management of theatrical status, LSF
 * rating and program membership, plus CRUD for cinema programs.
 */
class CinemaFilmController extends Controller
{
    public function index(Request $request)
    {
        $tab = $request->query('tab') === 'programs' ? 'programs' : 'films';
        $search = trim((string) $request->input('search', ''));
        $programFilter = $request->input('program');

        $programs = FilmProgram::withCount('movies')->orderBy('name')->get();
        $theatricalServices = Service::where('type', 'theatrical')->orderBy('name')->get();
        $networks = $this->cinemaNetworks();

        $films = null;
        $catalogMovies = collect();
        $cinemaStatuses = [];

        if ($tab === 'films') {
            // The list is exactly the films that have a Theatrical service row.
            $query = Movie::with(['posters', 'programs', 'movieServices.service'])
                ->whereHas('movieServices.service', fn ($q) => $q->where('type', 'theatrical'));

            if ($search !== '') {
                $like = '%' . mb_strtolower($search) . '%';
                $query->where(function ($q) use ($like) {
                    $q->whereRaw('LOWER(title) LIKE ?', [$like])
                        ->orWhereRaw('LOWER(COALESCE(original_title, \'\')) LIKE ?', [$like]);
                });
            }

            if ($programFilter !== null && $programFilter !== '') {
                if ($programFilter === 'none') {
                    $query->whereDoesntHave('programs');
                } else {
                    $query->whereHas('programs', fn ($q) => $q->where('film_programs.id', (int) $programFilter));
                }
            }

            // Order: Now Showing first, then Upcoming, then Coming Soon, each A–Z by title;
            // theatrical films outside those buckets come last.
            $baseIds = (clone $query)->pluck('id')->all();
            $orderedIds = [];

            foreach (self::CINEMA_STATUSES as $category) {
                $ids = $this->categoryQuery($category, $baseIds)->orderBy('title')->pluck('id')->all();
                foreach ($ids as $id) {
                    if (isset($cinemaStatuses[$id])) {
                        continue;
                    }
                    $cinemaStatuses[$id] = $category;
                    $orderedIds[] = $id;
                }
            }

            $rest = array_values(array_diff($baseIds, $orderedIds));
            if (!empty($rest)) {
                $orderedIds = array_merge(
                    $orderedIds,
                    Movie::whereIn('id', $rest)->orderBy('title')->pluck('id')->all()
                );
            }

            $perPage = 15;
            $page = LengthAwarePaginator::resolveCurrentPage();
            $slice = array_slice($orderedIds, ($page - 1) * $perPage, $perPage);

            $pageFilms = empty($slice)
                ? collect()
                : Movie::with(['posters', 'programs', 'movieServices.service'])
                    ->whereIn('id', $slice)
                    ->get()
                    ->sortBy(fn (Movie $movie) => array_search($movie->id, $slice, true))
                    ->values();

            $films = new LengthAwarePaginator($pageFilms, count($orderedIds), $perPage, $page, [
                'path' => Paginator::resolveCurrentPath(),
                'query' => collect($request->query())->except('page')->all(),
            ]);
            $films->withPath(Paginator::resolveCurrentPath());

            // Films outside the three app buckets (e.g. festival-only schedules) still show
            // the status their theatrical service row says, instead of an empty placeholder.
            foreach ($films as $film) {
                if (!isset($cinemaStatuses[$film->id])) {
                    $cinemaStatuses[$film->id] = $this->rawCinemaStatus($film);
                }
            }

            // "Tambah Film" only offers films that do not have a theatrical service yet.
            $catalogMovies = Movie::query()
                ->whereDoesntHave('movieServices.service', fn ($q) => $q->where('type', 'theatrical'))
                ->orderBy('title')
                ->get(['id', 'title', 'release_year', 'default_poster_path']);
        }

        return view('admin.cinema-films.index', compact(
            'tab',
            'films',
            'programs',
            'catalogMovies',
            'theatricalServices',
            'networks',
            'search',
            'programFilter',
            'cinemaStatuses'
        ));
    }

    /**
     * Cinema networks already present in the cinemas table, falling back to the
     * canonical list when no cinema has a network set yet.
     *
     * @return array<int, string>
     */
    private function cinemaNetworks(): array
    {
        $existing = Cinema::query()
            ->whereNotNull('network')
            ->where('network', '!=', '')
            ->distinct()
            ->pluck('network')
            ->all();

        if (empty($existing)) {
            return Cinema::NETWORKS;
        }

        $known = array_values(array_intersect(Cinema::NETWORKS, $existing));
        $extra = array_values(array_diff($existing, Cinema::NETWORKS));

        return array_merge($known, $extra);
    }

    /**
     * The three cinema buckets in priority order: a film that matches more than one
     * is labelled with the first match (Now Showing wins, then Coming Soon, then Upcoming).
     */
    private const CINEMA_STATUSES = ['now_showing', 'coming_soon', 'upcoming'];

    /**
     * Predicates mirroring MovieApiController::nowShowing(), upcoming() and comingSoon(),
     * so the admin list stays in sync with what the app shows.
     *
     * @return array<string, \Closure>
     */
    private function cinemaCategories(): array
    {
        return [
            'now_showing' => function ($query) {
                $query->where(function ($outer) {
                    // Original now showing: theatrical row with no release date, not coming soon.
                    $outer->whereHas('movieServices', fn ($ms) => $ms
                            ->whereNull('release_date')
                            ->where('is_coming_soon', 0)
                            ->whereHas('service', fn ($s) => $s->where('type', 'theatrical')))
                        // Preorder merged into now showing: theatrical with a date and a regular schedule.
                        ->orWhere(function ($preorder) {
                            $preorder->whereHas('movieServices', fn ($ms) => $ms
                                    ->whereNotNull('release_date')
                                    ->whereHas('service', fn ($s) => $s->where('type', 'theatrical')))
                                ->whereHas('schedules', fn ($sch) => $sch->whereNull('event_id'));
                        });
                });
            },
            'upcoming' => function ($query) {
                $query->whereHas('movieServices', fn ($ms) => $ms
                        ->whereHas('service', fn ($s) => $s->where('type', 'theatrical'))
                        ->where(fn ($c) => $c->whereNotNull('release_date')->orWhere('is_coming_soon', 1)))
                    ->whereDoesntHave('schedules', fn ($sch) => $sch->whereNull('event_id'));
            },
            'coming_soon' => function ($query) {
                $query->whereUnreleased()->whereHasFuturePublicRelease();
            },
        ];
    }

    /** Apply one category predicate (with the extra festival rule the app applies to now showing). */
    private function applyCategory($query, string $category): void
    {
        $categories = $this->cinemaCategories();

        if ($category === 'now_showing') {
            $query->where(function ($q) use ($categories) {
                $q->notFestivalOnly();
                ($categories['now_showing'])($q);
            });

            return;
        }

        ($categories[$category])($query);
    }

    /** Films of the given bucket, restricted to the given ids. */
    private function categoryQuery(string $category, array $ids)
    {
        $query = Movie::whereIn('id', $ids);
        $this->applyCategory($query, $category);

        return $query;
    }

    /** Inline edit from one row of the Film tab. */
    public function updateRow(Request $request, Movie $movie)
    {
        $data = $request->validate([
            'theatrical' => 'required|boolean',
            'lsf_rating' => 'nullable|in:' . implode(',', AgeRating::LSF_OPTIONS),
            'program_id' => 'nullable|integer|exists:film_programs,id',
            'status' => 'nullable|in:' . implode(',', array_merge(self::CINEMA_STATUSES, ['stopped'])),
            'release_date' => 'nullable|date',
        ]);

        $wasNowShowing = $movie->isNowShowingTheatrical();

        if ((bool) $data['theatrical']) {
            $this->enableTheatrical($movie);
        } else {
            $this->disableTheatrical($movie);
        }

        $movie->lsf_rating = ($data['lsf_rating'] ?? null) ?: null;
        $movie->save();

        if ($request->has('program_id')) {
            $this->setProgram($movie, $data['program_id'] ?: null);
        }

        $statusError = null;
        $statusRequested = false;

        // Only touch the status when it actually changes, so editing LSF/program
        // never rewrites the service dates of a film that keeps its status.
        if (!empty($data['status']) && $data['status'] !== $this->cinemaStatusOf($movie->id)) {
            $statusRequested = true;
            $statusError = $this->applyCinemaStatus($movie, $data['status'], $data['release_date'] ?? null);
        }

        $this->touchNowShowingIfChanged($movie, $wasNowShowing);

        // Only claim success when the recomputed status really is the one that was picked.
        if ($statusRequested && $statusError === null) {
            $statusError = $this->verifyStatus($movie, $data['status']);
        }

        if ($statusError !== null) {
            return back()->with('error', 'Status "' . $movie->title . '" belum berubah. ' . $statusError);
        }

        return back()->with('success', 'Data film "' . $movie->title . '" berhasil diperbarui.');
    }

    /**
     * Recompute the stored status the app sees and compare it with the requested one.
     * Returns an explanation when they still differ.
     */
    private function verifyStatus(Movie $movie, string $requested): ?string
    {
        $movie->refresh();

        $actual = $this->cinemaStatusOf($movie->id);

        if ($requested === 'stopped') {
            $stillHasTheatrical = $movie->movieServices()
                ->whereHas('service', fn ($q) => $q->where('type', 'theatrical'))
                ->exists();

            return $stillHasTheatrical
                ? 'Service Theatrical belum bisa dihapus.'
                : null;
        }

        if ($actual === $requested) {
            return null;
        }

        $labels = [
            'now_showing' => 'Now Showing',
            'coming_soon' => 'Coming Soon',
            'upcoming' => 'Upcoming',
        ];

        $hasRegularSchedule = $movie->schedules()->whereNull('event_id')->exists();
        $hasFestivalSchedule = $movie->schedules()->whereNotNull('event_id')->exists();

        $reason = match (true) {
            $requested === 'coming_soon' && $actual === 'upcoming' => 'Film sudah punya rilis yang sudah lewat / belum punya rilis mendatang di data rilis, jadi aplikasi menaruhnya di Upcoming.',
            $requested === 'upcoming' && $hasRegularSchedule => 'Film masih punya jadwal tayang reguler, jadi aplikasi menaruhnya di Now Showing.',
            $requested === 'now_showing' && $actual === 'coming_soon' => 'Film punya rilis mendatang dan belum pernah rilis, jadi aplikasi menaruhnya di Coming Soon.',
            $requested === 'now_showing' && $hasFestivalSchedule && !$hasRegularSchedule => 'Film hanya punya jadwal festival (tanpa jadwal reguler), jadi aplikasi tidak memasukkannya ke Now Showing.',
            default => 'Data service film belum memenuhi aturan status tersebut.',
        };

        return $reason . ' Status terhitung: ' . ($labels[$actual] ?? 'tidak diketahui') . '.';
    }

    /**
     * Status from the theatrical service rows alone, ignoring the scheduling rules the
     * API applies (used only as a display fallback for films that match no bucket).
     */
    private function rawCinemaStatus(Movie $movie): ?string
    {
        $theatrical = $movie->movieServices->filter(fn ($ms) => $ms->service && $ms->service->type === 'theatrical');

        if ($theatrical->contains(fn ($ms) => empty($ms->release_date) && (int) $ms->is_coming_soon === 0)) {
            return 'now_showing';
        }

        if ($theatrical->contains(fn ($ms) => !empty($ms->release_date) || (int) $ms->is_coming_soon === 1)) {
            return 'upcoming';
        }

        return null;
    }

    /** The bucket a single film currently falls into (null when it matches none). */
    private function cinemaStatusOf(int $movieId): ?string
    {
        foreach (self::CINEMA_STATUSES as $category) {
            if ($this->categoryQuery($category, [$movieId])->exists()) {
                return $category;
            }
        }

        return null;
    }

    /**
     * Write the status the app reads. Only the Theatrical service rows are touched
     * (other services and the film's own release track stay as they are).
     *
     *  now_showing -> release_date NULL + is_coming_soon 0
     *  upcoming    -> is_coming_soon 1 + release date (existing, or the one picked in the modal)
     *  coming_soon -> same as upcoming, plus a future theatrical release row when missing
     *  stopped     -> Theatrical rows removed (same as the service modal's "disable")
     *
     * @return string|null error message, null when applied
     */
    private function applyCinemaStatus(Movie $movie, string $status, ?string $date): ?string
    {
        if ($status === 'stopped') {
            $this->disableTheatrical($movie);

            return null;
        }

        $theatrical = $movie->movieServices()
            ->whereHas('service', fn ($q) => $q->where('type', 'theatrical'));

        if (!$theatrical->exists()) {
            return 'Film belum punya service Theatrical.';
        }

        if ($status === 'now_showing') {
            $movie->movieServices()
                ->whereHas('service', fn ($q) => $q->where('type', 'theatrical'))
                ->update([
                    'is_coming_soon' => 0,
                    'release_date' => null,
                    'source' => MovieService::SOURCE_MANUAL,
                ]);

            return null;
        }

        // upcoming / coming_soon both need the flag plus a date.
        $date = $date ?: $movie->movieServices()
            ->whereHas('service', fn ($q) => $q->where('type', 'theatrical'))
            ->whereNotNull('release_date')
            ->value('release_date');

        if (!$date) {
            return 'Tanggal rilis service Theatrical belum diisi.';
        }

        if ($status === 'coming_soon') {
            $today = now()->toDateString();
            $publicTypes = [MovieRelease::TYPE_THEATRICAL, MovieRelease::TYPE_STREAMING];

            $hasPastRelease = $movie->movieReleases()
                ->whereIn('type', $publicTypes)
                ->where('release_date', '<=', $today)
                ->exists();

            if ($hasPastRelease) {
                return 'Film sudah punya tanggal rilis yang sudah lewat, jadi aplikasi tidak menganggapnya Coming Soon.';
            }

            if ($date <= $today) {
                return 'Tanggal Coming Soon harus setelah hari ini.';
            }

            $hasFutureRelease = $movie->movieReleases()
                ->whereIn('type', $publicTypes)
                ->where('release_date', '>', $today)
                ->exists();

            if (!$hasFutureRelease) {
                // Only adds the missing future release; existing release rows stay untouched.
                $movie->movieReleases()->create([
                    'type' => MovieRelease::TYPE_THEATRICAL,
                    'country_code' => 'ID',
                    'release_date' => $date,
                ]);
            }
        }

        $movie->movieServices()
            ->whereHas('service', fn ($q) => $q->where('type', 'theatrical'))
            ->update([
                'is_coming_soon' => 1,
                'release_date' => $date,
                'source' => MovieService::SOURCE_MANUAL,
            ]);

        return null;
    }

    /** Bulk actions from checked rows. */
    public function bulk(Request $request)
    {
        $data = $request->validate([
            'movie_ids' => 'required|array|min:1',
            'movie_ids.*' => 'integer|exists:movies,id',
            'action' => 'required|in:theatrical_on,theatrical_off,program_add,program_remove',
            'program_id' => 'nullable|integer|exists:film_programs,id',
        ]);

        if (in_array($data['action'], ['program_add', 'program_remove'], true) && empty($data['program_id'])) {
            return back()->withErrors(['program_id' => 'Pilih program terlebih dahulu.']);
        }

        $movies = Movie::whereIn('id', $data['movie_ids'])->get();
        $count = 0;

        foreach ($movies as $movie) {
            $wasNowShowing = $movie->isNowShowingTheatrical();

            switch ($data['action']) {
                case 'theatrical_on':
                    $this->enableTheatrical($movie);
                    break;
                case 'theatrical_off':
                    $this->disableTheatrical($movie);
                    break;
                case 'program_add':
                    $movie->programs()->syncWithoutDetaching([(int) $data['program_id']]);
                    break;
                case 'program_remove':
                    $movie->programs()->detach((int) $data['program_id']);
                    break;
            }

            $this->touchNowShowingIfChanged($movie, $wasNowShowing);
            $count++;
        }

        $label = match ($data['action']) {
            'theatrical_on' => 'dimasukkan ke Bioskop',
            'theatrical_off' => 'dikeluarkan dari Bioskop',
            'program_add' => 'dimasukkan ke program',
            'program_remove' => 'dikeluarkan dari program',
        };

        return back()->with('success', $count . ' film berhasil ' . $label . '.');
    }

    /**
     * Add selected catalog films: attach the picked Theatrical service rows using the
     * same fields the film detail page writes. Other services are never removed.
     */
    public function addFilms(Request $request)
    {
        $data = $request->validate([
            'movie_ids' => 'required|array|min:1',
            'movie_ids.*' => 'integer|exists:movies,id',
            'program_id' => 'nullable|integer|exists:film_programs,id',
            'services' => 'nullable|array',
        ]);

        $theatricalIds = array_map('intval', $this->theatricalServiceIds());
        $services = [];

        // services[serviceId][theatrical][enabled|availability_type|release_date|is_coming_soon]
        foreach ((array) $request->input('services', []) as $serviceId => $payload) {
            if (!in_array((int) $serviceId, $theatricalIds, true) || !is_array($payload)) {
                continue;
            }

            $entry = $payload['theatrical'] ?? null;
            if (!is_array($entry) || !isset($entry['enabled'])) {
                continue;
            }

            $services[] = [
                'service_id' => (int) $serviceId,
                'release_date' => !empty($entry['release_date']) ? $entry['release_date'] : null,
                'is_coming_soon' => isset($entry['is_coming_soon']) && (string) $entry['is_coming_soon'] === '1' ? 1 : 0,
            ];
        }

        // Nothing ticked: keep the old behaviour and use the first theatrical service.
        if (empty($services)) {
            $fallbackId = Service::where('type', 'theatrical')->orderBy('id')->value('id');
            if ($fallbackId) {
                $services[] = [
                    'service_id' => (int) $fallbackId,
                    'release_date' => null,
                    'is_coming_soon' => 0,
                ];
            }
        }

        if (empty($services)) {
            return back()->with('error', 'Belum ada service Theatrical yang bisa ditambahkan.');
        }

        $movies = Movie::whereIn('id', $data['movie_ids'])->get();

        foreach ($movies as $movie) {
            $wasNowShowing = $movie->isNowShowingTheatrical();

            foreach ($services as $service) {
                // Keyed by service_id: existing row is updated, no other service is touched.
                $movie->movieServices()->updateOrCreate(
                    ['service_id' => $service['service_id']],
                    [
                        'availability_type' => MovieService::normalizeAvailabilityType('theatrical'),
                        'release_date' => $service['release_date'],
                        'is_coming_soon' => $service['is_coming_soon'],
                        'source' => MovieService::SOURCE_MANUAL,
                    ]
                );
            }

            if (!empty($data['program_id'])) {
                $movie->programs()->syncWithoutDetaching([(int) $data['program_id']]);
            }

            $this->touchNowShowingIfChanged($movie, $wasNowShowing);
        }

        return back()->with('success', $movies->count() . ' film ditambahkan ke Film Bioskop.');
    }

    public function storeProgram(Request $request)
    {
        $data = $request->validate([
            'name' => 'required|string|max:120',
            'cinema_network' => ['nullable', 'string', Rule::in($this->cinemaNetworks())],
            'description' => 'nullable|string|max:1000',
        ]);

        $data['name'] = trim($data['name']);
        $data['cinema_network'] = isset($data['cinema_network']) ? trim((string) $data['cinema_network']) ?: null : null;
        $data['description'] = isset($data['description']) ? trim((string) $data['description']) ?: null : null;

        FilmProgram::create($data);

        return back()->with('success', 'Program berhasil ditambahkan.');
    }

    public function updateProgram(Request $request, FilmProgram $program)
    {
        $data = $request->validate([
            'name' => 'required|string|max:120',
            'cinema_network' => ['nullable', 'string', Rule::in($this->cinemaNetworks())],
            'description' => 'nullable|string|max:1000',
        ]);

        $data['name'] = trim($data['name']);
        $data['cinema_network'] = isset($data['cinema_network']) ? trim((string) $data['cinema_network']) ?: null : null;
        $data['description'] = isset($data['description']) ? trim((string) $data['description']) ?: null : null;

        $program->update($data);

        return back()->with('success', 'Program berhasil diperbarui.');
    }

    public function destroyProgram(FilmProgram $program)
    {
        $program->movies()->detach();
        $program->delete();

        return back()->with('success', 'Program berhasil dihapus.');
    }

    // -----------------------------------------------------------------
    // Helpers — only touch the theatrical service rows and program pivot.
    // -----------------------------------------------------------------

    private function theatricalServiceIds(): array
    {
        return Service::where('type', 'theatrical')->pluck('id')->all();
    }

    private function enableTheatrical(Movie $movie): void
    {
        $serviceId = Service::where('type', 'theatrical')->orderBy('id')->value('id');
        if (!$serviceId) {
            return;
        }

        $exists = $movie->movieServices()
            ->whereHas('service', fn ($q) => $q->where('type', 'theatrical'))
            ->exists();

        if ($exists) {
            return;
        }

        $movie->movieServices()->create([
            'service_id' => $serviceId,
            'availability_type' => 'theatrical',
            'release_date' => null,
            'is_coming_soon' => 0,
            'source' => MovieService::SOURCE_MANUAL,
        ]);
    }

    private function disableTheatrical(Movie $movie): void
    {
        $ids = $this->theatricalServiceIds();
        if (empty($ids)) {
            return;
        }

        // Only theatrical rows are removed; streaming/rent/buy services stay intact.
        $movie->movieServices()->whereIn('service_id', $ids)->delete();
        $movie->movieServiceCountries()->whereIn('service_id', $ids)->delete();
    }

    private function setProgram(Movie $movie, ?int $programId): void
    {
        $movie->programs()->sync($programId ? [$programId] : []);
    }

    private function touchNowShowingIfChanged(Movie $movie, bool $wasNowShowing): void
    {
        $movie->refresh();
        if ($wasNowShowing !== $movie->isNowShowingTheatrical()) {
            $movie->update(['now_showing_changed_at' => now()]);
        }
    }
}
