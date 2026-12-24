<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

class ProfileController extends Controller
{
    /**
     * Get user profile
     * 
     * @param int $userId
     * @return \Illuminate\Http\JsonResponse
     */
    public function getProfile(Request $request, $userId)
    {
        try {
            $viewerId = (int) $request->get('viewer_id', 0);
            // Get user basic info
            $user = DB::table('users')
                ->where('id', $userId)
                ->first(['id', 'username', 'email', 'role', 'joined_at', 'auth_provider', 'is_official', 'two_factor_enabled']);

            if (!$user) {
                return response()->json([
                    'success' => false,
                    'message' => 'User not found'
                ], 404);
            }

            // Get user profile
            $profile = DB::table('user_profiles')
                ->where('user_id', $userId)
                ->first();

            // Get favorite films (positions 1-4)
            $favorites = DB::table('user_favorite_films')
                ->where('user_id', $userId)
                ->whereIn('position', [1, 2, 3, 4])
                ->orderBy('position')
                ->get(['film_id', 'position']);

            $favoriteMovies = [];
            foreach ($favorites as $fav) {
                $movie = DB::table('movies')
                    ->where('id', $fav->film_id)
                    ->first(['id', 'title', 'release_year']);
                
                if ($movie) {
                    // Get poster from movie_media
                    $poster = DB::table('movie_media')
                        ->where('movie_id', $movie->id)
                        ->where('media_type', 'poster')
                        ->where('is_default', 1)
                        ->first(['media_path']);

                    // Build full URL for poster
                    $posterUrl = null;
                    if ($poster && $poster->media_path) {
                        if (!str_starts_with($poster->media_path, 'http')) {
                            $posterUrl = "http://10.0.2.2:8000/storage/{$poster->media_path}";
                        } else {
                            $posterUrl = $poster->media_path;
                        }
                    }

                    // Default backdrop of this favorite. The Edit Profile header
                    // derives its backdrop from the draft favorite #1, so it needs
                    // each slot's backdrop even before any reorder/pick happens.
                    $backdrop = DB::table('movie_media')
                        ->where('movie_id', $movie->id)
                        ->where('media_type', 'backdrop')
                        ->where('is_default', 1)
                        ->first(['media_path']);

                    $backdropUrl = null;
                    if ($backdrop && $backdrop->media_path) {
                        if (!str_starts_with($backdrop->media_path, 'http')) {
                            $backdropUrl = "http://10.0.2.2:8000/storage/{$backdrop->media_path}";
                        } else {
                            $backdropUrl = $backdrop->media_path;
                        }
                    }

                    $favoriteMovies[] = [
                        'id' => $movie->id,
                        'title' => $movie->title,
                        'year' => $movie->release_year,
                        'poster_path' => $posterUrl,
                        'backdrop_path' => $backdropUrl,
                        'position' => $fav->position,
                        'favorite_id' => DB::table('user_favorite_films')
                            ->where('user_id', $userId)
                            ->where('film_id', $movie->id)
                            ->value('id'),
                    ];
                }
            }

            // Get statistics
            $stats = $this->getUserStatistics($userId);

            // Build profile photo URL - use storage path for reliability
            $profilePhotoUrl = null;
            if ($profile && $profile->profile_photo) {
                // Use direct storage URL (no timestamp - let Glide handle caching)
                $profilePhotoUrl = "http://10.0.2.2:8000/storage/{$profile->profile_photo}";
            }

            // Two separate things, never mixed:
            //  - user_profiles.backdrop_path holds ONLY an explicitly chosen
            //    custom backdrop and is NULL otherwise;
            //  - the effective backdrop is that custom image when present and
            //    otherwise the default backdrop of favorite #1.
            // Nothing derived from favorite #1 is ever written back into the
            // column, so reordering favorites keeps working without "winning"
            // over the user forever.
            $customBackdropPath = $profile && !empty($profile->backdrop_path)
                ? $profile->backdrop_path
                : null;
            $favoriteDefaultBackdrop = $this->favoriteDefaultBackdropPath((int) $userId);
            $backdropEnabled = $profile && $profile->backdrop_enabled ? true : false;

            $effectiveBackdropPath = $backdropEnabled
                ? ($customBackdropPath ?: $favoriteDefaultBackdrop)
                : null;

            $backdropUrl = $this->storageUrl($effectiveBackdropPath);
            $customBackdropUrl = $this->storageUrl($customBackdropPath);

            // Pinned lists (max 2, oldest pin first) for the profile section.
            $pinnedLists = app(\App\Http\Controllers\Api\FilmListApiController::class)
                ->pinnedListsPayload((int) $userId, $viewerId);

            return response()->json([
                'success' => true,
                'data' => [
                    'user' => [
                        'id' => $user->id,
                        'username' => $user->username,
                        'email' => $user->email,
                        'role' => $user->role,
                        'joined_at' => $user->joined_at,
                        'auth_provider' => $user->auth_provider ?? 'manual',
                        'is_official' => (bool) ($user->is_official ?? false),
                        'two_factor_enabled' => (bool) ($user->two_factor_enabled ?? false)
                    ],
                    'profile' => [
                        'display_name' => $profile && !empty($profile->display_name) ? $profile->display_name : $user->username,
                        'profile_photo_url' => $profilePhotoUrl,
                        'backdrop_url' => $backdropUrl,
                        // The custom field exactly as stored (null when the user
                        // never picked one). Edit Profile seeds its draft from
                        // this, never from the derived backdrop above.
                        'custom_backdrop_url' => $customBackdropUrl,
                        'backdrop_enabled' => $backdropEnabled,
                        // True when the user explicitly picked a backdrop. Rows
                        // written by the old derive-on-save code still look
                        // custom until they are cleaned (see the SQL reset).
                        'backdrop_is_custom' => $customBackdropPath !== null,
                        'bio' => $profile && !empty($profile->bio)
                            ? $this->normalizeStoredBio($profile->bio)
                            : '',
                        'location' => $profile && !empty($profile->location) ? $profile->location : '',
                        'social_link' => $profile && !empty($profile->social_link) ? $profile->social_link : ''
                    ],
                    'favorites' => $favoriteMovies,
                    'pinned_lists' => $pinnedLists,
                    'statistics' => $stats
                ]
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch profile: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user statistics
     */
    private function getUserStatistics($userId)
    {
        try {
            // Count films from ratings table
            $filmsCount = DB::table('ratings')
                ->where('user_id', $userId)
                ->count();
        } catch (\Exception $e) {
            $filmsCount = 0;
        }

        try {
            // Count diary entries
            $diaryCount = DB::table('diaries')
                ->where('user_id', $userId)
                ->count();
        } catch (\Exception $e) {
            $diaryCount = 0;
        }

        try {
            // Count reviews
            $reviewsCount = DB::table('reviews')
                ->where('user_id', $userId)
                ->where('status', 'published')
                ->count();
        } catch (\Exception $e) {
            $reviewsCount = 0;
        }

        try {
            // Count watchlist
            $watchlistCount = DB::table('watchlists')
                ->where('user_id', $userId)
                ->count();
        } catch (\Exception $e) {
            $watchlistCount = 0;
        }

        try {
            // Count film lists
            $listsCount = DB::table('film_lists')
                ->where('user_id', $userId)
                ->count();
        } catch (\Exception $e) {
            $listsCount = 0;
        }

        try {
            // Likes = everything the profile's "Liked" screen lists: films,
            // reviews and lists. Hidden/removed content is excluded (unpublished
            // films, reviews that moderation removed, lists by banned accounts),
            // so the number always matches what the three tabs show.
            $likedFilms = DB::table('movie_likes')
                ->join('movies', 'movie_likes.film_id', '=', 'movies.id')
                ->where('movie_likes.user_id', $userId)
                ->where('movies.status', 'published')
                ->count();

            $likedReviews = DB::table('review_likes')
                ->join('reviews', 'review_likes.review_id', '=', 'reviews.id')
                ->join('users', 'reviews.user_id', '=', 'users.id')
                ->where('review_likes.user_id', $userId)
                ->where('reviews.user_id', '!=', $userId)
                ->where('reviews.status', 'published')
                ->where('users.status', 'active')
                ->count();

            $likedLists = DB::table('film_list_likes')
                ->join('film_lists', 'film_list_likes.film_list_id', '=', 'film_lists.id')
                ->join('users', 'film_lists.user_id', '=', 'users.id')
                ->where('film_list_likes.user_id', $userId)
                ->where('film_lists.user_id', '!=', $userId)
                ->where('film_lists.visibility', 'public')
                ->where('users.status', 'active')
                ->count();

            $likesCount = $likedFilms + $likedReviews + $likedLists;
        } catch (\Exception $e) {
            $likesCount = 0;
        }

        try {
            // Count followers (people following this user)
            $followersCount = DB::table('followers')
                ->where('user_id', $userId)
                ->count();
        } catch (\Exception $e) {
            $followersCount = 0;
        }

        try {
            // Count following (people this user follows)
            $followingCount = DB::table('followers')
                ->where('follower_id', $userId)
                ->count();
        } catch (\Exception $e) {
            $followingCount = 0;
        }

        try {
            // Rating distribution (0.5-5.0 stars, 0.5 increments)
            $ratingDistribution = [];
            $totalRatings = 0;
            for ($i = 0.5; $i <= 5; $i += 0.5) {
                $count = DB::table('ratings')
                    ->where('user_id', $userId)
                    ->where('rating', round($i, 1))
                    ->count();
                $ratingDistribution[(string)round($i, 1)] = $count;
                $totalRatings += $count;
            }
            
            // Count watched without rating (rating = 0)
            $watchedNoRating = DB::table('ratings')
                ->where('user_id', $userId)
                ->where('rating', 0)
                ->count();
            $totalRatings += $watchedNoRating;
        } catch (\Exception $e) {
            $ratingDistribution = array_fill_keys(['0.5', '1', '1.5', '2', '2.5', '3', '3.5', '4', '4.5', '5'], 0);
            $totalRatings = 0;
        }

        return [
            'films' => $filmsCount,
            'diary' => $diaryCount,
            'reviews' => $reviewsCount,
            'watchlist' => $watchlistCount,
            'lists' => $listsCount,
            'likes' => $likesCount,
            'followers' => $followersCount,
            'following' => $followingCount,
            'total_ratings' => $totalRatings,
            'rating_distribution' => $ratingDistribution
        ];
    }

    /**
     * Update favorite films
     * 
     * @param Request $request
     * @param int $userId
     * @return \Illuminate\Http\JsonResponse
     */
    public function updateFavorites(Request $request, $userId)
    {
        try {
            $favorites = $request->input('favorites', []);

            // Film at position 1 BEFORE this write. The custom backdrop is bound
            // to that film, so it must be dropped when another film takes its
            // place (see the safety net at the end of this method).
            $previousTop1FilmId = DB::table('user_favorite_films')
                ->where('user_id', $userId)
                ->orderBy('position')
                ->value('film_id');

            // Snapshot current favorites before deleting: film_id => favorite_id
            $oldFavorites = DB::table('user_favorite_films')
                ->where('user_id', $userId)
                ->pluck('id', 'film_id')
                ->toArray(); // [film_id => favorite_id]

            $newFilmIds = array_values(array_filter($favorites, fn($f) => $f && is_numeric($f)));

            // Films being removed entirely (were in old list but not in new list)
            $removedFilmIds = array_keys(array_diff_key($oldFavorites, array_flip($newFilmIds)));

            // Delete existing favorites
            DB::table('user_favorite_films')
                ->where('user_id', $userId)
                ->delete();

            // Insert new favorites with contiguous positions 1..n. Empty slots
            // are skipped without leaving a gap, so "favorite #1" is always the
            // lowest stored position and drives the profile backdrop.
            $position = 0;
            foreach ($favorites as $filmId) {
                if (!$filmId || !is_numeric($filmId)) {
                    continue;
                }
                if ($position >= 4) {
                    break;
                }
                $position++;
                DB::table('user_favorite_films')->insert([
                    'user_id'    => $userId,
                    'film_id'    => $filmId,
                    'position'   => $position,
                    'created_at' => now(),
                    'updated_at' => now()
                ]);
            }

            // Snapshot new favorites: film_id => new_favorite_id
            $newFavorites = DB::table('user_favorite_films')
                ->where('user_id', $userId)
                ->pluck('id', 'film_id')
                ->toArray();

            // 1. Delete custom media for removed favorites
            if (!empty($removedFilmIds)) {
                foreach ($removedFilmIds as $filmId) {
                    $oldFavId = $oldFavorites[$filmId];
                    DB::table('user_change_medias')
                        ->where('user_id', $userId)
                        ->where('film_id', $filmId)
                        ->where('type', 'favorites')
                        ->where('favorite_id', $oldFavId)
                        ->delete();
                }
            }

            // 2. Update favorite_id for films that stayed (old favorite_id → new favorite_id)
            foreach ($newFilmIds as $filmId) {
                if (!isset($oldFavorites[$filmId]) || !isset($newFavorites[$filmId])) continue;
                $oldFavId = $oldFavorites[$filmId];
                $newFavId = $newFavorites[$filmId];
                if ($oldFavId === $newFavId) continue; // no change needed

                DB::table('user_change_medias')
                    ->where('user_id', $userId)
                    ->where('film_id', $filmId)
                    ->where('type', 'favorites')
                    ->where('favorite_id', $oldFavId)
                    ->update(['favorite_id' => $newFavId, 'updated_at' => now()]);
            }

            // 3. Adopt stale NULL-favorite_id rows for films still in favorites:
            //    stamp the correct new favorite_id so they become valid.
            //    Rows whose film is no longer in favorites get deleted.
            foreach ($newFilmIds as $filmId) {
                if (!isset($newFavorites[$filmId])) continue;
                DB::table('user_change_medias')
                    ->where('user_id', $userId)
                    ->where('film_id', $filmId)
                    ->where('type', 'favorites')
                    ->whereNull('favorite_id')
                    ->update(['favorite_id' => $newFavorites[$filmId], 'updated_at' => now()]);
            }
            // Delete NULL rows for films no longer in favorites
            if (!empty($removedFilmIds)) {
                DB::table('user_change_medias')
                    ->where('user_id', $userId)
                    ->where('type', 'favorites')
                    ->whereIn('film_id', $removedFilmIds)
                    ->whereNull('favorite_id')
                    ->delete();
            }

            // Favorites do not derive a backdrop: the profile backdrop is
            // computed on read (custom ?? favorite #1).
            //
            // Safety net for the new rule: the custom image belongs to the film
            // that was #1 when it was chosen. When that film leaves position 1,
            // the custom is dropped (unless this request brings a new custom
            // image, which then belongs to the new #1).
            $currentTop1FilmId = DB::table('user_favorite_films')
                ->where('user_id', $userId)
                ->orderBy('position')
                ->value('film_id');
            $requestedCustom = $request->input('backdrop_path');

            if ((string) $previousTop1FilmId !== (string) $currentTop1FilmId) {
                if (!empty($requestedCustom)) {
                    if (str_starts_with($requestedCustom, 'http')) {
                        $requestedCustom = preg_replace('/^https?:\/\/[^\/]+\/storage\//', '', $requestedCustom);
                    }
                } else {
                    $requestedCustom = null;
                }

                DB::table('user_profiles')
                    ->where('user_id', $userId)
                    ->update([
                        'backdrop_path' => $requestedCustom,
                        'updated_at'    => now()
                    ]);
            }

            return response()->json([
                'success' => true,
                'message' => 'Favorites updated successfully'
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to update favorites: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Bio keeps only b / i / u and links with an http(s) href. Everything else
     * is dropped: no scripts, no styles, no event handlers, no other tags or
     * attributes, no javascript:/data: URLs.
     */
    private function sanitizeBio($bio): ?string
    {
        if ($bio === null) {
            return null;
        }

        $text = (string) $bio;
        if (trim($text) === '') {
            return '';
        }

        // Drop whole script/style blocks (their contents must never survive).
        $text = preg_replace('#<(script|style)\b[^>]*>.*?</\1>#is', '', $text) ?? $text;

        // Line breaks are stored as plain newlines.
        $text = preg_replace('#<br\s*/?>#i', "\n", $text) ?? $text;

        // Allow-list tags: only b, i, u and a. Anything else is unwrapped.
        $text = strip_tags($text, '<b><i><u><a>');

        // Formatting tags must not carry attributes.
        $text = preg_replace('#<(b|i|u)\b[^>]*>#i', '<$1>', $text) ?? $text;

        // Drop inline event handlers (onclick, onerror, ...) and any javascript: URL.
        $text = preg_replace('/\son[a-z]+\s*=\s*(?:"[^"]*"|\'[^\']*\'|[^\s>]+)/i', '', $text) ?? $text;
        $text = preg_replace('/javascript\s*:/i', '', $text) ?? $text;

        // Rebuild anchors: keep only http(s) targets, discard every other attribute.
        $text = preg_replace_callback(
            '/<a\b([^>]*)>/i',
            function ($matches) {
                $attributes = $matches[1] ?? '';
                if (preg_match('/href\s*=\s*(?:"([^"]*)"|\'([^\']*)\'|([^\s>]+))/i', $attributes, $href)) {
                    $url = trim($href[1] !== '' ? $href[1] : ($href[2] !== '' ? $href[2] : ($href[3] ?? '')));
                    if (preg_match('#^https?://#i', $url)) {
                        return '<a href="' . e($url) . '">';
                    }
                }
                // No usable http(s) link: drop the tag, keep the text.
                return '';
            },
            $text
        ) ?? $text;

        return trim($text);
    }

    /**
     * Bios are stored as raw allow-listed HTML. Rows written by older clients were
     * saved entity-escaped ("&lt;b&gt;"), which would reach the app as literal tags:
     * decode those once and re-sanitise, so every read returns clean HTML.
     */
    private function normalizeStoredBio($bio): string
    {
        $text = (string) $bio;

        if (trim($text) === '') {
            return '';
        }

        // Sanitise on every read as well: rows written while the old filter was
        // too permissive must never reach a client with raw markup.
        $decoded = str_contains($text, '&lt;')
            ? html_entity_decode($text, ENT_QUOTES | ENT_HTML5, 'UTF-8')
            : $text;

        return $this->sanitizeBio($decoded) ?? '';
    }

    /** Visible characters of a bio, markup excluded (used for the length limit). */
    private function plainBio(?string $bio): string
    {
        if ($bio === null || $bio === '') {
            return '';
        }

        $text = preg_replace('#<br\s*/?>#i', "\n", $bio) ?? $bio;
        return trim(html_entity_decode(strip_tags($text), ENT_QUOTES | ENT_HTML5, 'UTF-8'));
    }

    /**
     * Update user profile
     * 
     * @param Request $request
     * @param int $userId
     * @return \Illuminate\Http\JsonResponse
     */
    public function updateProfile(Request $request, $userId)
    {
        try {
            $username = $request->input('username');
            $bio = $request->input('bio');
            // Bio shares the review storage format (limited HTML), so it is
            // sanitised the same way and its limit counts the visible text only.
            $bio = $this->sanitizeBio($bio);
            if ($bio !== null && $bio !== '' && mb_strlen($this->plainBio($bio)) > 500) {
                return response()->json([
                    'success' => false,
                    'message' => 'Bio maksimal 500 karakter'
                ], 422);
            }
            $location = $request->input('location');
            $backdropEnabled = $request->input('backdrop_enabled', false);

            // Custom backdrop handling. The client sends the custom image back
            // while the film it belongs to is still favorite #1, and sends an
            // explicit clear when that film left position 1.
            $backdropClear = $request->boolean('backdrop_clear');
            $hasBackdropPath = $request->has('backdrop_path');
            $backdropPath = $request->input('backdrop_path');
            if ($hasBackdropPath && $backdropPath && str_starts_with($backdropPath, 'http')) {
                // Convert: http://10.0.2.2:8000/storage/movies/2/backdrop/xxx.webp
                // To:      movies/2/backdrop/xxx.webp
                $backdropPath = preg_replace('/^https?:\/\/[^\/]+\/storage\//', '', $backdropPath);
            }

            // Social link is optional; when sent it must be a plain http/https URL.
            $hasSocialLink = $request->has('social_link');
            $socialLink = $hasSocialLink ? trim((string) $request->input('social_link')) : null;
            if ($socialLink !== null && $socialLink !== '') {
                if (mb_strlen($socialLink) > 100) {
                    return response()->json([
                        'success' => false,
                        'message' => 'Social link maksimal 100 karakter'
                    ], 422);
                }
                if (!preg_match('#^https?://#i', $socialLink)) {
                    return response()->json([
                        'success' => false,
                        'message' => 'Social link harus berupa URL http/https'
                    ], 422);
                }
            }

            // Update username in users table
            if ($username) {
                DB::table('users')
                    ->where('id', $userId)
                    ->update(['username' => $username]);
            }

            // Update or create user profile
            $profile = DB::table('user_profiles')
                ->where('user_id', $userId)
                ->first();

            if ($profile) {
                // Update existing profile
                $updateData = [
                    'bio' => $bio,
                    'location' => $location,
                    'backdrop_enabled' => $backdropEnabled,
                    'updated_at' => now()
                ];
                
                // Also update display_name if username is provided
                if ($username) {
                    $updateData['display_name'] = $username;
                }

                if ($hasSocialLink) {
                    $updateData['social_link'] = $socialLink !== '' ? $socialLink : null;
                }

                // Only an explicit instruction changes the custom backdrop:
                //  - backdrop_clear: the owner film left position 1 -> null;
                //  - backdrop_path: a still valid (or newly picked) custom image.
                if ($backdropClear) {
                    $updateData['backdrop_path'] = null;
                } elseif ($hasBackdropPath) {
                    $updateData['backdrop_path'] = $backdropPath ?: null;
                }
                
                DB::table('user_profiles')
                    ->where('user_id', $userId)
                    ->update($updateData);
            } else {
                // Create new profile
                DB::table('user_profiles')->insert([
                    'user_id' => $userId,
                    'bio' => $bio,
                    'location' => $location,
                    'social_link' => $socialLink !== '' ? $socialLink : null,
                    'backdrop_enabled' => $backdropEnabled,
                    'backdrop_path' => ($hasBackdropPath && !$backdropClear) ? ($backdropPath ?: null) : null,
                    'created_at' => now(),
                    'updated_at' => now()
                ]);
            }

            // The effective backdrop is derived on read, so nothing derived is
            // written back into the custom column here.

            // Get the updated profile photo URL
            $updatedProfile = DB::table('user_profiles')
                ->where('user_id', $userId)
                ->first(['profile_photo']);
            
            $profilePhotoUrl = null;
            if ($updatedProfile && $updatedProfile->profile_photo) {
                $profilePhotoUrl = "http://10.0.2.2:8000/storage/{$updatedProfile->profile_photo}";
            }
            
            return response()->json([
                'success' => true,
                'message' => 'Profile updated successfully',
                'data' => [
                    'profile_photo_url' => $profilePhotoUrl
                ]
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to update profile: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Upload profile photo
     * 
     * @param Request $request
     * @param int $userId
     * @return \Illuminate\Http\JsonResponse
     */
    public function uploadProfilePhoto(Request $request, $userId)
    {
        try {
            if (!$request->hasFile('photo')) {
                return response()->json([
                    'success' => false,
                    'message' => 'No photo uploaded'
                ], 400);
            }

            $file = $request->file('photo');
            
            // Validate file
            if (!$file->isValid()) {
                return response()->json([
                    'success' => false,
                    'message' => 'Invalid file'
                ], 400);
            }

            // Generate unique filename
            $filename = 'profile_' . $userId . '_' . time() . '.' . $file->getClientOriginalExtension();
            
            // Store file in storage/app/public/profiles
            $path = $file->storeAs('profiles', $filename, 'public');

            // Update or create user profile
            $profile = DB::table('user_profiles')
                ->where('user_id', $userId)
                ->first();

            if ($profile) {
                // Delete old photo if exists
                if ($profile->profile_photo && file_exists(storage_path('app/public/' . $profile->profile_photo))) {
                    unlink(storage_path('app/public/' . $profile->profile_photo));
                }

                // Update profile photo path
                DB::table('user_profiles')
                    ->where('user_id', $userId)
                    ->update([
                        'profile_photo' => $path,
                        'updated_at' => now()
                    ]);
            } else {
                // Create new profile
                DB::table('user_profiles')->insert([
                    'user_id' => $userId,
                    'profile_photo' => $path,
                    'created_at' => now(),
                    'updated_at' => now()
                ]);
            }

            // Build full URL - use storage path (no timestamp - let Glide handle caching)
            $photoUrl = "http://10.0.2.2:8000/storage/{$path}";

            return response()->json([
                'success' => true,
                'message' => 'Profile photo uploaded successfully',
                'data' => [
                    'profile_photo_url' => $photoUrl
                ]
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to upload photo: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get profile photo image directly
     * 
     * @param int $userId
     * @return \Illuminate\Http\Response
     */
    public function getProfilePhoto($userId)
    {
        try {
            $profile = DB::table('user_profiles')
                ->where('user_id', $userId)
                ->first(['profile_photo']);

            if (!$profile || !$profile->profile_photo) {
                // Return default image or 404
                return response()->json([
                    'success' => false,
                    'message' => 'No profile photo found'
                ], 404);
            }

            $filePath = storage_path('app/public/' . $profile->profile_photo);
            
            if (!file_exists($filePath)) {
                return response()->json([
                    'success' => false,
                    'message' => 'File not found'
                ], 404);
            }

            // Get file info
            $fileSize = filesize($filePath);
            $mimeType = mime_content_type($filePath);
            
            // Read file content
            $fileContent = file_get_contents($filePath);
            
            // Return file with proper headers and content
            return response($fileContent, 200, [
                'Content-Type' => $mimeType,
                'Content-Length' => strlen($fileContent),
                'Cache-Control' => 'no-cache, no-store, must-revalidate',
                'Pragma' => 'no-cache',
                'Expires' => '0'
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to get photo: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get user favorite films with full details
     * 
     * @param int $userId
     * @return \Illuminate\Http\JsonResponse
     */
    public function getFavorites($userId)
    {
        try {
            $favorites = DB::table('user_favorite_films as uf')
                ->join('movies as m', 'uf.film_id', '=', 'm.id')
                ->leftJoin('movie_media as mm_poster', function($join) {
                    $join->on('m.id', '=', 'mm_poster.movie_id')
                         ->where('mm_poster.media_type', '=', 'poster')
                         ->where('mm_poster.is_default', '=', 1);
                })
                ->leftJoin('movie_media as mm_backdrop', function($join) {
                    $join->on('m.id', '=', 'mm_backdrop.movie_id')
                         ->where('mm_backdrop.media_type', '=', 'backdrop')
                         ->where('mm_backdrop.is_default', '=', 1);
                })
                ->where('uf.user_id', $userId)
                ->orderBy('uf.position')
                ->get([
                    'uf.id as favorite_id',
                    'm.id',
                    'm.title',
                    'm.release_year as year',
                    'mm_poster.media_path as poster_path',
                    'mm_backdrop.media_path as backdrop_path',
                    'uf.position'
                ]);

            // Build full URLs for poster and backdrop
            $favorites = $favorites->map(function($fav) {
                if ($fav->poster_path && !str_starts_with($fav->poster_path, 'http')) {
                    $fav->poster_path = "http://10.0.2.2:8000/storage/{$fav->poster_path}";
                }
                if ($fav->backdrop_path && !str_starts_with($fav->backdrop_path, 'http')) {
                    $fav->backdrop_path = "http://10.0.2.2:8000/storage/{$fav->backdrop_path}";
                }
                return $fav;
            });

            return response()->json([
                'success' => true,
                'data' => $favorites
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to fetch favorites: ' . $e->getMessage()
            ], 500);
        }
    }
    
    /**
     * Delete profile photo and set to default
     * 
     * @param int $userId
     * @return \Illuminate\Http\JsonResponse
     */
    public function deleteProfilePhoto($userId)
    {
        try {
            // Get current profile
            $profile = DB::table('user_profiles')
                ->where('user_id', $userId)
                ->first();

            if ($profile) {
                // Delete old photo file if exists
                if ($profile->profile_photo && file_exists(storage_path('app/public/' . $profile->profile_photo))) {
                    unlink(storage_path('app/public/' . $profile->profile_photo));
                }

                // Set profile_photo to null
                DB::table('user_profiles')
                    ->where('user_id', $userId)
                    ->update([
                        'profile_photo' => null,
                        'updated_at' => now()
                    ]);
            }

            return response()->json([
                'success' => true,
                'message' => 'Profile photo reset to default'
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to delete profile photo: ' . $e->getMessage()
            ], 500);
        }
    }

    public function updateBackdrop(Request $request, $userId)
    {
        try {
            // Only this endpoint writes user_profiles.backdrop_path: it is the
            // one place where the user explicitly picks a custom backdrop, so
            // the column means exactly "custom or null".
            $reset = $request->boolean('reset');
            $backdropPath = $request->input('backdrop_path');

            if ($reset) {
                // Reset/hapus backdrop kustom: back to null, so the profile
                // follows favorite #1 again.
                DB::table('user_profiles')
                    ->where('user_id', $userId)
                    ->update([
                        'backdrop_path' => null,
                        'updated_at' => now()
                    ]);

                return response()->json([
                    'success' => true,
                    'message' => 'Custom backdrop cleared'
                ]);
            }

            if (!$backdropPath) {
                return response()->json([
                    'success' => false,
                    'message' => 'Backdrop path is required'
                ], 400);
            }

            // Extract relative path if full URL is provided
            // Convert: http://10.0.2.2:8000/storage/movies/2/backdrop/xxx.webp
            // To: movies/2/backdrop/xxx.webp
            if (str_starts_with($backdropPath, 'http')) {
                // Remove base URL part
                $backdropPath = preg_replace('/^https?:\/\/[^\/]+\/storage\//', '', $backdropPath);
            }
            
            // Update backdrop_path in user_profiles
            // First check if profile exists
            $profile = DB::table('user_profiles')->where('user_id', $userId)->first();
            
            if ($profile) {
                DB::table('user_profiles')
                    ->where('user_id', $userId)
                    ->update([
                        'backdrop_path' => $backdropPath,
                        'backdrop_enabled' => true,
                        'updated_at' => now()
                    ]);
            } else {
                // Create profile if not exists
                DB::table('user_profiles')->insert([
                    'user_id' => $userId,
                    'backdrop_path' => $backdropPath,
                    'backdrop_enabled' => true,
                    'created_at' => now(),
                    'updated_at' => now()
                ]);
            }
            
            return response()->json([
                'success' => true,
                'message' => 'Backdrop updated successfully'
            ]);
            
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to update backdrop: ' . $e->getMessage()
            ], 500);
        }
    }

    /** Public storage URL for a (relative or absolute) media path. */
    private function storageUrl(?string $path): ?string
    {
        if (empty($path)) {
            return null;
        }

        return str_starts_with($path, 'http')
            ? $path
            : "http://10.0.2.2:8000/storage/{$path}";
    }

    /**
     * Default backdrop media path of the user's current favorite #1.
     * Used only to compute the EFFECTIVE backdrop on read; never persisted.
     */
    private function favoriteDefaultBackdropPath(int $userId): ?string
    {
        $firstFavorite = DB::table('user_favorite_films')
            ->where('user_id', $userId)
            ->orderBy('position')
            ->first();

        if (!$firstFavorite) {
            return null;
        }

        return DB::table('movie_media')
            ->where('movie_id', $firstFavorite->film_id)
            ->where('media_type', 'backdrop')
            ->where('is_default', 1)
            ->value('media_path');
    }
}
