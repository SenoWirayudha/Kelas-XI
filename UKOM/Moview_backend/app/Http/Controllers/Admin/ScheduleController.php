<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\Cinema;
use App\Models\Movie;
use App\Models\Schedule;
use App\Models\Studio;
use App\Support\FestivalSchedule;
use App\Support\ReturnUrl;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Validation\ValidationException;

class ScheduleController extends Controller
{
    public function index(Request $request)
    {
        // Regular shows live in the schedules table with event_id = NULL; festival
        // sessions are the same table tagged with an event_id. Each tab queries
        // only its own kind, so counts, pagination and filters never mix them.
        $tab = $this->listTab($request->query('tab'));

        $regulerCount = $this->listQuery('reguler')->count();
        $festivalCount = $this->listQuery('festival')->count();

        $schedules = $this->listQuery($tab)
            ->with($tab === 'festival'
                ? ['movie', 'event', 'studio.cinema']
                : ['movie', 'studio.cinema'])
            ->orderBy('show_date', 'desc')
            ->orderBy('show_time', 'desc')
            ->paginate(20)
            ->withQueryString();

        // Existing schedules that break the network rule are reported, never deleted.
        $networkViolations = $this->networkViolations();

        return view('admin.schedules.index', compact('schedules', 'tab', 'regulerCount', 'festivalCount', 'networkViolations'));
    }

    public function create()
    {
        $movies = $this->theatricalMovies();

        $cinemasQuery = Cinema::with('service')->orderBy('cinema_name');

        if ($this->isManager()) {
            $cinemasQuery->where('id', $this->scopedCinemaId());
        }

        $cinemas = $cinemasQuery->get(['id', 'cinema_name', 'city', 'service_id']);

        $studiosQuery = Studio::with('cinema')->orderBy('studio_name');

        if ($this->isManager()) {
            $studiosQuery->where('cinema_id', $this->scopedCinemaId());
        }

        $studios = $studiosQuery->get();

        $isManager = $this->isManager();
        // Manager: their own cinema is pinned by the backend (the select is hidden).
        $lockedCinemaId = $isManager ? $this->scopedCinemaId() : null;

        return view('admin.schedules.create', compact('movies', 'cinemas', 'studios', 'isManager', 'lockedCinemaId'));
    }

    public function store(Request $request)
    {
        $validated = $request->validate([
            'movie_id'     => 'required|exists:movies,id',
            'studio_id'    => 'required|exists:studios,id',
            'show_date'    => 'required|date|after_or_equal:today',
            'show_time'    => 'required|date_format:H:i',
            'ticket_price' => 'required|numeric|min:1|max:500000',
        ], [
            'show_date.after_or_equal' => 'Tanggal tayang tidak boleh di masa lalu.',
            'ticket_price.min' => 'Harga tiket harus lebih dari 0 dan tidak boleh minus.',
            'ticket_price.max' => 'Harga tiket terlalu besar.',
        ]);

        $this->authorizeStudio($validated['studio_id']);
        $this->assertMovieAllowedForNetwork((int) $validated['movie_id']);
        $this->assertNoOverlap(
            (int) $validated['studio_id'],
            $validated['show_date'],
            $validated['show_time'],
            (int) $validated['movie_id']
        );

        $validated['status'] = 'active';

        Schedule::create($validated);

        return ReturnUrl::redirect($request, route($this->panelRoute('schedules.index')))
            ->with('success', 'Jadwal berhasil ditambahkan.');
    }

    public function destroy(Request $request, $id)
    {
        $schedule = Schedule::with('studio')->findOrFail($id);
        $this->authorizeCinema($schedule->studio?->cinema_id);

        $schedule->delete();

        $return = ReturnUrl::resolve($request, route($this->panelRoute('schedules.index')));

        // Fit the page against the tab the deletion came from (the return URL
        // carries ?tab=...), otherwise the totals of the two lists differ.
        $returnParams = ReturnUrl::query($return);
        $countQuery = $this->listQuery($this->listTab($returnParams['tab'] ?? null));

        return redirect(ReturnUrl::fitPage($return, $countQuery->count(), 20))
            ->with('success', 'Jadwal berhasil dihapus.');
    }

    public function edit($id)
    {
        $schedule = Schedule::with(['studio.cinema', 'movie'])->findOrFail($id);
        $this->authorizeCinema($schedule->studio?->cinema_id);

        $movies = $this->theatricalMovies();

        $cinemasQuery = Cinema::orderBy('cinema_name');

        if ($this->isManager()) {
            $cinemasQuery->where('id', $this->scopedCinemaId());
        }

        $cinemas = $cinemasQuery->get(['id', 'cinema_name', 'city']);

        $studiosQuery = Studio::with('cinema')->orderBy('studio_name');

        if ($this->isManager()) {
            $studiosQuery->where('cinema_id', $this->scopedCinemaId());
        }

        $studios = $studiosQuery->get();

        $isManager = $this->isManager();
        // Manager: their own cinema is pinned by the backend (the select is hidden).
        $lockedCinemaId = $isManager ? $this->scopedCinemaId() : null;

        return view('admin.schedules.edit', compact('schedule', 'movies', 'cinemas', 'studios', 'isManager', 'lockedCinemaId'));
    }

    public function update(Request $request, $id)
    {
        $schedule = Schedule::with('studio')->findOrFail($id);
        $this->authorizeCinema($schedule->studio?->cinema_id);

        $validated = $request->validate([
            'movie_id'     => 'required|exists:movies,id',
            'studio_id'    => 'required|exists:studios,id',
            'show_date'    => 'required|date',
            'show_time'    => 'required|date_format:H:i',
            'ticket_price' => 'required|numeric|min:1|max:500000',
        ], [
            'ticket_price.min' => 'Harga tiket harus lebih dari 0 dan tidak boleh minus.',
            'ticket_price.max' => 'Harga tiket terlalu besar.',
        ]);

        $this->authorizeStudio($validated['studio_id']);
        $this->assertMovieAllowedForNetwork((int) $validated['movie_id']);
        $this->assertNoOverlap(
            (int) $validated['studio_id'],
            $validated['show_date'],
            $validated['show_time'],
            (int) $validated['movie_id'],
            (int) $schedule->id
        );

        $schedule->update($validated);

        return ReturnUrl::redirect($request, route($this->panelRoute('schedules.index')))
            ->with('success', 'Jadwal berhasil diperbarui.');
    }

    /**
     * AJAX: return studios that belong to the chosen cinema.
     */
    public function studiosByCinema($cinemaId)
    {
        $this->authorizeCinema($cinemaId);

        $studios = Studio::where('cinema_id', $cinemaId)
            ->orderBy('studio_name')
            ->get(['id', 'studio_name', 'total_seats', 'seat_type_definitions'])
            ->map(function (Studio $studio) {
                // Only seat types that actually exist in this studio's layout are relevant
                // for the price preview (a type defined but never painted must be ignored).
                $usedTypes = $studio->seats()
                    ->whereNotNull('seat_type')
                    ->select('seat_type')
                    ->distinct()
                    ->pluck('seat_type')
                    ->all();

                $definitions = $studio->definitionsByKey();
                $surcharges = [];
                foreach ($studio->sellableTypeKeys() as $key) {
                    if (!in_array($key, $usedTypes, true)) {
                        continue;
                    }
                    $definition = $definitions[$key] ?? null;
                    $surcharges[] = [
                        'key' => $key,
                        'label' => $definition['label'] ?? ucfirst($key),
                        'surcharge' => $studio->priceSurchargeFor($key),
                    ];
                }

                $values = array_column($surcharges, 'surcharge');
                sort($values);

                return [
                    'id' => $studio->id,
                    'studio_name' => $studio->studio_name,
                    'total_seats' => $studio->total_seats,
                    'min_surcharge' => $values ? (int) $values[0] : 0,
                    'max_surcharge' => $values ? (int) $values[count($values) - 1] : 0,
                    'surcharges' => $surcharges,
                ];
            });

        return response()->json($studios);
    }

    /**
     * Seat price range for a schedule's studio: [min, max, rows[]].
     * Only seat types actually used in the studio layout are considered.
     */
    public static function priceRangeFor(Schedule $schedule): array
    {
        $studio = $schedule->studio;
        $base = (int) round((float) $schedule->ticket_price);

        if (!$studio) {
            return ['min' => $base, 'max' => $base, 'rows' => []];
        }

        $usedTypes = $studio->seats()
            ->whereNotNull('seat_type')
            ->select('seat_type')
            ->distinct()
            ->pluck('seat_type')
            ->all();

        $definitions = $studio->definitionsByKey();
        $rows = [];
        foreach ($studio->sellableTypeKeys() as $key) {
            if (!in_array($key, $usedTypes, true)) {
                continue;
            }
            $rows[] = [
                'label' => $definitions[$key]['label'] ?? ucfirst($key),
                'price' => $base + $studio->priceSurchargeFor($key),
            ];
        }

        if (!$rows) {
            return ['min' => $base, 'max' => $base, 'rows' => []];
        }

        $prices = array_column($rows, 'price');

        return ['min' => min($prices), 'max' => max($prices), 'rows' => $rows];
    }

    /** Only two tabs exist; anything else falls back to the regular list. */
    private function listTab(mixed $value): string
    {
        return $value === 'festival' ? 'festival' : 'reguler';
    }

    /**
     * Base query for one tab, already limited to the manager's cinema.
     * The event_id split is explicit here rather than hidden in the view.
     */
    private function listQuery(string $tab)
    {
        $query = Schedule::query()
            ->when(
                $tab === 'festival',
                fn ($q) => $q->whereNotNull('event_id'),
                fn ($q) => $q->whereNull('event_id')
            );

        if ($this->isManager()) {
            $query->whereHas('studio', fn($q) => $q->where('cinema_id', $this->scopedCinemaId()));
        }

        return $query;
    }

    private function authorizeStudio($studioId): void
    {
        $cinemaId = Studio::whereKey($studioId)->value('cinema_id');
        $this->authorizeCinema($cinemaId);
    }

    /**
     * Same guard festival sessions get: one studio cannot run two overlapping
     * shows on the same day. Regular sessions also reserve the cleaning gap.
     */
    private function assertNoOverlap(
        int $studioId,
        string $showDate,
        string $showTime,
        int $movieId,
        ?int $ignoreId = null
    ): void {
        $startAt = FestivalSchedule::parse($showDate)->startOfDay()->setTimeFromTimeString($showTime);
        $duration = max(1, (int) Movie::whereKey($movieId)->value('duration'));
        $endsAt = $startAt->copy()->addMinutes($duration + FestivalSchedule::GAP_MINUTES);

        $candidates = Schedule::with(['movie', 'festivalMovies'])
            ->where('studio_id', $studioId)
            ->whereDate('show_date', $startAt->toDateString())
            ->when($ignoreId, fn ($query) => $query->where('id', '!=', $ignoreId))
            ->get();

        foreach ($candidates as $candidate) {
            $candidateStart = $candidate->startsAt();
            $candidateEnd = $candidate->endsAt();

            // Regular sessions end with the film, so add the same break the next
            // show must wait for. Festival sessions already include it.
            if (! $candidate->isFestival()) {
                $candidateEnd = $candidateEnd->copy()->addMinutes(FestivalSchedule::GAP_MINUTES);
            }

            if ($startAt->lt($candidateEnd) && $endsAt->gt($candidateStart)) {
                throw ValidationException::withMessages([
                    'show_time' => 'Jadwal bentrok dengan sesi lain di studio yang sama: '
                        . substr((string) $candidate->show_time, 0, 5)
                        . ' – ' . $candidateEnd->format('H:i') . '.',
                ]);
            }
        }
    }

    private function theatricalMovies()
    {
        $query = Movie::select(
                'movies.id',
                'movies.title',
                DB::raw('MIN(movie_services.release_date) as release_date')
            )
            ->join('movie_services', 'movies.id', '=', 'movie_services.movie_id')
            ->join('services', 'movie_services.service_id', '=', 'services.id')
            ->where('services.type', 'theatrical')
            ->where('movie_services.is_coming_soon', 0)
            ->groupBy('movies.id', 'movies.title')
            ->orderBy('movies.title');

        // A film whose program is bound to another network never shows up for this manager.
        $network = $this->scopedNetwork();

        if ($network !== null) {
            $query->whereDoesntHave('programs', fn ($q) => $this->onlyForeignNetwork($q, $network));
        }

        return $query->get();
    }

    /** Cinema network of the manager's cinema (admins are not limited). */
    private function scopedNetwork(): ?string
    {
        if (!$this->isManager()) {
            return null;
        }

        $network = Cinema::whereKey($this->scopedCinemaId())->value('network');

        return $network !== null && trim($network) !== '' ? $network : null;
    }

    /** Programs tied to a network other than the given one ("Semua jaringan" stays open). */
    private function onlyForeignNetwork($query, string $network)
    {
        return $query->whereNotNull('cinema_network')
            ->where('cinema_network', '!=', '')
            ->where('cinema_network', '!=', $network);
    }

    /** Backend guard for the network rule, with a message that names the program. */
    private function assertMovieAllowedForNetwork(int $movieId): void
    {
        $network = $this->scopedNetwork();

        if ($network === null) {
            return;
        }

        $program = Movie::whereKey($movieId)
            ->first()
            ?->programs()
            ->where(fn ($q) => $this->onlyForeignNetwork($q, $network))
            ->value('name');

        if ($program === null) {
            return;
        }

        $programNetwork = Movie::whereKey($movieId)->first()?->programs()
            ->where(fn ($q) => $this->onlyForeignNetwork($q, $network))
            ->value('cinema_network');

        throw ValidationException::withMessages([
            'movie_id' => 'Film ini masuk program "' . $program . '" yang hanya berlaku untuk jaringan '
                . ($programNetwork ?: 'lain') . '. Bioskop Anda berada di jaringan ' . $network . '.',
        ]);
    }

    /** Schedules already saved for a network they are not allowed to run (reported only). */
    private function networkViolations()
    {
        $network = $this->scopedNetwork();

        if ($network === null) {
            return collect();
        }

        $query = Schedule::query()
            ->with(['movie', 'studio.cinema'])
            ->whereNull('event_id')
            ->whereHas('movie.programs', fn ($q) => $this->onlyForeignNetwork($q, $network));

        if ($this->isManager()) {
            $query->whereHas('studio', fn ($q) => $q->where('cinema_id', $this->scopedCinemaId()));
        }

        return $query->orderBy('show_date')->orderBy('show_time')->get();
    }
}
