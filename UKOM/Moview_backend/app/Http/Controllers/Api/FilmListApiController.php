<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Api\V1\NotificationController;
use App\Http\Controllers\Controller;
use App\Models\FilmList;
use App\Models\FilmListComment;
use App\Models\FilmListItem;
use App\Models\FilmListLike;
use App\Models\Movie;
use App\Models\MovieMedia;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Validation\ValidationException;

/**
 * Film lists (Letterboxd-style).
 *
 * Ownership is enforced on writes, visibility on reads.
 * Artwork resolution per film: list-item custom media (movie_media id) →
 * the viewer's own 'films' preference → the film's default artwork.
 */
class FilmListApiController extends Controller
{
    private const MAX_BACKDROP_MOVIES = 8;

    /** How many lists one user can pin to their profile. */
    public const MAX_PINNED_LISTS = 2;

    /** Everything the item payload needs, eager-loaded in one go. */
    private const ITEM_MOVIE_RELATIONS = [
        'items.movie.genres',
        'items.movie.movieThemes.theme',
        'items.movie.movieCountries.country',
        'items.movie.movieLanguages.language',
        'items.movie.movieProductionHouses.productionHouse',
    ];

    // ------------------------------------------------------------------
    // Collections
    // ------------------------------------------------------------------

    /** GET /users/{userId}/lists?viewer_id=&movie_id= */
    public function index(Request $request, $userId)
    {
        $viewerId = (int) $request->get('viewer_id', 0);
        $movieId = (int) $request->get('movie_id', 0);

        $lists = FilmList::withCount('items')
            ->with('user.userProfile')
            ->where('user_id', (int) $userId)
            ->when((int) $userId !== $viewerId, fn ($query) => $query
                ->where('visibility', FilmList::VISIBILITY_PUBLIC))
            ->orderByDesc('updated_at')
            ->get();

        $covers = $this->coverLookup($lists->pluck('id')->all(), $viewerId);

        // Optional "Add to List" scope: which lists already hold this film.
        $listIdsWithMovie = $movieId > 0
            ? FilmListItem::whereIn('film_list_id', $lists->pluck('id')->all())
                ->where('movie_id', $movieId)
                ->pluck('film_list_id')
                ->map(fn ($id) => (int) $id)
                ->all()
            : [];

        return response()->json([
            'success' => true,
            'data' => $lists->map(function (FilmList $list) use ($covers, $listIdsWithMovie) {
                $payload = $this->formatList($list, $covers);
                $payload['contains_movie'] = in_array((int) $list->id, $listIdsWithMovie, true);

                return $payload;
            }),
        ]);
    }

    /**
     * GET /movies/{movieId}/lists?viewer_id=&scope=all|friends|own|liked|official&sort=latest|earliest|popular
     *
     * Lists that contain the film. Private lists only show up for their owner.
     * Scope picks the source: everyone, followed users, the viewer's own lists,
     * or lists the viewer liked (other users' lists only).
     * Sort: latest / earliest by updated_at, popular by like count.
     */
    public function listsForMovie(Request $request, $movieId)
    {
        $viewerId = (int) $request->get('viewer_id', 0);
        $scope = $request->get('scope', 'all');
        if (!in_array($scope, ['all', 'friends', 'own', 'liked', 'official'], true)) {
            $scope = 'all';
        }
        $sort = $request->get('sort', 'latest');

        $query = FilmList::withCount('items')
            ->withCount('likes as like_count')
            ->with('user.userProfile')
            ->whereIn('id', FilmListItem::where('movie_id', (int) $movieId)->select('film_list_id'))
            // Public for everyone; private only for its owner.
            ->where(function ($q) use ($viewerId) {
                $q->where('visibility', FilmList::VISIBILITY_PUBLIC)
                    ->orWhere('user_id', $viewerId);
            });

        switch ($scope) {
            case 'friends':
                $followedIds = DB::table('followers')
                    ->where('follower_id', $viewerId)
                    ->pluck('user_id')
                    ->map(fn ($id) => (int) $id)
                    ->all();

                $query->whereIn('user_id', $followedIds)
                    ->where('visibility', FilmList::VISIBILITY_PUBLIC);
                break;
            case 'own':
                // Own lists, private ones included.
                if ($viewerId > 0) {
                    $query->where('user_id', $viewerId);
                } else {
                    $query->whereRaw('1 = 0');
                }
                break;
            case 'liked':
                // Public lists from other users that the viewer liked.
                if ($viewerId > 0) {
                    $query->where('user_id', '!=', $viewerId)
                        ->where('visibility', FilmList::VISIBILITY_PUBLIC)
                        ->whereExists(function ($sub) use ($viewerId) {
                            $sub->select(DB::raw(1))
                                ->from('film_list_likes')
                                ->whereColumn('film_list_likes.film_list_id', 'film_lists.id')
                                ->where('film_list_likes.user_id', $viewerId);
                        });
                } else {
                    $query->whereRaw('1 = 0');
                }
                break;
            case 'official':
                // Public lists owned by accounts flagged as official.
                $query->where('visibility', FilmList::VISIBILITY_PUBLIC)
                    ->whereIn('user_id', function ($sub) {
                        $sub->select('id')->from('users')->where('is_official', true);
                    });
                break;
            default:
                // 'all': every visible list holding the film.
                break;
        }

        switch ($sort) {
            case 'earliest':
                $query->orderBy('updated_at');
                break;
            case 'popular':
                $query->orderByDesc('like_count')->orderByDesc('updated_at');
                break;
            default:
                $query->orderByDesc('updated_at');
                break;
        }

        $lists = $query->get();
        $covers = $this->coverLookup($lists->pluck('id')->all(), $viewerId);

        return response()->json([
            'success' => true,
            // Total for the Film Detail card ("LISTS <count>").
            'total' => $lists->count(),
            'data' => $lists->map(fn (FilmList $list) => $this->formatList($list, $covers)),
        ]);
    }

    /**
     * GET /home/lists?user_id=&limit= - the three Home > List sections.
     *
     * No pagination (10 rows per section at most). Every section only returns
     * public lists from active owners, and a list is only listed once: when it
     * qualifies for more than one section it stays in the first one (the same
     * order the app shows them).
     *
     *   popular_this_week    most likes received in the last 7 days (>= 1)
     *   new_from_friends     newest lists by the users the viewer follows
     *   popular_with_friends most likes from followed users (>= 1, never own)
     */
    public function homeListSections(Request $request)
    {
        $viewerId = (int) $request->get('user_id', 0);
        $limit = min(10, max(1, (int) $request->get('limit', 10)));
        $since = now()->subDays(7)->toDateTimeString();

        $followedIds = $viewerId > 0
            ? DB::table('followers')
                ->where('follower_id', $viewerId)
                ->pluck('user_id')
                ->map(fn ($id) => (int) $id)
                ->all()
            : [];

        // Same row shape as the film's Lists screen / Profile > Liked > Lists.
        $baseQuery = fn () => FilmList::query()
            ->select('film_lists.*')
            ->withCount('items')
            ->withCount('likes as like_count')
            ->with('user.userProfile')
            ->where('visibility', FilmList::VISIBILITY_PUBLIC)
            // A banned owner's lists disappear from every surface.
            ->whereHas('user', fn ($q) => $q->where('status', 'active'));

        $weeklyLikes = '(SELECT COUNT(*) FROM film_list_likes fll'
            . ' WHERE fll.film_list_id = film_lists.id AND fll.created_at >= ?)';

        $popular = $baseQuery()
            ->whereExists(function ($sub) use ($since) {
                $sub->select(DB::raw(1))
                    ->from('film_list_likes')
                    ->whereColumn('film_list_likes.film_list_id', 'film_lists.id')
                    ->where('film_list_likes.created_at', '>=', $since);
            })
            ->orderByRaw("$weeklyLikes DESC", [$since])
            ->orderByDesc('film_lists.id')
            ->limit($limit)
            ->get();

        $newFromFriends = empty($followedIds) ? collect() : $baseQuery()
            ->whereIn('user_id', $followedIds)
            ->where('user_id', '!=', $viewerId)
            ->orderByDesc('film_lists.created_at')
            ->orderByDesc('film_lists.id')
            ->limit($limit)
            ->get();

        $popularWithFriends = empty($followedIds) ? collect() : $baseQuery()
            ->where('user_id', '!=', $viewerId)
            ->whereExists(function ($sub) use ($followedIds) {
                $sub->select(DB::raw(1))
                    ->from('film_list_likes')
                    ->whereColumn('film_list_likes.film_list_id', 'film_lists.id')
                    ->whereIn('film_list_likes.user_id', $followedIds);
            })
            ->orderByRaw(
                '(SELECT COUNT(*) FROM film_list_likes fll WHERE fll.film_list_id = film_lists.id'
                . ' AND fll.user_id IN (' . implode(',', $followedIds) . ')) DESC'
            )
            ->orderByDesc('film_lists.id')
            ->limit($limit)
            ->get();

        // One list per tab: first section wins, the rest skip it.
        $seen = [];
        $dedupe = function ($lists) use (&$seen) {
            return $lists->reject(function (FilmList $list) use (&$seen) {
                if (isset($seen[$list->id])) {
                    return true;
                }

                $seen[$list->id] = true;

                return false;
            })->values();
        };

        $popular = $dedupe($popular);
        $newFromFriends = $dedupe($newFromFriends);
        $popularWithFriends = $dedupe($popularWithFriends);

        $covers = $this->coverLookup(
            $popular->pluck('id')
                ->merge($newFromFriends->pluck('id'))
                ->merge($popularWithFriends->pluck('id'))
                ->all(),
            $viewerId
        );

        return response()->json([
            'success' => true,
            'data' => [
                'popular_this_week' => $popular->map(fn (FilmList $list) => $this->formatList($list, $covers))->values(),
                'new_from_friends' => $newFromFriends->map(fn (FilmList $list) => $this->formatList($list, $covers))->values(),
                'popular_with_friends' => $popularWithFriends->map(fn (FilmList $list) => $this->formatList($list, $covers))->values(),
            ],
        ]);
    }

    /**
     * GET /users/{userId}/liked-lists - lists the user liked, newest like first.
     *
     * Same row shape as listsForMovie() so the app reuses the list row from the
     * film's Lists screen. Only public lists from active (not banned) owners are
     * returned, and a list the user owns is never in here (own likes are refused).
     */
    public function likedLists(Request $request, $userId)
    {
        $viewerId = (int) $userId;
        $perPage = (int) $request->get('per_page', 20);
        $perPage = $perPage > 0 ? min($perPage, 50) : 20;
        $page = max(1, (int) $request->get('page', 1));

        if ($viewerId <= 0) {
            return response()->json([
                'success' => true,
                'data' => [],
                'pagination' => [
                    'current_page' => 1,
                    'last_page' => 1,
                    'per_page' => $perPage,
                    'total' => 0,
                ],
            ]);
        }

        // Order by the moment the like happened, exactly like the Liked tab.
        $likedAt = DB::table('film_list_likes')
            ->select('created_at')
            ->whereColumn('film_list_likes.film_list_id', 'film_lists.id')
            ->where('film_list_likes.user_id', $viewerId)
            ->limit(1);

        $lists = FilmList::query()
            // Columns first: withCount() appends its count subqueries via addSelect,
            // so a later select('film_lists.*') would drop them.
            ->select('film_lists.*')
            ->withCount('items')
            ->withCount('likes as like_count')
            ->with('user.userProfile')
            ->where('visibility', FilmList::VISIBILITY_PUBLIC)
            ->where('user_id', '!=', $viewerId)
            ->whereExists(function ($sub) use ($viewerId) {
                $sub->select(DB::raw(1))
                    ->from('film_list_likes')
                    ->whereColumn('film_list_likes.film_list_id', 'film_lists.id')
                    ->where('film_list_likes.user_id', $viewerId);
            })
            // A banned owner's lists disappear from every surface.
            ->whereHas('user', fn ($q) => $q->where('status', 'active'))
            ->selectSub($likedAt, 'liked_at')
            ->orderByDesc('liked_at')
            ->orderByDesc('film_lists.id')
            ->paginate($perPage, ['*'], 'page', $page);

        $covers = $this->coverLookup($lists->pluck('id')->all(), $viewerId);

        return response()->json([
            'success' => true,
            'data' => $lists->getCollection()
                ->map(fn (FilmList $list) => $this->formatList($list, $covers))
                ->values(),
            'pagination' => [
                'current_page' => $lists->currentPage(),
                'last_page' => $lists->lastPage(),
                'per_page' => $lists->perPage(),
                'total' => $lists->total(),
            ],
        ]);
    }

    /** POST /users/{userId}/lists/{listId}/like - toggle the viewer's like. */
    public function toggleLike($userId, $listId)
    {
        $viewerId = (int) $userId;
        $list = FilmList::findOrFail((int) $listId);

        // Liking your own list is not allowed (the UI also disables it; this is
        // the authoritative guard so a direct API call cannot bypass it).
        if ((int) $list->user_id === $viewerId) {
            return response()->json([
                'success' => false,
                'message' => 'Anda tidak bisa menyukai list milik sendiri.',
            ], 403);
        }

        $existing = FilmListLike::where('film_list_id', $list->id)
            ->where('user_id', $viewerId)
            ->first();

        if ($existing) {
            $existing->delete();
            $isLiked = false;
        } else {
            FilmListLike::create([
                'film_list_id' => $list->id,
                'user_id' => $viewerId,
            ]);
            $isLiked = true;

            // Notify the owner once per (actor, list), following the review-like
            // pattern: the notification is kept when the like is removed, so an
            // unlike → like again cycle must not create a duplicate.
            $alreadyNotified = DB::table('notifications')
                ->where('user_id', (int) $list->user_id)
                ->where('actor_id', $viewerId)
                ->where('type', 'like_list')
                ->where('related_id', (int) $list->id)
                ->exists();

            if (!$alreadyNotified) {
                $actorName = DB::table('user_profiles')
                    ->where('user_id', $viewerId)
                    ->value('display_name');
                if (!$actorName) {
                    $actorName = DB::table('users')->where('id', $viewerId)->value('username') ?: 'User';
                }

                NotificationController::createNotification(
                    (int) $list->user_id,
                    $viewerId,
                    'like_list',
                    "{$actorName} liked your {$list->title} list",
                    null,
                    (int) $list->id
                );
            }
        }

        return response()->json([
            'success' => true,
            'data' => [
                'is_liked' => $isLiked,
                'like_count' => FilmListLike::where('film_list_id', $list->id)->count(),
            ],
        ]);
    }

    /** GET /users/{userId}/lists/{listId}/like */
    public function checkLike($userId, $listId)
    {
        $viewerId = (int) $userId;
        $isLiked = FilmListLike::where('film_list_id', (int) $listId)
            ->where('user_id', $viewerId)
            ->exists();

        return response()->json([
            'success' => true,
            'data' => [
                'is_liked' => $isLiked,
                'like_count' => FilmListLike::where('film_list_id', (int) $listId)->count(),
            ],
        ]);
    }

    /** POST /users/{userId}/lists/{listId}/pin - owner only, max 2 per user. */
    public function pin($userId, $listId)
    {
        $user = (int) $userId;
        $list = FilmList::findOrFail((int) $listId);

        if ((int) $list->user_id !== $user) {
            return response()->json([
                'success' => false,
                'message' => 'Hanya pemilik list yang bisa mem-pin list ini.',
            ], 403);
        }

        if (!$list->is_pinned) {
            $pinnedCount = FilmList::where('user_id', $user)
                ->where('is_pinned', true)
                ->count();

            if ($pinnedCount >= self::MAX_PINNED_LISTS) {
                return response()->json([
                    'success' => false,
                    'message' => 'Maksimal 2 list yang bisa dipin. Unpin salah satu dulu.',
                ], 422);
            }

            $list->is_pinned = true;
            $list->pinned_at = now();
            $list->save();
        }

        return response()->json([
            'success' => true,
            'message' => 'List pinned.',
            'data' => [
                'is_pinned' => true,
                'pinned_count' => FilmList::where('user_id', $user)->where('is_pinned', true)->count(),
            ],
        ]);
    }

    /** DELETE /users/{userId}/lists/{listId}/pin - owner only. */
    public function unpin($userId, $listId)
    {
        $user = (int) $userId;
        $list = FilmList::findOrFail((int) $listId);

        if ((int) $list->user_id !== $user) {
            return response()->json([
                'success' => false,
                'message' => 'Hanya pemilik list yang bisa meng-unpin list ini.',
            ], 403);
        }

        $list->is_pinned = false;
        $list->pinned_at = null;
        $list->save();

        return response()->json([
            'success' => true,
            'message' => 'List unpinned.',
            'data' => [
                'is_pinned' => false,
                'pinned_count' => FilmList::where('user_id', $user)->where('is_pinned', true)->count(),
            ],
        ]);
    }

    /**
     * Pinned lists of a user, oldest pin first; used by the profile API.
     * Private lists are only visible to their owner.
     */
    public function pinnedListsPayload(int $userId, int $viewerId = 0): array
    {
        $lists = FilmList::withCount('items')
            ->with('user.userProfile')
            ->where('user_id', $userId)
            ->where('is_pinned', true)
            ->when($viewerId !== $userId, fn ($q) => $q->where('visibility', FilmList::VISIBILITY_PUBLIC))
            ->orderBy('pinned_at')
            ->orderBy('id')
            ->get();

        $covers = $this->coverLookup($lists->pluck('id')->all(), $viewerId);

        return $lists
            ->map(fn (FilmList $list) => $this->formatList($list, $covers))
            ->all();
    }

    /** POST /users/{userId}/lists */
    public function store(Request $request, $userId)    {
        $validated = $request->validate([
            'title' => 'required|string|max:120',
            'description' => 'nullable|string|max:2000',
            'type' => 'nullable|in:ranked,plain',
            'visibility' => 'nullable|in:public,private',
            'movie_ids' => 'nullable|array',
            'movie_ids.*' => 'integer|exists:movies,id',
            'backdrop_media_id' => 'nullable|integer|exists:movie_media,id',
            'use_backdrop' => 'nullable|boolean',
        ]);

        // Films are accepted inline so create + first line-up is one atomic call.
        $movieIds = array_values(array_unique(array_map('intval', $validated['movie_ids'] ?? [])));
        $backdropMediaId = $this->validatedBackdropId(
            $validated['backdrop_media_id'] ?? null,
            $movieIds[0] ?? null
        );

        $list = DB::transaction(function () use ($validated, $userId, $movieIds, $backdropMediaId) {
            $list = FilmList::create([
                'user_id' => (int) $userId,
                'title' => $validated['title'],
                'description' => $validated['description'] ?? null,
                'type' => ($validated['type'] ?? FilmList::TYPE_PLAIN) === FilmList::TYPE_RANKED
                    ? FilmList::TYPE_RANKED
                    : FilmList::TYPE_PLAIN,
                'visibility' => ($validated['visibility'] ?? FilmList::VISIBILITY_PUBLIC) === FilmList::VISIBILITY_PRIVATE
                    ? FilmList::VISIBILITY_PRIVATE
                    : FilmList::VISIBILITY_PUBLIC,
                'use_backdrop' => ($validated['use_backdrop'] ?? false) || $backdropMediaId !== null,
                'backdrop_media_id' => $backdropMediaId,
            ]);

            foreach ($movieIds as $index => $movieId) {
                FilmListItem::create([
                    'film_list_id' => $list->id,
                    'movie_id' => $movieId,
                    'position' => $index + 1,
                ]);
            }

            return $list;
        });

        $fresh = FilmList::with(self::ITEM_MOVIE_RELATIONS)->find($list->id);

        return response()->json([
            'success' => true,
            'data' => $this->formatList($fresh, [], true, (int) $userId),
        ]);
    }

    /** GET /lists/{listId}?viewer_id= */
    public function show(Request $request, $listId)
    {
        $viewerId = (int) $request->get('viewer_id', 0);
        $list = FilmList::with(array_merge(self::ITEM_MOVIE_RELATIONS, ['user.userProfile']))->find($listId);

        if (!$list) {
            return $this->notFound();
        }
        if (!$list->isVisibleTo($viewerId)) {
            return response()->json(['success' => false, 'message' => 'List ini privat.'], 403);
        }

        return response()->json([
            'success' => true,
            'data' => $this->formatList($list, $this->coverLookup([$list->id], $viewerId), true, $viewerId),
        ]);
    }

    /** PUT /users/{userId}/lists/{listId} */
    public function update(Request $request, $userId, $listId)
    {
        $list = $this->ownedList($userId, $listId);
        if ($list instanceof \Illuminate\Http\JsonResponse) {
            return $list;
        }

        $validated = $request->validate([
            'title' => 'required|string|max:120',
            'description' => 'nullable|string|max:2000',
            'type' => 'nullable|in:ranked,plain',
            'visibility' => 'nullable|in:public,private',
            'use_backdrop' => 'nullable|boolean',
            'movie_ids' => 'nullable|array',
            'movie_ids.*' => 'integer|exists:movies,id',
            'backdrop_media_id' => 'nullable|integer|exists:movie_media,id',
        ]);

        $movieIds = $request->has('movie_ids')
            ? array_values(array_unique(array_map('intval', $validated['movie_ids'] ?? [])))
            : null;

        // Backdrop belongs to film #1; when the first film changes the choice is
        // dropped so the new film's default backdrop is used.
        $firstMovieChanged = false;
        if ($movieIds !== null) {
            $oldFirst = FilmListItem::where('film_list_id', $list->id)
                ->orderBy('position')
                ->value('movie_id');
            $firstMovieChanged = (int) $oldFirst !== (int) ($movieIds[0] ?? 0);
        }

        $payload = [
            'title' => $validated['title'],
            'description' => $validated['description'] ?? null,
        ];
        if (array_key_exists('type', $validated) && $validated['type'] !== null) {
            $payload['type'] = $validated['type'] === FilmList::TYPE_RANKED
                ? FilmList::TYPE_RANKED
                : FilmList::TYPE_PLAIN;
        }
        if (array_key_exists('visibility', $validated) && $validated['visibility'] !== null) {
            $payload['visibility'] = $validated['visibility'] === FilmList::VISIBILITY_PRIVATE
                ? FilmList::VISIBILITY_PRIVATE
                : FilmList::VISIBILITY_PUBLIC;
        }

        if ($firstMovieChanged) {
            // Keep the toggle on: the hero falls back to the new film #1's default.
            $payload['backdrop_media_id'] = null;
        } elseif ($request->has('backdrop_media_id')) {
            $backdropMediaId = $this->validatedBackdropId(
                $validated['backdrop_media_id'] ?? null,
                $movieIds[0] ?? FilmListItem::where('film_list_id', $list->id)->orderBy('position')->value('movie_id')
            );
            $payload['backdrop_media_id'] = $backdropMediaId;
            $payload['use_backdrop'] = $backdropMediaId !== null;
        } elseif ($request->has('use_backdrop')) {
            $payload['use_backdrop'] = $request->boolean('use_backdrop');
        }

        $list->update($payload);

        // When the editor sends the full line-up, it replaces the old one so
        // additions/removals/order from "Pilih Film" are all persisted.
        if ($movieIds !== null) {
            DB::transaction(function () use ($list, $movieIds) {
                // List-scoped custom artwork is keyed by (film_list_id, movie_id):
                // keep it for films that stay, drop it for films that leave, and
                // let brand-new films fall back to their default artwork.
                $keptMedia = FilmListItem::where('film_list_id', $list->id)
                    ->get(['movie_id', 'poster_media_id', 'backdrop_media_id'])
                    ->keyBy(fn (FilmListItem $item) => (int) $item->movie_id);

                FilmListItem::where('film_list_id', $list->id)->delete();

                foreach ($movieIds as $index => $movieId) {
                    $kept = $keptMedia->get((int) $movieId);

                    FilmListItem::create([
                        'film_list_id' => $list->id,
                        'movie_id' => $movieId,
                        'position' => $index + 1,
                        'poster_media_id' => $kept?->poster_media_id,
                        'backdrop_media_id' => $kept?->backdrop_media_id,
                    ]);
                }
            });
        }

        $fresh = FilmList::with(self::ITEM_MOVIE_RELATIONS)->find($list->id);

        return response()->json([
            'success' => true,
            'data' => $this->formatList($fresh, $this->coverLookup([$list->id], (int) $userId), true, (int) $userId),
        ]);
    }

    /** DELETE /users/{userId}/lists/{listId} */
    public function destroy($userId, $listId)
    {
        $list = $this->ownedList($userId, $listId);
        if ($list instanceof \Illuminate\Http\JsonResponse) {
            return $list;
        }

        DB::transaction(function () use ($list) {
            FilmListItem::where('film_list_id', $list->id)->delete();
            $list->delete();
        });

        return response()->json(['success' => true, 'message' => 'List dihapus.']);
    }

    // ------------------------------------------------------------------
    // Items
    // ------------------------------------------------------------------

    /** POST /users/{userId}/lists/{listId}/items { movie_ids: [] } */
    public function addItems(Request $request, $userId, $listId)
    {
        $list = $this->ownedList($userId, $listId);
        if ($list instanceof \Illuminate\Http\JsonResponse) {
            return $list;
        }

        $validated = $request->validate([
            'movie_ids' => 'required|array|min:1',
            'movie_ids.*' => 'integer|exists:movies,id',
        ]);

        $existing = FilmListItem::where('film_list_id', $list->id)
            ->pluck('movie_id')
            ->map(fn ($id) => (int) $id)
            ->all();

        // One film per list: duplicates are skipped, not treated as an error.
        $toAdd = array_values(array_diff(
            array_unique(array_map('intval', $validated['movie_ids'])),
            $existing
        ));

        $position = (int) FilmListItem::where('film_list_id', $list->id)->max('position');

        DB::transaction(function () use ($list, $toAdd, &$position) {
            foreach ($toAdd as $movieId) {
                FilmListItem::create([
                    'film_list_id' => $list->id,
                    'movie_id' => $movieId,
                    'position' => ++$position,
                ]);
            }
            $list->touch();
        });

        $fresh = FilmList::with(self::ITEM_MOVIE_RELATIONS)->find($list->id);

        return response()->json([
            'success' => true,
            'data' => $this->formatList($fresh, $this->coverLookup([$list->id], (int) $userId), true, (int) $userId),
        ]);
    }

    /** DELETE /users/{userId}/lists/{listId}/items/{movieId} */
    public function removeItem($userId, $listId, $movieId)
    {
        $list = $this->ownedList($userId, $listId);
        if ($list instanceof \Illuminate\Http\JsonResponse) {
            return $list;
        }

        FilmListItem::where('film_list_id', $list->id)
            ->where('movie_id', (int) $movieId)
            ->delete();

        $this->resequence($list->id);
        $list->touch();

        $fresh = FilmList::with(self::ITEM_MOVIE_RELATIONS)->find($list->id);

        return response()->json([
            'success' => true,
            'data' => $this->formatList($fresh, $this->coverLookup([$list->id], (int) $userId), true, (int) $userId),
        ]);
    }

    /** PUT /users/{userId}/lists/{listId}/order { movie_ids: [] } */
    public function reorder(Request $request, $userId, $listId)
    {
        $list = $this->ownedList($userId, $listId);
        if ($list instanceof \Illuminate\Http\JsonResponse) {
            return $list;
        }

        $validated = $request->validate([
            'movie_ids' => 'present|array',
            'movie_ids.*' => 'integer',
        ]);

        $current = FilmListItem::where('film_list_id', $list->id)
            ->pluck('movie_id')
            ->map(fn ($id) => (int) $id)
            ->all();
        $requested = array_map('intval', $validated['movie_ids']);

        // The payload must describe the same set, or a drag would silently
        // drop/duplicate films.
        $sortedCurrent = $current;
        $sortedRequested = $requested;
        sort($sortedCurrent);
        sort($sortedRequested);
        if ($sortedCurrent !== $sortedRequested) {
            throw ValidationException::withMessages([
                'movie_ids' => 'Urutan harus memuat semua film di list ini.',
            ]);
        }

        DB::transaction(function () use ($list, $requested) {
            foreach ($requested as $index => $movieId) {
                FilmListItem::where('film_list_id', $list->id)
                    ->where('movie_id', $movieId)
                    ->update(['position' => $index + 1]);
            }
            $list->touch();
        });

        return response()->json(['success' => true, 'message' => 'Urutan disimpan.']);
    }

    // ------------------------------------------------------------------
    // Artwork
    // ------------------------------------------------------------------

    /** GET /movies/{movieId}/list-artwork */
    public function movieArtwork($movieId)
    {
        $rows = MovieMedia::where('movie_id', (int) $movieId)
            ->whereIn('media_type', ['poster', 'backdrop'])
            ->orderByDesc('is_default')
            ->orderByDesc('created_at')
            ->get(['id', 'media_type', 'media_path', 'is_default']);

        $group = fn (string $type) => $rows
            ->where('media_type', $type)
            ->values()
            ->map(fn ($media) => [
                'id' => $media->id,
                'url' => \App\Support\MediaPath::url($media->media_path),
                'is_default' => (bool) $media->is_default,
            ]);

        return response()->json([
            'success' => true,
            'data' => [
                'posters' => $group('poster'),
                'backdrops' => $group('backdrop'),
            ],
        ]);
    }

    /** GET /lists/{listId}/backdrop-movies?viewer_id= */
    public function backdropMovies(Request $request, $listId)
    {
        $viewerId = (int) $request->get('viewer_id', 0);
        $list = FilmList::with('items.movie')->find($listId);

        if (!$list) {
            return $this->notFound();
        }
        if (!$list->isVisibleTo($viewerId)) {
            return response()->json(['success' => false, 'message' => 'List ini privat.'], 403);
        }

        $movies = $list->items
            ->sortBy('position')
            ->take(self::MAX_BACKDROP_MOVIES)
            ->map(function (FilmListItem $item) {
                $movie = $item->movie;
                if (!$movie) {
                    return null;
                }

                return [
                    'movie_id' => $movie->id,
                    'title' => $movie->title,
                    'backdrops' => MovieMedia::where('movie_id', $movie->id)
                        ->where('media_type', 'backdrop')
                        ->orderByDesc('is_default')
                        ->orderByDesc('created_at')
                        ->get(['id', 'media_path'])
                        ->map(fn ($media) => [
                            'id' => $media->id,
                            'url' => \App\Support\MediaPath::url($media->media_path),
                        ])
                        ->values(),
                ];
            })
            ->filter()
            ->values();

        return response()->json(['success' => true, 'data' => $movies]);
    }

    /**
     * PUT /users/{userId}/lists/{listId}/items/{movieId}/media
     * { poster_media_id: int|null, backdrop_media_id: int|null }
     *
     * Null clears the choice so the film falls back to its default artwork.
     */
    public function setItemMedia(Request $request, $userId, $listId, $movieId)
    {
        $list = $this->ownedList($userId, $listId);
        if ($list instanceof \Illuminate\Http\JsonResponse) {
            return $list;
        }

        $validated = $request->validate([
            'poster_media_id' => 'nullable|integer|exists:movie_media,id',
            'backdrop_media_id' => 'nullable|integer|exists:movie_media,id',
        ]);

        $item = FilmListItem::where('film_list_id', $list->id)
            ->where('movie_id', (int) $movieId)
            ->first();

        if (!$item) {
            return response()->json(['success' => false, 'message' => 'Film tidak ada di list ini.'], 404);
        }

        // Partial update: only fields present in the request are touched, so a
        // poster-only change never clears the item's backdrop (and vice versa).
        $update = [];
        foreach (['poster_media_id' => 'poster', 'backdrop_media_id' => 'backdrop'] as $field => $type) {
            if (!$request->has($field)) {
                continue;
            }

            $mediaId = $validated[$field] ?? null;
            if ($mediaId !== null) {
                $media = MovieMedia::find($mediaId);
                if (!$media
                    || (int) $media->movie_id !== (int) $movieId
                    || $media->media_type !== $type) {
                    throw ValidationException::withMessages([
                        $field => 'Media tidak cocok dengan film ini.',
                    ]);
                }
            }

            $update[$field] = $mediaId;
        }

        if (!empty($update)) {
            $item->update($update);
        }

        $fresh = FilmList::with(self::ITEM_MOVIE_RELATIONS)->find($list->id);

        return response()->json([
            'success' => true,
            'data' => $this->formatList($fresh, $this->coverLookup([$list->id], (int) $userId), true, (int) $userId),
        ]);
    }

    // ------------------------------------------------------------------
    // Comments
    // ------------------------------------------------------------------

    /** GET /lists/{listId}/comments?viewer_id= */
    public function comments(Request $request, $listId)
    {
        $viewerId = (int) $request->get('viewer_id', 0);
        $list = FilmList::find($listId);

        if (!$list) {
            return $this->notFound();
        }
        if (!$list->isVisibleTo($viewerId)) {
            return response()->json(['success' => false, 'message' => 'List ini privat.'], 403);
        }

        // Same shape AND the same moderation rules as review comments (see
        // UserActivityController::getReviewComments): `hidden` rows are not
        // returned at all, `deleted` rows come back as a "Comment removed"
        // placeholder, and `flagged` rows stay visible until an admin acts.
        // Replies follow their parent: a hidden/deleted parent takes its whole
        // thread with it, exactly like reviews.
        $allComments = FilmListComment::with(['user.userProfile'])
            ->where('film_list_id', $list->id)
            ->whereIn('status', ['published', 'deleted', 'flagged'])
            ->orderBy('created_at')
            ->get();

        foreach ($allComments as $comment) {
            if ($comment->status === 'deleted') {
                $comment->content = 'Comment removed';
            }
        }

        $topLevel = [];
        $repliesByParentId = [];
        foreach ($allComments as $comment) {
            if ($comment->parent_id === null) {
                $comment->setRelation('replies', collect());
                $topLevel[] = $comment;
            } else {
                $repliesByParentId[$comment->parent_id][] = $comment;
            }
        }
        foreach ($topLevel as $comment) {
            if (isset($repliesByParentId[$comment->id])) {
                $comment->setRelation('replies', collect($repliesByParentId[$comment->id]));
            }
        }

        return response()->json([
            'success' => true,
            'data' => collect($topLevel)->map(fn (FilmListComment $comment) => $this->formatComment($comment)),
        ]);
    }

    /** POST /users/{userId}/lists/{listId}/comments { content, parent_id? } */
    public function addComment(Request $request, $userId, $listId)
    {
        $list = FilmList::find($listId);

        if (!$list) {
            return $this->notFound();
        }
        if (!$list->isVisibleTo((int) $userId)) {
            return response()->json(['success' => false, 'message' => 'List ini privat.'], 403);
        }

        $validated = $request->validate([
            'content' => 'required|string|max:1000',
            'parent_id' => 'nullable|integer',
        ]);

        // Replies are one level deep, like review comments: replying to a reply
        // attaches to the same top-level comment.
        $parentId = null;
        $parentComment = null;
        if (!empty($validated['parent_id'])) {
            $parent = FilmListComment::where('film_list_id', $list->id)
                ->where('id', $validated['parent_id'])
                ->first();

            if (!$parent) {
                return response()->json(['success' => false, 'message' => 'Komentar induk tidak ditemukan.'], 404);
            }
            $parentId = $parent->parent_id ?: $parent->id;
            // Notification target is always the author of the clicked comment
            // (when replying to a reply, that is the reply's author).
            $parentComment = $parent;
        }

        $comment = FilmListComment::create([
            'film_list_id' => $list->id,
            'user_id' => (int) $userId,
            'content' => trim($validated['content']),
            'parent_id' => $parentId,
            'status' => 'published',
        ]);

        $comment->load('user.userProfile');

        // Notify the list owner (new comment) or the parent comment's author
        // (reply). Self actions never notify; a reply only ever sends ONE
        // notification (reply), even when the parent author is the list owner.
        $actorName = $comment->user?->userProfile?->display_name
            ?: $comment->user?->username
            ?: 'User';

        if ($parentComment) {
            if ((int) $parentComment->user_id !== (int) $userId) {
                NotificationController::createNotification(
                    (int) $parentComment->user_id,
                    (int) $userId,
                    'reply_list_comment',
                    "{$actorName} replied to your comment on {$list->title} list",
                    null,
                    (int) $comment->id
                );
            }
        } elseif ((int) $list->user_id !== (int) $userId) {
            NotificationController::createNotification(
                (int) $list->user_id,
                (int) $userId,
                'comment_list',
                "{$actorName} commented on your {$list->title} list",
                null,
                (int) $comment->id
            );
        }

        return response()->json([
            'success' => true,
            'data' => $this->formatComment($comment),
        ], 201);
    }

    /** DELETE /users/{userId}/lists/{listId}/comments/{commentId} */
    public function deleteComment($userId, $listId, $commentId)
    {
        $list = FilmList::find($listId);

        if (!$list) {
            return $this->notFound();
        }

        $comment = FilmListComment::where('film_list_id', $list->id)
            ->where('id', $commentId)
            ->first();

        if (!$comment) {
            return response()->json(['success' => false, 'message' => 'Komentar tidak ditemukan.'], 404);
        }
        if ((int) $comment->user_id !== (int) $userId) {
            return response()->json(['success' => false, 'message' => 'Komentar ini bukan milik Anda.'], 403);
        }

        // Replies go with their parent, mirroring the review comment endpoint.
        $replyIds = FilmListComment::where('parent_id', $comment->id)->pluck('id')->all();
        FilmListComment::where('parent_id', $comment->id)->delete();
        $comment->delete();

        // Deleting a comment also removes the notifications it produced (the
        // parent comment itself and every reply that just went with it).
        $deletedCommentIds = array_merge([(int) $comment->id], array_map('intval', $replyIds));
        DB::table('notifications')
            ->whereIn('related_id', $deletedCommentIds)
            ->whereIn('type', ['comment_list', 'reply_list_comment'])
            ->delete();

        return response()->json([
            'success' => true,
            'message' => 'Komentar berhasil dihapus.',
        ]);
    }

    /** POST /users/{userId}/lists/{listId}/comments/{commentId}/flag */
    public function flagComment(Request $request, $userId, $listId, $commentId)
    {
        $list = FilmList::find($listId);

        if (!$list) {
            return $this->notFound();
        }

        $comment = FilmListComment::where('film_list_id', $list->id)
            ->where('id', $commentId)
            ->first();

        if (!$comment) {
            return response()->json(['success' => false, 'message' => 'Komentar tidak ditemukan.'], 404);
        }
        if ((int) $comment->user_id === (int) $userId) {
            return response()->json(['success' => false, 'message' => 'Anda tidak bisa melaporkan komentar sendiri.'], 400);
        }

        // Reason picked in the app's report sheet + optional detail.
        $reason = trim((string) $request->input('reason', ''));
        $detail = trim((string) $request->input('detail', ''));

        $update = ['status' => 'flagged'];
        // Store the reason only when one is sent, so a second report without a
        // reason keeps the reason of the first report.
        if (\App\Support\ReportColumns::exist('film_list_comments')
            && ($reason !== '' || $detail !== '')) {
            $update['report_reason'] = $reason !== '' ? mb_substr($reason, 0, 50) : null;
            $update['report_detail'] = $detail !== '' ? mb_substr($detail, 0, 300) : null;
        }

        $comment->update($update);

        return response()->json([
            'success' => true,
            'message' => 'Komentar dilaporkan.',
        ]);
    }

    private function formatComment(FilmListComment $comment): array
    {
        return [
            'id' => $comment->id,
            'user' => [
                'id' => $comment->user?->id,
                'username' => $comment->user?->username,
                'profile_photo' => $comment->user?->userProfile?->profile_photo
                    ? \App\Support\MediaPath::url($comment->user->userProfile->profile_photo)
                    : null,
            ],
            'content' => $comment->content,
            'parent_id' => $comment->parent_id,
            'status' => $comment->status ?? 'published',
            'created_at' => optional($comment->created_at)->format('Y-m-d H:i:s'),
            'time_ago' => optional($comment->created_at)->diffForHumans(short: true),
            'replies' => $comment->relationLoaded('replies')
                ? $comment->replies->map(fn (FilmListComment $reply) => $this->formatComment($reply))->values()
                : [],
        ];
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** @return FilmList|\Illuminate\Http\JsonResponse */
    private function ownedList($userId, $listId)
    {
        $list = FilmList::find($listId);

        if (!$list) {
            return $this->notFound();
        }
        if ((int) $list->user_id !== (int) $userId) {
            return response()->json(['success' => false, 'message' => 'List ini bukan milik Anda.'], 403);
        }

        return $list;
    }

    private function notFound()
    {
        return response()->json(['success' => false, 'message' => 'List tidak ditemukan.'], 404);
    }

    /** Keeps positions contiguous (1..n) after a removal. */
    private function resequence(int $listId): void
    {
        $items = FilmListItem::where('film_list_id', $listId)->orderBy('position')->pluck('movie_id');

        foreach ($items as $index => $movieId) {
            FilmListItem::where('film_list_id', $listId)
                ->where('movie_id', $movieId)
                ->update(['position' => $index + 1]);
        }
    }

    /**
     * Poster/backdrop for the list cards and the list hero, always from the
     * film at position 1.
     */
    private function coverLookup(array $listIds, int $viewerId): array
    {
        if (empty($listIds)) {
            return [];
        }

        $items = FilmListItem::whereIn('film_list_id', $listIds)
            ->orderBy('position')
            ->get(['film_list_id', 'movie_id', 'poster_media_id', 'backdrop_media_id']);

        $firstByList = [];
        foreach ($items as $item) {
            if (!isset($firstByList[$item->film_list_id])) {
                $firstByList[$item->film_list_id] = $item;
            }
        }

        $movieIds = array_values(array_unique(array_map('intval', $items->pluck('movie_id')->all())));
        $movies = Movie::whereIn('id', $movieIds)
            ->get(['id', 'default_poster_path', 'default_backdrop_path'])
            ->keyBy('id');

        // List artwork only: item poster → film default. Never the user's
        // film/review custom artwork.
        $mediaPaths = $this->mediaPaths($items->pluck('poster_media_id')->filter()->all());
        $listBackdrops = FilmList::whereIn('id', $listIds)
            ->pluck('backdrop_media_id', 'id')
            ->all();
        $backdropPaths = $this->mediaPaths(array_values(array_filter($listBackdrops)));

        $covers = [];
        foreach ($firstByList as $listId => $item) {
            $movie = $movies->get((int) $item->movie_id);
            $movieId = (int) $item->movie_id;

            // Poster strip for the "My List" row (max 7, in order).
            $posterUrls = [];
            foreach ($items->where('film_list_id', $listId)->sortBy('position')->take(7) as $stripItem) {
                $stripMovie = $movies->get((int) $stripItem->movie_id);
                $url = $this->mediaUrl($mediaPaths[$stripItem->poster_media_id] ?? null)
                    ?? $this->movieDefault($stripMovie?->default_poster_path);

                if ($url) {
                    $posterUrls[] = $url;
                }
            }

            $covers[$listId] = [
                'poster_url' => $this->mediaUrl($mediaPaths[$item->poster_media_id] ?? null)
                    ?? $this->movieDefault($movie?->default_poster_path),
                'backdrop_url' => $this->mediaUrl($backdropPaths[$listBackdrops[$listId] ?? null] ?? null)
                    ?? $this->movieDefault($movie?->default_backdrop_path),
                'poster_urls' => $posterUrls,
                'movie_id' => $movieId,
            ];
        }

        return $covers;
    }

    /**
     * PUT /users/{userId}/lists/{listId}/backdrop
     * { backdrop_media_id: int|null } — null restores film #1's default backdrop.
     */
    public function setListBackdrop(Request $request, $userId, $listId)
    {
        $list = $this->ownedList($userId, $listId);
        if ($list instanceof \Illuminate\Http\JsonResponse) {
            return $list;
        }

        $validated = $request->validate([
            'backdrop_media_id' => 'nullable|integer|exists:movie_media,id',
        ]);

        $firstMovieId = FilmListItem::where('film_list_id', $list->id)
            ->orderBy('position')
            ->value('movie_id');

        $backdropMediaId = $this->validatedBackdropId(
            $validated['backdrop_media_id'] ?? null,
            $firstMovieId
        );

        $list->update([
            'backdrop_media_id' => $backdropMediaId,
            'use_backdrop' => $backdropMediaId !== null,
        ]);

        $fresh = FilmList::with(self::ITEM_MOVIE_RELATIONS)->find($list->id);

        return response()->json([
            'success' => true,
            'data' => $this->formatList($fresh, $this->coverLookup([$list->id], (int) $userId), true, (int) $userId),
        ]);
    }

    /**
     * Backdrops must belong to film #1 (the hero source) and be a backdrop.
     * Returns null when no backdrop was chosen.
     */
    private function validatedBackdropId(?int $mediaId, $firstMovieId): ?int
    {
        if ($mediaId === null || (int) $mediaId <= 0) {
            return null;
        }

        $media = MovieMedia::find($mediaId);
        if (!$media || $media->media_type !== 'backdrop') {
            throw ValidationException::withMessages([
                'backdrop_media_id' => 'Backdrop tidak valid.',
            ]);
        }

        if ($firstMovieId !== null && (int) $media->movie_id !== (int) $firstMovieId) {
            throw ValidationException::withMessages([
                'backdrop_media_id' => 'Backdrop harus milik film nomor 1.',
            ]);
        }

        return (int) $media->id;
    }

    /** movie_media.id => media_path for a set of ids. */
    private function mediaPaths(array $mediaIds): array
    {
        if (empty($mediaIds)) {
            return [];
        }

        return MovieMedia::whereIn('id', $mediaIds)
            ->pluck('media_path', 'id')
            ->all();
    }

    private function mediaUrl(?string $path): ?string
    {
        return $path ? \App\Support\MediaPath::url($path) : null;
    }

    private function movieDefault(?string $path): ?string
    {
        return $this->mediaUrl($path);
    }

    private function formatList(FilmList $list, array $covers, bool $withItems = false, int $viewerId = 0): array
    {
        $owner = $list->user;
        $ownerPhoto = $owner?->userProfile?->profile_photo;

        $payload = [
            'id' => $list->id,
            'user_id' => $list->user_id,
            'user' => [
                'id' => $owner?->id,
                'username' => $owner?->username,
                'profile_photo' => $ownerPhoto ? \App\Support\MediaPath::url($ownerPhoto) : null,
                // Official badge on the list row in the app.
                'is_official' => (bool) ($owner?->is_official ?? false),
            ],
            'title' => $list->title,
            'description' => $list->description,
            'type' => $list->type,
            'visibility' => $list->visibility,
            'use_backdrop' => (bool) $list->use_backdrop,
            'backdrop_media_id' => $list->backdrop_media_id,
            'items_count' => $list->items_count ?? ($list->relationLoaded('items') ? $list->items->count() : 0),
            'like_count' => (int) ($list->like_count ?? 0),
            'is_pinned' => (bool) $list->is_pinned,
            'pinned_at' => optional($list->pinned_at)->format('Y-m-d H:i:s'),
            'poster_url' => $covers[$list->id]['poster_url'] ?? null,
            'backdrop_url' => $covers[$list->id]['backdrop_url'] ?? null,
            'poster_urls' => $covers[$list->id]['poster_urls'] ?? [],
            'updated_at' => optional($list->updated_at)->format('Y-m-d H:i:s'),
        ];

        if ($withItems) {
            $items = $list->items->sortBy('position')->values();
            $mediaPaths = $this->mediaPaths(
                $items->pluck('poster_media_id')->merge($items->pluck('backdrop_media_id'))->filter()->all()
            );

            // Filter metadata is computed in bulk: two aggregates for the whole
            // list instead of two queries per film.
            $movieIds = $items->pluck('movie_id')->map(fn ($id) => (int) $id)->all();
            $watchedCounts = DB::table('ratings')
                ->whereIn('film_id', $movieIds)
                ->groupBy('film_id')
                ->select('film_id', DB::raw('COUNT(*) as total'), DB::raw('AVG(rating) as average'))
                ->get()
                ->keyBy('film_id');
            $viewerRatings = $viewerId > 0
                ? DB::table('ratings')
                    ->where('user_id', $viewerId)
                    ->whereIn('film_id', $movieIds)
                    ->pluck('rating', 'film_id')
                    ->all()
                : [];

            $payload['items'] = $items->map(function (FilmListItem $item, $index) use ($mediaPaths, $watchedCounts, $viewerRatings) {
                $movie = $item->movie;
                $stats = $watchedCounts->get((int) $item->movie_id);
                $viewerRating = $viewerRatings[(int) $item->movie_id] ?? null;

                return [
                    'movie_id' => (int) $item->movie_id,
                    'position' => $index + 1,
                    'title' => $movie?->title,
                    'release_year' => $movie?->release_year,
                    'age_rating' => $movie?->age_rating,
                    // List poster only → film default. Film/review custom artwork is ignored.
                    'poster_url' => $this->mediaUrl($mediaPaths[$item->poster_media_id] ?? null)
                        ?? $this->movieDefault($movie?->default_poster_path),
                    'backdrop_url' => $this->mediaUrl($mediaPaths[$item->backdrop_media_id] ?? null)
                        ?? $this->movieDefault($movie?->default_backdrop_path),
                    'custom_poster' => $item->poster_media_id !== null,
                    'custom_backdrop' => $item->backdrop_media_id !== null,
                    'poster_media_id' => $item->poster_media_id,
                    'backdrop_media_id' => $item->backdrop_media_id,
                    // Display-only filter/sort metadata (never persisted by the app).
                    'duration' => $movie?->duration !== null ? $movie->duration . 'm' : null,
                    'watched_count' => (int) ($stats->total ?? 0),
                    'average_rating' => $stats ? round((float) $stats->average, 1) : 0,
                    'user_rating' => $viewerRating !== null ? (float) $viewerRating : null,
                    'added_at' => optional($item->created_at)->format('Y-m-d H:i:s'),
                    'genres' => $movie?->genres->pluck('name')->values() ?? [],
                    'themes' => $movie?->movieThemes->map(fn ($row) => $row->theme?->name)->filter()->values() ?? [],
                    'countries' => $movie?->movieCountries->map(fn ($row) => $row->country?->name)->filter()->values() ?? [],
                    'languages' => $movie?->movieLanguages->map(fn ($row) => $row->language?->name)->filter()->values() ?? [],
                    'production_houses' => $movie?->movieProductionHouses->map(fn ($row) => $row->productionHouse?->name)->filter()->values() ?? [],
                ];
            })->all();
        }

        return $payload;
    }
}
