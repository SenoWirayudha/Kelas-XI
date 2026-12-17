<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Models\UserChangeMedia;
use App\Support\PaginatesList;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

class UserActivityController extends Controller
{
    use PaginatesList;

    /** IDs from [targets] that [viewerId] already follows (empty when no viewer). */
    private function followedIds(int $viewerId, array $targets): array
    {
        if ($viewerId <= 0 || empty($targets)) {
            return [];
        }

        return DB::table('followers')
            ->where('follower_id', $viewerId)
            ->whereIn('user_id', $targets)
            ->pluck('user_id')
            ->map(fn ($id) => (int) $id)
            ->all();
    }

    /**
     * Report payload from the app's shared report sheet: the reason code plus
     * the optional free-text detail. Values are trimmed and length-capped so a
     * client can never break the column.
     *
     * @return array{0: ?string, 1: ?string}
     */
    private function reportPayload(Request $request): array
    {
        $reason = trim((string) $request->input('reason', ''));
        $detail = trim((string) $request->input('detail', ''));

        return [
            $reason !== '' ? mb_substr($reason, 0, 50) : null,
            $detail !== '' ? mb_substr($detail, 0, 300) : null,
        ];
    }

    private function getMovieFilterMetadata(int $movieId): array    {
        $genres = DB::table('movie_genres')
            ->join('genres', 'movie_genres.genre_id', '=', 'genres.id')
            ->where('movie_genres.movie_id', $movieId)
            ->pluck('genres.name')
            ->filter()
            ->values()
            ->toArray();

        $countries = DB::table('movie_countries')
            ->join('countries', 'movie_countries.country_id', '=', 'countries.id')
            ->where('movie_countries.movie_id', $movieId)
            ->pluck('countries.name')
            ->filter()
            ->values()
            ->toArray();

        $languages = DB::table('movie_languages')
            ->join('languages', 'movie_languages.language_id', '=', 'languages.id')
            ->where('movie_languages.movie_id', $movieId)
            ->pluck('languages.name')
            ->filter()
            ->values()
            ->toArray();

        $themes = DB::table('movie_themes')
            ->join('themes', 'movie_themes.theme_id', '=', 'themes.id')
            ->where('movie_themes.movie_id', $movieId)
            ->pluck('themes.name')
            ->filter()
            ->values()
            ->toArray();

        $avgRating = (float) (DB::table('reviews')->where('film_id', $movieId)->avg('rating') ?? 0);

        $productionHouses = DB::table('movie_production_houses')
            ->join('production_houses', 'movie_production_houses.production_house_id', '=', 'production_houses.id')
            ->where('movie_production_houses.movie_id', $movieId)
            ->pluck('production_houses.name')
            ->filter()
            ->values()
            ->toArray();

        // Same duration + popularity sources as the film list payload.
        $movie = DB::table('movies')->where('id', $movieId)->first(['duration']);
        $watchedCount = (int) DB::table('ratings')->where('film_id', $movieId)->count();

        return [
            'genres' => $genres,
            'countries' => $countries,
            'languages' => $languages,
            'themes' => $themes,
            'production_houses' => $productionHouses,
            'duration' => $movie?->duration !== null ? $movie->duration . 'm' : null,
            'watched_count' => $watchedCount,
            'average_rating' => round($avgRating, 1),
        ];
    }

    /**
     * Get user films (rated/watched movies)
     */
    public function getFilms($userId, Request $request)
    {
        try {
            // Get films from ratings and likes (union of both)
            $ratedFilms = DB::table('ratings')
                ->join('movies', 'ratings.film_id', '=', 'movies.id')
                ->leftJoin('movie_media', function($join) {
                    $join->on('movies.id', '=', 'movie_media.movie_id')
                         ->where('movie_media.media_type', '=', 'poster')
                         ->where('movie_media.is_default', '=', 1);
                })
                ->leftJoin('movie_likes', function($join) use ($userId) {
                    $join->on('movies.id', '=', 'movie_likes.film_id')
                         ->where('movie_likes.user_id', '=', $userId);
                })
                ->leftJoin('watchlists', function($join) use ($userId) {
                    $join->on('movies.id', '=', 'watchlists.film_id')
                         ->where('watchlists.user_id', '=', $userId);
                })
                ->where('ratings.user_id', $userId)
                ->select(
                    'movies.id',
                    'movies.title',
                    'movies.release_year as year',
                    'movie_media.media_path',
                    'ratings.rating',
                    'ratings.created_at as activity_date',
                    DB::raw('CASE WHEN movie_likes.film_id IS NOT NULL THEN 1 ELSE 0 END as is_liked'),
                    DB::raw('CASE WHEN watchlists.film_id IS NOT NULL THEN 1 ELSE 0 END as is_in_watchlist'),
                    DB::raw(\App\Models\Movie::primaryReleaseDateSql() . ' as primary_release_date')
                );
            // Get films that are only liked (not rated)
            $likedOnlyFilms = DB::table('movie_likes')
                ->join('movies', 'movie_likes.film_id', '=', 'movies.id')
                ->leftJoin('movie_media', function($join) {
                    $join->on('movies.id', '=', 'movie_media.movie_id')
                         ->where('movie_media.media_type', '=', 'poster')
                         ->where('movie_media.is_default', '=', 1);
                })
                ->leftJoin('ratings', function($join) use ($userId) {
                    $join->on('movies.id', '=', 'ratings.film_id')
                         ->where('ratings.user_id', '=', $userId);
                })
                ->leftJoin('watchlists', function($join) use ($userId) {
                    $join->on('movies.id', '=', 'watchlists.film_id')
                         ->where('watchlists.user_id', '=', $userId);
                })
                ->where('movie_likes.user_id', $userId)
                ->whereNull('ratings.film_id') // Only get films that DON'T have ratings
                ->select(
                    'movies.id',
                    'movies.title',
                    'movies.release_year as year',
                    'movie_media.media_path',
                    DB::raw('NULL as rating'),
                    'movie_likes.created_at as activity_date',
                    DB::raw('1 as is_liked'),
                    DB::raw('CASE WHEN watchlists.film_id IS NOT NULL THEN 1 ELSE 0 END as is_in_watchlist'),
                    DB::raw(\App\Models\Movie::primaryReleaseDateSql() . ' as primary_release_date')
                );

            // Combine both queries
            $filmsQuery = $ratedFilms->union($likedOnlyFilms)
                ->orderBy('activity_date', 'desc');

            $paginated = $this->paginateList($request, $filmsQuery);
            $films = $paginated ? $paginated['items'] : $filmsQuery->get();

            // Build poster URLs with base URL
            $filmsData = $films->map(function($film) {
                $posterUrl = null;
                if ($film->media_path) {
                    if (!str_starts_with($film->media_path, 'http')) {
                        $posterUrl = "http://10.0.2.2:8000/storage/{$film->media_path}";
                    } else {
                        $posterUrl = $film->media_path;
                    }
                }

                $meta = $this->getMovieFilterMetadata((int)$film->id);
                
                return [
                    'id' => $film->id,
                    'title' => $film->title,
                    'year' => $film->year,
                    'poster_path' => $posterUrl,
                    'rating' => $film->rating,
                    'average_rating' => $meta['average_rating'],
                    'genres' => $meta['genres'],
                    'countries' => $meta['countries'],
                    'languages' => $meta['languages'],
                    'themes' => $meta['themes'],
                    'rated_at' => $film->activity_date,
                    'is_liked' => (bool)$film->is_liked,
                    'is_in_watchlist' => (bool)$film->is_in_watchlist,
                    'primary_release_date' => $film->primary_release_date,
                    'production_houses' => $meta['production_houses'],
                    'duration' => $meta['duration'],
                    'watched_count' => $meta['watched_count'],
                ];
            });

            $payload = [
                'success' => true,
                'data' => $filmsData
            ];
            if ($paginated) {
                $payload['pagination'] = $paginated['pagination'];
            }

            return response()->json($payload);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch films: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user diary entries (logs and reviews)
     */
    public function getDiary($userId, Request $request)
    {
        try {
            $diariesQuery = DB::table('diaries')
                ->join('movies', 'diaries.film_id', '=', 'movies.id')
                ->leftJoin('reviews', function($join) {
                    $join->on('diaries.review_id', '=', 'reviews.id');
                })
                ->leftJoin('ratings', function($join) use ($userId) {
                    $join->on('diaries.film_id', '=', 'ratings.film_id')
                         ->where('ratings.user_id', '=', $userId);
                })
                ->where('diaries.user_id', $userId)
                ->select(
                    'diaries.id as diary_id',
                    'diaries.film_id',
                    'diaries.watched_at',
                    'diaries.note',
                    'diaries.is_rewatched',
                    'diaries.created_at',
                    'movies.id as movie_id',
                    'movies.title',
                    'movies.release_year as year',
                    DB::raw("COALESCE(
                        (SELECT mm.media_path FROM user_change_medias ucm
                         JOIN movie_media mm ON ucm.media_id = mm.id
                         WHERE ucm.user_id = " . (int)$userId . "
                           AND ucm.film_id = diaries.film_id
                           AND ucm.type IN ('logged', 'reviews')
                           AND ucm.media_category = 'poster'
                           AND ucm.diaries_id = diaries.id
                         ORDER BY ucm.updated_at DESC LIMIT 1),
                        movies.default_poster_path
                    ) as poster_path"),
                    'reviews.id as review_id',
                    DB::raw('COALESCE(reviews.rating, diaries.rating, ratings.rating) as rating'),
                    'reviews.content as review_content',
                    DB::raw('COALESCE(reviews.is_liked, diaries.is_liked) as is_liked'),
                    DB::raw("CASE WHEN reviews.content IS NOT NULL THEN 'review' ELSE 'log' END as type")
                )
                ->orderBy('diaries.watched_at', 'desc')
                ->orderBy('diaries.created_at', 'desc');

            $paginated = $this->paginateList($request, $diariesQuery);
            $diaries = $paginated ? $paginated['items'] : $diariesQuery->get();

            // Build poster URLs with base URL
            $diariesData = $diaries->map(function($diary) {
                $posterUrl = null;
                if ($diary->poster_path) {
                    if (!str_starts_with($diary->poster_path, 'http')) {
                        $posterUrl = "http://10.0.2.2:8000/storage/{$diary->poster_path}";
                    } else {
                        $posterUrl = $diary->poster_path;
                    }
                }
                
                return [
                    'diary_id' => $diary->diary_id,
                    'film_id' => $diary->film_id,
                    'movie_id' => $diary->movie_id,
                    'title' => $diary->title,
                    'year' => $diary->year,
                    'poster_path' => $posterUrl,
                    'watched_at' => $diary->watched_at,
                    'note' => $diary->note,
                    'review_id' => $diary->review_id,
                    'rating' => $diary->rating ?? 0,
                    'review_content' => $diary->review_content,
                    'is_liked' => (bool)$diary->is_liked,
                    'is_rewatched' => (bool)$diary->is_rewatched,
                    'type' => $diary->type,  // 'review' or 'log'
                    'created_at' => $diary->created_at
                ];
            });

            $payload = [
                'success' => true,
                'data' => $diariesData
            ];
            if ($paginated) {
                $payload['pagination'] = $paginated['pagination'];
            }

            return response()->json($payload);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch diary: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get watch count (diary count) for specific movie, with entry type and latest IDs
     */
    public function getWatchCount($userId, $movieId)
    {
        try {
            $entries = DB::table('diaries')
                ->where('diaries.user_id', $userId)
                ->where('diaries.film_id', $movieId)
                ->select('diaries.id as diary_id', 'diaries.review_id')
                ->orderBy('diaries.created_at', 'desc')
                ->get();

            $count = $entries->count();
            $rewatchCount = max(0, $count - 1);

            // Latest entry with a review (review_id not null), ordered by most recent first
            $latestReviewEntry = $entries->first(function ($e) {
                return !is_null($e->review_id);
            });
            $latestDiaryEntry = $entries->first();

            $latestReviewId = $latestReviewEntry ? $latestReviewEntry->review_id : null;
            $latestDiaryId  = $latestDiaryEntry  ? $latestDiaryEntry->diary_id   : null;

            if ($count === 0) {
                $entryType = 'none';
            } elseif (!is_null($latestReviewId)) {
                $entryType = 'reviewed';
            } else {
                $entryType = 'logged';
            }

            return response()->json([
                'success' => true,
                'data' => [
                    'watch_count'      => $count,
                    'rewatch_count'    => $rewatchCount,
                    'entry_type'       => $entryType,
                    'latest_review_id' => $latestReviewId,
                    'latest_diary_id'  => $latestDiaryId,
                ]
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch watch count: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user reviews list
     */
    public function getReviews($userId)
    {
        try {
            // Old conversions may still lack the mirrored artwork; repair once per load.
            $this->repairReviewArtwork((int) $userId);

            $reviews = DB::table('reviews')
                ->join('movies', 'reviews.film_id', '=', 'movies.id')
                ->where('reviews.user_id', $userId)
                ->where('reviews.status', 'published')
                ->leftJoin('diaries', function($join) use ($userId) {
                    $join->on('reviews.film_id', '=', 'diaries.film_id')
                         ->on('reviews.id', '=', 'diaries.review_id')
                         ->where('diaries.user_id', '=', $userId);
                })
                ->select(
                    'reviews.id as review_id',
                    'movies.id',
                    'movies.title',
                    'movies.release_year as year',
                    'reviews.rating',
                    'reviews.is_liked',
                    'reviews.watched_at',
                    'reviews.title as review_title',
                    'reviews.content',
                    'reviews.is_spoiler',
                    'reviews.created_at',
                    DB::raw('COALESCE(diaries.is_rewatched, 0) as is_rewatched'),
                    DB::raw('COALESCE(diaries.id, 0) as diary_id'),
                    // Artwork belongs to the diary entry, so accept either context type
                    // (a log that was later turned into a review keeps type 'logged').
                    DB::raw("COALESCE(
                        (SELECT mm.media_path FROM user_change_medias ucm
                         JOIN movie_media mm ON ucm.media_id = mm.id
                         WHERE ucm.user_id = " . (int)$userId . "
                           AND ucm.film_id = reviews.film_id
                           AND ucm.type IN ('reviews', 'logged')
                           AND ucm.media_category = 'poster'
                           AND ucm.diaries_id = diaries.id
                         ORDER BY ucm.updated_at DESC LIMIT 1),
                        (SELECT mm.media_path FROM movie_media mm
                         WHERE mm.movie_id = movies.id
                           AND mm.media_type = 'poster'
                           AND mm.is_default = 1
                         LIMIT 1)
                    ) as poster_path"),
                    DB::raw("(SELECT mm.media_path FROM user_change_medias ucm
                         JOIN movie_media mm ON ucm.media_id = mm.id
                         WHERE ucm.user_id = " . (int)$userId . "
                           AND ucm.film_id = reviews.film_id
                           AND ucm.type IN ('reviews', 'logged')
                           AND ucm.media_category = 'backdrop'
                           AND ucm.diaries_id = diaries.id
                         ORDER BY ucm.updated_at DESC LIMIT 1) as backdrop_path")
                )
                ->orderBy('reviews.created_at', 'desc')
                ->get();

            // Build full poster URLs and cast booleans
            $reviews = $reviews->map(function($review) {
                $review->is_spoiler = (bool)$review->is_spoiler;
                $review->is_liked = (bool)$review->is_liked;
                $review->is_rewatched = (bool)$review->is_rewatched;
                $review->diary_id = (int)$review->diary_id;
                if ($review->poster_path && !str_starts_with($review->poster_path, 'http')) {
                    $review->poster_path = "http://10.0.2.2:8000/storage/{$review->poster_path}";
                }
                if (!empty($review->backdrop_path) && !str_starts_with($review->backdrop_path, 'http')) {
                    $review->backdrop_path = "http://10.0.2.2:8000/storage/{$review->backdrop_path}";
                }
                return $review;
            });

            return response()->json([
                'success' => true,
                'data' => $reviews
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch reviews: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Reviews the user liked (other people's reviews, any film).
     *
     * Backs the Reviews tab on the profile's "Liked" screen. Rows are shaped
     * exactly like GET /users/{id}/reviews so the app can reuse the same item
     * component, and removed/flagged reviews or reviews by banned users never
     * make it into the list.
     */
    public function getLikedReviews(Request $request, $userId)
    {
        try {
            $userId = (int) $userId;
            $perPage = (int) $request->get('per_page', 20);
            $perPage = $perPage > 0 ? min($perPage, 50) : 20;
            $page = max(1, (int) $request->get('page', 1));

            // Artwork belongs to the review author's diary entry, so the media
            // lookups are keyed by reviews.user_id instead of the viewer.
            $base = DB::table('review_likes')
                ->join('reviews', 'review_likes.review_id', '=', 'reviews.id')
                ->join('movies', 'reviews.film_id', '=', 'movies.id')
                ->join('users', 'reviews.user_id', '=', 'users.id')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                // One diary per review: a film rewatched twice has several diary
                // rows, and joining them raw duplicated the review row (and its
                // count). MAX(id) keeps the newest entry, BOOL_OR keeps "rewatched".
                ->leftJoinSub(
                    DB::table('diaries')
                        ->whereNotNull('review_id')
                        ->select(
                            'review_id',
                            'user_id',
                            'film_id',
                            DB::raw('MAX(id) as id'),
                            DB::raw('MAX(is_rewatched) as is_rewatched')
                        )
                        ->groupBy('review_id', 'user_id', 'film_id'),
                    'diaries',
                    function ($join) {
                        $join->on('reviews.film_id', '=', 'diaries.film_id')
                             ->on('reviews.id', '=', 'diaries.review_id')
                             ->on('reviews.user_id', '=', 'diaries.user_id');
                    }
                )
                ->where('review_likes.user_id', $userId)
                ->where('reviews.user_id', '!=', $userId)
                ->where('reviews.status', 'published')
                ->where('users.status', 'active');

            $total = (clone $base)->count();

            $reviews = $base
                ->select(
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
                    'reviews.watched_at',
                    'reviews.title as review_title',
                    'reviews.content',
                    'reviews.is_spoiler',
                    'reviews.created_at',
                    'review_likes.created_at as liked_at',
                    DB::raw('COALESCE(diaries.is_rewatched, 0) as is_rewatched'),
                    DB::raw('COALESCE(diaries.id, 0) as diary_id'),
                    DB::raw("COALESCE(
                        (SELECT mm.media_path FROM user_change_medias ucm
                         JOIN movie_media mm ON ucm.media_id = mm.id
                         WHERE ucm.user_id = reviews.user_id
                           AND ucm.film_id = reviews.film_id
                           AND ucm.type IN ('reviews', 'logged')
                           AND ucm.media_category = 'poster'
                           AND ucm.diaries_id = diaries.id
                         ORDER BY ucm.updated_at DESC LIMIT 1),
                        (SELECT mm.media_path FROM movie_media mm
                         WHERE mm.movie_id = movies.id
                           AND mm.media_type = 'poster'
                           AND mm.is_default = 1
                         LIMIT 1)
                    ) as poster_path"),
                    DB::raw("(SELECT mm.media_path FROM user_change_medias ucm
                         JOIN movie_media mm ON ucm.media_id = mm.id
                         WHERE ucm.user_id = reviews.user_id
                           AND ucm.film_id = reviews.film_id
                           AND ucm.type IN ('reviews', 'logged')
                           AND ucm.media_category = 'backdrop'
                           AND ucm.diaries_id = diaries.id
                         ORDER BY ucm.updated_at DESC LIMIT 1) as backdrop_path")
                )
                ->orderByDesc('review_likes.created_at')
                ->orderByDesc('reviews.id')
                ->offset(($page - 1) * $perPage)
                ->limit($perPage)
                ->get();

            $reviews = $reviews->map(function ($review) {
                $review->is_spoiler = (bool) $review->is_spoiler;
                $review->is_liked = (bool) $review->is_liked;
                $review->is_rewatched = (bool) $review->is_rewatched;
                $review->is_official = (bool) $review->is_official;
                $review->diary_id = (int) $review->diary_id;
                if ($review->poster_path && !str_starts_with($review->poster_path, 'http')) {
                    $review->poster_path = "http://10.0.2.2:8000/storage/{$review->poster_path}";
                }
                if (!empty($review->backdrop_path) && !str_starts_with($review->backdrop_path, 'http')) {
                    $review->backdrop_path = "http://10.0.2.2:8000/storage/{$review->backdrop_path}";
                }
                // Author block: the row shows whose review this is.
                if (!empty($review->profile_photo) && !str_starts_with($review->profile_photo, 'http')) {
                    $review->profile_photo = \App\Support\MediaPath::url($review->profile_photo);
                }
                return $review;
            });

            return response()->json([
                'success' => true,
                'data' => $reviews,
                'pagination' => [
                    'current_page' => $page,
                    'last_page' => max(1, (int) ceil($total / $perPage)),
                    'per_page' => $perPage,
                    'total' => $total,
                ],
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch liked reviews: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Copies the diary entry's chosen artwork (saved under type 'logged') into the 'reviews'
     * context, so a log edited into a review keeps the same poster/backdrop everywhere.
     * Idempotent: an existing 'reviews' row is never duplicated.
     */
    private function copyLoggedMediaToReviewContext(int $userId, int $diaryId, int $filmId): void
    {
        if ($diaryId <= 0) {
            return;
        }

        $sources = DB::table('user_change_medias')
            ->where('user_id', $userId)
            ->where('film_id', $filmId)
            ->where('diaries_id', $diaryId)
            ->whereIn('type', ['logged', 'reviews'])
            ->orderByDesc('updated_at')
            ->get()
            ->groupBy('media_category');

        foreach ($sources as $category => $rows) {
            $alreadyInReviews = DB::table('user_change_medias')
                ->where('user_id', $userId)
                ->where('film_id', $filmId)
                ->where('diaries_id', $diaryId)
                ->where('type', 'reviews')
                ->where('media_category', $category)
                ->exists();

            if ($alreadyInReviews) {
                continue;
            }

            DB::table('user_change_medias')->insert([
                'user_id'        => $userId,
                'film_id'        => $filmId,
                'media_id'       => $rows->first()->media_id,
                'media_category' => $category,
                'type'           => 'reviews',
                'diaries_id'     => $diaryId,
                'favorite_id'    => null,
                'created_at'     => now(),
                'updated_at'     => now(),
            ]);
        }
    }

    /**
     * One-off repair for entries converted before the artwork mirroring existed:
     * every review-linked diary that only has 'logged' media gets a 'reviews' twin.
     */
    private function repairReviewArtwork(int $userId): void
    {
        $rows = DB::table('diaries')
            ->where('user_id', $userId)
            ->whereNotNull('review_id')
            ->get(['id', 'film_id', 'review_id']);

        foreach ($rows as $row) {
            $hasReviewsMedia = DB::table('user_change_medias')
                ->where('user_id', $userId)
                ->where('diaries_id', $row->id)
                ->where('type', 'reviews')
                ->exists();

            if ($hasReviewsMedia) {
                continue;
            }

            $this->copyLoggedMediaToReviewContext($userId, (int) $row->id, (int) $row->film_id);
        }
    }

    /**
     * Get review detail
     */
    public function getReviewDetail($userId, $reviewId)
    {
        try {
            $review = DB::table('reviews')
                ->join('movies', 'reviews.film_id', '=', 'movies.id')
                ->join('users', 'reviews.user_id', '=', 'users.id')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                ->leftJoin('movie_media as poster', function($join) {
                    $join->on('movies.id', '=', 'poster.movie_id')
                         ->where('poster.media_type', '=', 'poster')
                         ->where('poster.is_default', '=', 1);
                })
                ->leftJoin('movie_media as backdrop', function($join) {
                    $join->on('movies.id', '=', 'backdrop.movie_id')
                         ->where('backdrop.media_type', '=', 'backdrop')
                         ->where('backdrop.is_default', '=', 1);
                })
                ->where('reviews.id', $reviewId)
                ->whereIn('reviews.status', ['published', 'flagged'])  // Allow flagged reviews to be viewed
                ->select(
                    'reviews.id as review_id',
                    'reviews.user_id',
                    'reviews.film_id as movie_id',
                    'reviews.rating',
                    'reviews.is_liked as snapshot_is_liked',  // Snapshot for display next to stars
                    'reviews.is_rewatched',  // Whether this review was written during rewatch
                    'reviews.watched_at',
                    'reviews.content as review_text',
                    'reviews.is_spoiler',
                    'reviews.created_at',
                    'movies.id',
                    'movies.title',
                    'movies.release_year as year',
                    'poster.media_path as poster_path',
                    'backdrop.media_path as backdrop_path',
                    'users.username',
                    'user_profiles.display_name',
                    'user_profiles.profile_photo',
                    DB::raw('(SELECT COUNT(*) FROM review_likes WHERE review_likes.review_id = reviews.id) as like_count'),
                    DB::raw("(SELECT COUNT(*) FROM review_comments WHERE review_comments.review_id = reviews.id AND review_comments.status = 'published') as comment_count"),
                    DB::raw('COALESCE((SELECT d.id FROM diaries d WHERE d.review_id = reviews.id AND d.user_id = reviews.user_id ORDER BY d.created_at DESC LIMIT 1), 0) as diary_id')
                )
                ->first();

            if (!$review) {
                return response()->json([
                    'success' => false,
                    'message' => 'Review not found'
                ], 404);
            }

            // Cast snapshot_is_liked, is_rewatched, and is_spoiler to boolean
            $review->snapshot_is_liked = (bool)$review->snapshot_is_liked;
            $review->is_rewatched = (bool)$review->is_rewatched;
            $review->is_spoiler = (bool)$review->is_spoiler;
            $review->diary_id = (int)$review->diary_id;
            
            // Check current user's like status from review_likes table
            $currentUserLiked = DB::table('review_likes')
                ->where('review_id', $reviewId)
                ->where('user_id', $userId)
                ->exists();
            
            $review->is_liked = $currentUserLiked;  // Current like status for like button

            return response()->json([
                'success' => true,
                'data' => $review
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch review detail: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get diary log detail (for entries without review)
     */
    public function getDiaryDetail($userId, $diaryId)
    {
        // Log for debugging
        \Log::info("getDiaryDetail called", [
            'userId' => $userId,
            'diaryId' => $diaryId
        ]);
        
        try {
            $diary = DB::table('diaries')
                ->join('movies', 'diaries.film_id', '=', 'movies.id')
                ->join('users', 'diaries.user_id', '=', 'users.id')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                ->leftJoin('reviews', 'diaries.review_id', '=', 'reviews.id')
                ->leftJoin('ratings', function($join) {
                    $join->on('diaries.film_id', '=', 'ratings.film_id')
                         ->on('diaries.user_id', '=', 'ratings.user_id');
                })
                ->where('diaries.id', $diaryId)
                ->select(
                    'diaries.id as diary_id',
                    DB::raw('COALESCE(diaries.review_id, 0) as review_id'),
                    'diaries.user_id',
                    'diaries.film_id as movie_id',
                    DB::raw('COALESCE(reviews.rating, diaries.rating, ratings.rating) as rating'),
                    'diaries.is_liked as snapshot_is_liked',
                    DB::raw('COALESCE(reviews.is_liked, diaries.is_liked) as is_liked'),
                    DB::raw('COALESCE(reviews.content, NULL) as review_text'),
                    DB::raw('COALESCE(reviews.watched_at, diaries.watched_at) as watched_at'),
                    'diaries.is_rewatched',
                    'diaries.created_at',
                    'movies.id',
                    'movies.title',
                    'movies.release_year as year',
                    'movies.default_poster_path as poster_path',
                    'movies.default_backdrop_path as backdrop_path',
                    'users.username',
                    'user_profiles.display_name',
                    'user_profiles.profile_photo',
                    DB::raw('0 as like_count'),  // Diaries don't have likes, only reviews do
                    DB::raw('0 as comment_count')  // Diaries don't have comments, only reviews do
                )
                ->first();

            if (!$diary) {
                \Log::warning("Diary entry not found", [
                    'userId' => $userId,
                    'diaryId' => $diaryId
                ]);
                return response()->json([
                    'success' => false,
                    'message' => 'Diary entry not found'
                ], 404);
            }

            \Log::info("Diary entry found", ['diary' => $diary]);

            // Build full URLs for images
            $posterUrl = null;
            if ($diary->poster_path) {
                if (!str_starts_with($diary->poster_path, 'http')) {
                    $posterUrl = "http://10.0.2.2:8000/storage/{$diary->poster_path}";
                } else {
                    $posterUrl = $diary->poster_path;
                }
            }

            $backdropUrl = null;
            if ($diary->backdrop_path) {
                if (!str_starts_with($diary->backdrop_path, 'http')) {
                    $backdropUrl = "http://10.0.2.2:8000/storage/{$diary->backdrop_path}";
                } else {
                    $backdropUrl = $diary->backdrop_path;
                }
            }

            $profilePhotoUrl = null;
            if ($diary->profile_photo) {
                if (!str_starts_with($diary->profile_photo, 'http')) {
                    $profilePhotoUrl = "http://10.0.2.2:8000/storage/{$diary->profile_photo}";
                } else {
                    $profilePhotoUrl = $diary->profile_photo;
                }
            }

            // Build response with full URLs
            $response = [
                'diary_id' => $diary->diary_id,
                'review_id' => $diary->review_id ?? 0,
                'user_id' => $diary->user_id,
                'movie_id' => $diary->movie_id,
                'rating' => $diary->rating ?? 0,  // Ensure rating is never null
                'snapshot_is_liked' => (bool)$diary->snapshot_is_liked,
                'is_liked' => (bool)$diary->is_liked,
                'is_rewatched' => (bool)$diary->is_rewatched,
                'review_text' => $diary->review_text,
                'watched_at' => $diary->watched_at,
                'created_at' => $diary->created_at,
                'id' => $diary->id,
                'title' => $diary->title,
                'year' => $diary->year,
                'poster_path' => $posterUrl,
                'backdrop_path' => $backdropUrl,
                'username' => $diary->username,
                'display_name' => $diary->display_name,
                'profile_photo' => $profilePhotoUrl,
                'like_count' => $diary->like_count ?? 0,
                'comment_count' => $diary->comment_count ?? 0
            ];

            return response()->json([
                'success' => true,
                'data' => $response
            ]);
        } catch (\Exception $e) {
            \Log::error("Error in getDiaryDetail", [
                'message' => $e->getMessage(),
                'trace' => $e->getTraceAsString()
            ]);
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch diary detail: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user liked movies
     */
    public function getLikes($userId, Request $request)
    {
        try {
            $likesQuery = DB::table('movie_likes')
                ->join('movies', 'movie_likes.film_id', '=', 'movies.id')
                ->leftJoin('movie_media', function($join) {
                    $join->on('movies.id', '=', 'movie_media.movie_id')
                         ->where('movie_media.media_type', '=', 'poster')
                         ->where('movie_media.is_default', '=', 1);
                })
                ->leftJoin('ratings', function($join) use ($userId) {
                    $join->on('movies.id', '=', 'ratings.film_id')
                         ->where('ratings.user_id', '=', $userId);
                })
                ->where('movie_likes.user_id', $userId)
                ->select(
                    'movies.id',
                    'movies.title',
                    'movies.release_year as year',
                    'movie_media.media_path',
                    'ratings.rating as user_rating',
                    'movie_likes.created_at as liked_at',
                    DB::raw(\App\Models\Movie::primaryReleaseDateSql() . ' as primary_release_date')
                )
                ->orderBy('movie_likes.created_at', 'desc');

            $paginated = $this->paginateList($request, $likesQuery);
            $likes = $paginated ? $paginated['items'] : $likesQuery->get();

            // Build full poster URLs
            $likesData = $likes->map(function($like) {
                $posterUrl = null;
                if ($like->media_path) {
                    if (!str_starts_with($like->media_path, 'http')) {
                        $posterUrl = "http://10.0.2.2:8000/storage/{$like->media_path}";
                    } else {
                        $posterUrl = $like->media_path;
                    }
                }

                $meta = $this->getMovieFilterMetadata((int)$like->id);
                
                return [
                    'id' => $like->id,
                    'title' => $like->title,
                    'year' => $like->year,
                    'poster_path' => $posterUrl,
                    'rating' => $like->user_rating ?? 0,
                    'average_rating' => $meta['average_rating'],
                    'genres' => $meta['genres'],
                    'countries' => $meta['countries'],
                    'languages' => $meta['languages'],
                    'themes' => $meta['themes'],
                    'liked_at' => $like->liked_at,
                    'primary_release_date' => $like->primary_release_date,
                    'production_houses' => $meta['production_houses'],
                    'duration' => $meta['duration'],
                    'watched_count' => $meta['watched_count'],
                ];
            });

            $payload = [
                'success' => true,
                'data' => $likesData
            ];
            if ($paginated) {
                $payload['pagination'] = $paginated['pagination'];
            }

            return response()->json($payload);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch likes: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user watchlist
     */
    public function getWatchlist($userId, Request $request)
    {
        try {
            $watchlistQuery = DB::table('watchlists')
                ->join('movies', 'watchlists.film_id', '=', 'movies.id')
                ->leftJoin('movie_media', function($join) {
                    $join->on('movies.id', '=', 'movie_media.movie_id')
                         ->where('movie_media.media_type', '=', 'poster')
                         ->where('movie_media.is_default', '=', 1);
                })
                ->where('watchlists.user_id', $userId)
                ->select(
                    'movies.id',
                    'movies.title',
                    'movies.release_year as year',
                    'movie_media.media_path',
                    'watchlists.created_at as added_at',
                    DB::raw(\App\Models\Movie::primaryReleaseDateSql() . ' as primary_release_date')
                )
                ->orderBy('watchlists.created_at', 'desc');

            $paginated = $this->paginateList($request, $watchlistQuery);
            $watchlist = $paginated ? $paginated['items'] : $watchlistQuery->get();

            // Build poster URLs with base URL
            $watchlistData = $watchlist->map(function($item) {
                $posterUrl = null;
                if ($item->media_path) {
                    if (!str_starts_with($item->media_path, 'http')) {
                        $posterUrl = "http://10.0.2.2:8000/storage/{$item->media_path}";
                    } else {
                        $posterUrl = $item->media_path;
                    }
                }

                $meta = $this->getMovieFilterMetadata((int)$item->id);
                
                return [
                    'id' => $item->id,
                    'title' => $item->title,
                    'year' => $item->year,
                    'poster_path' => $posterUrl,
                    'rating' => null,
                    'average_rating' => $meta['average_rating'],
                    'genres' => $meta['genres'],
                    'countries' => $meta['countries'],
                    'languages' => $meta['languages'],
                    'themes' => $meta['themes'],
                    'added_at' => $item->added_at,
                    'primary_release_date' => $item->primary_release_date,
                    'production_houses' => $meta['production_houses'],
                    'duration' => $meta['duration'],
                    'watched_count' => $meta['watched_count'],
                ];
            });

            $payload = [
                'success' => true,
                'data' => $watchlistData
            ];
            if ($paginated) {
                $payload['pagination'] = $paginated['pagination'];
            }

            return response()->json($payload);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch watchlist: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user followers
     */
    public function getFollowers($userId, \Illuminate\Http\Request $request)
    {
        try {
            $viewerId = (int) $request->query('viewer_id', 0);

            $followers = DB::table('followers')
                ->join('users', 'followers.follower_id', '=', 'users.id')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                ->where('followers.user_id', $userId)
                ->select(
                    'users.id',
                    'users.username',
                    'user_profiles.display_name',
                    'user_profiles.profile_photo',
                    'user_profiles.bio',
                    'followers.created_at as followed_at'
                )
                ->orderBy('followers.created_at', 'desc')
                ->get();

            // Which of these users the viewer already follows (drives the row button).
            $followedByViewer = $this->followedIds($viewerId, $followers->pluck('id')->all());

            // Build full URLs for profile photos
            $followersWithUrls = $followers->map(function($follower) use ($followedByViewer) {
                $profilePhotoUrl = null;
                if ($follower->profile_photo) {
                    if (!str_starts_with($follower->profile_photo, 'http')) {
                        $profilePhotoUrl = "http://10.0.2.2:8000/storage/{$follower->profile_photo}";
                    } else {
                        $profilePhotoUrl = $follower->profile_photo;
                    }
                }
                
                return [
                    'id' => $follower->id,
                    'username' => $follower->username,
                    'display_name' => $follower->display_name,
                    'profile_photo' => $profilePhotoUrl,
                    'bio' => $follower->bio,
                    'followed_at' => $follower->followed_at,
                    'is_following' => in_array((int) $follower->id, $followedByViewer, true),
                ];
            });

            return response()->json([
                'success' => true,
                'data' => $followersWithUrls
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch followers: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user following
     */
    public function getFollowing($userId, \Illuminate\Http\Request $request)
    {
        try {
            $viewerId = (int) $request->query('viewer_id', 0);

            $following = DB::table('followers')
                ->join('users', 'followers.user_id', '=', 'users.id')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                ->where('followers.follower_id', $userId)
                ->select(
                    'users.id',
                    'users.username',
                    'user_profiles.display_name',
                    'user_profiles.profile_photo',
                    'user_profiles.bio',
                    'followers.created_at as followed_at'
                )
                ->orderBy('followers.created_at', 'desc')
                ->get();

            // Users the *viewer* follows (when viewing someone else's following list).
            $followedByViewer = $this->followedIds($viewerId, $following->pluck('id')->all());

            // Build full URLs for profile photos
            $followingWithUrls = $following->map(function($user) use ($followedByViewer) {
                $profilePhotoUrl = null;
                if ($user->profile_photo) {
                    if (!str_starts_with($user->profile_photo, 'http')) {
                        $profilePhotoUrl = "http://10.0.2.2:8000/storage/{$user->profile_photo}";
                    } else {
                        $profilePhotoUrl = $user->profile_photo;
                    }
                }
                
                return [
                    'id' => $user->id,
                    'username' => $user->username,
                    'display_name' => $user->display_name,
                    'profile_photo' => $profilePhotoUrl,
                    'bio' => $user->bio,
                    'followed_at' => $user->followed_at,
                    'is_following' => in_array((int) $user->id, $followedByViewer, true),
                ];
            });

            return response()->json([
                'success' => true,
                'data' => $followingWithUrls
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch following: ' . $e->getMessage()
            ], 500);
        }
    }

    public function getFriendsRecentActivity($userId)
    {
        try {
            // Get list of users that current user follows
            $followedUserIds = DB::table('followers')
                ->where('follower_id', $userId)
                ->pluck('user_id')
                ->toArray();

            if (empty($followedUserIds)) {
                return response()->json([
                    'success' => true,
                    'data' => []
                ]);
            }

            // Get most recent activity per followed user from diaries
            // This includes both logs (review_id null) and reviews (review_id not null)
            $activities = DB::select("
                SELECT 
                    d.id as activity_id,
                    CASE WHEN r.id IS NOT NULL AND r.content IS NOT NULL THEN 'review' ELSE 'diary' END as activity_type,
                    u.id as user_id,
                    u.username,
                    up.display_name,
                    up.profile_photo,
                    d.film_id as movie_id,
                    m.title,
                    COALESCE(
                        (SELECT mm.media_path FROM user_change_medias ucm
                         JOIN movie_media mm ON ucm.media_id = mm.id
                         WHERE ucm.user_id = d.user_id AND ucm.film_id = d.film_id
                           AND ucm.type IN ('logged', 'reviews') AND ucm.media_category = 'poster'
                           AND ucm.diaries_id = d.id
                         ORDER BY ucm.updated_at DESC LIMIT 1),
                        m.default_poster_path
                    ) as poster_path,
                    m.release_year,
                    COALESCE(r.rating, d.rating, rat.rating) as rating,
                    d.is_rewatched,
                    CASE WHEN r.id IS NOT NULL AND r.content IS NOT NULL THEN true ELSE false END as has_review,
                    COALESCE(r.id, 0) as review_id,
                    d.id as diary_id,
                    EXTRACT(EPOCH FROM d.watched_at)::bigint as timestamp,
                    0 as like_count
                FROM (
                    SELECT 
                        d.*,
                        ROW_NUMBER() OVER (PARTITION BY d.user_id ORDER BY d.watched_at DESC) as rn
                    FROM diaries d
                    WHERE d.user_id IN (" . implode(',', array_map('intval', $followedUserIds)) . ")
                ) d
                INNER JOIN users u ON d.user_id = u.id
                LEFT JOIN user_profiles up ON u.id = up.user_id
                LEFT JOIN movies m ON d.film_id = m.id
                LEFT JOIN reviews r ON d.review_id = r.id AND r.status IN ('published', 'flagged')
                LEFT JOIN ratings rat ON d.film_id = rat.film_id AND d.user_id = rat.user_id
                WHERE d.rn = 1
                ORDER BY timestamp DESC, diary_id DESC
            ");

            // Build full URLs for posters and profile photos
            $activitiesWithUrls = array_map(function($activity) {
                $profilePhotoUrl = null;
                if ($activity->profile_photo) {
                    if (!str_starts_with($activity->profile_photo, 'http')) {
                        $profilePhotoUrl = "http://10.0.2.2:8000/storage/{$activity->profile_photo}";
                    } else {
                        $profilePhotoUrl = $activity->profile_photo;
                    }
                }

                $posterUrl = null;
                if ($activity->poster_path) {
                    if (!str_starts_with($activity->poster_path, 'http')) {
                        $posterUrl = "http://10.0.2.2:8000/storage/{$activity->poster_path}";
                    } else {
                        $posterUrl = $activity->poster_path;
                    }
                }

                return [
                    'id' => (int)$activity->activity_id,
                    'activity_type' => $activity->activity_type,
                    'user' => [
                        'id' => (int)$activity->user_id,
                        'username' => $activity->username,
                        'display_name' => $activity->display_name,
                        'profile_photo' => $profilePhotoUrl
                    ],
                    'movie' => [
                        'id' => (int)$activity->movie_id,
                        'title' => $activity->title,
                        'poster_path' => $posterUrl,
                        'year' => isset($activity->release_year) ? (int)$activity->release_year : null
                    ],
                    'rating' => (float)($activity->rating ?? 0),
                    'is_rewatched' => (bool)$activity->is_rewatched,
                    'has_review' => (bool)$activity->has_review,
                    'review_id' => (int)$activity->review_id,
                    'diary_id' => (int)$activity->diary_id,
                    'timestamp' => (int)$activity->timestamp,
                    'like_count' => (int)$activity->like_count
                ];
            }, $activities);

            return response()->json([
                'success' => true,
                'data' => $activitiesWithUrls
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch friends activity: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get all recent activities from followed users (up to 10 activities per user)
     */
    public function getAllFriendsActivity($userId, Request $request)
    {
        try {
            $perPage = min(max((int) $request->input('per_page', 20), 1), 100);
            $page = max(1, (int) $request->input('page', 1));

            // Get list of users that current user follows
            $followedUserIds = DB::table('followers')
                ->where('follower_id', $userId)
                ->pluck('user_id')
                ->toArray();

            if (empty($followedUserIds)) {
                $payload = [
                    'success' => true,
                    'data' => []
                ];
                if ($request->has('page')) {
                    $payload['pagination'] = [
                        'current_page' => $page,
                        'last_page' => 1,
                        'per_page' => $perPage,
                        'total' => 0
                    ];
                }
                return response()->json($payload);
            }

            // Get up to 10 most recent activities per followed user from diaries
            // This includes both logs (review_id null) and reviews (review_id not null)
            $baseSql = "
                SELECT 
                    d.id as activity_id,
                    CASE WHEN r.id IS NOT NULL AND r.content IS NOT NULL THEN 'review' ELSE 'diary' END as activity_type,
                    u.id as user_id,
                    u.username,
                    up.display_name,
                    up.profile_photo,
                    d.film_id as movie_id,
                    m.title,
                    COALESCE(
                        (SELECT mm.media_path FROM user_change_medias ucm
                         JOIN movie_media mm ON ucm.media_id = mm.id
                         WHERE ucm.user_id = d.user_id AND ucm.film_id = d.film_id
                           AND ucm.type IN ('logged', 'reviews') AND ucm.media_category = 'poster'
                           AND ucm.diaries_id = d.id
                         ORDER BY ucm.updated_at DESC LIMIT 1),
                        m.default_poster_path
                    ) as poster_path,
                    m.release_year,
                    COALESCE(r.rating, d.rating, rat.rating) as rating,
                    d.is_rewatched,
                    CASE WHEN r.id IS NOT NULL AND r.content IS NOT NULL THEN true ELSE false END as has_review,
                    COALESCE(r.id, 0) as review_id,
                    d.id as diary_id,
                    EXTRACT(EPOCH FROM d.watched_at)::bigint as timestamp,
                    0 as like_count
                FROM (
                    SELECT 
                        d.*,
                        ROW_NUMBER() OVER (PARTITION BY d.user_id ORDER BY d.watched_at DESC) as rn
                    FROM diaries d
                    WHERE d.user_id IN (" . implode(',', array_map('intval', $followedUserIds)) . ")
                ) d
                INNER JOIN users u ON d.user_id = u.id
                LEFT JOIN user_profiles up ON u.id = up.user_id
                LEFT JOIN movies m ON d.film_id = m.id
                LEFT JOIN reviews r ON d.review_id = r.id AND r.status IN ('published', 'flagged')
                LEFT JOIN ratings rat ON d.film_id = rat.film_id AND d.user_id = rat.user_id
                WHERE d.rn <= 10
            ";

            if ($request->has('page')) {
                $total = PHP_INT_MAX;
                try {
                    $countRow = DB::selectOne("select count(*) as cnt from ({$baseSql}) as cnt_src");
                    $total = (int) ($countRow->cnt ?? 0);
                } catch (\Throwable $e) {
                    \Log::warning('getAllFriendsActivity count gagal: ' . $e->getMessage());
                }
                $offset = ($page - 1) * $perPage;
                $activities = DB::select($baseSql . " ORDER BY timestamp DESC, diary_id DESC LIMIT {$perPage} OFFSET {$offset}");
                $payloadPagination = [
                    'current_page' => $page,
                    'last_page' => max(1, (int) ceil($total / $perPage)),
                    'per_page' => $perPage,
                    'total' => $total
                ];
            } else {
                $activities = DB::select($baseSql . " ORDER BY timestamp DESC, diary_id DESC");
                $payloadPagination = null;
            }

            // Build full URLs for posters and profile photos
            $activitiesWithUrls = array_map(function($activity) {
                $profilePhotoUrl = null;
                if ($activity->profile_photo) {
                    if (!str_starts_with($activity->profile_photo, 'http')) {
                        $profilePhotoUrl = "http://10.0.2.2:8000/storage/{$activity->profile_photo}";
                    } else {
                        $profilePhotoUrl = $activity->profile_photo;
                    }
                }

                $posterUrl = null;
                if ($activity->poster_path) {
                    if (!str_starts_with($activity->poster_path, 'http')) {
                        $posterUrl = "http://10.0.2.2:8000/storage/{$activity->poster_path}";
                    } else {
                        $posterUrl = $activity->poster_path;
                    }
                }

                return [
                    'id' => (int)$activity->activity_id,
                    'activity_type' => $activity->activity_type,
                    'user' => [
                        'id' => (int)$activity->user_id,
                        'username' => $activity->username,
                        'display_name' => $activity->display_name,
                        'profile_photo' => $profilePhotoUrl
                    ],
                    'movie' => [
                        'id' => (int)$activity->movie_id,
                        'title' => $activity->title,
                        'poster_path' => $posterUrl,
                        'year' => isset($activity->release_year) ? (int)$activity->release_year : null
                    ],
                    'rating' => (float)($activity->rating ?? 0),
                    'is_rewatched' => (bool)$activity->is_rewatched,
                    'has_review' => (bool)$activity->has_review,
                    'review_id' => (int)$activity->review_id,
                    'diary_id' => (int)$activity->diary_id,
                    'timestamp' => (int)$activity->timestamp,
                    'like_count' => (int)$activity->like_count
                ];
            }, $activities);

            $payload = [
                'success' => true,
                'data' => $activitiesWithUrls
            ];
            if ($payloadPagination !== null) {
                $payload['pagination'] = $payloadPagination;
            }

            return response()->json($payload);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch all friends activity: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Save or update user rating for a movie
     */
    public function saveRating(Request $request, $userId, $movieId)
    {
        try {
            \Log::info("Save Rating Request", [
                'userId' => $userId,
                'movieId' => $movieId,
                'body' => $request->all()
            ]);
            
            $rating = $request->input('rating', 0); // Default 0 if only marking as watched
            
            // Validate rating (0-5 scale, 0.5 increments for half-star rating)
            if (!is_numeric($rating) || $rating < 0 || $rating > 5) {
                return response()->json([
                    'success' => false,
                    'message' => 'Rating must be between 0 and 5 stars'
                ], 400);
            }
            if (fmod((float)$rating * 2, 1) != 0) {
                return response()->json([
                    'success' => false,
                    'message' => 'Rating must be in 0.5 increments'
                ], 400);
            }
            $rating = (float)$rating;
            
            // Check if rating already exists
            $existingRating = DB::table('ratings')
                ->where('user_id', $userId)
                ->where('film_id', $movieId)
                ->first();
            
            if ($existingRating) {
                // Update existing rating
                DB::table('ratings')
                    ->where('user_id', $userId)
                    ->where('film_id', $movieId)
                    ->update([
                        'rating' => $rating,
                        'updated_at' => now()
                    ]);
            } else {
                // Create new rating
                DB::table('ratings')->insert([
                    'user_id' => $userId,
                    'film_id' => $movieId,
                    'rating' => $rating,
                    'created_at' => now(),
                    'updated_at' => now()
                ]);
            }
            
            \Log::info("Rating saved successfully", [
                'userId' => $userId,
                'movieId' => $movieId,
                'rating' => $rating
            ]);
            
            return response()->json([
                'success' => true,
                'message' => 'Rating saved successfully',
                'data' => [
                    'rating' => $rating
                ]
            ]);
        } catch (\Exception $e) {
            \Log::error("Failed to save rating", [
                'error' => $e->getMessage(),
                'userId' => $userId,
                'movieId' => $movieId
            ]);
            
            return response()->json([
                'success' => false,
                'message' => 'Failed to save rating: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user rating for a movie
     */
    public function getRating($userId, $movieId)
    {
        try {
            $rating = DB::table('ratings')
                ->where('user_id', $userId)
                ->where('film_id', $movieId)
                ->first(['rating', 'created_at', 'updated_at']);
            
            if ($rating) {
                return response()->json([
                    'success' => true,
                    'data' => [
                        'rating' => $rating->rating,
                        'is_watched' => true,
                        'created_at' => $rating->created_at,
                        'updated_at' => $rating->updated_at
                    ]
                ]);
            } else {
                return response()->json([
                    'success' => true,
                    'data' => [
                        'rating' => null,
                        'is_watched' => false
                    ]
                ]);
            }
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to get rating: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Delete user rating for a movie
     */
    public function deleteRating($userId, $movieId)
    {
        try {
            $deleted = DB::table('ratings')
                ->where('user_id', $userId)
                ->where('film_id', $movieId)
                ->delete();
            
            if ($deleted) {
                return response()->json([
                    'success' => true,
                    'message' => 'Rating deleted successfully'
                ]);
            } else {
                return response()->json([
                    'success' => false,
                    'message' => 'Rating not found'
                ], 404);
            }
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to delete rating: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Toggle like for a movie (like/unlike)
     */
    public function toggleLike($userId, $movieId)
    {
        try {
            // Check if already liked
            $existingLike = DB::table('movie_likes')
                ->where('user_id', $userId)
                ->where('film_id', $movieId)
                ->first();
            
            if ($existingLike) {
                // Unlike - delete the like
                DB::table('movie_likes')
                    ->where('user_id', $userId)
                    ->where('film_id', $movieId)
                    ->delete();
                
                return response()->json([
                    'success' => true,
                    'data' => [
                        'is_liked' => false
                    ],
                    'message' => 'Movie unliked successfully'
                ]);
            } else {
                // Like - insert new like
                DB::table('movie_likes')->insert([
                    'user_id' => $userId,
                    'film_id' => $movieId,
                    'created_at' => now()
                ]);
                
                return response()->json([
                    'success' => true,
                    'data' => [
                        'is_liked' => true
                    ],
                    'message' => 'Movie liked successfully'
                ]);
            }
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to toggle like: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Check if user has liked a movie
     */
    public function checkLike($userId, $movieId)
    {
        try {
            $like = DB::table('movie_likes')
                ->where('user_id', $userId)
                ->where('film_id', $movieId)
                ->first();
            
            return response()->json([
                'success' => true,
                'data' => [
                    'is_liked' => $like !== null
                ]
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to check like status: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Toggle watchlist (add or remove from watchlist)
     */
    public function toggleWatchlist($userId, $movieId)
    {
        try {
            // Check if already in watchlist
            $existingWatchlist = DB::table('watchlists')
                ->where('user_id', $userId)
                ->where('film_id', $movieId)
                ->first();
            
            if ($existingWatchlist) {
                // Remove from watchlist
                DB::table('watchlists')
                    ->where('user_id', $userId)
                    ->where('film_id', $movieId)
                    ->delete();
                
                return response()->json([
                    'success' => true,
                    'data' => [
                        'is_in_watchlist' => false
                    ],
                    'message' => 'Removed from watchlist'
                ]);
            } else {
                // Add to watchlist
                DB::table('watchlists')->insert([
                    'user_id' => $userId,
                    'film_id' => $movieId,
                    'created_at' => now()
                ]);
                
                return response()->json([
                    'success' => true,
                    'data' => [
                        'is_in_watchlist' => true
                    ],
                    'message' => 'Added to watchlist'
                ]);
            }
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to toggle watchlist: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Check if movie is in user's watchlist
     */
    public function checkWatchlist($userId, $movieId)
    {
        try {
            $watchlist = DB::table('watchlists')
                ->where('user_id', $userId)
                ->where('film_id', $movieId)
                ->first();
            
            return response()->json([
                'success' => true,
                'data' => [
                    'is_in_watchlist' => $watchlist !== null
                ]
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to check watchlist status: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Save a review for a movie
     */
    public function saveReview(Request $request, $userId, $movieId)
    {
        try {
            $reviewText = $request->input('review');
            $rating = $request->input('rating', 0);
            $containsSpoilers = $request->input('contains_spoilers', false);
            $watchedAt = $request->input('watched_at', now()->format('Y-m-d'));
            $isRewatch = $request->input('is_rewatch', false); // New parameter to indicate rewatch
            
            // Validate rating (0-5 scale, 0.5 increments for half-star rating)
            if (!is_numeric($rating) || $rating < 0 || $rating > 5) {
                return response()->json([
                    'success' => false,
                    'message' => 'Rating must be between 0 and 5 stars'
                ], 400);
            }
            if (fmod((float)$rating * 2, 1) != 0) {
                return response()->json([
                    'success' => false,
                    'message' => 'Rating must be in 0.5 increments'
                ], 400);
            }
            $rating = (float)$rating;
            
            // Check if user has liked this movie (from movie_likes table)
            $isLiked = DB::table('movie_likes')
                ->where('user_id', $userId)
                ->where('film_id', $movieId)
                ->exists();

            // Optional explicit diary-entry edit (backward compatible).
            // When diary_id is absent/empty/0, the legacy behavior below is untouched.
            $diaryIdRaw = $request->input('diary_id');
            if ($diaryIdRaw !== null && $diaryIdRaw !== '') {
                if (!is_numeric($diaryIdRaw) || (int) $diaryIdRaw < 0) {
                    return response()->json([
                        'success' => false,
                        'message' => 'Invalid diary_id'
                    ], 422);
                }
                $diaryId = (int) $diaryIdRaw;
                if ($diaryId > 0) {
                    return $this->saveReviewForDiaryEntry(
                        (int) $userId,
                        (int) $movieId,
                        $diaryId,
                        $reviewText,
                        $rating,
                        $containsSpoilers,
                        $request->filled('watched_at') ? $watchedAt : null,
                        $isLiked
                    );
                }
            }

            $reviewId = null;
            
            // Handle review creation/update based on review text and rewatch status
            if (!empty($reviewText)) {
                if ($isRewatch) {
                    // REWATCH MODE: Always create NEW review entry
                    // Each rewatch with review text gets its own review entry in reviews table
                    $reviewId = DB::table('reviews')->insertGetId([
                        'user_id' => $userId,
                        'film_id' => $movieId,
                        'content' => $reviewText,
                        'rating' => $rating,
                        'is_spoiler' => $containsSpoilers ? 1 : 0,
                        'is_liked' => $isLiked,
                        'is_rewatched' => 1,  // Mark as rewatch
                        'watched_at' => $watchedAt,
                        'status' => 'published',
                        'created_at' => now(),
                        'updated_at' => now()
                    ]);
                    \Log::info("Created NEW review id: $reviewId for REWATCH (is_rewatched=1)");
                } else {
                    // NOT REWATCH: Check if review exists for edit mode
                    $existingReview = DB::table('reviews')
                        ->where('user_id', $userId)
                        ->where('film_id', $movieId)
                        ->orderBy('created_at', 'desc')
                        ->first();
                    
                    if ($existingReview) {
                        // Edit mode: update most recent review
                        DB::table('reviews')
                            ->where('id', $existingReview->id)
                            ->update([
                                'content' => $reviewText,
                                'rating' => $rating,
                                'is_spoiler' => $containsSpoilers ? 1 : 0,
                                'is_liked' => $isLiked,
                                'watched_at' => $watchedAt,
                                'updated_at' => now()
                            ]);
                        $reviewId = $existingReview->id;
                        \Log::info("Updated existing review id: $reviewId (edit mode)");
                    } else {
                        // First review: create new
                        $reviewId = DB::table('reviews')->insertGetId([
                            'user_id' => $userId,
                            'film_id' => $movieId,
                            'content' => $reviewText,
                            'rating' => $rating,
                            'is_spoiler' => $containsSpoilers ? 1 : 0,
                            'is_liked' => $isLiked,
                            'is_rewatched' => 0,  // First watch
                            'watched_at' => $watchedAt,
                            'status' => 'published',
                            'created_at' => now(),
                            'updated_at' => now()
                        ]);
                        \Log::info("Created FIRST review id: $reviewId (is_rewatched=0)");
                    }
                }
            } else {
                // No review text = this is a LOG entry
                // Do NOT link to any existing review - review_id should stay null
                // Each log is an independent watch entry without review
                $reviewId = null;
                \Log::info("No review text provided - creating LOG entry (review_id=null)");
            }
            
            // Always save to diary (for both review and log)
            // ALWAYS create NEW diary entry for watch/rewatch tracking - never update
            // Each diary entry represents one watch with its own note
            $diaryNote = !empty($reviewText) ? $reviewText : "Watched this film";
            
            $insertData = [
                'user_id' => $userId,
                'film_id' => $movieId,
                'watched_at' => $watchedAt,
                'rating' => $rating,  // Save rating snapshot
                'is_liked' => $isLiked,  // Snapshot of like status
                'note' => $diaryNote,  // Store review/note text here for this specific watch
                'is_rewatched' => $isRewatch ? 1 : 0,  // Mark if this is a rewatch
                'created_at' => now(),
                'updated_at' => now()
            ];
            
            // Link to review if review exists (either created or existing)
            if ($reviewId) {
                $insertData['review_id'] = $reviewId;
            }
            
            // Always insert new diary entry (for rewatch tracking)
            $diaryId = DB::table('diaries')->insertGetId($insertData);
            \Log::info("Created diary entry id=$diaryId for user $userId, film $movieId, is_rewatched: " . ($isRewatch ? 'true' : 'false'));

            // Copy any existing type='films' media the user chose to the new diary context
            $contextType = $reviewId ? 'reviews' : 'logged';
            UserChangeMedia::propagateFilmsToContext((int) $userId, (int) $movieId, $diaryId, $contextType);
            
            $message = $isRewatch 
                ? 'Rewatch logged successfully' 
                : (!empty($reviewText) ? 'Review saved successfully' : 'Log saved successfully');
            
            return response()->json([
                'success' => true,
                'message' => $message,
                'review_id' => $reviewId,
                'diary_id' => $diaryId
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to save: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Edit an existing diary entry explicitly via diary_id.
     * - Empty review text: update that entry in place (no new rows, review_id stays null).
     * - With review text: create the review, link it to THIS entry and refresh the
     *   snapshot columns on the same row. Exactly one diary row, never a new one.
     * - is_rewatched on the entry is preserved from the DB; client is_rewatch is ignored.
     */
    private function saveReviewForDiaryEntry(
        int $userId,
        int $movieId,
        int $diaryId,
        ?string $reviewText,
        float $rating,
        bool $containsSpoilers,
        ?string $watchedAt,
        bool $isLiked
    ) {
        return DB::transaction(function () use ($userId, $movieId, $diaryId, $reviewText, $rating, $containsSpoilers, $watchedAt, $isLiked) {
            $diary = DB::table('diaries')
                ->where('id', $diaryId)
                ->lockForUpdate()
                ->first();

            if (!$diary) {
                return response()->json([
                    'success' => false,
                    'message' => 'Diary entry not found'
                ], 404);
            }
            if ((int) $diary->user_id !== $userId) {
                return response()->json([
                    'success' => false,
                    'message' => 'Diary entry does not belong to this user'
                ], 403);
            }
            if ((int) $diary->film_id !== $movieId) {
                return response()->json([
                    'success' => false,
                    'message' => 'Diary entry does not belong to this movie'
                ], 422);
            }
            if ($diary->review_id !== null) {
                return response()->json([
                    'success' => false,
                    'message' => 'Diary entry already has a review'
                ], 422);
            }

            $now = now();
            $isRewatched = (int) ($diary->is_rewatched ?? 0); // preserved from DB

            $diaryUpdate = [
                'rating' => $rating,
                'is_liked' => $isLiked ? 1 : 0,
                'updated_at' => $now,
            ];
            if ($watchedAt) {
                $diaryUpdate['watched_at'] = $watchedAt;
            }

            if (empty($reviewText)) {
                // No review text: update this entry only, no new diary row.
                DB::table('diaries')->where('id', $diary->id)->update($diaryUpdate);
                \Log::info("Updated diary entry id={$diary->id} in place (diary_id edit, no review text)");

                return response()->json([
                    'success' => true,
                    'message' => 'Log updated successfully',
                    'review_id' => null,
                    'diary_id' => (int) $diary->id,
                ]);
            }

            // Create the review, same shape as a first-watch review insert.
            $reviewId = DB::table('reviews')->insertGetId([
                'user_id' => $userId,
                'film_id' => $movieId,
                'content' => $reviewText,
                'rating' => $rating,
                'is_spoiler' => $containsSpoilers ? 1 : 0,
                'is_liked' => $isLiked ? 1 : 0,
                'is_rewatched' => $isRewatched, // snapshot follows the edited entry
                'watched_at' => $watchedAt ?: $diary->watched_at,
                'status' => 'published',
                'created_at' => $now,
                'updated_at' => $now,
            ]);

            $diaryUpdate['note'] = $reviewText; // same pattern as a diary created with review
            $diaryUpdate['review_id'] = $reviewId;
            DB::table('diaries')->where('id', $diary->id)->update($diaryUpdate);

            // Same side effect as any diary saved with a review (idempotent updateOrCreate).
            // No notification/event exists in saveReview; friend activity and profile
            // counters are derived queries, so a linked review shows up exactly like a
            // brand-new review while the untouched log row never fires a second time.
            UserChangeMedia::propagateFilmsToContext($userId, $movieId, (int) $diary->id, 'reviews');

            \Log::info("Linked review id=$reviewId to diary entry id={$diary->id} (diary_id edit, single entry)");

            return response()->json([
                'success' => true,
                'message' => 'Review saved successfully',
                'review_id' => $reviewId,
                'diary_id' => (int) $diary->id,
            ]);
        });
    }

    public function updateReview(Request $request, $userId, $reviewId)
    {
        try {
            // Check if review exists and belongs to user
            $review = DB::table('reviews')
                ->where('id', $reviewId)
                ->where('user_id', $userId)
                ->first();
            
            if (!$review) {
                return response()->json([
                    'success' => false,
                    'message' => 'Review not found or unauthorized'
                ], 404);
            }
            
            $reviewText = $request->input('review');
            $rating = $request->input('rating', $review->rating);
            $containsSpoilers = $request->input('contains_spoilers', false);
            $watchedAt = $request->input('watched_at');
            
            // Validate rating (0-5 scale, 0.5 increments for half-star rating)
            if (!is_numeric($rating) || $rating < 0 || $rating > 5) {
                return response()->json([
                    'success' => false,
                    'message' => 'Rating must be between 0 and 5 stars'
                ], 400);
            }
            if (fmod((float)$rating * 2, 1) != 0) {
                return response()->json([
                    'success' => false,
                    'message' => 'Rating must be in 0.5 increments'
                ], 400);
            }
            $rating = (float)$rating;
            
            // Check current like status from movie_likes
            $isLiked = DB::table('movie_likes')
                ->where('user_id', $userId)
                ->where('film_id', $review->film_id)
                ->exists();
            
            // Update review
            DB::table('reviews')
                ->where('id', $reviewId)
                ->update([
                    'content' => $reviewText,
                    'rating' => $rating,
                    'is_spoiler' => $containsSpoilers ? 1 : 0,
                    'is_liked' => $isLiked,  // Update snapshot
                    'watched_at' => $watchedAt,
                    'updated_at' => now()
                ]);
            
            // Update diary entry as well
            $diaryUpdateData = [
                'note' => "Review: $reviewText",
                'rating' => $rating,  // Update rating snapshot
                'is_liked' => $isLiked,  // Update snapshot
                'updated_at' => now()
            ];
            
            if ($watchedAt) {
                $diaryUpdateData['watched_at'] = $watchedAt;
            }
            
            // Update ONLY the diary entry linked to this review (never other
            // entries of the same film, e.g. independent log-only rows).
            $diaryIds = DB::table('diaries')
                ->where('user_id', $userId)
                ->where('review_id', $reviewId)
                ->pluck('id')
                ->all();

            DB::table('diaries')
                ->where('user_id', $userId)
                ->where('review_id', $reviewId)
                ->update($diaryUpdateData);

            // A log turned into a review keeps its artwork stored under type 'logged';
            // mirror it into the 'reviews' context so every screen resolves the same media.
            foreach ($diaryIds as $diaryId) {
                $this->copyLoggedMediaToReviewContext((int) $userId, (int) $diaryId, (int) $review->film_id);
            }
            
            return response()->json([
                'success' => true,
                'message' => 'Review updated successfully'
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to update: ' . $e->getMessage()
            ], 500);
        }
    }

    public function deleteReview(Request $request, $userId, $reviewId)
    {
        try {
            // Check if review exists and belongs to user
            $review = DB::table('reviews')
                ->where('id', $reviewId)
                ->where('user_id', $userId)
                ->first();
            
            if (!$review) {
                return response()->json([
                    'success' => false,
                    'message' => 'Review not found or unauthorized'
                ], 404);
            }
            
            // Delete review
            DB::table('reviews')
                ->where('id', $reviewId)
                ->delete();
            
            // Delete diary entry if exists
            DB::table('diaries')
                ->where('user_id', $userId)
                ->where('film_id', $review->film_id)
                ->delete();
            
            return response()->json([
                'success' => true,
                'message' => 'Review deleted successfully'
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to delete: ' . $e->getMessage()
            ], 500);
        }
    }

    public function deleteDiary(Request $request, $userId, $diaryId)
    {
        try {
            // Check if diary exists and belongs to user
            $diary = DB::table('diaries')
                ->where('id', $diaryId)
                ->where('user_id', $userId)
                ->first();
            
            if (!$diary) {
                return response()->json([
                    'success' => false,
                    'message' => 'Diary entry not found or unauthorized'
                ], 404);
            }
            
            // Delete diary entry
            DB::table('diaries')
                ->where('id', $diaryId)
                ->delete();
            
            return response()->json([
                'success' => true,
                'message' => 'Diary entry deleted successfully'
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to delete: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Flag a review as inappropriate
     */
    public function flagReview(Request $request, $userId, $reviewId)
    {
        try {
            // Reason picked in the app's report sheet + optional detail.
            [$reportReason, $reportDetail] = $this->reportPayload($request);

            // Check if review exists
            $review = DB::table('reviews')
                ->where('id', $reviewId)
                ->first();
            
            if (!$review) {
                return response()->json([
                    'success' => false,
                    'message' => 'Review not found'
                ], 404);
            }
            
            // Check if user is not flagging their own review
            if ($review->user_id == $userId) {
                return response()->json([
                    'success' => false,
                    'message' => 'You cannot flag your own review'
                ], 403);
            }
            
            // Update review status to flagged. The reason is only overwritten
            // when this request actually carries one, so an older client (or a
            // second report without reasons) cannot erase the first report.
            $flagData = ['status' => 'flagged'];
            if (\App\Support\ReportColumns::exist('reviews')
                && ($reportReason !== null || $reportDetail !== null)) {
                $flagData['report_reason'] = $reportReason;
                $flagData['report_detail'] = $reportDetail;
            }
            DB::table('reviews')
                ->where('id', $reviewId)
                ->update($flagData);
            
            return response()->json([
                'success' => true,
                'message' => 'Review flagged successfully'
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to flag review: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get comments for a review
     */
    public function getReviewComments($reviewId)
    {
        try {
            // Get all comments for this review (excluding hidden ones)
            $allComments = DB::table('review_comments')
                ->join('users', 'review_comments.user_id', '=', 'users.id')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                ->where('review_comments.review_id', $reviewId)
                ->whereIn('review_comments.status', ['published', 'deleted', 'flagged'])
                ->select(
                    'review_comments.id',
                    'review_comments.review_id',
                    'review_comments.user_id',
                    'review_comments.content',
                    'review_comments.parent_id',
                    'review_comments.status',
                    'review_comments.created_at',
                    'users.username',
                    'user_profiles.display_name',
                    'user_profiles.profile_photo'
                )
                ->orderBy('review_comments.created_at', 'desc')
                ->get();

            // Separate top-level comments and replies
            $topLevelComments = [];
            $repliesByParentId = [];

            foreach ($allComments as $comment) {
                // Replace content with "Comment removed" if deleted
                if ($comment->status === 'deleted') {
                    $comment->content = 'Comment removed';
                }
                
                if ($comment->parent_id === null) {
                    $comment->replies = [];
                    $topLevelComments[] = $comment;
                } else {
                    if (!isset($repliesByParentId[$comment->parent_id])) {
                        $repliesByParentId[$comment->parent_id] = [];
                    }
                    $repliesByParentId[$comment->parent_id][] = $comment;
                }
            }

            // Attach replies to their parent comments
            foreach ($topLevelComments as $comment) {
                if (isset($repliesByParentId[$comment->id])) {
                    $comment->replies = $repliesByParentId[$comment->id];
                }
            }

            return response()->json([
                'success' => true,
                'data' => $topLevelComments
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch comments: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Add a comment to a review
     */
    public function addReviewComment(Request $request, $userId, $reviewId)
    {
        try {
            $commentText = $request->input('comment');
            $parentId = $request->input('parent_id');  // Optional parent_id for replies
            
            if (empty($commentText)) {
                return response()->json([
                    'success' => false,
                    'message' => 'Comment text is required'
                ], 400);
            }
            
            // Insert comment
            $commentId = DB::table('review_comments')->insertGetId([
                'review_id' => $reviewId,
                'user_id' => $userId,
                'content' => $commentText,
                'parent_id' => $parentId,  // Will be null for top-level comments
                'status' => 'published',
                'created_at' => now(),
                'updated_at' => now()
            ]);
            
            // Get the created comment with user info
            $comment = DB::table('review_comments')
                ->join('users', 'review_comments.user_id', '=', 'users.id')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                ->where('review_comments.id', $commentId)
                ->select(
                    'review_comments.id',
                    'review_comments.review_id',
                    'review_comments.user_id',
                    'review_comments.content',
                    'review_comments.created_at',
                    'users.username',
                    'user_profiles.display_name',
                    'user_profiles.profile_photo'
                )
                ->first();
            
            // Create notification
            $review = DB::table('reviews')
                ->join('movies', 'reviews.film_id', '=', 'movies.id')
                ->where('reviews.id', $reviewId)
                ->select('reviews.user_id as review_user_id', 'reviews.film_id', 'movies.title as movie_title')
                ->first();
            
            if ($review) {
                $commenterName = $comment->display_name ?? $comment->username;
                
                if ($parentId) {
                    // This is a reply - notify the parent comment author
                    $parentComment = DB::table('review_comments')
                        ->where('id', $parentId)
                        ->first();
                    
                    // Insert to user_activities for reply
                    DB::table('user_activities')->insert([
                        'user_id' => $userId,
                        'type' => 'reply_comment',
                        'film_id' => $review->film_id,
                        'meta' => json_encode([
                            'review_id' => $reviewId,
                            'parent_comment_id' => $parentId,
                            'comment_id' => $commentId,
                            'parent_comment_owner_id' => $parentComment->user_id ?? null
                        ]),
                        'created_at' => now(),
                        'updated_at' => now()
                    ]);
                    
                    if ($parentComment && $parentComment->user_id != $userId) {
                        NotificationController::createNotification(
                            $parentComment->user_id,
                            $userId,
                            'reply_comment',
                            "{$commenterName} replied to your comment on {$review->movie_title}",
                            $review->film_id,
                            $commentId
                        );
                    }
                } else {
                    // This is a comment on the review - notify the review author
                    
                    // Insert to user_activities for comment
                    DB::table('user_activities')->insert([
                        'user_id' => $userId,
                        'type' => 'comment_review',
                        'film_id' => $review->film_id,
                        'meta' => json_encode([
                            'review_id' => $reviewId,
                            'comment_id' => $commentId,
                            'review_owner_id' => $review->review_user_id
                        ]),
                        'created_at' => now(),
                        'updated_at' => now()
                    ]);
                    
                    if ($review->review_user_id != $userId) {
                        NotificationController::createNotification(
                            $review->review_user_id,
                            $userId,
                            'comment_review',
                            "{$commenterName} commented on your review of {$review->movie_title}",
                            $review->film_id,
                            $commentId
                        );
                    }
                }
            }
            
            return response()->json([
                'success' => true,
                'message' => 'Comment added successfully',
                'data' => $comment
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to add comment: ' . $e->getMessage()
            ], 500);
        }
    }
    
    public function deleteReviewComment($userId, $commentId)
    {
        try {
            // Check if comment exists and belongs to user
            $comment = DB::table('review_comments')
                ->where('id', $commentId)
                ->where('user_id', $userId)
                ->first();
            
            if (!$comment) {
                return response()->json([
                    'success' => false,
                    'message' => 'Comment not found or you do not have permission to delete it'
                ], 404);
            }
            
            // Delete replies first (if this is a parent comment)
            DB::table('review_comments')
                ->where('parent_id', $commentId)
                ->delete();
            
            // Actually delete the comment (hard delete)
            DB::table('review_comments')
                ->where('id', $commentId)
                ->delete();
            
            return response()->json([
                'success' => true,
                'message' => 'Comment deleted successfully'
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to delete comment: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Flag a comment as inappropriate
     */
    public function flagReviewComment(Request $request, $userId, $commentId)
    {
        try {
            // Reason picked in the app's report sheet + optional detail.
            [$reportReason, $reportDetail] = $this->reportPayload($request);

            // Check if comment exists
            $comment = DB::table('review_comments')
                ->where('id', $commentId)
                ->first();
            
            if (!$comment) {
                return response()->json([
                    'success' => false,
                    'message' => 'Comment not found'
                ], 404);
            }
            
            // User cannot flag their own comment
            if ($comment->user_id == $userId) {
                return response()->json([
                    'success' => false,
                    'message' => 'You cannot flag your own comment'
                ], 400);
            }
            
            // Mark comment as flagged and keep the report reason for the admin.
            // An empty reason never erases a reason that is already stored.
            $flagData = ['status' => 'flagged', 'updated_at' => now()];
            if (\App\Support\ReportColumns::exist('review_comments')
                && ($reportReason !== null || $reportDetail !== null)) {
                $flagData['report_reason'] = $reportReason;
                $flagData['report_detail'] = $reportDetail;
            }
            DB::table('review_comments')
                ->where('id', $commentId)
                ->update($flagData);
            
            // Create notification for admin
            // You can implement admin notification logic here
            
            return response()->json([
                'success' => true,
                'message' => 'Comment has been flagged for review'
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to flag comment: ' . $e->getMessage()
            ], 500);
        }
    }
    
    public function followUser($userId, $targetUserId)
    {
        try {
            // Check if already following
            $existing = DB::table('followers')
                ->where('user_id', $targetUserId)
                ->where('follower_id', $userId)
                ->first();
            
            if ($existing) {
                return response()->json([
                    'success' => false,
                    'message' => 'Already following this user'
                ], 400);
            }
            
            // Insert follow relationship
            // user_id = target being followed, follower_id = current user doing the follow
            DB::table('followers')->insert([
                'user_id' => $targetUserId,
                'follower_id' => $userId,
                'created_at' => now(),
                'updated_at' => now()
            ]);
            
            // Insert to user_activities
            DB::table('user_activities')->insert([
                'user_id' => $userId,
                'type' => 'follow',
                'film_id' => null,
                'meta' => json_encode([
                    'followed_user_id' => $targetUserId
                ]),
                'created_at' => now(),
                'updated_at' => now()
            ]);
            
            // Create notification
            $followerName = DB::table('user_profiles')
                ->join('users', 'user_profiles.user_id', '=', 'users.id')
                ->where('user_profiles.user_id', $userId)
                ->value('user_profiles.display_name') ?? DB::table('users')->where('id', $userId)->value('username');
            
            NotificationController::createNotification(
                $targetUserId,
                $userId,
                'follow',
                "{$followerName} followed you"
            );
            
            return response()->json([
                'success' => true,
                'message' => 'Successfully followed user'
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to follow user: ' . $e->getMessage()
            ], 500);
        }
    }
    
    public function unfollowUser($userId, $targetUserId)
    {
        try {
            $deleted = DB::table('followers')
                ->where('user_id', $targetUserId)
                ->where('follower_id', $userId)
                ->delete();
            
            if ($deleted) {
                return response()->json([
                    'success' => true,
                    'message' => 'Successfully unfollowed user'
                ]);
            } else {
                return response()->json([
                    'success' => false,
                    'message' => 'Not following this user'
                ], 400);
            }
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to unfollow user: ' . $e->getMessage()
            ], 500);
        }
    }
    
    public function isFollowing($userId, $targetUserId)
    {
        try {
            \Log::info("=== isFollowing API Called ===", [
                'currentUserId' => $userId,
                'targetUserId' => $targetUserId
            ]);
            
            $isFollowing = DB::table('followers')
                ->where('user_id', $targetUserId)
                ->where('follower_id', $userId)
                ->exists();
            
            \Log::info("isFollowing result", [
                'isFollowing' => $isFollowing,
                'query' => "user_id=$targetUserId AND follower_id=$userId"
            ]);
            
            return response()->json([
                'success' => true,
                'data' => [
                    'isFollowing' => $isFollowing
                ]
            ]);
        } catch (\Exception $e) {
            \Log::error("isFollowing error", [
                'error' => $e->getMessage()
            ]);
            return response()->json([
                'success' => false,
                'message' => 'Failed to check follow status: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Toggle review like (like or unlike a review)
     */
    public function toggleReviewLike($userId, $reviewId)
    {
        try {
            // Check if already liked
            $existingLike = DB::table('review_likes')
                ->where('user_id', $userId)
                ->where('review_id', $reviewId)
                ->first();
            
            if ($existingLike) {
                // Unlike - remove from review_likes
                DB::table('review_likes')
                    ->where('user_id', $userId)
                    ->where('review_id', $reviewId)
                    ->delete();
                
                // Get updated like count
                $likeCount = DB::table('review_likes')
                    ->where('review_id', $reviewId)
                    ->count();
                
                return response()->json([
                    'success' => true,
                    'data' => [
                        'is_liked' => false,
                        'like_count' => $likeCount
                    ]
                ]);
            } else {
                // Like - add to review_likes
                DB::table('review_likes')->insert([
                    'user_id' => $userId,
                    'review_id' => $reviewId,
                    'created_at' => now(),
                    'updated_at' => now()
                ]);
                
                // Get updated like count
                $likeCount = DB::table('review_likes')
                    ->where('review_id', $reviewId)
                    ->count();
                
                // Create notification
                $review = DB::table('reviews')
                    ->join('movies', 'reviews.film_id', '=', 'movies.id')
                    ->where('reviews.id', $reviewId)
                    ->select('reviews.user_id as review_user_id', 'reviews.rating', 'reviews.film_id', 'movies.title as movie_title')
                    ->first();
                
                if ($review) {
                    // Insert to user_activities
                    DB::table('user_activities')->insert([
                        'user_id' => $userId,
                        'type' => 'like_review',
                        'film_id' => $review->film_id,
                        'meta' => json_encode([
                            'review_id' => $reviewId,
                            'review_owner_id' => $review->review_user_id
                        ]),
                        'created_at' => now(),
                        'updated_at' => now()
                    ]);
                    
                    if ($review->review_user_id != $userId) {
                        $likerName = DB::table('user_profiles')
                            ->join('users', 'user_profiles.user_id', '=', 'users.id')
                            ->where('user_profiles.user_id', $userId)
                            ->value('user_profiles.display_name') ?? DB::table('users')->where('id', $userId)->value('username');
                        
                        NotificationController::createNotification(
                            $review->review_user_id,
                            $userId,
                            'like_review',
                            "{$likerName} liked your review of {$review->movie_title}",
                            $review->film_id,
                            $reviewId
                        );
                    }
                }
                
                return response()->json([
                    'success' => true,
                    'data' => [
                        'is_liked' => true,
                        'like_count' => $likeCount
                    ]
                ]);
            }
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to toggle review like: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Check if user has liked a review
     */
    public function checkReviewLike($userId, $reviewId)
    {
        try {
            $like = DB::table('review_likes')
                ->where('user_id', $userId)
                ->where('review_id', $reviewId)
                ->first();
            
            $likeCount = DB::table('review_likes')
                ->where('review_id', $reviewId)
                ->count();
            
            return response()->json([
                'success' => true,
                'data' => [
                    'is_liked' => $like !== null,
                    'like_count' => $likeCount
                ]
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to check review like status: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Get reviews that user has liked for a specific movie
     */
    public function getLikedReviewsForMovie($userId, $movieId)
    {
        try {
            $likedReviews = DB::table('review_likes')
                ->join('reviews', 'review_likes.review_id', '=', 'reviews.id')
                ->join('users', 'reviews.user_id', '=', 'users.id')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                ->where('review_likes.user_id', $userId)
                ->where('reviews.film_id', $movieId)
                ->where('reviews.user_id', '!=', $userId) // Exclude own reviews
                ->select(
                    'reviews.id as review_id',
                    'reviews.user_id',
                    'users.username',
                    'user_profiles.display_name',
                    'user_profiles.profile_photo',
                    'reviews.rating'
                )
                ->get();
            
            // Transform profile photo URLs
            $likedReviews = $likedReviews->map(function($review) {
                if ($review->profile_photo) {
                    $review->profile_photo = \App\Support\MediaPath::url($review->profile_photo);
                }
                return $review;
            });
            
            return response()->json([
                'success' => true,
                'data' => $likedReviews
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to get liked reviews: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Check if user has rewatch for a specific film (2+ diary entries)
     */
    public function hasRewatch($userId, $filmId)
    {
        try {
            $diaryCount = DB::table('diaries')
                ->where('user_id', $userId)
                ->where('film_id', $filmId)
                ->count();

            return response()->json([
                'success' => true,
                'data' => [
                    'has_rewatch' => $diaryCount >= 2,
                    'diary_count' => $diaryCount
                ]
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to check rewatch: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user's activity (diary + reviews) for a specific film
     */
    public function getUserFilmActivity($userId, $filmId)
    {
        try {
            // Get movie info
            $movie = DB::table('movies')
                ->leftJoin('movie_media', function($join) {
                    $join->on('movies.id', '=', 'movie_media.movie_id')
                         ->where('movie_media.media_type', '=', 'poster')
                         ->where('movie_media.is_default', '=', 1);
                })
                ->where('movies.id', $filmId)
                ->select(
                    'movies.id',
                    'movies.title',
                    'movies.release_year as year',
                    'movie_media.media_path as poster_path'
                )
                ->first();

            if (!$movie) {
                return response()->json([
                    'success' => false,
                    'message' => 'Movie not found'
                ], 404);
            }

            // Build poster URL
            $posterUrl = null;
            if ($movie->poster_path) {
                if (!str_starts_with($movie->poster_path, 'http')) {
                    $posterUrl = "http://10.0.2.2:8000/storage/{$movie->poster_path}";
                } else {
                    $posterUrl = $movie->poster_path;
                }
            }

            // Get user info
            $user = DB::table('users')
                ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
                ->where('users.id', $userId)
                ->select(
                    'users.id',
                    'users.username',
                    'user_profiles.display_name'
                )
                ->first();

            if (!$user) {
                return response()->json([
                    'success' => false,
                    'message' => 'User not found'
                ], 404);
            }

            $displayName = $user->display_name ?: $user->username;

            // Get all diary entries for this film
            $diaries = DB::table('diaries')
                ->join('movies', 'diaries.film_id', '=', 'movies.id')
                ->leftJoin('reviews', function($join) {
                    $join->on('diaries.review_id', '=', 'reviews.id');
                })
                ->leftJoin('ratings', function($join) use ($userId) {
                    $join->on('diaries.film_id', '=', 'ratings.film_id')
                         ->where('ratings.user_id', '=', $userId);
                })
                ->where('diaries.user_id', $userId)
                ->where('diaries.film_id', $filmId)
                ->select(
                    'diaries.id as diary_id',
                    'diaries.film_id',
                    'diaries.watched_at',
                    'diaries.note',
                    'diaries.is_rewatched',
                    'diaries.created_at',
                    'reviews.id as review_id',
                    DB::raw('COALESCE(reviews.rating, diaries.rating, ratings.rating) as rating'),
                    'reviews.content as review_content',
                    DB::raw('COALESCE(reviews.is_liked, diaries.is_liked) as is_liked'),
                    DB::raw("CASE WHEN reviews.content IS NOT NULL THEN 'review' ELSE 'log' END as type"),
                    DB::raw("COALESCE(
                        (SELECT mm.media_path FROM user_change_medias ucm
                         JOIN movie_media mm ON ucm.media_id = mm.id
                         WHERE ucm.user_id = " . (int)$userId . "
                           AND ucm.film_id = diaries.film_id
                           AND ucm.type IN ('logged', 'reviews')
                           AND ucm.media_category = 'poster'
                           AND ucm.diaries_id = diaries.id
                         ORDER BY ucm.updated_at DESC LIMIT 1),
                        movies.default_poster_path
                    ) as diary_poster_path")
                )
                ->orderBy('diaries.watched_at', 'desc')
                ->orderBy('diaries.created_at', 'desc')
                ->get();

            $diariesData = $diaries->map(function($diary) use ($movie) {
                $rawPath = $diary->diary_poster_path;
                $diaryPosterUrl = null;
                if ($rawPath) {
                    if (!str_starts_with($rawPath, 'http')) {
                        $diaryPosterUrl = "http://10.0.2.2:8000/storage/{$rawPath}";
                    } else {
                        $diaryPosterUrl = $rawPath;
                    }
                }
                return [
                    'diary_id' => $diary->diary_id,
                    'film_id' => $diary->film_id,
                    'movie_id' => $movie->id,
                    'title' => $movie->title,
                    'year' => $movie->year,
                    'poster_path' => $diaryPosterUrl,
                    'watched_at' => $diary->watched_at,
                    'note' => $diary->note,
                    'review_id' => $diary->review_id,
                    'rating' => $diary->rating ?? 0,
                    'review_content' => $diary->review_content,
                    'is_liked' => (bool)$diary->is_liked,
                    'is_rewatched' => (bool)$diary->is_rewatched,
                    'type' => $diary->type,
                    'created_at' => $diary->created_at
                ];
            });

            // Get all reviews for this film
            $reviews = DB::table('reviews')
                ->where('reviews.user_id', $userId)
                ->where('reviews.film_id', $filmId)
                ->where('reviews.status', 'published')
                ->select(
                    'reviews.id as review_id',
                    'reviews.film_id',
                    'reviews.rating',
                    'reviews.is_liked',
                    'reviews.watched_at',
                    'reviews.title as review_title',
                    'reviews.content',
                    'reviews.is_spoiler',
                    'reviews.created_at',
                    'reviews.updated_at',
                    // The diary entry that owns this review (most recent one)
                    DB::raw("(SELECT d.id FROM diaries d
                              WHERE d.review_id = reviews.id
                                AND d.user_id = " . (int)$userId . "
                              ORDER BY d.created_at DESC LIMIT 1) as diary_id"),
                    // Per-review custom poster: reviews context only (no type=films fallback).
                    // Media is inherited at diary-save time via propagateFilmsToContext.
                    DB::raw("(SELECT mm.media_path FROM user_change_medias ucm
                         JOIN movie_media mm ON ucm.media_id = mm.id
                         WHERE ucm.user_id = " . (int)$userId . "
                           AND ucm.film_id = reviews.film_id
                           AND ucm.type = 'reviews'
                           AND ucm.media_category = 'poster'
                           AND ucm.diaries_id = (
                               SELECT d.id FROM diaries d
                               WHERE d.review_id = reviews.id
                                 AND d.user_id = " . (int)$userId . "
                               ORDER BY d.created_at DESC LIMIT 1
                           )
                         ORDER BY ucm.updated_at DESC LIMIT 1) as custom_poster_path")
                )
                ->orderBy('reviews.created_at', 'desc')
                ->get();

            $reviewsData = $reviews->map(function($review) use ($movie, $posterUrl) {
                // Use custom poster if available, fall back to movie default
                $rawCustom = $review->custom_poster_path;
                $finalPoster = $posterUrl;
                if ($rawCustom) {
                    if (!str_starts_with($rawCustom, 'http')) {
                        $finalPoster = "http://10.0.2.2:8000/storage/{$rawCustom}";
                    } else {
                        $finalPoster = $rawCustom;
                    }
                }
                return [
                    'review_id' => $review->review_id,
                    'film_id' => $review->film_id,
                    'movie_id' => $movie->id,
                    'title' => $movie->title,
                    'year' => $movie->year,
                    'poster_path' => $finalPoster,
                    'rating' => $review->rating ?? 0,
                    'is_liked' => (bool)$review->is_liked,
                    'watched_at' => $review->watched_at,
                    'review_title' => $review->review_title,
                    'content' => $review->content,
                    'is_spoiler' => (bool)$review->is_spoiler,
                    'created_at' => $review->created_at,
                    'updated_at' => $review->updated_at,
                    'diary_id' => $review->diary_id,
                ];
            });

            return response()->json([
                'success' => true,
                'data' => [
                    'movie' => [
                        'id' => $movie->id,
                        'title' => $movie->title,
                        'year' => $movie->year,
                        'poster_path' => $posterUrl
                    ],
                    'user' => [
                        'id' => $user->id,
                        'username' => $user->username,
                        'display_name' => $displayName
                    ],
                    'diaries' => $diariesData,
                    'reviews' => $reviewsData,
                    'diary_count' => $diariesData->count(),
                    'review_count' => $reviewsData->count()
                ]
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch user film activity: ' . $e->getMessage()
            ], 500);
        }
    }
}

