<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Movie;
use App\Models\Country;
use App\Models\MovieRelease;
use App\Models\Person;
use App\Models\Rating;
use App\Models\Review;
use App\Services\AvailabilityResolver;
use App\Support\MediaPath;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

class MovieApiController extends Controller
{
    /**
     * GET /api/v1/auth-hero-credits
     *
     * Backdrop + caption ("Scene from [Title] ([Year])") for the hero images on
     * the auth pages (Login, Register, Forgot Password, Verify OTP).
     *
     * Register / Forgot / OTP each point at a specific `movie_media` backdrop
     * row (media_type = backdrop) by its id; the film (title + year) is the
     * owner of that backdrop. TMDB backdrops are served at w1280 (HD).
     */
    public function authHeroCredits()
    {
        $loginMovieId = (int) config('services.auth_hero.login_movie_id');

        $data = [
            'login' => $this->authHeroCredit(null, $loginMovieId),
            'register' => $this->authHeroCredit((int) config('services.auth_hero.register_backdrop_id')),
            'forgot' => $this->authHeroCredit((int) config('services.auth_hero.forgot_backdrop_id')),
            'otp' => $this->authHeroCredit((int) config('services.auth_hero.otp_backdrop_id')),
        ];

        return response()->json([
            'success' => true,
            'data' => $data,
        ]);
    }

    /**
     * One auth hero entry. When $backdropId is given, the backdrop row (and
     * its film) is read from movie_media; otherwise the film is looked up by
     * movie id (Login). Returns all-null fields when the row does not exist.
     *
     * @return array{movie_id:?int,backdrop_id:?int,title:?string,year:?int,backdrop_url:?string}
     */
    private function authHeroCredit(?int $backdropId, ?int $movieId = null): array
    {
        $media = $backdropId > 0
            ? DB::table('movie_media')
                ->where('id', $backdropId)
                ->where('media_type', 'backdrop')
                ->first()
            : null;

        $movie = $media
            ? Movie::find($media->movie_id)
            : ($movieId > 0 ? Movie::find($movieId) : null);

        $path = $media->media_path ?? $movie?->default_backdrop_path;

        return [
            'movie_id' => $movie?->id,
            'backdrop_id' => $media->id ?? null,
            'title' => $movie?->title,
            // Same source of truth as the film cards/detail: the admin-entered year.
            'year' => $movie?->release_year,
            'backdrop_url' => $path ? $this->authHeroBackdropUrl($path) : null,
        ];
    }

    /**
     * HD URL for a hero backdrop path: TMDB image URLs at any size are bumped
     * to w1280; locally uploaded files resolve to their storage URL.
     */
    private function authHeroBackdropUrl(string $path): ?string
    {
        $path = trim($path);
        if ($path === '') {
            return null;
        }

        if (preg_match('#^(https?://image\.tmdb\.org/t/p/)[^/]+/(.+)$#i', $path, $m)) {
            return $m[1] . 'w1280/' . $m[2];
        }

        return MediaPath::url($path);
    }

    private function topFilmIdsThisWeek(int $limit, int $offset = 0)
    {
        return DB::table('ratings')
            ->join('movies', 'ratings.film_id', '=', 'movies.id')
            ->select('movies.id', DB::raw('COUNT(*) as view_count'))
            ->whereBetween('ratings.created_at', [
                now()->subWeek(),
                now(),
            ])
            ->groupBy('movies.id')
            ->orderBy('view_count', 'desc')
            ->orderBy('movies.id')
            ->limit($limit)
            ->offset($offset)
            ->pluck('movies.id');
    }

    /** Total distinct films watched in the last 7 days (for paging metadata). */
    private function topFilmCountThisWeek(): int
    {
        return DB::table('ratings')
            ->join('movies', 'ratings.film_id', '=', 'movies.id')
            ->whereBetween('ratings.created_at', [now()->subWeek(), now()])
            ->distinct()
            ->count('movies.id');
    }

    private function mapTheatricalMovie(Movie $movie, bool $isPreorder): array
    {
        $theatricalReleaseDate = $movie->movieServices
            ->map(fn($movieService) => $movieService->release_date)
            ->filter()
            ->sort()
            ->first();

        $isComingSoon = $movie->movieServices
            ->contains(fn($movieService) => (int) ($movieService->is_coming_soon ?? 0) === 1);

        return [
            'id' => $movie->id,
            'title' => $movie->title,
            'original_title' => $movie->original_title,
            'program_name' => $movie->program_name,
            'poster' => $movie->default_poster_path ? \App\Support\MediaPath::url($movie->default_poster_path) : null,
            'year' => (int) $movie->release_year,
            'age_rating' => $movie->age_rating,
            'lsf_rating' => $movie->lsf_rating,
            'genre' => $movie->genres->pluck('name')->first(),
            'release_date' => $theatricalReleaseDate,
            'is_coming_soon' => $isComingSoon ? 1 : 0,
            'is_preorder' => $isPreorder,
            'has_schedule' => $movie->schedules->isNotEmpty(),
        ];
    }

    /**
     * Get home screen data
     */
    public function home()
    {
        // Same base query as Admin Analytics > Top Films This Week.
        $popularMovieIds = $this->topFilmIdsThisWeek(10);
        
        $popularMovies = Movie::with(['genres'])
            ->whereIn('id', $popularMovieIds)
            ->get()
            ->sortBy(function($movie) use ($popularMovieIds) {
                return array_search($movie->id, $popularMovieIds->toArray());
            })
            ->values();
        
        // Recent reviews from users
        $recentReviews = Review::with(['user', 'movie.genres'])
            ->where('status', 'approved')
            ->orderBy('created_at', 'desc')
            ->limit(10)
            ->get();
        
        return response()->json([
            'success' => true,
            'data' => [
                'popular_this_week' => $popularMovies->map(function ($movie) {
                    return $this->formatMovieCard($movie);
                }),
                'new_from_friends' => $recentReviews->map(function ($review) {
                    return [
                        'review_id' => $review->id,
                        'user' => [
                            'id' => $review->user->id,
                            'username' => $review->user->username,
                        ],
                        'movie' => $this->formatMovieCard($review->movie),
                        'rating' => $review->rating,
                        'created_at' => $review->created_at->format('Y-m-d H:i:s'),
                    ];
                }),
            ]
        ]);
    }
    
    /**
     * Get popular movies
     */
    public function popular(Request $request)
    {
        $perPage = $request->get('per_page', 20);
        
        $movies = Movie::with(['genres'])
            ->where('status', 'published')
            ->withCount('ratings')
            ->orderBy('ratings_count', 'desc')
            ->paginate($perPage);
        
        return response()->json([
            'success' => true,
            'data' => $movies->map(function ($movie) {
                return $this->formatMovieCard($movie);
            }),
            'pagination' => [
                'current_page' => $movies->currentPage(),
                'last_page' => $movies->lastPage(),
                'per_page' => $movies->perPage(),
                'total' => $movies->total(),
            ]
        ]);
    }
    
    /**
     * Get popular movies this week (most watched in last 7 days)
     */
    public function popularThisWeek(Request $request)
    {
        // Backward compatible: `limit` alone keeps the old "top N, no paging"
        // behaviour used by the Home carousel.
        if (!$request->has('page') && !$request->has('per_page')) {
            $limit = $request->get('limit', 50);

            // Same base query as Admin Analytics > Top Films This Week.
            $popularMovieIds = $this->topFilmIdsThisWeek((int) $limit);

            $movies = Movie::with(['genres'])
                ->whereIn('id', $popularMovieIds)
                ->get()
                ->sortBy(function($movie) use ($popularMovieIds) {
                    return array_search($movie->id, $popularMovieIds->toArray());
                })
                ->values();

            return response()->json([
                'success' => true,
                'data' => $movies->map(function ($movie) {
                    return $this->formatMovieCard($movie);
                })
            ]);
        }

        // Paged mode for the "See All" grid.
        $perPage = min(50, max(1, (int) $request->get('per_page', 20)));
        $page = max(1, (int) $request->get('page', 1));
        $offset = ($page - 1) * $perPage;

        $total = $this->topFilmCountThisWeek();
        $popularMovieIds = $this->topFilmIdsThisWeek($perPage, $offset);

        $movies = Movie::with(['genres'])
            ->whereIn('id', $popularMovieIds)
            ->get()
            ->sortBy(function($movie) use ($popularMovieIds) {
                return array_search($movie->id, $popularMovieIds->toArray());
            })
            ->values();

        return response()->json([
            'success' => true,
            'data' => $movies->map(function ($movie) {
                return $this->formatMovieCard($movie);
            }),
            'pagination' => [
                'current_page' => $page,
                'last_page' => max(1, (int) ceil($total / $perPage)),
                'per_page' => $perPage,
                'total' => $total,
            ],
        ]);
    }
    
    /**
     * Get recent reviews
     */
    public function recentReviews(Request $request)
    {
        $perPage = $request->get('per_page', 20);
        
        $reviews = Review::with(['user', 'movie.genres'])
            ->where('status', 'approved')
            ->orderBy('created_at', 'desc')
            ->paginate($perPage);
        
        return response()->json([
            'success' => true,
            'data' => $reviews->map(function ($review) {
                return [
                    'review_id' => $review->id,
                    'user' => [
                        'id' => $review->user->id,
                        'username' => $review->user->username,
                    ],
                    'movie' => $this->formatMovieCard($review->movie),
                    'rating' => $review->rating,
                    'title' => $review->title,
                    'content' => $review->content,
                    'created_at' => $review->created_at->format('Y-m-d H:i:s'),
                ];
            }),
            'pagination' => [
                'current_page' => $reviews->currentPage(),
                'last_page' => $reviews->lastPage(),
                'per_page' => $reviews->perPage(),
                'total' => $reviews->total(),
            ]
        ]);
    }
    
    /**
     * Films watched by the most distinct followed users in the last 30 days.
     */
    public function popularWithFriends(Request $request)
    {
        $userId = (int) $request->get('user_id', 0);
        if ($userId <= 0) {
            return response()->json(['success' => true, 'data' => []]);
        }

        // Visibility rule is the same as New From Friends: only followed users.
        // ponytail: no per-entry privacy flags exist in the schema today; add a
        // diaries.visibility filter here if private logs get introduced.
        $followedIds = DB::table('followers')
            ->where('follower_id', $userId)
            ->pluck('user_id')
            ->map(fn ($id) => (int) $id)
            ->all();

        if (empty($followedIds)) {
            return response()->json(['success' => true, 'data' => []]);
        }

        $rows = DB::table('diaries')
            ->join('movies', 'diaries.film_id', '=', 'movies.id')
            ->whereIn('diaries.user_id', $followedIds)
            ->where('diaries.watched_at', '>=', now()->subDays(30)->toDateString())
            ->where('movies.status', 'published')
            ->select(
                'movies.id',
                DB::raw('COUNT(DISTINCT diaries.user_id) as friend_count'),
                DB::raw('MAX(diaries.watched_at) as last_log')
            )
            ->groupBy('movies.id')
            ->havingRaw('COUNT(DISTINCT diaries.user_id) > 0')
            ->orderByDesc('friend_count')
            ->orderByDesc('last_log')
            ->limit(15)
            ->get();

        if ($rows->isEmpty()) {
            return response()->json(['success' => true, 'data' => []]);
        }

        $friendCounts = $rows->pluck('friend_count', 'id')->map(fn ($c) => (int) $c);
        $orderedIds = $rows->pluck('id')->map(fn ($id) => (int) $id)->all();

        $movies = Movie::with('genres')
            ->whereIn('id', $orderedIds)
            ->get()
            ->sortBy(fn ($movie) => array_search($movie->id, $orderedIds, true))
            ->values();

        return response()->json([
            'success' => true,
            'data' => $movies->map(function ($movie) use ($friendCounts) {
                return $this->formatMovieCard($movie) + [
                    'friend_count' => $friendCounts[$movie->id] ?? 0,
                ];
            }),
        ]);
    }

    /**
     * Recommendations from the user's favourite genres, never already logged.
     */
    public function filmInterest(Request $request)
    {
        $userId = (int) $request->get('user_id', 0);
        $limit = 15;

        $loggedIds = $userId > 0
            ? DB::table('diaries')->where('user_id', $userId)->pluck('film_id')
                ->map(fn ($id) => (int) $id)->all()
            : [];

        // Favourite films carry the strongest signal (genres 3, themes 2).
        $genreWeights = [];
        $themeWeights = [];
        if ($userId > 0) {
            $favoriteIds = DB::table('user_favorite_films')
                ->where('user_id', $userId)
                ->pluck('film_id')
                ->map(fn ($id) => (int) $id)
                ->all();

            if (!empty($favoriteIds)) {
                DB::table('movie_genres')
                    ->whereIn('movie_id', $favoriteIds)
                    ->pluck('genre_id')
                    ->each(function ($genreId) use (&$genreWeights) {
                        $genreWeights[(int) $genreId] = 3;
                    });

                DB::table('movie_themes')
                    ->whereIn('movie_id', $favoriteIds)
                    ->pluck('theme_id')
                    ->each(function ($themeId) use (&$themeWeights) {
                        $themeWeights[(int) $themeId] = 2;
                    });
            }
        }

        // Then genres/themes the user logs (weight 1, top 5 each).
        if ($userId > 0) {
            $genreRows = DB::table('diaries')
                ->join('movie_genres', 'diaries.film_id', '=', 'movie_genres.movie_id')
                ->where('diaries.user_id', $userId)
                ->select('movie_genres.genre_id', DB::raw('COUNT(*) as hits'))
                ->groupBy('movie_genres.genre_id')
                ->orderByDesc('hits')
                ->limit(5)
                ->get();

            foreach ($genreRows as $row) {
                $genreId = (int) $row->genre_id;
                if (!isset($genreWeights[$genreId])) {
                    $genreWeights[$genreId] = 1;
                }
            }

            $themeRows = DB::table('diaries')
                ->join('movie_themes', 'diaries.film_id', '=', 'movie_themes.movie_id')
                ->where('diaries.user_id', $userId)
                ->select('movie_themes.theme_id', DB::raw('COUNT(*) as hits'))
                ->groupBy('movie_themes.theme_id')
                ->orderByDesc('hits')
                ->limit(5)
                ->get();

            foreach ($themeRows as $row) {
                $themeId = (int) $row->theme_id;
                if (!isset($themeWeights[$themeId])) {
                    $themeWeights[$themeId] = 1;
                }
            }
        }

        if (empty($genreWeights) && empty($themeWeights)) {
            // Not enough user data: fall back to this week's popular films.
            $popularIds = $this->topFilmIdsThisWeek($limit)
                ->reject(fn ($id) => in_array((int) $id, $loggedIds, true))
                ->values()
                ->all();

            $movies = Movie::with('genres')
                ->whereIn('id', $popularIds)
                ->get()
                ->sortBy(fn ($movie) => array_search($movie->id, $popularIds, true))
                ->values();

            return response()->json([
                'success' => true,
                'data' => $movies->map(fn ($movie) => $this->formatMovieCard($movie)),
            ]);
        }

        // Scalar subqueries keep genre and theme scores additive without row fan-out.
        $scoreParts = [];
        if (!empty($genreWeights)) {
            $scoreParts[] = '(SELECT COALESCE(SUM(CASE g.genre_id '
                . $this->caseWhen($genreWeights)
                . ' ELSE 0 END), 0) FROM movie_genres g WHERE g.movie_id = movies.id)';
        }
        if (!empty($themeWeights)) {
            $scoreParts[] = '(SELECT COALESCE(SUM(CASE t.theme_id '
                . $this->caseWhen($themeWeights)
                . ' ELSE 0 END), 0) FROM movie_themes t WHERE t.movie_id = movies.id)';
        }
        $scoreSql = implode(' + ', $scoreParts);
        $query = Movie::with('genres')
            ->where('movies.status', 'published')
            ->whereRaw("($scoreSql) > 0")
            ->orderByRaw("($scoreSql) desc")
            ->orderByRaw(
                '(SELECT COALESCE(AVG(rating), 0) FROM ratings WHERE ratings.film_id = movies.id) desc'
            )
            ->limit($limit);

        if (!empty($loggedIds)) {
            $query->whereNotIn('movies.id', $loggedIds);
        }

        $movies = $query->get();

        return response()->json([
            'success' => true,
            'data' => $movies->map(fn ($movie) => $this->formatMovieCard($movie)),
        ]);
    }

    /** "WHEN id THEN weight" fragments for a CASE expression. */
    private function caseWhen(array $weights): string
    {
        $cases = [];
        foreach ($weights as $id => $weight) {
            $cases[] = 'WHEN ' . (int) $id . ' THEN ' . (int) $weight;
        }

        return implode(' ', $cases);
    }

    /**
     * Shared base query for the two Home > Review sections.
     * Published reviews from active accounts, with the author block joined.
     */
    private function homeReviewQuery()
    {
        return DB::table('reviews')
            ->join('movies', 'movies.id', '=', 'reviews.film_id')
            ->join('users', 'users.id', '=', 'reviews.user_id')
            ->leftJoin('user_profiles', 'user_profiles.user_id', '=', 'users.id')
            ->where('reviews.status', 'published')
            ->where('users.status', 'active');
    }

    /**
     * Columns selected for a Home > Review row. The poster follows the same rule
     * as the rest of the app: the author's custom poster for that film when set,
     * otherwise the film's default poster.
     */
    private function homeReviewColumns(): array
    {
        return [
            'reviews.id as review_id',
            'reviews.user_id',
            'users.username',
            'users.is_official',
            'user_profiles.display_name',
            'user_profiles.profile_photo',
            'movies.id',
            'movies.title',
            'movies.release_year as year',
            'reviews.rating',
            'reviews.is_liked',
            'reviews.is_rewatched',
            'reviews.watched_at',
            'reviews.title as review_title',
            'reviews.content',
            'reviews.is_spoiler',
            'reviews.created_at',
            DB::raw("COALESCE(
                (SELECT mm.media_path FROM user_change_medias ucm
                 JOIN movie_media mm ON mm.id = ucm.media_id
                 WHERE ucm.user_id = reviews.user_id
                   AND ucm.film_id = reviews.film_id
                   AND ucm.type IN ('reviews', 'logged')
                   AND ucm.media_category = 'poster'
                 ORDER BY ucm.updated_at DESC LIMIT 1),
                (SELECT mm.media_path FROM movie_media mm
                 WHERE mm.movie_id = movies.id
                   AND mm.media_type = 'poster'
                   AND mm.is_default = 1
                 LIMIT 1)
            ) as poster_path"),
            DB::raw("(SELECT mm.media_path FROM movie_media mm
                 WHERE mm.movie_id = movies.id
                   AND mm.media_type = 'backdrop'
                   AND mm.is_default = 1
                 LIMIT 1) as backdrop_path"),
        ];
    }

    /** One Home > Review row (same shape as the review cards elsewhere). */
    private function formatHomeReviewRow($row): array
    {
        $toUrl = function ($path) {
            if (empty($path)) {
                return null;
            }

            return str_starts_with($path, 'http') ? $path : \App\Support\MediaPath::url($path);
        };

        return [
            'review_id' => (int) $row->review_id,
            'id' => (int) $row->id,
            'title' => $row->title,
            'year' => (string) ($row->year ?? ''),
            'poster_path' => $toUrl($row->poster_path),
            'backdrop_path' => $toUrl($row->backdrop_path),
            'rating' => $row->rating,
            'is_liked' => (bool) $row->is_liked,
            'is_rewatched' => (bool) $row->is_rewatched,
            'watched_at' => $row->watched_at,
            'review_title' => $row->review_title,
            'content' => $row->content,
            'is_spoiler' => (bool) $row->is_spoiler,
            'created_at' => $row->created_at,
            'diary_id' => 0,
            // Author block: username + round avatar on the right of the row.
            'user_id' => (int) $row->user_id,
            'username' => $row->username,
            'display_name' => $row->display_name,
            'profile_photo' => $toUrl($row->profile_photo),
            'is_official' => (bool) $row->is_official,
            'like_count' => (int) ($row->like_count ?? 0),
        ];
    }

    /**
     * Home > Review > "Popular this week".
     *
     * Ranked by the likes a review received in the last 7 days (based on
     * review_likes.created_at), most liked first. Only reviews with at least
     * one like in that window are listed, and the section is capped at 10.
     */
    public function popularReviews(Request $request)
    {
        $limit = min(10, max(1, (int) $request->get('limit', 10)));
        $since = now()->subDays(7)->toDateTimeString();

        $weeklyLikes = '(SELECT COUNT(*) FROM review_likes rl'
            . ' WHERE rl.review_id = reviews.id AND rl.created_at >= ?)';

        $rows = $this->homeReviewQuery()
            ->whereExists(function ($query) use ($since) {
                $query->select(DB::raw(1))
                    ->from('review_likes')
                    ->whereColumn('review_likes.review_id', 'reviews.id')
                    ->where('review_likes.created_at', '>=', $since);
            })
            ->select($this->homeReviewColumns())
            ->selectRaw("$weeklyLikes as weekly_likes", [$since])
            ->selectRaw('(SELECT COUNT(*) FROM review_likes rl WHERE rl.review_id = reviews.id) as like_count')
            ->orderByRaw("$weeklyLikes DESC", [$since])
            ->orderByDesc('reviews.created_at')
            ->limit($limit)
            ->get();

        return response()->json([
            'success' => true,
            'data' => $rows->map(fn ($row) => $this->formatHomeReviewRow($row))->values(),
        ]);
    }

    /**
     * Home > Review > "New from friends".
     *
     * Published reviews written by the people the viewer follows, newest first,
     * never the viewer's own reviews. Capped at 10.
     */
    public function reviewsFromFriends(Request $request)
    {
        $userId = (int) $request->get('user_id', 0);
        $limit = min(10, max(1, (int) $request->get('limit', 10)));

        if ($userId <= 0) {
            return response()->json(['success' => true, 'data' => []]);
        }

        $followedIds = DB::table('followers')
            ->where('follower_id', $userId)
            ->pluck('user_id')
            ->map(fn ($id) => (int) $id)
            ->all();

        if (empty($followedIds)) {
            return response()->json(['success' => true, 'data' => []]);
        }

        $rows = $this->homeReviewQuery()
            ->whereIn('reviews.user_id', $followedIds)
            ->where('reviews.user_id', '!=', $userId)
            ->select($this->homeReviewColumns())
            ->selectRaw('(SELECT COUNT(*) FROM review_likes rl WHERE rl.review_id = reviews.id) as like_count')
            ->orderByDesc('reviews.created_at')
            ->orderByDesc('reviews.id')
            ->limit($limit)
            ->get();

        return response()->json([
            'success' => true,
            'data' => $rows->map(fn ($row) => $this->formatHomeReviewRow($row))->values(),
        ]);
    }

    /**
     * Get movies list
     */
    public function index(Request $request)
    {
        $query = Movie::with(['genres'])
            ->where('status', 'published')
            ->withPrimaryReleaseDate();

        $sort = $request->get('sort');
        if (in_array($sort, ['newest', 'oldest'], true)) {
            $query->orderByRaw(
                Movie::primaryReleaseDateSql() . ($sort === 'newest' ? ' DESC' : ' ASC')
            );
        }

        // Pagination
        $perPage = $request->get('per_page', 20);
        $movies = $query->paginate($perPage);
        
        return response()->json([
            'success' => true,
            'data' => $movies->map(function ($movie) {
                return $this->formatMovieList($movie);
            }),
            'pagination' => [
                'current_page' => $movies->currentPage(),
                'last_page' => $movies->lastPage(),
                'per_page' => $movies->perPage(),
                'total' => $movies->total(),
            ]
        ]);
    }
    
    /**
     * Get movie detail
     */
    public function show($id)
    {
        $movie = Movie::with(['genres', 'moviePersons.person', 'movieServices.service', 'movieThemes.theme', 'movieReleases', 'movieServiceCountries.country'])
            ->find($id);
        
        if (!$movie) {
            return response()->json([
                'success' => false,
                'message' => 'Movie not found'
            ], 404);
        }
        
        $countryNameByCode = Country::pluck('name', 'code')->all();
        // Calculate statistics
        $watchedCount = Rating::where('film_id', $id)->count();
        $reviewsCount = Review::where('film_id', $id)->count();
        $averageRating = Rating::where('film_id', $id)->avg('rating') ?? 0;
        
        // Rating distribution (direct 0-5 star ratings, 0.5 increments)
        $ratingDistribution = [];
        for ($i = 0.5; $i <= 5; $i += 0.5) {
            $count = Rating::where('film_id', $id)
                ->where('rating', round($i, 1))
                ->count();
            $ratingDistribution[(string)round($i, 1)] = $count;
        }
        
        // Get director(s)
        $directors = $movie->moviePersons
            ->where('role_type', 'crew')
            ->where('job', 'Director');
        
        // Get cast (sorted by order_index)
        $cast = $movie->moviePersons
            ->where('role_type', 'cast')
            ->sortBy('order_index');
        
        // Get crew (excluding directors, sorted by job)
        $crew = $movie->moviePersons
            ->where('role_type', 'crew')
            ->where('job', '!=', 'Director')
            ->groupBy('job');
        
        // Country availability per (service, availability_type) from movie_service_countries.
        // Rows present = available ONLY in those countries; no rows = unrestricted (empty list).
        $pivotRows = $movie->movieServiceCountries
            ->groupBy(fn ($msc) => $msc->service_id . '|' . $msc->availability_type);

        // Streaming services grouped by service, with per-type availability entries.
        $streamingServices = $movie->movieServices
            ->filter(function ($ms) {
                return $ms->service && $ms->service->type === 'streaming';
            })
            ->groupBy('service_id')
            ->map(function ($rows, $serviceId) use ($pivotRows) {
                $service = $rows->first()->service;

                $availabilities = $rows->map(function ($ms) use ($pivotRows, $serviceId) {
                    $countryRows = $pivotRows->get($serviceId . '|' . $ms->availability_type);

                    if ($countryRows && $countryRows->isNotEmpty()) {
                        return $countryRows->map(function ($msc) use ($ms) {
                            // Tri-state resolution: NULL = inherit type default, 0/1 = override.
                            $resolved = AvailabilityResolver::resolve(
                                $msc->is_coming_soon === null ? null : (bool) $msc->is_coming_soon,
                                $msc->available_from,
                                (bool) $ms->is_coming_soon,
                                $ms->release_date
                            );

                            return [
                                'availability_type' => $ms->availability_type,
                                'available_from' => $resolved['available_from'],
                                'is_coming_soon' => $resolved['is_coming_soon'],
                                'status' => $resolved['status'],
                                'countries' => $msc->country
                                    ? [['code' => $msc->country->code, 'name' => $msc->country->name]]
                                    : [],
                            ];
                        })->values();
                    }

                    $resolved = AvailabilityResolver::resolve(
                        null,
                        null,
                        (bool) $ms->is_coming_soon,
                        $ms->release_date
                    );

                    return [[
                        'availability_type' => $ms->availability_type,
                        'available_from' => $resolved['available_from'],
                        'is_coming_soon' => $resolved['is_coming_soon'],
                        'status' => $resolved['status'],
                        'countries' => [],
                    ]];
                })->flatten(1)->values();

                // Back-compat flat fields (first availability + union of all countries).
                $first = $availabilities->first();
                $unionCountries = $availabilities
                    ->flatMap(fn($a) => $a['countries'])
                    ->unique(fn($c) => $c['code'])
                    ->values();

                return [
                    'id' => $service->id,
                    'type' => 'streaming',
                    'name' => $service->name,
                    'logo_url' => $service->logo_path ? \App\Support\MediaPath::url($service->logo_path) : null,
                    'availabilities' => $availabilities,
                    'availability_type' => $first['availability_type'],
                    'release_date' => $first['available_from'],
                    'is_coming_soon' => $first['is_coming_soon'],
                    'status' => $first['status'],
                    'countries' => $unionCountries,
                ];
            })->values();

        $theatricalServices = $movie->movieServices
            ->filter(function ($ms) {
                return $ms->service && $ms->service->type === 'theatrical';
            })
            ->map(function ($ms) {
                return [
                    'id' => $ms->service->id,
                    'type' => 'theatrical',
                    'name' => $ms->service->name,
                    'logo_url' => $ms->service->logo_path ? \App\Support\MediaPath::url($ms->service->logo_path) : null,
                    'release_date' => $ms->release_date,
                    'is_coming_soon' => (bool) $ms->is_coming_soon,
                ];
            })->values();
        
        return response()->json([
            'success' => true,
            'data' => [
                'id' => $movie->id,
                'title' => $movie->title ?? 'Unknown Title',
                'original_title' => $movie->original_title,
                'program_name' => $movie->program_name,
                'year' => $movie->release_year,
                'duration' => $movie->duration ? $movie->duration . 'm' : null,
                'rating' => $movie->age_rating ?? 'Not Rated',
                'lsf_rating' => $movie->lsf_rating,
                'synopsis' => $movie->synopsis ?? 'No synopsis available.',
                'poster_path' => $movie->default_poster_path ? \App\Support\MediaPath::url($movie->default_poster_path) : null,
                'backdrop_path' => $movie->default_backdrop_path ? \App\Support\MediaPath::url($movie->default_backdrop_path) : null,
                'trailer_url' => $movie->trailer_url,
                'genres' => $movie->genres->pluck('name'),
                'themes' => $movie->movieThemes->map(fn($mt) => $mt->theme->name)->toArray(),
                'directors' => $directors->map(function ($mp) {
                    return [
                        'id' => $mp->person->id ?? 0,
                        'name' => $mp->person->full_name ?? 'Unknown',
                        'photo_url' => $mp->person->photo_path ? \App\Support\MediaPath::url($mp->person->photo_path) : null,
                    ];
                })->values(),
                'cast' => $cast->map(function ($mp) {
                    return [
                        'id' => $mp->person->id ?? 0,
                        'name' => $mp->person->full_name ?? 'Unknown',
                        // Android CastDto.character is non-nullable; TMDB can
                        // legitimately leave a cast member's character empty.
                        'character' => (string) ($mp->character_name ?? ''),
                        'photo_url' => $mp->person->photo_path ? \App\Support\MediaPath::url($mp->person->photo_path) : null,
                    ];
                })->values(),
                'crew' => $crew->map(function ($jobGroup, $jobTitle) {
                    return [
                        'job' => (string) ($jobTitle ?? 'Crew'),
                        'people' => $jobGroup->map(function ($mp) {
                            return [
                                'id' => $mp->person->id ?? 0,
                                'name' => $mp->person->full_name ?? 'Unknown',
                                'photo_url' => $mp->person->photo_path ? \App\Support\MediaPath::url($mp->person->photo_path) : null,
                            ];
                        })->values(),
                    ];
                })->values(),
                'statistics' => [
                    'watched_count' => $watchedCount,
                    'reviews_count' => $reviewsCount,
                    'average_rating' => round($averageRating, 1),
                    'rating_distribution' => $ratingDistribution,
                ],
                'streaming_services' => $streamingServices,
                'theatrical_services' => $theatricalServices,
                'details' => [
                    'original_language' => $movie->movieLanguages->first()->language->name ?? null,
                    'spoken_languages' => $movie->movieLanguages->map(fn($ml) => $ml->language->name)->toArray(),
                    'production_countries' => $movie->movieCountries->map(fn($mc) => $mc->country->name)->toArray(),
                    'production_companies' => $movie->movieProductionHouses->map(fn($mph) => $mph->productionHouse->name)->toArray(),
                ],
                'release_status' => $movie->release_status,
                'movie_releases' => $movie->movieReleases
                    ->sortBy('release_date')
                    ->values()
                    ->map(function ($release) use ($countryNameByCode) {
                        $typeLabels = [
                            MovieRelease::TYPE_PREMIERE => 'Premiere / Festival',
                            MovieRelease::TYPE_THEATRICAL => 'Theatrical',
                            MovieRelease::TYPE_STREAMING => 'Streaming',
                        ];
                        $countryCode = $release->country_code;
                        $flag = '';
                        if ($countryCode) {
                            foreach (str_split(strtoupper($countryCode)) as $letter) {
                                $flag .= mb_chr(127397 + ord($letter));
                            }
                        }
                        return [
                            'type' => $release->type,
                            'type_label' => $typeLabels[$release->type] ?? ucfirst($release->type),
                            'country_code' => $countryCode,
                            'country_name' => $countryCode ? ($countryNameByCode[$countryCode] ?? $countryCode) : null,
                            'flag_emoji' => $flag ?: null,
                            'name' => $release->name,
                            'release_date' => $release->release_date ? $release->release_date->format('Y-m-d') : null,
                        ];
                    }),
                'related_movies' => $movie->getRelatedMoviesOrdered()->map(function ($rm) {
                    return [
                        'id' => $rm->id,
                        'title' => $rm->title,
                        'original_title' => $rm->original_title,
                        'year' => $rm->release_year,
                        'poster_path' => $rm->default_poster_path ? \App\Support\MediaPath::url($rm->default_poster_path) : null,
                        'backdrop_path' => $rm->default_backdrop_path ? \App\Support\MediaPath::url($rm->default_backdrop_path) : null,
                    ];
                })->values(),
                'similar_movies' => $movie->getSimilarMoviesOrdered()->map(function ($sm) {
                    return [
                        'id' => $sm->id,
                        'title' => $sm->title,
                        'original_title' => $sm->original_title,
                        'year' => $sm->release_year,
                        'poster_path' => $sm->default_poster_path ? \App\Support\MediaPath::url($sm->default_poster_path) : null,
                        'backdrop_path' => $sm->default_backdrop_path ? \App\Support\MediaPath::url($sm->default_backdrop_path) : null,
                    ];
                })->values(),
            ]
        ]);
    }
    
    /**
     * Get movie reviews
     */
    public function reviews($id, Request $request)
    {
        $perPage = $request->get('per_page', 20);
        // Optional review list options; when absent the previous order is kept.
        $sort = $request->get('sort');
        // Rating filters (review star values support half stars):
        //   rating            -> exact value
        //   rating_min/_max   -> inclusive range
        $rating = $request->get('rating');
        $ratingMin = $request->get('rating_min');
        $ratingMax = $request->get('rating_max');
        // Review source tab: all (Popular) | friends | own (You) | liked.
        $filter = $request->get('filter', 'all');
        $viewerUserId = $request->get('viewer_user_id');
        $viewerUserId = ($viewerUserId !== null && $viewerUserId !== '')
            ? (int) $viewerUserId
            : null;

        $query = DB::table('reviews')
            ->join('users', 'reviews.user_id', '=', 'users.id')
            ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
            ->where('reviews.film_id', $id)
            ->whereIn('reviews.status', ['published', 'flagged']);

        // Rating filter: exact value, or an inclusive min..max range.
        if ($rating !== null && $rating !== '') {
            $query->where('reviews.rating', '=', (float) $rating);
        }
        if ($ratingMin !== null && $ratingMin !== '') {
            $query->where('reviews.rating', '>=', (float) $ratingMin);
        }
        if ($ratingMax !== null && $ratingMax !== '') {
            $query->where('reviews.rating', '<=', (float) $ratingMax);
        }

        // Data source tabs (no source param = all reviews).
        switch ($filter) {
            case 'friends':
                // Reviews from users the current user follows.
                if ($viewerUserId) {
                    $query->whereIn('reviews.user_id', function ($sub) use ($viewerUserId) {
                        $sub->select('user_id')
                            ->from('followers')
                            ->where('follower_id', $viewerUserId);
                    });
                } else {
                    $query->whereRaw('1 = 0');
                }
                break;
            case 'own':
                // The current user's own reviews.
                if ($viewerUserId) {
                    $query->where('reviews.user_id', $viewerUserId);
                } else {
                    $query->whereRaw('1 = 0');
                }
                break;
            case 'liked':
                // Reviews liked by the current user, never their own.
                if ($viewerUserId) {
                    $query->whereExists(function ($sub) use ($viewerUserId) {
                        $sub->select(DB::raw(1))
                            ->from('review_likes')
                            ->whereColumn('review_likes.review_id', 'reviews.id')
                            ->where('review_likes.user_id', $viewerUserId);
                    })->where('reviews.user_id', '!=', $viewerUserId);
                } else {
                    $query->whereRaw('1 = 0');
                }
                break;
            default:
                // 'all' (Popular): every review of the film.
                break;
        }

        // Popularity = number of likes the review received from other users.
        $byLikes = '(SELECT COUNT(*) FROM review_likes WHERE review_likes.review_id = reviews.id)';

        switch ($sort) {
            case 'newest':
                $query->orderBy('reviews.created_at', 'desc');
                break;
            case 'earliest':
                $query->orderBy('reviews.created_at', 'asc');
                break;
            case 'rating_desc':
                $query->orderBy('reviews.rating', 'desc')
                    ->orderBy('reviews.created_at', 'desc');
                break;
            case 'rating_asc':
                $query->orderBy('reviews.rating', 'asc')
                    ->orderBy('reviews.created_at', 'desc');
                break;
            case 'likes_desc':
                $query->orderByRaw("{$byLikes} DESC")
                    ->orderBy('reviews.created_at', 'desc');
                break;
            default:
                // No explicit sort: keep the endpoint's previous ordering.
                $query->orderByRaw("{$byLikes} DESC")
                    ->orderBy('reviews.created_at', 'desc');
                break;
        }

        $reviews = $query
            ->select(
                'reviews.id',
                'reviews.user_id',
                'users.username',
                'user_profiles.profile_photo',
                'reviews.rating',
                'reviews.title',
                'reviews.content',
                'reviews.is_spoiler',
                'reviews.is_liked',
                'reviews.created_at'
            )
            ->paginate($perPage);

        return response()->json([
            'success' => true,
            'data' => $reviews->map(function ($review) {
                $profilePhoto = null;
                if ($review->profile_photo) {
                    $profilePhoto = str_starts_with($review->profile_photo, 'http')
                        ? $review->profile_photo
                        : 'http://10.0.2.2:8000/storage/' . $review->profile_photo;
                }

                return [
                    'id' => $review->id,
                    'user' => [
                        'id' => $review->user_id,
                        'username' => $review->username,
                        'profile_photo' => $profilePhoto,
                    ],
                    'rating' => $review->rating,
                    'title' => $review->title,
                    'content' => $review->content,
                    'is_spoiler' => (bool) $review->is_spoiler,
                    'is_liked' => (bool) $review->is_liked,
                    'created_at' => $review->created_at,
                ];
            }),
            'pagination' => [
                'current_page' => $reviews->currentPage(),
                'last_page' => $reviews->lastPage(),
                'per_page' => $reviews->perPage(),
                'total' => $reviews->total(),
            ]
        ]);
    }

    /**
     * Get watched users for a movie with filter tabs: everyone, liked, friends.
     */
    public function watchedUsers($id, Request $request)
    {
        $filter = strtolower((string) $request->query('filter', 'everyone'));
        $viewerUserId = (int) $request->query('viewer_user_id', 0);
        $limit = max(0, (int) $request->query('limit', 0));
        $prioritizeReview = filter_var($request->query('prioritize_review', false), FILTER_VALIDATE_BOOLEAN);

        if (!in_array($filter, ['everyone', 'liked', 'friends'], true)) {
            $filter = 'everyone';
        }

        $movieExists = DB::table('movies')->where('id', $id)->exists();
        if (!$movieExists) {
            return response()->json([
                'success' => false,
                'message' => 'Movie not found',
            ], 404);
        }

        $baseUsers = DB::table('ratings')
            ->where('film_id', $id)
            ->select('user_id')
            ->union(
                DB::table('diaries')
                    ->where('film_id', $id)
                    ->select('user_id')
            );

        $latestDiaryIds = DB::table('diaries')
            ->where('film_id', $id)
            ->selectRaw('MAX(id) as id')
            ->groupBy('user_id');

        $latestDiaries = DB::table('diaries as d')
            ->joinSub($latestDiaryIds, 'ld', function ($join) {
                $join->on('d.id', '=', 'ld.id');
            })
            ->select('d.user_id', 'd.review_id', 'd.created_at');

        $query = DB::query()
            ->fromSub($baseUsers, 'mw')
            ->join('users', 'users.id', '=', 'mw.user_id')
            ->leftJoin('user_profiles', 'user_profiles.user_id', '=', 'users.id')
            ->leftJoin('ratings as r', function ($join) use ($id) {
                $join->on('r.user_id', '=', 'users.id')
                    ->where('r.film_id', '=', $id);
            })
            ->leftJoinSub($latestDiaries, 'd', function ($join) {
                $join->on('d.user_id', '=', 'users.id');
            })
            ->leftJoin('movie_likes as ml', function ($join) use ($id) {
                $join->on('ml.user_id', '=', 'users.id')
                    ->where('ml.film_id', '=', $id);
            });

        if ($filter === 'liked') {
            $query->whereNotNull('ml.id');
        }

        if ($filter === 'friends') {
            if ($viewerUserId <= 0) {
                return response()->json([
                    'success' => true,
                    'data' => [],
                ]);
            }

            $query->whereExists(function ($sub) use ($viewerUserId) {
                $sub->select(DB::raw(1))
                    ->from('followers')
                    ->whereColumn('followers.user_id', 'users.id')
                    ->where('followers.follower_id', $viewerUserId);
            });
        }

        $users = $query
            ->select(
                'users.id as user_id',
                'users.username',
                'user_profiles.profile_photo',
                'r.rating',
                'd.review_id as review_id',
                DB::raw('CASE WHEN ml.id IS NULL THEN 0 ELSE 1 END as has_like'),
                DB::raw('CASE WHEN d.review_id IS NULL THEN 0 ELSE 1 END as has_review'),
                DB::raw('COALESCE(r.updated_at, d.created_at) as activity_at')
            );

        if ($prioritizeReview) {
            $users->orderByRaw('CASE WHEN d.review_id IS NULL THEN 0 ELSE 1 END DESC');
        }

        $users = $users
            ->orderByDesc('activity_at')
            ->orderBy('users.username');

        if ($limit > 0) {
            $users->limit($limit);
        }

        $users = $users->get()
            ->map(function ($item) {
                $profilePhoto = null;
                if (!empty($item->profile_photo)) {
                    $profilePhoto = str_starts_with($item->profile_photo, 'http')
                        ? $item->profile_photo
                        : \App\Support\MediaPath::url($item->profile_photo);
                }

                return [
                    'user' => [
                        'id' => (int) $item->user_id,
                        'username' => $item->username,
                        'profile_photo' => $profilePhoto,
                    ],
                    'rating' => $item->rating !== null ? (float) $item->rating : null,
                    'review_id' => $item->review_id !== null ? (int) $item->review_id : null,
                    'has_like' => (bool) $item->has_like,
                    'has_review' => (bool) $item->has_review,
                ];
            })
            ->values();

        return response()->json([
            'success' => true,
            'data' => $users,
        ]);
    }

    /**
     * Get users (followed by viewer) who have this movie in watchlist.
     */
    public function friendsWantToWatch($id, Request $request)
    {
        $viewerUserId = (int) $request->query('viewer_user_id', 0);
        $limit = max(1, (int) $request->query('limit', 10));

        if ($viewerUserId <= 0) {
            return response()->json([
                'success' => true,
                'data' => [],
            ]);
        }

        $movieExists = DB::table('movies')->where('id', $id)->exists();
        if (!$movieExists) {
            return response()->json([
                'success' => false,
                'message' => 'Movie not found',
            ], 404);
        }

        $users = DB::table('watchlists as w')
            ->join('users', 'users.id', '=', 'w.user_id')
            ->leftJoin('user_profiles', 'user_profiles.user_id', '=', 'users.id')
            ->where('w.film_id', $id)
            ->whereExists(function ($sub) use ($viewerUserId) {
                $sub->select(DB::raw(1))
                    ->from('followers')
                    ->whereColumn('followers.user_id', 'w.user_id')
                    ->where('followers.follower_id', $viewerUserId);
            })
            ->select(
                'users.id as user_id',
                'users.username',
                'user_profiles.profile_photo'
            )
            ->orderByDesc('w.created_at')
            ->limit($limit)
            ->get()
            ->map(function ($item) {
                $profilePhoto = null;
                if (!empty($item->profile_photo)) {
                    $profilePhoto = str_starts_with($item->profile_photo, 'http')
                        ? $item->profile_photo
                        : \App\Support\MediaPath::url($item->profile_photo);
                }

                return [
                    'id' => (int) $item->user_id,
                    'username' => $item->username,
                    'profile_photo' => $profilePhoto,
                ];
            })
            ->values();

        return response()->json([
            'success' => true,
            'data' => $users,
        ]);
    }
    
    /**
     * Get movie cast and crew
     */
    public function castCrew($id)
    {
        $movie = Movie::with(['moviePersons.person'])->find($id);
        
        if (!$movie) {
            return response()->json([
                'success' => false,
                'message' => 'Movie not found'
            ], 404);
        }
        
        $cast = $movie->moviePersons()
            ->where('role', 'actor')
            ->with('person')
            ->get();
        
        $crew = $movie->moviePersons()
            ->whereIn('role', ['director', 'writer', 'producer'])
            ->with('person')
            ->get();
        
        return response()->json([
            'success' => true,
            'data' => [
                'cast' => $cast->map(function ($mp) {
                    return [
                        'id' => $mp->person->id,
                        'name' => $mp->person->name,
                        'character' => $mp->character_name,
                        'photo' => $mp->person->photo ? \App\Support\MediaPath::url($mp->person->photo) : null,
                    ];
                }),
                'crew' => $crew->map(function ($mp) {
                    return [
                        'id' => $mp->person->id,
                        'name' => $mp->person->name,
                        'role' => ucfirst($mp->role),
                        'photo' => $mp->person->photo ? \App\Support\MediaPath::url($mp->person->photo) : null,
                    ];
                }),
            ]
        ]);
    }
    
    /**
     * Search movies, persons, production houses, or users
     */
    public function search(Request $request)
    {
        $type = $request->get('type', 'all'); // all, movies, cast_crew, production_houses, people

        // Normalize the query: trim surrounding whitespace and collapse runs of
        // whitespace so "  the   bride " matches "The Bride".
        $query = trim((string) $request->get('q'));
        $query = preg_replace('/\s+/u', ' ', $query);

        if ($query === '') {
            return response()->json([
                'success' => false,
                'message' => 'Search query is required'
            ], 400);
        }

        $results = [];

        // Search Movies
        if ($type === 'all' || $type === 'movies') {
            $like = "%{$query}%";
            $startsWith = "{$query}%";

            // Paging for the movie grid (defaults keep the old first-page size).
            $moviePerPage = min(50, max(1, (int) $request->get('per_page', 20)));
            $moviePage = max(1, (int) $request->get('page', 1));

            // Weighted relevance: exact title > title starts-with > original
            // title starts-with > substring title > substring original title >
            // trigram similarity (>= 0.4) > synopsis substring.
            $movies = Movie::query()
                ->where('status', 'published')
                ->where(function ($q) use ($query, $like) {
                    $q->where('title', 'ilike', $like)
                      ->orWhere('original_title', 'ilike', $like)
                      ->orWhereRaw('similarity(title, ?) >= 0.4', [$query])
                      ->orWhereRaw('similarity(original_title, ?) >= 0.4', [$query])
                      ->orWhere('synopsis', 'ilike', $like);
                })
                ->select('movies.*')
                ->selectRaw(
                    '(CASE WHEN LOWER(title) = LOWER(?) THEN 100 ELSE 0 END'
                    . ' + CASE WHEN title ILIKE ? THEN 90 ELSE 0 END'
                    . ' + CASE WHEN original_title ILIKE ? THEN 85 ELSE 0 END'
                    . ' + CASE WHEN title ILIKE ? THEN 70 ELSE 0 END'
                    . ' + CASE WHEN original_title ILIKE ? THEN 65 ELSE 0 END'
                    . ' + CASE WHEN similarity(title, ?) >= 0.4 THEN similarity(title, ?) * 60 ELSE 0 END'
                    . ' + CASE WHEN similarity(original_title, ?) >= 0.4 THEN similarity(original_title, ?) * 50 ELSE 0 END'
                    . ' + CASE WHEN synopsis ILIKE ? THEN 20 ELSE 0 END'
                    . ') as relevance',
                    [$query, $startsWith, $startsWith, $like, $like, $query, $query, $query, $query, $like]
                )
                ->with(['genres'])
                ->orderByRaw('relevance DESC, movies.id ASC')
                ->paginate($moviePerPage, ['*'], 'page', $moviePage);

            $results['movies'] = $movies->getCollection()->map(function ($movie) {
                return $this->formatMovieCard($movie);
            });

            $results['movies_pagination'] = [
                'current_page' => $movies->currentPage(),
                'last_page' => $movies->lastPage(),
                'per_page' => $movies->perPage(),
                'total' => $movies->total(),
            ];
        }
        
        // Search Cast & Crew (Persons)
        if ($type === 'all' || $type === 'cast_crew') {
            $persons = DB::table('persons')
                ->where('full_name', 'ilike', "%{$query}%")
                ->limit(20)
                ->get();
            
            $results['cast_crew'] = $persons->map(function ($person) {
                return [
                    'id' => $person->id,
                    'name' => $person->full_name,
                    'role' => $person->primary_role ?? 'Actor',
                    'known_for' => '', // Will be loaded on person detail page
                    'avatar_url' => $person->photo_path ? \App\Support\MediaPath::url($person->photo_path) : null,
                ];
            });
        }
        
        // Search Production Houses
        if ($type === 'all' || $type === 'production_houses') {
            $productionHouses = DB::table('production_houses')
                ->where('name', 'ilike', "%{$query}%")
                ->limit(20)
                ->get();
            
            $results['production_houses'] = $productionHouses->map(function ($house) {
                return [
                    'id' => $house->id,
                    'name' => $house->name,
                ];
            });
        }
        
        // Search People (Users)
        if ($type === 'all' || $type === 'people') {
            $users = DB::table('users')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                ->where('users.status', 'active')
                ->where(function($q) use ($query) {
                    $q->where('users.username', 'ilike', "%{$query}%")
                      ->orWhere('user_profiles.display_name', 'ilike', "%{$query}%");
                })
                ->select(
                    'users.id',
                    'users.username',
                    'user_profiles.display_name',
                    'user_profiles.profile_photo'
                )
                ->limit(20)
                ->get();
            
            $results['people'] = $users->map(function ($user) {
                // Count films watched (any film with a rating = watched)
                $filmsCount = DB::table('ratings')
                    ->where('user_id', $user->id)
                    ->count();
                
                // Count reviews
                $reviewsCount = DB::table('reviews')
                    ->where('user_id', $user->id)
                    ->where('status', 'published')
                    ->count();
                
                return [
                    'id' => $user->id,
                    'username' => $user->username,
                    'full_name' => $user->display_name ?? $user->username,
                    'avatar_url' => $user->profile_photo ? \App\Support\MediaPath::url($user->profile_photo) : null,
                    'films_count' => $filmsCount,
                    'reviews_count' => $reviewsCount,
                ];
            });
        }
        
        return response()->json([
            'success' => true,
            'data' => $results
        ]);
    }

    /**
     * Get movies currently showing in Indonesian theaters
     * (theatrical services, is_coming_soon = 0)
     */
    public function nowShowing(Request $request)
    {
        $limit = $request->get('limit', 0); // 0 = all
        // Optional paging for the "See All" grid (absent = old behaviour).
        $paged = $request->has('page') || $request->has('per_page');
        $perPage = min(50, max(1, (int) $request->get('per_page', 20)));
        $page = max(1, (int) $request->get('page', 1));

        $query = Movie::with([
                'movieServices' => fn($movieServiceQuery) => $movieServiceQuery
                    ->whereHas('service', fn($serviceQuery) => $serviceQuery->where('type', 'theatrical')),
                'schedules' => fn($scheduleQuery) => $scheduleQuery
                    ->whereNull('event_id')
                    ->select('id', 'movie_id'),
                'genres:id,name',
            ])
            ->where('status', 'published')
            // Festival-only films never leak into the regular catalogue.
            ->notFestivalOnly()
            ->where(function ($movieQuery) {
                // Now Showing original: theatrical + release_date null + is_coming_soon=0
                $movieQuery->whereHas('movieServices', fn($movieServiceQuery) => $movieServiceQuery
                    ->whereNull('release_date')
                    ->where('is_coming_soon', 0)
                    ->whereHas('service', fn($serviceQuery) => $serviceQuery->where('type', 'theatrical')))
                    // Merge preorder into now showing: theatrical + release_date not null + has regular schedule
                    ->orWhere(function ($preorderQuery) {
                        $preorderQuery->whereHas('movieServices', fn($movieServiceQuery) => $movieServiceQuery
                            ->whereNotNull('release_date')
                            ->whereHas('service', fn($serviceQuery) => $serviceQuery->where('type', 'theatrical')))
                            ->whereHas('schedules', fn($scheduleQuery) => $scheduleQuery->whereNull('event_id'));
                    });
            })
            // Most purchased first: number of PAID orders across this movie's schedules.
            // Movies with no sales still appear (count 0) and keep newest-first order.
            ->addSelect(['tickets_sold_count' => DB::table('orders')
                ->selectRaw('COUNT(*)')
                ->join('schedules', 'schedules.id', '=', 'orders.schedule_id')
                ->whereColumn('schedules.movie_id', 'movies.id')
                ->where('orders.status', 'paid')
            ])
            ->orderByDesc('tickets_sold_count')
            ->orderByDesc('id');

        if ((int) $limit > 0) {
            $query->limit((int) $limit);
        }

        if ($paged) {
            $paginator = $query->paginate($perPage, ['*'], 'page', $page);

            return response()->json([
                'success' => true,
                'data' => collect($paginator->items())
                    ->map(fn(Movie $movie) => $this->mapTheatricalMovie($movie, $movie->schedules->isNotEmpty() && $movie->movieServices->contains(fn($movieService) => !empty($movieService->release_date))))
                    ->values(),
                'pagination' => [
                    'current_page' => $paginator->currentPage(),
                    'last_page' => $paginator->lastPage(),
                    'per_page' => $paginator->perPage(),
                    'total' => $paginator->total(),
                ],
            ]);
        }

        $movies = $query->get();

        return response()->json([
            'success' => true,
            'data' => $movies->map(fn(Movie $movie) => $this->mapTheatricalMovie($movie, $movie->schedules->isNotEmpty() && $movie->movieServices->contains(fn($movieService) => !empty($movieService->release_date))))->values(),
        ]);
    }

    /**
     * Get theatrical preorder movies
     * Rules:
     * - service.type = theatrical
     * - release_date IS NOT NULL
     * - has schedule (EXISTS schedules)
     */
    public function preorder(Request $request)
    {
        $limit = $request->get('limit', 0); // 0 = all

        $query = Movie::with([
                'movieServices' => fn($movieServiceQuery) => $movieServiceQuery
                    ->whereNotNull('release_date')
                    ->whereHas('service', fn($serviceQuery) => $serviceQuery->where('type', 'theatrical')),
                'schedules' => fn($scheduleQuery) => $scheduleQuery
                    ->whereNull('event_id')
                    ->select('id', 'movie_id'),
                'genres:id,name',
            ])
            ->where('status', 'published')
            ->whereHas('movieServices', fn($movieServiceQuery) => $movieServiceQuery
                ->whereNotNull('release_date')
                ->whereHas('service', fn($serviceQuery) => $serviceQuery->where('type', 'theatrical')))
            ->whereHas('schedules', fn($scheduleQuery) => $scheduleQuery->whereNull('event_id'))
            ->orderByDesc('id');

        if ((int) $limit > 0) {
            $query->limit((int) $limit);
        }

        $movies = $query->get();

        return response()->json([
            'success' => true,
            'data' => $movies->map(fn(Movie $movie) => $this->mapTheatricalMovie($movie, true))->values(),
        ]);
    }

    /**
     * Get upcoming movies in Indonesian theaters
     * (theatrical services, is_coming_soon = 1)
     */
    public function upcoming(Request $request)
    {
        $limit = $request->get('limit', 0); // 0 = all
        // Optional paging for the "See All" grid (absent = old behaviour).
        $paged = $request->has('page') || $request->has('per_page');
        $perPage = min(50, max(1, (int) $request->get('per_page', 20)));
        $page = max(1, (int) $request->get('page', 1));

        $query = Movie::with([
                'movieServices' => fn($movieServiceQuery) => $movieServiceQuery
                    ->whereHas('service', fn($serviceQuery) => $serviceQuery->where('type', 'theatrical')),
                // Regular schedules only: a festival session must not make the
                // film look like it already has regular showtimes.
                'schedules' => fn($scheduleQuery) => $scheduleQuery
                    ->whereNull('event_id')
                    ->select('id', 'movie_id'),
                'genres:id,name',
            ])
            ->where('status', 'published')
            ->whereHas('movieServices', function ($movieServiceQuery) {
                $movieServiceQuery
                    ->whereHas('service', fn($serviceQuery) => $serviceQuery->where('type', 'theatrical'))
                    ->where(function ($conditionQuery) {
                        // release_date exists OR marked coming soon
                        $conditionQuery->whereNotNull('release_date')
                            ->orWhere('is_coming_soon', 1);
                    });
            })
            // Festival screenings never make a film "already playing": only a
            // regular (non-festival) schedule does. Before this, any festival
            // schedule hid the film from Upcoming Theaters for good.
            ->whereDoesntHave('schedules', fn($scheduleQuery) => $scheduleQuery
                ->whereNull('event_id'))
            ->orderByDesc('id');

        if ((int) $limit > 0) {
            $query->limit((int) $limit);
        }

        $movies = $query->get();

        $sortedMovies = $movies->sortBy(function (Movie $movie) {
            $hasReleaseDate = $movie->movieServices
                ->contains(fn($movieService) => !empty($movieService->release_date));

            $isComingSoon = $movie->movieServices
                ->contains(fn($movieService) => (int) ($movieService->is_coming_soon ?? 0) === 1);

            $releaseDate = $movie->movieServices
                ->map(fn($movieService) => $movieService->release_date)
                ->filter()
                ->sort()
                ->first() ?? '9999-12-31';

            return [
                $hasReleaseDate ? 0 : 1,
                $releaseDate,
                $isComingSoon ? 1 : 0,
            ];
        })->values();

        if ($paged) {
            $total = $sortedMovies->count();
            $items = $sortedMovies->forPage($page, $perPage)->values();

            return response()->json([
                'success' => true,
                'data' => $items->map(fn(Movie $movie) => $this->mapTheatricalMovie($movie, false))->values(),
                'pagination' => [
                    'current_page' => $page,
                    'last_page' => max(1, (int) ceil($total / $perPage)),
                    'per_page' => $perPage,
                    'total' => $total,
                ],
            ]);
        }

        return response()->json([
            'success' => true,
            'data' => $sortedMovies->map(fn(Movie $movie) => $this->mapTheatricalMovie($movie, false))->values(),
        ]);
    }

    /**
     * Get "Coming Soon" films for the Indonesian market, sourced from movie_releases
     * (the repeatable multi-release admin data: premiere / theatrical / streaming with
     * per-country dates). Ordering prioritises what Indonesian viewers can actually
     * access soon:
     *  1. ID theatrical (country_code = ID) — earliest date first
     *  2. ID streaming (country_code = ID) — earliest date first
     *  3. theatrical anywhere else — earliest date first
     * A film only counts once; its badge shows the release type + the relevant date.
     */
    public function comingSoon(Request $request)
    {
        $limit = $request->get('limit', 0); // 0 = all
        $today = now()->toDateString();

        $query = Movie::with([
                'movieReleases',
                'genres:id,name',
            ])
            ->where('status', 'published')
            ->whereUnreleased()
            ->whereHasFuturePublicRelease();

        $movies = $query->get();

        $sorted = $movies->map(function (Movie $movie) use ($today) {
            $idTheatrical = $movie->movieReleases
                ->filter(fn($r) => $r->type === MovieRelease::TYPE_THEATRICAL
                    && $r->country_code === 'ID'
                    && $r->release_date->format('Y-m-d') > $today)
                ->sortBy(fn($r) => $r->release_date->format('Y-m-d') . '|' . str_pad((string) $r->id, 8, '0', STR_PAD_LEFT))
                ->first();

            $idStreaming = $movie->movieReleases
                ->filter(fn($r) => $r->type === MovieRelease::TYPE_STREAMING
                    && $r->country_code === 'ID'
                    && $r->release_date->format('Y-m-d') > $today)
                ->sortBy(fn($r) => $r->release_date->format('Y-m-d') . '|' . str_pad((string) $r->id, 8, '0', STR_PAD_LEFT))
                ->first();

            $otherTheatrical = $movie->movieReleases
                ->filter(fn($r) => $r->type === MovieRelease::TYPE_THEATRICAL
                    && $r->country_code !== 'ID'
                    && $r->release_date->format('Y-m-d') > $today)
                ->sortBy(fn($r) => $r->release_date->format('Y-m-d') . '|' . str_pad((string) $r->id, 8, '0', STR_PAD_LEFT))
                ->first();

            $otherStreaming = $movie->movieReleases
                ->filter(fn($r) => $r->type === MovieRelease::TYPE_STREAMING
                    && $r->country_code !== 'ID'
                    && $r->release_date->format('Y-m-d') > $today)
                ->sortBy(fn($r) => $r->release_date->format('Y-m-d') . '|' . str_pad((string) $r->id, 8, '0', STR_PAD_LEFT))
                ->first();

            if ($idTheatrical) {
                return ['movie' => $movie, 'priority' => 1, 'date' => $idTheatrical->release_date->format('Y-m-d'), 'type' => MovieRelease::TYPE_THEATRICAL, 'country' => 'ID'];
            }
            if ($idStreaming) {
                return ['movie' => $movie, 'priority' => 2, 'date' => $idStreaming->release_date->format('Y-m-d'), 'type' => MovieRelease::TYPE_STREAMING, 'country' => 'ID'];
            }
            if ($otherTheatrical) {
                return ['movie' => $movie, 'priority' => 3, 'date' => $otherTheatrical->release_date->format('Y-m-d'), 'type' => MovieRelease::TYPE_THEATRICAL, 'country' => $otherTheatrical->country_code];
            }
            if ($otherStreaming) {
                return ['movie' => $movie, 'priority' => 4, 'date' => $otherStreaming->release_date->format('Y-m-d'), 'type' => MovieRelease::TYPE_STREAMING, 'country' => $otherStreaming->country_code];
            }

            return null;
        })
        ->filter()
        ->sortBy(fn($item) => [$item['priority'], $item['date']])
        ->values();

        if ((int) $limit > 0) {
            $sorted = $sorted->take((int) $limit);
        }

        // Optional paging for the "See All" grid (absent = old behaviour).
        if ($request->has('page') || $request->has('per_page')) {
            $perPage = min(50, max(1, (int) $request->get('per_page', 20)));
            $page = max(1, (int) $request->get('page', 1));
            $total = $sorted->count();
            $items = $sorted->forPage($page, $perPage)->values();

            return response()->json([
                'success' => true,
                'data' => $items->map(fn($item) => $this->mapComingSoonMovie($item['movie'], $item['date'], $item['type'], $item['country']))->values(),
                'pagination' => [
                    'current_page' => $page,
                    'last_page' => max(1, (int) ceil($total / $perPage)),
                    'per_page' => $perPage,
                    'total' => $total,
                ],
            ]);
        }

        return response()->json([
            'success' => true,
            'data' => $sorted->map(fn($item) => $this->mapComingSoonMovie($item['movie'], $item['date'], $item['type'], $item['country']))->values(),
        ]);
    }

    /**
     * Map a movie to the coming-soon card payload, including the release type
     * and date that determined its position (ID theatrical/streaming first).
     */
    private function mapComingSoonMovie(Movie $movie, string $releaseDate, string $releaseType, ?string $countryCode): array
    {
        $countryName = $countryCode
            ? \App\Models\Country::where('code', $countryCode)->value('name')
            : null;

        return [
            'id' => $movie->id,
            'title' => $movie->title,
            'original_title' => $movie->original_title,
            'program_name' => $movie->program_name,
            'poster' => $movie->default_poster_path ? \App\Support\MediaPath::url($movie->default_poster_path) : null,
            'year' => (int) $movie->release_year,
            'age_rating' => $movie->age_rating,
            'lsf_rating' => $movie->lsf_rating,
            'genre' => $movie->genres->pluck('name')->first(),
            'release_date' => $releaseDate,
            'release_type' => $releaseType,
            'country_code' => $countryCode,
            'country_name' => $countryName,
            'is_coming_soon' => 1,
            'is_preorder' => false,
            'has_schedule' => false,
        ];
    }

    /**
     * Get Academy Award nominees (Best Picture, 98th)
     * Hardcoded film IDs - add more by appending to the array below.
     *
     * TO ADD A NEW FILM:
     * 1. Find the film's ID in the movies table (check /api/v1/movies or database)
     * 2. Append the ID to the $nomineeIds array below
     * 3. Save - no migration needed
     *
     * Current nominees:
     *   47 = One Battle After Another
     *   15 = Sinners
     *   30 = Hamnet
     *   31 = Marty Supreme
     *   16 = The Secret Agent
     *   10 = Sentimental Value
     */
    public function academyAwardNominees()
    {
        $nomineeIds = [66, 47, 15, 30, 67, 31, 16, 10, 58];

        $movies = Movie::with(['genres'])
            ->whereIn('id', $nomineeIds)
            ->where('status', 'published')
            ->get()
            ->sortBy(fn($m) => array_search($m->id, $nomineeIds))
            ->values();

        return response()->json([
            'success' => true,
            'data' => $movies->map(fn($m) => $this->formatMovieCard($m))
        ]);
    }

    /**
     * Format movie for card display (used in lists)
     */
    private function formatMovieCard($movie)
    {
        $watchedCount = Rating::where('film_id', $movie->id)->count();
        $averageRating = Rating::where('film_id', $movie->id)->avg('rating') ?? 0;
        
        return [
            'id' => $movie->id,
            'title' => $movie->title,
            'original_title' => $movie->original_title,
            'year' => $movie->release_year,
            'duration' => $movie->duration . 'm',
            'rating' => $movie->age_rating,
            'lsf_rating' => $movie->lsf_rating,
            'poster_path' => $movie->default_poster_path ? \App\Support\MediaPath::url($movie->default_poster_path) : null,
            'backdrop_path' => $movie->default_backdrop_path ? \App\Support\MediaPath::url($movie->default_backdrop_path) : null,
            'genres' => $movie->genres->pluck('name'),
            'average_rating' => round($averageRating, 1),
            'watched_count' => $watchedCount,
        ];
    }
    
    /**     * Get person detail (cast/crew)
     */
    public function personDetail($id)
    {
        $person = Person::with(['moviePersons.movie.genres'])
            ->find($id);
        
        if (!$person) {
            return response()->json([
                'success' => false,
                'message' => 'Person not found'
            ], 404);
        }
        
        // Group filmography by role
        $filmography = [];
        
        // Get all roles this person has
        $moviePersons = $person->moviePersons()
            ->with('movie.genres')
            ->whereHas('movie', function ($query) {
                $query->where('status', 'published');
            })
            ->get();
        
        // Group by job/role
        $groupedByJob = $moviePersons->groupBy(function ($mp) {
            if ($mp->role_type === 'cast') {
                return 'Actor';
            } else {
                return $mp->job;
            }
        });
        
        foreach ($groupedByJob as $job => $moviePersonList) {
            $filmography[$job] = $moviePersonList->map(function ($mp) {
                return [
                    'id' => $mp->movie->id,
                    'title' => $mp->movie->title,
                    'year' => $mp->movie->release_year,
                    'poster_path' => $mp->movie->default_poster_path ? \App\Support\MediaPath::url($mp->movie->default_poster_path) : null,
                    'character' => $mp->role_type === 'cast' ? $mp->character_name : null,
                ];
            })->values();
        }
        
        return response()->json([
            'success' => true,
            'data' => [
                'id' => $person->id,
                'name' => $person->full_name,
                'photo_url' => $person->photo_path ? \App\Support\MediaPath::url($person->photo_path) : null,
                'bio' => $person->bio,
                'date_of_birth' => $person->date_of_birth,
                'nationality' => $person->nationality,
                'primary_role' => $person->primary_role,
                'filmography' => $filmography,
            ]
        ]);
    }
    
    /**     * Format movie for list display
     */
    private function formatMovieList($movie)
    {
        $watchedCount = Rating::where('film_id', $movie->id)->count();
        $averageRating = Rating::where('film_id', $movie->id)->avg('rating') ?? 0;
        
        return [
            'id' => $movie->id,
            'title' => $movie->title,
            'original_title' => $movie->original_title,
            'year' => $movie->release_year,
            'duration' => $movie->duration . 'm',
            'rating' => $movie->age_rating,
            'lsf_rating' => $movie->lsf_rating,
            'poster_path' => $movie->default_poster_path ? \App\Support\MediaPath::url($movie->default_poster_path) : null,
            'backdrop_path' => $movie->default_backdrop_path ? \App\Support\MediaPath::url($movie->default_backdrop_path) : null,
            'genres' => $movie->genres->pluck('name'),
            'average_rating' => round($averageRating, 1),
            'watched_count' => $watchedCount,
            'primary_release_date' => $movie->primaryReleaseDateForApi(),
        ];
    }
}
