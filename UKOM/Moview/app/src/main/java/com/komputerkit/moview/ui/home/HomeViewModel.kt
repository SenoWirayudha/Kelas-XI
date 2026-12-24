package com.komputerkit.moview.ui.home

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.komputerkit.moview.data.model.FriendActivity
import com.komputerkit.moview.data.model.Movie
import com.komputerkit.moview.data.model.Review
import com.komputerkit.moview.data.model.TheatricalMovie
import com.komputerkit.moview.data.model.toModel
import com.komputerkit.moview.data.repository.MovieRepository
import com.komputerkit.moview.util.AppCache
import com.komputerkit.moview.util.ServerConfig
import com.komputerkit.moview.util.applyCustomMedia
import com.komputerkit.moview.util.resolveMediaUrl
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

class HomeViewModel(
    application: Application,
    private val savedState: SavedStateHandle
) : AndroidViewModel(application) {
    
    private val repository = MovieRepository()
    private var userId: Int = 0
    private var lastLoadedAt: Long = 0L
    private var lastLoadedVersion: Long = -1L
    private var retryCount = 0
    private val maxRetries = 2

    /**
     * Home tab that must survive navigating to a sub-screen and back, plus
     * rotation / process death: 0 = Social, 1 = Review, 2 = List.
     * Kept in SavedStateHandle so the ViewModel's saved state restores it.
     */
    var homeTabPosition: Int
        get() = savedState.get<Int>(KEY_HOME_TAB) ?: 0
        set(value) {
            savedState[KEY_HOME_TAB] = value
        }

    /** First visible row + pixel offset of the Review tab list (0 when never scrolled). */
    var reviewScrollPosition: Int
        get() = savedState.get<Int>(KEY_REVIEW_POS) ?: 0
        set(value) {
            savedState[KEY_REVIEW_POS] = value
        }

    var reviewScrollOffset: Int
        get() = savedState.get<Int>(KEY_REVIEW_OFFSET) ?: 0
        set(value) {
            savedState[KEY_REVIEW_OFFSET] = value
        }

    /** First visible row + pixel offset of the List tab list. */
    var listScrollPosition: Int
        get() = savedState.get<Int>(KEY_LIST_POS) ?: 0
        set(value) {
            savedState[KEY_LIST_POS] = value
        }

    var listScrollOffset: Int
        get() = savedState.get<Int>(KEY_LIST_OFFSET) ?: 0
        set(value) {
            savedState[KEY_LIST_OFFSET] = value
        }

    private companion object {
        const val KEY_HOME_TAB = "home_tab_position"
        const val KEY_REVIEW_POS = "home_review_scroll_position"
        const val KEY_REVIEW_OFFSET = "home_review_scroll_offset"
        const val KEY_LIST_POS = "home_list_scroll_position"
        const val KEY_LIST_OFFSET = "home_list_scroll_offset"
        const val CACHE_TTL_MS = 120_000L
    }
    
    init {
        android.util.Log.d("HomeViewModel", "Initialized")
    }
    
    private val _popularMovies = MutableLiveData<List<Movie>>()
    val popularMovies: LiveData<List<Movie>> = _popularMovies
    
    private val _friendActivities = MutableLiveData<List<FriendActivity>>()
    val friendActivities: LiveData<List<FriendActivity>> = _friendActivities

    private val _nowShowingMovies = MutableLiveData<List<TheatricalMovie>>()
    val nowShowingMovies: LiveData<List<TheatricalMovie>> = _nowShowingMovies

    private val _upcomingMovies = MutableLiveData<List<TheatricalMovie>>()
    val upcomingMovies: LiveData<List<TheatricalMovie>> = _upcomingMovies

    private val _comingSoonMovies = MutableLiveData<List<TheatricalMovie>>()
    val comingSoonMovies: LiveData<List<TheatricalMovie>> = _comingSoonMovies

    private val _events = MutableLiveData<List<com.komputerkit.moview.data.model.EventItem>>()
    val events: LiveData<List<com.komputerkit.moview.data.model.EventItem>> = _events

    private val _popularReviews = MutableLiveData<List<Review>>()
    val popularReviews: LiveData<List<Review>> = _popularReviews

    /** Home > Review > "New from friends": latest reviews by followed users. */
    private val _friendsReviews = MutableLiveData<List<Review>>()
    val friendsReviews: LiveData<List<Review>> = _friendsReviews

    /** Home > List sections (popular this week / new from friends / popular with friends). */
    private val _popularLists = MutableLiveData<List<com.komputerkit.moview.data.model.FilmList>>()
    val popularLists: LiveData<List<com.komputerkit.moview.data.model.FilmList>> = _popularLists

    private val _listsFromFriends = MutableLiveData<List<com.komputerkit.moview.data.model.FilmList>>()
    val listsFromFriends: LiveData<List<com.komputerkit.moview.data.model.FilmList>> = _listsFromFriends

    private val _listsPopularWithFriends = MutableLiveData<List<com.komputerkit.moview.data.model.FilmList>>()
    val listsPopularWithFriends: LiveData<List<com.komputerkit.moview.data.model.FilmList>> = _listsPopularWithFriends

    private val _listsLoaded = MutableLiveData(false)
    val listsLoaded: LiveData<Boolean> = _listsLoaded

    private val _popularWithFriends = MutableLiveData<List<Movie>>()
    val popularWithFriends: LiveData<List<Movie>> = _popularWithFriends

    private val _filmInterest = MutableLiveData<List<Movie>>()
    val filmInterest: LiveData<List<Movie>> = _filmInterest

    private val _reviewsLoaded = MutableLiveData(false)
    val reviewsLoaded: LiveData<Boolean> = _reviewsLoaded

    private var reviewsLoading = false
    private var listsLoading = false

    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading
    
    private val _error = MutableLiveData<String?>()
    val error: LiveData<String?> = _error
    
    var savedScrollY: Int = 0

    fun setUserId(id: Int) {
        android.util.Log.d("HomeViewModel", "Setting userId: $id")
        userId = id
        // Only load if data hasn't been fetched yet; on back-navigation the ViewModel
        // survives so we preserve the cached data (and scroll position).
        if (_popularMovies.value.isNullOrEmpty()) {
            loadData()
        }
        if (_events.value == null) {
            loadEvents()
        }
        if (_popularWithFriends.value == null && _filmInterest.value == null) {
            loadSocialSections()
        }
    }

    /**
     * Called on tab resume. Keeps cached data on screen and only refreshes in
     * the background when older than 2 minutes or after a data-changing action.
     */
    fun onTabResumed() {
        if (userId == 0) return
        if (_popularMovies.value.isNullOrEmpty()) {
            setUserId(userId)
            return
        }
        val stale = System.currentTimeMillis() - lastLoadedAt > CACHE_TTL_MS ||
            AppCache.version != lastLoadedVersion
        if (stale) refreshData(silent = true)
    }
    
    private fun loadData(silent: Boolean = false) {
        viewModelScope.launch {
            try {
                android.util.Log.d("HomeViewModel", "Loading data for userId: $userId (attempt ${retryCount + 1})")
                if (!silent) _isLoading.value = true
                if (!silent) _error.value = null
                
                // Load data dari API
                val movies = repository.getPopularMoviesThisWeek()
                android.util.Log.d("HomeViewModel", "Loaded ${movies.size} popular movies")
                
                val activities = if (userId > 0) {
                    android.util.Log.d("HomeViewModel", "Fetching friend activities for user $userId")
                    val result = repository.getFriendsActivity(userId)
                    android.util.Log.d("HomeViewModel", "Received ${result.size} friend activities")
                    result
                } else {
                    android.util.Log.w("HomeViewModel", "User ID is 0, not fetching friend activities")
                    emptyList()
                }
                
                val nowShowing = repository.getNowShowingMovies(limit = 10)
                val upcoming = repository.getUpcomingMovies()
                val comingSoon = repository.getComingSoonMovies()

                // Apply custom media (films-type) for the current user's personalizations
                val theatricalIds = (nowShowing.map { it.id } + upcoming.map { it.id } + comingSoon.map { it.id }).distinct()
                val activityIds = activities.map { it.movie.id }
                val allFilmIds = (movies.map { it.id } + theatricalIds + activityIds).distinct()
                val customMedia = if (userId > 0 && allFilmIds.isNotEmpty()) {
                    repository.batchCustomMedia(userId, allFilmIds, "films")
                } else emptyMap()

                val nextPopular = movies.applyCustomMedia(customMedia)
                if (_popularMovies.value != nextPopular) _popularMovies.value = nextPopular
                // Friend activity cards show the film poster too, so they use the
                // same custom-poster resolver as every other poster row.
                val activityMovies = activities.map { it.movie }
                    .applyCustomMedia(customMedia)
                    .associateBy { it.id }
                val nextActivities = activities.map { activity ->
                    activityMovies[activity.movie.id]?.let { activity.copy(movie = it) } ?: activity
                }
                if (_friendActivities.value != nextActivities) _friendActivities.value = nextActivities
                val nextNowShowing = nowShowing.map { movie ->
                    val entry = customMedia[movie.id] ?: return@map movie
                    val customPoster = entry.poster?.takeIf { !it.is_default }?.path?.let { resolveMediaUrl(it) }
                    if (customPoster != null) movie.copy(posterUrl = customPoster) else movie
                }
                if (_nowShowingMovies.value != nextNowShowing) _nowShowingMovies.value = nextNowShowing
                val nextUpcoming = upcoming.map { movie ->
                    val entry = customMedia[movie.id] ?: return@map movie
                    val customPoster = entry.poster?.takeIf { !it.is_default }?.path?.let { resolveMediaUrl(it) }
                    if (customPoster != null) movie.copy(posterUrl = customPoster) else movie
                }
                if (_upcomingMovies.value != nextUpcoming) _upcomingMovies.value = nextUpcoming
                val nextComingSoon = comingSoon.map { movie ->
                    val entry = customMedia[movie.id] ?: return@map movie
                    val customPoster = entry.poster?.takeIf { !it.is_default }?.path?.let { resolveMediaUrl(it) }
                    if (customPoster != null) movie.copy(posterUrl = customPoster) else movie
                }
                if (_comingSoonMovies.value != nextComingSoon) _comingSoonMovies.value = nextComingSoon
                lastLoadedAt = System.currentTimeMillis()
                lastLoadedVersion = AppCache.version
                retryCount = 0
                android.util.Log.d("HomeViewModel", "Data loaded successfully")
                
            } catch (e: Exception) {
                android.util.Log.e("HomeViewModel", "Error loading data (attempt ${retryCount + 1})", e)
                // A silent background refresh must never wipe what is already on screen.
                if (silent) return@launch
                
                if (retryCount < maxRetries) {
                    retryCount++
                    _isLoading.value = false
                    kotlinx.coroutines.delay(500)
                    loadData()
                    return@launch
                }
                
                _error.value = "Failed to load data: ${e.message}"
                retryCount = 0
                e.printStackTrace()
            } finally {
                if (!silent) _isLoading.value = false
            }
        }
    }
    
    fun refreshData(silent: Boolean = false) {
        loadData(silent)
        loadEvents(silent)
        loadSocialSections(silent)
        if (_reviewsLoaded.value == true) loadReviews(silent)
        if (_listsLoaded.value == true) loadLists(silent)
    }

    /** "Popular with Friends" + "Film Interest" (computed server-side). */
    fun loadSocialSections(silent: Boolean = false) {
        viewModelScope.launch {
            val friends = repository.getPopularWithFriends(userId)
            val interest = repository.getFilmInterest(userId)

            // Same custom-poster resolver as the other poster rows (film detail,
            // lists, filmography, profile): custom poster when the user set one
            // for that film, otherwise the film's default poster.
            val filmIds = (friends.map { it.id } + interest.map { it.id }).distinct()
            val customMedia = if (userId > 0 && filmIds.isNotEmpty()) {
                repository.batchCustomMedia(userId, filmIds, "films")
            } else emptyMap()

            val nextFriends = friends.applyCustomMedia(customMedia)
            val nextInterest = interest.applyCustomMedia(customMedia)
            if (_popularWithFriends.value != nextFriends) _popularWithFriends.postValue(nextFriends)
            if (_filmInterest.value != nextInterest) _filmInterest.postValue(nextInterest)
            lastLoadedAt = System.currentTimeMillis()
            lastLoadedVersion = AppCache.version
        }
    }

    /** Festivals shown at the top of the Bioskop tab. */
    fun loadEvents(silent: Boolean = false) {
        viewModelScope.launch {
            val nextEvents = repository.getEvents()
            if (_events.value != nextEvents) _events.postValue(nextEvents)
            lastLoadedAt = System.currentTimeMillis()
            lastLoadedVersion = AppCache.version
        }
    }

    /** First load only: the Review tab is fetched when the user opens it. */
    fun ensurePopularReviews() {
        if (_reviewsLoaded.value != true && !reviewsLoading) loadReviews()
    }

    /**
     * Loads both Home > Review sections at once (no pagination: 10 rows each).
     * "Popular this week" = published reviews ranked by the likes they received
     * in the last 7 days. "New from friends" = newest reviews from followed users.
     */
    fun loadReviews(silent: Boolean = false) {
        if (reviewsLoading) return
        reviewsLoading = true

        viewModelScope.launch {
            try {
                val popularResponse = repository.getPopularReviews()
                val friendsResponse = if (userId > 0) {
                    repository.getReviewsFromFriends(userId)
                } else null

                if (popularResponse?.success == true) {
                    val nextPopular = popularResponse.data.orEmpty().map { it.toReview() }
                    if (_popularReviews.value != nextPopular) _popularReviews.postValue(nextPopular)
                }
                if (friendsResponse?.success == true) {
                    val nextFriends = friendsResponse.data.orEmpty().map { it.toReview() }
                    if (_friendsReviews.value != nextFriends) _friendsReviews.postValue(nextFriends)
                }
                if (_reviewsLoaded.value != true) _reviewsLoaded.value = true
                lastLoadedAt = System.currentTimeMillis()
                lastLoadedVersion = AppCache.version
            } finally {
                reviewsLoading = false
            }
        }
    }

    /** First load only: the List tab is fetched when the user opens it. */
    fun ensureHomeLists() {
        if (_listsLoaded.value != true && !listsLoading) loadLists()
    }

    /**
     * Loads the three Home > List sections in one request (10 rows each).
     * Sections without rows stay empty and the fragment hides them entirely.
     */
    fun loadLists(silent: Boolean = false) {
        if (listsLoading) return
        listsLoading = true

        viewModelScope.launch {
            try {
                val sections = if (userId > 0) repository.getHomeListSections(userId) else null
                if (sections != null) {
                    val nextPopular = sections.popular_this_week.orEmpty().map { it.toModel() }
                    val nextFriends = sections.new_from_friends.orEmpty().map { it.toModel() }
                    val nextFriendsPopular = sections.popular_with_friends.orEmpty().map { it.toModel() }
                    if (_popularLists.value != nextPopular) _popularLists.postValue(nextPopular)
                    if (_listsFromFriends.value != nextFriends) _listsFromFriends.postValue(nextFriends)
                    if (_listsPopularWithFriends.value != nextFriendsPopular) {
                        _listsPopularWithFriends.postValue(nextFriendsPopular)
                    }
                    lastLoadedAt = System.currentTimeMillis()
                    lastLoadedVersion = AppCache.version
                }
                if (_listsLoaded.value != true) _listsLoaded.value = true
            } finally {
                listsLoading = false
            }
        }
    }

    private fun com.komputerkit.moview.data.api.UserReviewDto.toReview(): Review {
        val watched = watched_at ?: created_at
        return Review(
            id = review_id,
            movie = Movie(
                id = id,
                title = title,
                posterUrl = ServerConfig.resolveStorageUrl(poster_path),
                averageRating = rating ?: 0f,
                genre = "",
                releaseYear = year.toIntOrNull() ?: 0,
                description = "",
                backdropUrl = backdrop_path?.takeIf { it.isNotBlank() }
                    ?.let { ServerConfig.resolveStorageUrl(it) }
            ),
            rating = rating ?: 0f,
            reviewText = content,
            reviewDate = watched,
            dateLabel = formatDateLabel(watched),
            userId = user_id,
            movieId = id,
            isLiked = is_liked,
            isRewatch = is_rewatched,
            isSpoiler = is_spoiler,
            diaryId = diary_id,
            // Author block shown on the right of the Home > Review row.
            userName = username.orEmpty(),
            userAvatar = profile_photo.orEmpty(),
            authorIsOfficial = is_official,
            likeCount = like_count
        )
    }

    private fun formatDateLabel(dateString: String): String {
        return try {
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val date = try {
                dateFormat.parse(dateString)
            } catch (e: Exception) {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).parse(dateString)
            }
            if (date != null) {
                "Watched ${SimpleDateFormat("dd MMMM yyyy", Locale("id", "ID")).format(date)}"
            } else {
                "Watched recently"
            }
        } catch (e: Exception) {
            "Watched recently"
        }
    }
}
