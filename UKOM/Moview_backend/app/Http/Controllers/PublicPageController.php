<?php

namespace App\Http\Controllers;

use App\Models\Cinema;
use App\Models\FilmList;
use App\Models\FilmListItem;
use App\Models\Movie;
use App\Models\Review;
use App\Models\User;
use App\Models\UserFavoriteFilm;
use Illuminate\Support\Collection;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

class PublicPageController extends Controller
{
    public function landing()
    {
        if (session('admin_logged_in')) {
            $route = match (session('admin_role')) {
                User::ROLE_ADMIN => 'admin.dashboard',
                User::ROLE_MANAGER => 'manager.dashboard',
                User::ROLE_STAFF => 'staff.dashboard',
                User::ROLE_USER => 'discover',
                default => null,
            };

            return $route
                ? redirect()->route($route)
                : redirect()->route('admin.login');
        }

        return view('landing', array_merge(
            $this->appDownload(),
            $this->androidBuildInfo(),
            $this->landingData()
        ));
    }

    public function discover()
    {
        $user = User::find(session('admin_user_id'));

        if (! $user || $user->role !== User::ROLE_USER) {
            return redirect()->route('admin.login');
        }

        $movies = Movie::query()
            ->where('status', 'published')
            ->notFestivalOnly()
            ->whereHas('schedules', fn ($query) => $query->openForOnline()->whereNull('event_id'))
            ->orderByDesc('id')
            ->limit(12)
            ->get();

        $reviews = $this->popularReviews(3, 20);

        if ($reviews->isEmpty()) {
            $reviews = $this->popularReviews(3);
        }

        $popularMovies = $this->weeklyPopularMovies();

        if ($popularMovies->isEmpty()) {
            $popularMovies = $movies;
        }

        return view('discover', array_merge($this->appDownload(), [
            'user' => $user,
            'movies' => $movies,
            'popularMovies' => $this->movieCards($popularMovies),
            'reviews' => $reviews,
        ]));
    }

    private function landingData(): array
    {
        // Hero candidates: now showing films only (upcoming/coming soon stay out).
        $nowShowing = $this->nowShowingFilms();

        if ($nowShowing->isEmpty()) {
            // Nothing is showing: newest published films, whatever their release status.
            $nowShowing = $this->heroFallbackFilms();
        }

        $heroSlides = $this->heroSlides($nowShowing);
        $heroSlide = $heroSlides->first();

        $heroMovie = $heroSlide['movie'] ?? null;
        $heroSchedule = $heroSlide['schedule'] ?? null;
        $heroPosters = $heroSlides
            ->filter(fn (array $slide) => $slide['poster_url'] !== null)
            ->take(3)
            ->map(fn (array $slide) => [
                'title' => $slide['title'],
                'poster_url' => $slide['poster_url'],
            ])
            ->values();

        $review = $this->popularReviews(1, 20)->first()
            ?? $this->popularReviews(1)->first();

        $reviewStats = [
            // Likes by OTHER users live in review_likes.
            // reviews.is_liked is the review author's own movie like and is unrelated.
            'likes' => $review ? (int) $review->likes_count : 0,
            'comments' => $review ? (int) $review->published_comments_count : 0,
            'saved' => $review ? DB::table('watchlists')->where('film_id', $review->film_id)->count() : 0,
        ];

        $curator = $review?->user
            ?? User::query()->where('role', User::ROLE_USER)->where('status', 'active')->latest('id')->first();

        $curatorStats = [
            'watched' => $curator ? DB::table('diaries')->where('user_id', $curator->id)->count() : 0,
            'reviews' => $curator
                ? DB::table('reviews')->where('user_id', $curator->id)->where('status', 'published')->count()
                : 0,
            'watchlist' => $curator ? DB::table('watchlists')->where('user_id', $curator->id)->count() : 0,
        ];

        $popularMovies = $this->weeklyPopularMovies();

        if ($popularMovies->isEmpty()) {
            $popularMovies = $nowShowing;
        }

        $favoritePosters = $curator
            ? UserFavoriteFilm::with('movie')
                ->where('user_id', $curator->id)
                ->orderBy('position')
                ->limit(4)
                ->get()
                ->map(fn (UserFavoriteFilm $favorite) => $favorite->movie)
                ->filter()
                ->values()
            : collect();

        if ($favoritePosters->count() < 4) {
            $favoritePosters = $favoritePosters
                ->concat($nowShowing)
                ->unique('id')
                ->take(4)
                ->values();
        }

        return [
            'nowShowing' => $nowShowing,
            'heroMovie' => $heroMovie,
            'heroSchedule' => $heroSchedule,
            'heroSlides' => $heroSlides,
            'heroPosters' => $heroPosters,
            'popularMovies' => $this->movieCards($popularMovies),
            'landingReviews' => $this->landingReviews(2),
            'officialProfile' => $this->officialLandingProfile(),
            'favoriteCards' => $this->movieCards($favoritePosters),
            'reviewCard' => $review?->movie
                ? $this->movieCards(collect([$review->movie]))->first()
                : null,
            'review' => $review,
            'reviewStats' => $reviewStats,
            'curator' => $curator,
            'curatorStats' => $curatorStats,
            'favoritePosters' => $favoritePosters,
            'stats' => [
                'reviews' => Review::query()->where('status', 'published')->count(),
                'cinemas' => Cinema::query()->count(),
            ],
        ];
    }

    /** New-arrival window for the hero: status changed within this many days. */
    private const HERO_NEW_DAYS = 7;

    /** Maximum number of films rotating through the hero poster. */
    private const HERO_SLIDE_LIMIT = 5;

    /**
     * Now-showing films for the hero: theatrical rows that are not coming soon
     * and that still have an online-bookable (non-event) schedule, so the stub
     * can always show studio, time and date.
     *
     * Order: films whose now-showing status changed in the last 7 days first
     * (newest change first) even when they have sold no tickets; then the rest
     * by paid ticket purchases (cancelled/pending orders do not count), ties
     * broken by the latest update. Same sales subquery as the API now-showing
     * list, which already ranks by paid orders.
     */
    private function nowShowingFilms(): Collection
    {
        return Movie::query()
            ->with(['schedules' => fn ($query) => $query
                ->openForOnline()
                ->whereNull('event_id')
                ->with('studio.cinema')
                ->orderBy('show_date')
                ->orderBy('show_time')])
            ->where('status', 'published')
            // Festival-only films never leak into the regular catalogue.
            ->notFestivalOnly()
            ->whereHas('movieServices', fn ($query) => $query
                ->where('is_coming_soon', 0)
                ->whereHas('service', fn ($service) => $service->where('type', 'theatrical')))
            ->whereHas('schedules', fn ($query) => $query->openForOnline()->whereNull('event_id'))
            ->addSelect(['tickets_sold_count' => DB::table('orders')
                ->selectRaw('COUNT(*)')
                ->join('schedules', 'schedules.id', '=', 'orders.schedule_id')
                ->whereColumn('schedules.movie_id', 'movies.id')
                ->where('orders.status', 'paid')
            ])
            ->get()
            ->each(function (Movie $movie) {
                $changedAt = $movie->nowShowingChangedAt();
                $isNew = $changedAt !== null
                    && $changedAt->greaterThanOrEqualTo(now()->subDays(self::HERO_NEW_DAYS));

                $movie->setAttribute('hero_is_new', $isNew);
                // Non-new films rank by sales, so their change stamp is neutralised.
                $movie->setAttribute('hero_changed_at', $isNew ? $changedAt->getTimestamp() : 0);
            })
            ->sort(fn (Movie $a, Movie $b) => [
                    (int) $b->hero_is_new,
                    (int) $b->hero_changed_at,
                    (int) $b->tickets_sold_count,
                    (int) optional($b->updated_at)->getTimestamp(),
                ] <=> [
                    (int) $a->hero_is_new,
                    (int) $a->hero_changed_at,
                    (int) $a->tickets_sold_count,
                    (int) optional($a->updated_at)->getTimestamp(),
                ])
            ->values();
    }

    /**
     * No now-showing film at all: newest published films, whatever their
     * release status (now showing or upcoming), so the hero is never empty.
     */
    private function heroFallbackFilms(): Collection
    {
        return Movie::query()
            ->with(['schedules' => fn ($query) => $query
                ->openForOnline()
                ->whereNull('event_id')
                ->with('studio.cinema')
                ->orderBy('show_date')
                ->orderBy('show_time')])
            ->where('status', 'published')
            ->notFestivalOnly()
            ->latest('id')
            ->limit(12)
            ->get();
    }

    /**
     * Poster-stage payload: at most five films with the next open show that
     * feeds the title / studio / time / date under the poster.
     */
    private function heroSlides(Collection $movies): Collection
    {
        return $movies->take(self::HERO_SLIDE_LIMIT)
            ->map(function (Movie $movie) {
                $schedule = $movie->schedules->first();

                return [
                    'movie' => $movie,
                    'schedule' => $schedule,
                    'title' => $movie->title,
                    'poster_url' => $this->posterUrl($movie->default_poster_path),
                    'studio' => $schedule?->studio?->studio_name ?? 'Studio 1',
                    'time' => $schedule ? substr((string) $schedule->show_time, 0, 5) : '19:30',
                    'date' => $schedule?->show_date?->locale('id')->isoFormat('D MMM')
                        ?? now()->locale('id')->isoFormat('D MMM'),
                ];
            })
            ->values();
    }

    /**
     * Two most-liked published reviews from two different users.
     * Popular = most likes from other users (review_likes); ties fall back to
     * the newest review. Every account is eligible, not only official ones.
     */
    private function landingReviews(int $limit = 2): Collection
    {
        $reviews = Review::with(['user.userProfile', 'movie'])
            ->where('status', 'published')
            ->whereNotNull('content')
            ->withCount([
                'likes',
                'comments as published_comments_count' => fn ($query) => $query
                    ->where('status', 'published'),
            ])
            ->orderByDesc('likes_count')
            ->orderByDesc('created_at')
            ->orderByDesc('id')
            ->get()
            ->filter(fn (Review $review) => trim(strip_tags((string) $review->content)) !== '')
            // One review per user, so the card always shows two different people.
            ->unique(fn (Review $review) => (int) $review->user_id)
            ->take($limit)
            ->values();

        if ($reviews->isEmpty()) {
            return collect();
        }

        $savedCounts = DB::table('watchlists')
            ->whereIn('film_id', $reviews->pluck('film_id')->filter()->unique()->all())
            ->groupBy('film_id')
            ->select('film_id', DB::raw('COUNT(*) as total'))
            ->pluck('total', 'film_id');

        $cards = $this->movieCards($reviews->map(fn (Review $review) => $review->movie)->filter()->values())
            ->keyBy('id');

        return $reviews->map(function (Review $review) use ($savedCounts, $cards) {
            $quote = trim(strip_tags((string) $review->content));
            $quote = mb_strlen($quote) < 20
                ? 'Film ini punya ritme yang tenang, tapi setiap adegannya terasa sengaja ditempatkan. Layak dibicarakan setelah lampu bioskop menyala.'
                : Str::limit($quote, 200);

            $displayName = trim((string) ($review->user?->userProfile?->display_name ?? ''));

            return [
                'review' => $review,
                'name' => $displayName !== ''
                    ? $displayName
                    : ($review->user?->username ?? 'Penonton Moview'),
                'handle' => $review->user?->username ? '@' . $review->user->username : '@moview',
                'avatar' => $review->user?->profilePhotoUrl(),
                'movie' => $review->movie,
                'movie_card' => $review->movie ? $cards->get($review->movie->id) : null,
                'quote' => $quote,
                'likes' => (int) $review->likes_count,
                'comments' => (int) $review->published_comments_count,
                'saved' => (int) ($savedCounts[$review->film_id] ?? 0),
            ];
        })->values();
    }

    /**
     * Official account card: favourites + pinned public lists only.
     * Among official accounts that actually have either, one is picked at
     * random per page load. Null keeps the previous curator card as fallback.
     */
    private function officialLandingProfile(): ?array
    {
        $officials = User::query()
            ->with('userProfile')
            ->where('is_official', true)
            ->where('role', User::ROLE_USER)
            ->where('status', 'active')
            ->get(['id', 'username']);

        if ($officials->isEmpty()) {
            return null;
        }

        $officialIds = $officials->pluck('id')->all();

        $favoriteCounts = DB::table('user_favorite_films')
            ->whereIn('user_id', $officialIds)
            ->groupBy('user_id')
            ->select('user_id', DB::raw('COUNT(*) as total'))
            ->pluck('total', 'user_id');

        $pinnedCounts = DB::table('film_lists')
            ->whereIn('user_id', $officialIds)
            ->where('is_pinned', true)
            ->where('visibility', FilmList::VISIBILITY_PUBLIC)
            ->groupBy('user_id')
            ->select('user_id', DB::raw('COUNT(*) as total'))
            ->pluck('total', 'user_id');

        $candidates = $officials->filter(fn (User $user) => (int) ($favoriteCounts[$user->id] ?? 0) > 0
            || (int) ($pinnedCounts[$user->id] ?? 0) > 0);

        if ($candidates->isEmpty()) {
            return null;
        }

        /** @var User $official */
        $official = $candidates->random();

        $favorites = UserFavoriteFilm::with('movie')
            ->where('user_id', $official->id)
            ->orderBy('position')
            ->limit(4)
            ->get()
            ->map(fn (UserFavoriteFilm $favorite) => $favorite->movie)
            ->filter()
            ->values();

        $listRows = FilmList::with([
                'items' => fn ($query) => $query->orderBy('position'),
                'items.movie',
            ])
            ->where('user_id', $official->id)
            ->where('is_pinned', true)
            ->where('visibility', FilmList::VISIBILITY_PUBLIC)
            // Same order as the app's pinned-list payload.
            ->orderBy('pinned_at')
            ->orderBy('id')
            ->limit(2)
            ->get();

        // Hover cards for the small posters: one lookup for every film, not per list.
        $listCards = $this->movieCards(
            $listRows->flatMap(fn (FilmList $list) => $list->items->pluck('movie'))->filter()->values()
        )->keyBy('id');

        $lists = $listRows
            ->map(fn (FilmList $list) => [
                'id' => $list->id,
                'title' => $list->title,
                'description' => $list->description,
                'count' => $list->items->count(),
                // Ranked lists print a number, plain lists do not (same as the app).
                'ranked' => $list->isRanked(),
                // App list-detail hero: only when the owner turned the backdrop on.
                'use_backdrop' => (bool) $list->use_backdrop,
                'backdrop_url' => $this->listBackdropUrl($list),
                'posters' => $list->items
                    ->take(4)
                    ->map(fn (FilmListItem $item) => [
                        'position' => (int) $item->position,
                        'url' => $this->posterUrl($item->movie?->default_poster_path),
                        'title' => $item->movie?->title ?? 'Film',
                        'card' => $item->movie ? $listCards->get($item->movie->id) : null,
                    ])
                    ->filter(fn (array $poster) => $poster['url'] !== null)
                    ->values(),
                // Full list for the "Lihat semua" modal (app list-detail rows).
                'items' => $list->items
                    ->map(fn (FilmListItem $item) => [
                        'position' => (int) $item->position,
                        'title' => $item->movie?->title ?? 'Film',
                        'year' => $item->movie?->release_year,
                        'poster_url' => $this->posterUrl($item->movie?->default_poster_path),
                    ])
                    ->values(),
            ])
            ->values();

        $displayName = trim((string) ($official->userProfile?->display_name ?? ''));

        return [
            'user' => $official,
            'name' => $displayName !== '' ? $displayName : (string) $official->username,
            'handle' => '@' . $official->username,
            'favorites' => $favorites,
            'favorite_cards' => $this->movieCards($favorites),
            'lists' => $lists,
            'favorite_count' => (int) ($favoriteCounts[$official->id] ?? 0),
            'pinned_count' => (int) ($pinnedCounts[$official->id] ?? 0),
        ];
    }

    /**
     * Backdrop hero for a pinned list: the list's own custom backdrop first,
     * then film #1's default backdrop. Same order as the app's list covers.
     */
    private function listBackdropUrl(FilmList $list): ?string
    {
        if ($list->backdrop_media_id) {
            $path = DB::table('movie_media')
                ->where('id', $list->backdrop_media_id)
                ->value('media_path');

            if ($path) {
                return $this->posterUrl($path);
            }
        }

        return $this->posterUrl($list->items->first()?->movie?->default_backdrop_path);
    }

    /**
     * "Review teramai": published reviews ranked by engagement.
     * Engagement = likes from other users (review_likes)
     * + published comments (review_comments).
     * Ties fall back to the newest review.
     */
    private function popularReviews(int $limit = 3, int $minContentLength = 0)
    {
        return Review::with(['user', 'movie'])
            ->where('status', 'published')
            ->whereNotNull('content')
            ->withCount([
                'likes',
                'comments as published_comments_count' => fn ($query) => $query
                    ->where('status', 'published'),
            ])
            ->get()
            ->filter(fn (Review $review) => $minContentLength <= 0
                || mb_strlen(trim(strip_tags((string) $review->content))) >= $minContentLength)
            ->sortByDesc(fn (Review $review) => (
                (($review->likes_count + $review->published_comments_count) * 1000000000)
                + (optional($review->created_at)->timestamp ?? 0)
            ))
            ->take($limit)
            ->values();
    }

    /**
     * Same ranking source as the admin Analytics "Top Films This Week":
     * count of ratings in the last 7 days, highest first.
     */
    private function weeklyPopularMovies()
    {
        $ids = DB::table('ratings')
            ->join('movies', 'ratings.film_id', '=', 'movies.id')
            ->select('movies.id', DB::raw('COUNT(*) as view_count'))
            ->whereBetween('ratings.created_at', [now()->subWeek(), now()])
            ->groupBy('movies.id')
            ->orderByDesc('view_count')
            ->limit(5)
            ->pluck('movies.id');

        if ($ids->isEmpty()) {
            return collect();
        }

        $order = $ids->flip();

        return Movie::query()
            ->whereIn('id', $ids)
            ->get()
            ->sortBy(fn (Movie $movie) => $order->get($movie->id, 999))
            ->values();
    }

    private function movieCards($movies)
    {
        $ids = collect($movies)->pluck('id')->filter()->unique()->values();

        if ($ids->isEmpty()) {
            return collect();
        }

        $detailed = Movie::query()
            ->whereIn('id', $ids)
            ->with([
                'genres',
                'moviePersons' => fn ($query) => $query
                    ->where('role_type', 'crew')
                    ->where('job', 'Director')
                    ->with('person'),
            ])
            ->withAvg('ratings as ratings_avg_rating', 'rating')
            ->get()
            ->keyBy('id');

        return collect($movies)
            ->map(function ($movie) use ($detailed) {
                $detail = $detailed->get($movie->id);

                if (! $detail) {
                    return null;
                }

                $director = $detail->moviePersons
                    ->map(fn ($credit) => $credit->person?->full_name)
                    ->filter()
                    ->unique()
                    ->take(2)
                    ->implode(', ');

                $poster = $this->posterUrl($detail->default_poster_path);

                return [
                    'id' => $detail->id,
                    'title' => $detail->title,
                    'year' => $detail->release_year,
                    'poster_url' => $poster,
                    'backdrop_url' => $this->posterUrl($detail->default_backdrop_path),
                    'rating' => round((float) ($detail->ratings_avg_rating ?? 0), 1),
                    'duration' => $detail->duration ? (int) $detail->duration : null,
                    'genres' => $detail->genres->pluck('name')->take(3)->implode(', '),
                    'director' => $director,
                    'synopsis' => $detail->synopsis
                        ? Str::limit(trim(strip_tags($detail->synopsis)), 240)
                        : null,
                ];
            })
            ->filter()
            ->values();
    }

    private function posterUrl(?string $path): ?string
    {
        return $path ? \App\Support\MediaPath::url($path) : null;
    }

    private function appDownload(): array
    {
        $path = public_path('downloads/moview.apk');
        $exists = is_file($path);

        return [
            'apkExists' => $exists,
            'apkSize' => $exists ? $this->formatBytes((int) filesize($path)) : null,
        ];
    }

    private function androidBuildInfo(): array
    {
        $buildFile = base_path('../Moview/app/build.gradle.kts');
        $version = null;
        $minSdk = null;

        if (is_file($buildFile)) {
            $contents = @file_get_contents($buildFile);

            if ($contents !== false) {
                if (preg_match('/versionName\s*=\s*"([^"]+)"/', $contents, $match)) {
                    $version = $match[1];
                }

                if (preg_match('/minSdk\s*=\s*(\d+)/', $contents, $match)) {
                    $minSdk = (int) $match[1];
                }
            }
        }

        return [
            'appVersion' => $version,
            'minSdk' => $minSdk,
        ];
    }

    private function formatBytes(int $bytes): string
    {
        $value = $bytes;
        $unit = 'B';

        foreach (['KB', 'MB', 'GB'] as $next) {
            if ($value < 1024) {
                break;
            }

            $value /= 1024;
            $unit = $next;
        }

        return number_format($value, $unit === 'B' ? 0 : 1, ',', '.') . ' ' . $unit;
    }
}
