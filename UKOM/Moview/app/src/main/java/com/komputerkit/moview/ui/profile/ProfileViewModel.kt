package com.komputerkit.moview.ui.profile

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.komputerkit.moview.data.api.FilmListDto
import com.komputerkit.moview.data.model.FilmList
import com.komputerkit.moview.data.model.Movie
import com.komputerkit.moview.data.repository.MovieRepository
import com.komputerkit.moview.util.AppCache
import com.komputerkit.moview.util.ServerConfig
import com.komputerkit.moview.util.applyCustomMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ProfileViewModel(application: Application) : AndroidViewModel(application) {
    
    private val repository = MovieRepository()
    private val prefs = application.getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)

    private var loadedKey: String? = null
    private var lastLoadedAt: Long = 0L
    private var lastLoadedVersion: Long = -1L
    private var loadJob: Job? = null

    private companion object {
        const val CACHE_TTL_MS = 120_000L
    }

    private fun <T> MutableLiveData<T>.postIfChanged(value: T) {
        if (this.value != value) postValue(value)
    }
    
    var savedScrollY: Int = 0
    
    private val _favoriteMovies = MutableLiveData<List<Movie>>()
    val favoriteMovies: LiveData<List<Movie>> = _favoriteMovies
    
    private val _recentActivity = MutableLiveData<List<com.komputerkit.moview.data.model.DiaryEntry>>()
    val recentActivity: LiveData<List<com.komputerkit.moview.data.model.DiaryEntry>> = _recentActivity
    
    private val _userName = MutableLiveData<String>()
    val userName: LiveData<String> = _userName

    /** Official (verified) account badge for the profile header. */
    private val _isOfficial = MutableLiveData(false)
    val isOfficial: LiveData<Boolean> = _isOfficial
    
    private val _bio = MutableLiveData<String>()
    val bio: LiveData<String> = _bio
    
    private val _location = MutableLiveData<String>()
    val location: LiveData<String> = _location
    
    private val _socialLink = MutableLiveData<String>()
    val socialLink: LiveData<String> = _socialLink
    
    private val _stats = MutableLiveData<UserStats>()
    val stats: LiveData<UserStats> = _stats

    /** Pinned lists shown below the rating distribution (max 2). */
    private val _pinnedLists = MutableLiveData<List<FilmList>>(emptyList())
    val pinnedLists: LiveData<List<FilmList>> = _pinnedLists
    
    private val _profilePhotoUrl = MutableLiveData<String?>()
    val profilePhotoUrl: LiveData<String?> = _profilePhotoUrl
    
    private val _backdropUrl = MutableLiveData<String?>()
    val backdropUrl: LiveData<String?> = _backdropUrl
    
    private val _isFollowing = MutableLiveData<Boolean>()
    val isFollowing: LiveData<Boolean> = _isFollowing
    
    private val _followActionResult = MutableLiveData<FollowActionResult?>()
    val followActionResult: LiveData<FollowActionResult?> = _followActionResult

    /** True while a (re)load is running; drives the pull-to-refresh spinner. */
    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    /**
     * True until the FIRST profile payload is fully applied (header, stats,
     * rating distribution, favorites + their review flags, pinned lists and
     * recent activity). The skeleton is bound to this, not to whichever
     * section happens to arrive first.
     */
    private val _initialLoading = MutableLiveData(true)
    val initialLoading: LiveData<Boolean> = _initialLoading
    
    /** Silent refresh used on tab resume: keeps cached data visible. */
    fun refreshIfStale(userId: Int) {
        val targetUserId = if (userId > 0) userId else prefs.getInt("userId", 0)
        if (targetUserId == 0) return
        val key = "profile|$targetUserId"
        val hasData = key == loadedKey && _userName.value != null
        if (!hasData) {
            loadProfileData(targetUserId)
            return
        }
        val stale = System.currentTimeMillis() - lastLoadedAt > CACHE_TTL_MS ||
            AppCache.version != lastLoadedVersion
        if (stale) loadProfileData(targetUserId, force = true, silent = true)
    }

    fun loadProfileData(userId: Int, force: Boolean = false, silent: Boolean = false) {
        val targetUserId = if (userId > 0) userId else prefs.getInt("userId", 0)
        
        Log.d("ProfileViewModel", "=== START Loading profile for userId: $targetUserId ===")
        Log.d("ProfileViewModel", "SharedPreferences keys: ${prefs.all.keys}")
        
        if (targetUserId == 0) {
            // No user logged in, show empty state or use from SharedPreferences
            Log.w("ProfileViewModel", "No userId found, trying fallback")
            val username = prefs.getString("username", "User") ?: "User"
            _userName.postIfChanged(username)
            _isOfficial.postIfChanged(false)
            _pinnedLists.postIfChanged(emptyList())
            _initialLoading.value = false
            return
        }

        val key = "profile|$targetUserId"
        if (force) loadJob?.cancel()
        if (loadJob?.isActive == true) return
        if (!force && key == loadedKey && _favoriteMovies.value != null) return
        val hasExisting = key == loadedKey && _userName.value != null
        if (!silent) _isLoading.value = true
        if (!hasExisting) _initialLoading.value = true
        loadJob = viewModelScope.launch {
            try {
                Log.d("ProfileViewModel", "Calling API getUserProfile...")
                val profileData = repository.getUserProfile(
                    targetUserId,
                    prefs.getInt("userId", 0).takeIf { it > 0 }
                )
                
                Log.d("ProfileViewModel", "Profile data received: $profileData")
                Log.d("ProfileViewModel", "Is null? ${profileData == null}")
                
                if (profileData != null) {
                    // Update UI dari API response
                    val displayName = if (!profileData.profile.display_name.isNullOrBlank()) {
                        profileData.profile.display_name
                    } else {
                        profileData.user.username
                    }
                    
                    Log.d("ProfileViewModel", "=== Setting Profile Data ===")
                    Log.d("ProfileViewModel", "Username: $displayName")
                    Log.d("ProfileViewModel", "Bio: ${profileData.profile.bio}")
                    Log.d("ProfileViewModel", "Photo URL: ${profileData.profile.profile_photo_url}")
                    Log.d("ProfileViewModel", "Backdrop URL: ${profileData.profile.backdrop_url}")
                    Log.d("ProfileViewModel", "Favorites count: ${profileData.favorites.size}")
                    
                    _userName.postIfChanged(displayName)
                    _isOfficial.postIfChanged(profileData.user.is_official)
                    _pinnedLists.postIfChanged(profileData.pinned_lists.map { it.toPinnedList() })
                    _bio.postIfChanged(profileData.profile.bio ?: "")
                    _location.postIfChanged(profileData.profile.location ?: "")
                    _socialLink.postIfChanged(profileData.profile.social_link ?: "")
                    
                    // Set profile photo URL, use default drawable if null
                    _profilePhotoUrl.postIfChanged(profileData.profile.profile_photo_url)

                    // Same single rule as the Edit Profile header: a stored
                    // custom backdrop wins, otherwise favorite #1's default.
                    // Nothing derived is ever stored, so a reorder is enough to
                    // change the backdrop while no custom image is set.
                    val backdropSlots = profileData.favorites
                        .sortedBy { it.position }
                        .mapIndexed { index, fav ->
                            FavoriteSlot(
                                index,
                                Movie(
                                    id = fav.id,
                                    title = fav.title,
                                    posterUrl = fav.poster_path ?: "",
                                    backdropUrl = fav.backdrop_path ?: "",
                                    averageRating = 0f,
                                    genre = "",
                                    releaseYear = fav.year,
                                    description = ""
                                )
                            )
                        }
                    val effectiveBackdrop = if (profileData.profile.backdrop_enabled) {
                        // The stored custom image belongs to the film stored at
                        // favorite #1 (the backend drops it when that film moves).
                        val top1FilmId = backdropSlots.firstOrNull { it.movie != null }?.movie?.id
                        ProfileBackdropResolver.resolve(
                            profileData.profile.custom_backdrop_url,
                            top1FilmId,
                            backdropSlots
                        ) ?: profileData.profile.backdrop_url
                    } else {
                        null
                    }
                    _backdropUrl.postIfChanged(effectiveBackdrop)
                    
                    // Favorites need one "has review?" lookup per film. Run them
                    // in parallel with the diary request instead of one-after-another,
                    // so the first full payload arrives as one batch.
                    val favoritesDeferred = async {
                        coroutineScope {
                            profileData.favorites.map { fav ->
                                async {
                                    val userReview = try {
                                        repository.getUserReviewForMovie(targetUserId, fav.id)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        null
                                    }

                                    Movie(
                                        id = fav.id,
                                        title = fav.title,
                                        posterUrl = fav.poster_path ?: "",
                                        averageRating = 0f,
                                        genre = "",
                                        releaseYear = fav.year,
                                        description = "",
                                        hasReview = userReview != null,
                                        reviewId = userReview?.review_id ?: 0,
                                        userRating = 0f,
                                        favoriteId = fav.favorite_id
                                    )
                                }
                            }.awaitAll()
                        }
                    }
                    val diaryDeferred = async {
                        try {
                            repository.getUserDiary(targetUserId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e("ProfileViewModel", "Error loading recent activity", e)
                            emptyList()
                        }
                    }

                    val rawFavorites = favoritesDeferred.await()
                    val favCustomMedia = repository.batchCustomMedia(
                        targetUserId, rawFavorites.map { it.id }, "favorites"
                    )
                    val favorites = rawFavorites.applyCustomMedia(favCustomMedia)
                    Log.d("ProfileViewModel", "Posting ${favorites.size} favorites")
                    _favoriteMovies.postIfChanged(favorites)

                    // Stats dari API (header, statistics and rating distribution
                    // all arrive in the same profile response).
                    Log.d("ProfileViewModel", "Stats - Films: ${profileData.statistics.films}, Diary: ${profileData.statistics.diary}")
                    _stats.postIfChanged(UserStats(
                        films = profileData.statistics.films,
                        diary = profileData.statistics.diary,
                        reviews = profileData.statistics.reviews,
                        watchlist = profileData.statistics.watchlist,
                        lists = profileData.statistics.lists,
                        likes = profileData.statistics.likes,
                        followers = profileData.statistics.followers,
                        following = profileData.statistics.following,
                        totalRatings = profileData.statistics.total_ratings ?: 0,
                        ratingDistribution = buildRatingDistribution(profileData.statistics.rating_distribution)
                    ))

                    // Recent activity (parallel fetch started above).
                    val diaryEntries = diaryDeferred.await()
                    _recentActivity.postIfChanged(diaryEntries.take(4))
                    Log.d("ProfileViewModel", "Loaded ${diaryEntries.take(4).size} recent diary entries")

                    Log.d("ProfileViewModel", "=== Profile data loaded successfully ===")
                } else {
                    // API call failed, bisa tampilkan error atau fallback
                    Log.e("ProfileViewModel", "!!! Profile data is NULL from API !!!")
                    if (!silent && !hasExisting) {
                        val fallbackUsername = prefs.getString("username", "User") ?: "User"
                        _userName.postIfChanged(fallbackUsername)
                        _isOfficial.postIfChanged(false)
                        _pinnedLists.postIfChanged(emptyList())
                        _favoriteMovies.postIfChanged(emptyList())
                        _recentActivity.postIfChanged(emptyList())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ProfileViewModel", "!!! EXCEPTION loading profile !!!", e)
                Log.e("ProfileViewModel", "Error message: ${e.message}")
                Log.e("ProfileViewModel", "Stack trace: ${e.stackTraceToString()}")
                e.printStackTrace()
                // Failed silent refresh keeps the cached profile on screen.
                if (!silent && !hasExisting) {
                    val fallbackUsername = prefs.getString("username", "User") ?: "User"
                    _userName.postIfChanged(fallbackUsername)
                    _isOfficial.postIfChanged(false)
                    _pinnedLists.postIfChanged(emptyList())
                    _favoriteMovies.postIfChanged(emptyList())
                    _recentActivity.postIfChanged(emptyList())
                }
            } finally {
                if (isActive) {
                    _isLoading.postIfChanged(false)
                    // Only now is the first paint complete: the fragment dismisses
                    // the skeleton on this flag, never on the first section.
                    _initialLoading.postIfChanged(false)
                }
            }
            loadedKey = key
            lastLoadedAt = System.currentTimeMillis()
            lastLoadedVersion = AppCache.version
        }
    }
    
    fun checkFollowStatus(currentUserId: Int, targetUserId: Int) {
        Log.d("ProfileViewModel", "=== Checking Follow Status ===")
        Log.d("ProfileViewModel", "Current User: $currentUserId, Target User: $targetUserId")
        viewModelScope.launch {
            try {
                val following = repository.isFollowing(currentUserId, targetUserId)
                Log.d("ProfileViewModel", "Follow status result: $following")
                _isFollowing.postIfChanged(following)
                Log.d("ProfileViewModel", "Posted follow status to LiveData: $following")
            } catch (e: Exception) {
                Log.e("ProfileViewModel", "Error checking follow status", e)
                Log.e("ProfileViewModel", "Error message: ${e.message}")
                _isFollowing.postIfChanged(false)
            }
        }
    }
    
    fun toggleFollow(currentUserId: Int, targetUserId: Int) {
        viewModelScope.launch {
            try {
                val currentStatus = _isFollowing.value ?: false
                val success = if (currentStatus) {
                    // Currently following, so unfollow
                    repository.unfollowUser(currentUserId, targetUserId)
                } else {
                    // Not following, so follow
                    repository.followUser(currentUserId, targetUserId)
                }
                
                if (success) {
                    val newStatus = !currentStatus
                    _isFollowing.postIfChanged(newStatus)
                    _followActionResult.postIfChanged(FollowActionResult.Success(newStatus))
                    Log.d("ProfileViewModel", "Follow toggled successfully. New status: $newStatus")
                } else {
                    _followActionResult.postIfChanged(FollowActionResult.Error("Failed to update follow status"))
                    Log.e("ProfileViewModel", "Failed to toggle follow")
                }
            } catch (e: Exception) {
                Log.e("ProfileViewModel", "Error toggling follow", e)
                _followActionResult.postIfChanged(FollowActionResult.Error("Error: ${e.message}"))
            }
        }
    }
    
    fun clearFollowActionResult() {
        _followActionResult.value = null
    }
}

data class UserStats(
    val films: Int,
    val diary: Int,
    val reviews: Int,
    val watchlist: Int,
    val lists: Int,
    val likes: Int,
    val followers: Int,
    val following: Int,
    val totalRatings: Int,
    val ratingDistribution: List<Int> = List(10) { 0 }  // 10 buckets: 0.5, 1.0, ..., 5.0
)

private fun buildRatingDistribution(distribution: Map<String, Int>?): List<Int> {
    val buckets = mutableListOf<Int>()
    for (n in 1..10) {
        val i = n * 0.5
        val key = if (i % 1.0 == 0.0) i.toInt().toString() else i.toString()
        buckets.add(distribution?.get(key) ?: 0)
    }
    return buckets
}

sealed class FollowActionResult {
    data class Success(val isFollowing: Boolean) : FollowActionResult()
    data class Error(val message: String) : FollowActionResult()
}

/** Profile pinned-list payload -> the shared FilmList row model. */
private fun FilmListDto.toPinnedList() = FilmList(
    id = id,
    userId = user_id,
    ownerUsername = user?.username,
    ownerAvatarUrl = user?.profile_photo?.let { ServerConfig.fixUrl(it) },
    ownerIsOfficial = user?.is_official == true,
    title = title.orEmpty(),
    description = description,
    type = type ?: FilmList.TYPE_PLAIN,
    visibility = visibility ?: FilmList.VISIBILITY_PUBLIC,
    useBackdrop = use_backdrop,
    backdropMediaId = backdrop_media_id,
    itemsCount = items_count,
    posterUrl = poster_url?.let { ServerConfig.fixUrl(it) },
    backdropUrl = backdrop_url?.let { ServerConfig.fixUrl(it) },
    posterUrls = poster_urls.orEmpty()
        .mapNotNull { url -> url.takeIf { it.isNotBlank() }?.let { ServerConfig.fixUrl(it) } },
    containsMovie = contains_movie,
    isPinned = is_pinned
)

