<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Event;
use App\Models\Order;
use App\Models\Schedule;
use App\Models\Studio;
use App\Support\FestivalSchedule;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

/**
 * Festival events for the mobile app.
 *
 * A session is a schedule row tagged with event_id; its films live in schedule_movies.
 * Only published events that have not ended yet are exposed.
 */
class EventApiController extends Controller
{
    /** GET /api/v1/events — published events that have not ended yet. */
    public function index()
    {
        $events = Event::with('cinema')
            ->where('is_published', true)
            // Ongoing first, then upcoming. Finished festivals are hidden below.
            ->orderByRaw('CASE WHEN end_date < ? THEN 2 WHEN start_date <= ? THEN 0 ELSE 1 END', [
                FestivalSchedule::today(),
                FestivalSchedule::today(),
            ])
            ->orderBy('start_date')
            ->get()
            ->map(function (Event $event) {
                $sessions = Schedule::with('studio')
                    ->where('event_id', $event->id)
                    ->where('status', 'active')
                    ->get();

                $prices = [];
                foreach ($sessions as $session) {
                    $range = $this->sessionPriceRange($session);
                    if ($range !== null) {
                        $prices[] = $range['min'];
                    }
                }

                $status = $this->eventStatus($event, $sessions);

                return [
                    'id' => $event->id,
                    'judul' => $event->title,
                    'deskripsi' => $event->description,
                    'banner_url' => $this->mediaUrl($event->banner),
                    'tanggal_mulai' => $event->start_date->format('Y-m-d'),
                    'tanggal_selesai' => $event->end_date->format('Y-m-d'),
                    'nama_bioskop' => $event->cinema?->cinema_name,
                    'harga_mulai' => $prices ? (float) min($prices) : null,
                    // Server clock (WIB): selesai / coming_soon / berlangsung.
                    'status_event' => $status,
                    'selesai' => $status === self::EVENT_FINISHED,
                    'sale_starts_at' => $event->sale_starts_at?->format('Y-m-d H:i:s'),
                    'penjualan_dibuka' => $this->salesOpen($event),
                ];
            })
            // Hide finished festivals (end date passed or every session over) from
            // the Event Festival section. Upcoming events with sales not open yet stay.
            ->filter(fn (array $event) => ! $event['selesai'])
            ->values();

        return response()->json(['success' => true, 'data' => $events]);
    }

    public const EVENT_FINISHED = 'selesai';
    public const EVENT_COMING_SOON = 'coming_soon';
    public const EVENT_ONGOING = 'berlangsung';

    /**
     * selesai | coming_soon | berlangsung, evaluated on the server clock (WIB).
     * An event is finished once its end date passed, or its last active session
     * has already ended.
     */
    private function eventStatus(Event $event, $sessions = null): string
    {
        $sessions = $sessions ?? Schedule::where('event_id', $event->id)
            ->where('status', 'active')
            ->get();

        if ($this->eventFinished($event, $sessions)) {
            return self::EVENT_FINISHED;
        }

        return $event->start_date->format('Y-m-d') > FestivalSchedule::today()
            ? self::EVENT_COMING_SOON
            : self::EVENT_ONGOING;
    }

    /** End date passed, or every active session of the festival has ended. */
    private function eventFinished(Event $event, $sessions = null): bool
    {
        if ($event->end_date->format('Y-m-d') < FestivalSchedule::today()) {
            return true;
        }

        $sessions = $sessions ?? Schedule::where('event_id', $event->id)
            ->where('status', 'active')
            ->get();

        if ($sessions->isEmpty()) {
            return false;
        }

        $now = FestivalSchedule::now();
        $lastEnd = $sessions->map(fn (Schedule $session) => $session->endsAt())->max();

        return $lastEnd !== null && $now->greaterThanOrEqualTo($lastEnd);
    }

    /** True when ticket sales have started (or no sale window is configured). */
    private function salesOpen(Event $event): bool
    {
        if (!$event->sale_starts_at) {
            return true;
        }

        return FestivalSchedule::now()->greaterThanOrEqualTo(
            FestivalSchedule::parse($event->sale_starts_at->format('Y-m-d H:i:s'))
        );
    }

    /** GET /api/v1/events/{id} — event + sessions with their films. */
    public function show(Request $request, $id)
    {
        $event = Event::with('cinema')->find($id);

        if (!$event || !$event->is_published) {
            return response()->json(['success' => false, 'message' => 'Event tidak ditemukan.'], 404);
        }

        $sessions = $this->eventSessions($event);

        // Dates that actually have a session: the app picks the default date from
        // these and prefetches the next one.
        $sessionDates = $sessions
            ->map(fn (Schedule $session) => $this->sessionDate($session))
            ->unique()
            ->values();

        return response()->json([
            'success' => true,
            'data' => [
                'id' => $event->id,
                'judul' => $event->title,
                'deskripsi' => $event->description,
                'banner_url' => $this->mediaUrl($event->banner),
                'tanggal_mulai' => $event->start_date->format('Y-m-d'),
                'tanggal_selesai' => $event->end_date->format('Y-m-d'),
                'nama_bioskop' => $event->cinema?->cinema_name,
                // Street address, shown under the venue name in the header.
                'alamat_bioskop' => $event->cinema?->address,
                'sale_starts_at' => $event->sale_starts_at?->format('Y-m-d H:i:s'),
                'penjualan_dibuka' => $this->salesOpen($event),
                'status_event' => $this->eventStatus($event),
                'selesai' => $this->eventFinished($event),
                'tanggal_sesi' => $sessionDates,
                // Metadata only. Sessions come from GET /events/{id}/sessions?tanggal=...
                'sessions' => [],
            ],
        ]);
    }

    /**
     * GET /api/v1/events/{id}/sessions?tanggal=YYYY-MM-DD
     * One date at a time, so switching dates never re-downloads the whole festival.
     */
    public function sessions(Request $request, $id)
    {
        $event = Event::with('cinema')->find($id);

        if (!$event || !$event->is_published) {
            return response()->json(['success' => false, 'message' => 'Event tidak ditemukan.'], 404);
        }

        $tanggal = (string) $request->get('tanggal', '');
        if (!$this->validIsoDate($tanggal)) {
            return response()->json(['success' => false, 'message' => 'Tanggal tidak valid.'], 422);
        }

        $sessions = $this->eventSessions($event)
            ->filter(fn (Schedule $session) => $this->sessionDate($session) === $tanggal)
            ->map(fn (Schedule $session) => $this->formatSession($session, $event))
            ->values();

        return response()->json([
            'success' => true,
            'data' => $sessions,
        ]);
    }

    /** Every session of the event, in show order, with the relations the card needs. */
    private function eventSessions(Event $event)
    {
        return Schedule::with(['studio', 'festivalMovies', 'movie'])
            ->where('event_id', $event->id)
            ->orderBy('show_date')
            ->orderBy('show_time')
            ->get();
    }

    /** "Y-m-d" of a session's show_date (the column may be a date or a string). */
    private function sessionDate(Schedule $session): string
    {
        return $session->show_date instanceof \DateTimeInterface
            ? $session->show_date->format('Y-m-d')
            : substr((string) $session->show_date, 0, 10);
    }

    private function validIsoDate(string $value): bool
    {
        return (bool) preg_match('/^\d{4}-\d{2}-\d{2}$/', $value);
    }

    /** One session card payload (same shape the app already renders). */
    private function formatSession(Schedule $session, Event $event): array
    {
        $isSurprise = (bool) $session->is_surprise;
        $films = $isSurprise ? collect() : $session->festivalMovies;
        $range = $this->sessionPriceRange($session);

        // Surprise: own duration column wins; legacy rows fall back to the line-up.
        $duration = $isSurprise
            ? $session->sessionDuration()
            : (int) $films->sum(fn ($film) => (int) $film->duration);
        if (!$isSurprise && $duration <= 0 && $session->movie) {
            $duration = (int) $session->movie->duration;
        }

        // LSF classification comes from the session itself (not the film rating).
        $age = $session->age_rating ?: null;

        $firstFilm = $isSurprise ? null : ($films->first() ?: $session->movie);

        return [
            'id' => $session->id,
            'starts_at' => $session->startsAt()->format('Y-m-d H:i:s'),
            // Studio + venue line next to the show time on the session card.
            'nama_studio' => $session->studio?->studio_name,
            'tipe_studio' => $session->studio?->studio_type,
            'lokasi' => $event->cinema?->city
                ?: $event->cinema?->cinema_name
                ?: $event->cinema?->address,
            'judul_sesi' => $isSurprise
                ? ($session->session_title ?: 'Film Kejutan')
                : $session->session_title,
            'poster_url' => $this->mediaUrl(
                $isSurprise
                    ? $session->poster_path
                    : ($session->poster_path ?: $firstFilm?->default_poster_path)
            ),
            'durasi_total_menit' => $duration,
            'usia' => $age,
            'is_surprise' => $isSurprise,
            'films' => $films->map(fn ($film) => [
                'judul' => $film->title,
                'sinopsis' => $film->synopsis,
                'poster_url' => $this->mediaUrl($film->default_poster_path),
                // Per-film length + LSF rating, same values the film detail shows.
                'durasi_menit' => (int) $film->duration,
                'usia' => $film->age_rating,
            ])->values(),
            'harga_min' => $range['min'] ?? null,
            'harga_maks' => $range['max'] ?? null,
            'sold_out' => $this->isSoldOut($session),
            // Server-computed (WIB clock), so a device with a wrong clock cannot buy.
            'status' => $this->sessionStatus($session, $event),
        ];
    }

    /**
     * GET /api/v1/events/sessions/{sessionId}/status
     * Lightweight re-check before opening the seat picker.
     */
    public function sessionStatusCheck($sessionId)
    {
        $session = Schedule::with('studio')->find($sessionId);

        if (!$session || !$session->event_id) {
            return response()->json(['success' => false, 'message' => 'Sesi tidak ditemukan.'], 404);
        }

        $event = $session->event;
        $status = $this->sessionStatus($session, $event);

        return response()->json([
            'success' => true,
            'data' => [
                'id' => $session->id,
                'status' => $status,
                'tersedia' => $status === self::STATUS_AVAILABLE,
            ],
        ]);
    }

    public const STATUS_AVAILABLE = 'tersedia';
    public const STATUS_SOLD_OUT = 'sold_out';
    public const STATUS_NOT_OPEN = 'belum_dibuka';
    public const STATUS_FINISHED = 'selesai';
    /** Online sales already closed (10 min before show time), same rule as the seat map. */
    public const STATUS_CLOSED = 'ditutup';

    /**
     * Availability of a session, evaluated on the server clock (WIB):
     *  - selesai      : schedule inactive, or the films (+gap) already ended
     *  - belum_dibuka : sales have not opened yet
     *  - sold_out     : every seat in the quota is already taken
     *  - tersedia     : buyable
     */
    private function sessionStatus(Schedule $session, ?Event $event): string
    {
        if ($session->status !== 'active') {
            return self::STATUS_FINISHED;
        }

        $now = FestivalSchedule::now();

        if ($now->greaterThanOrEqualTo($session->endsAt())) {
            return self::STATUS_FINISHED;
        }

        if ($event?->sale_starts_at && $now->lessThan($event->sale_starts_at)) {
            return self::STATUS_NOT_OPEN;
        }

        if ($this->isSoldOut($session)) {
            return self::STATUS_SOLD_OUT;
        }

        // Online sales stop 10 minutes before the show (ScheduleRules). Without
        // this the card looked buyable while GET /seats/layout answered 422.
        if (!$session->isOnlineOpen($now)) {
            return self::STATUS_CLOSED;
        }

        return self::STATUS_AVAILABLE;
    }

    /** Price range for a session: base price + surcharges of the seat types in use. */
    private function sessionPriceRange(Schedule $session): ?array
    {
        $studio = $session->studio;
        $base = (int) round((float) $session->ticket_price);

        if (!$studio) {
            return ['min' => $base, 'max' => $base];
        }

        $usedTypes = $studio->seats()
            ->whereNotNull('seat_type')
            ->select('seat_type')
            ->distinct()
            ->pluck('seat_type')
            ->all();

        $prices = [];
        foreach ($studio->sellableTypeKeys() as $key) {
            if (!in_array($key, $usedTypes, true)) {
                continue;
            }
            $prices[] = $base + $studio->priceSurchargeFor($key);
        }

        if (!$prices) {
            return ['min' => $base, 'max' => $base];
        }

        return ['min' => min($prices), 'max' => max($prices)];
    }

    /** Sold out when the paid/occupied seats reach the session quota. */
    private function isSoldOut(Schedule $session): bool
    {
        $quota = (int) ($session->quota ?? $session->studio?->total_seats ?? 0);
        if ($quota <= 0) {
            return false;
        }

        $taken = DB::table('order_seats')
            ->join('orders', 'orders.id', '=', 'order_seats.order_id')
            ->where('order_seats.schedule_id', $session->id)
            ->whereIn('orders.status', Order::OCCUPYING_STATUSES)
            ->count();

        return $taken >= $quota;
    }

    private function mediaUrl(?string $path): ?string
    {
        if ($path === null || $path === '') {
            return null;
        }

        return str_starts_with($path, 'http') ? $path : \App\Support\MediaPath::url($path);
    }
}
