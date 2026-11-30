package com.komputerkit.moview.ui.reviews

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.komputerkit.moview.data.repository.MovieRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ReviewItem(
    val id: Int,
    val userId: Int,
    val username: String,
    val userAvatar: String,
    val rating: Float,
    val content: String,
    val timestamp: String,
    val isSpoiler: Boolean = false,
    val isLiked: Boolean = false
)

/**
 * Sort + rating filter for the review list of one film.
 * Defaults are "Newest first" with no rating filter.
 */
data class ReviewFilterState(
    /** Default ordering of the tab that opens first (Popular = most liked). */
    val sort: String = SORT_LIKES_DESC,
    /** Rating filter mode: any, one exact value, or an inclusive min..max range. */
    val ratingMode: String = RATING_ANY,
    /** Exact star value (0.5 - 5.0) used by [RATING_RATED]. */
    val ratingExact: Float? = null,
    /** Inclusive bounds (0.5 - 5.0) used by [RATING_RANGE]. */
    val ratingMin: Float? = null,
    val ratingMax: Float? = null,
    /** Data source tab: all users, followed users, own reviews, or reviews I liked. */
    val source: String = SOURCE_POPULAR
) {
    val isDefault: Boolean
        get() = sort == SORT_LIKES_DESC && ratingMode == RATING_ANY

    /** Values actually sent to the API, so a stale value never leaks across modes. */
    val exactRatingQuery: Float?
        get() = if (ratingMode == RATING_RATED) ratingExact else null

    val minRatingQuery: Float?
        get() = if (ratingMode == RATING_RANGE) ratingMin else null

    val maxRatingQuery: Float?
        get() = if (ratingMode == RATING_RANGE) ratingMax else null

    companion object {
        const val SORT_NEWEST = "newest"
        const val SORT_EARLIEST = "earliest"
        const val SORT_RATING_DESC = "rating_desc"
        const val SORT_RATING_ASC = "rating_asc"
        /** Popularity = likes received from other users. */
        const val SORT_LIKES_DESC = "likes_desc"

        const val RATING_ANY = "any"
        const val RATING_RATED = "rated"
        const val RATING_RANGE = "range"

        /** Values double as the API `filter` query parameter. */
        const val SOURCE_POPULAR = "all"
        const val SOURCE_FRIENDS = "friends"
        const val SOURCE_YOU = "own"
        const val SOURCE_LIKED = "liked"
    }
}

class ReviewsListViewModel(
    application: Application,
    private val savedState: androidx.lifecycle.SavedStateHandle
) : AndroidViewModel(application) {

    private companion object {
        const val KEY_SOURCE = "reviews_tab_source"
    }

    private val repository = MovieRepository()
    private val prefs = application.getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)

    private val _reviews = MutableLiveData<List<ReviewItem>>()
    val reviews: LiveData<List<ReviewItem>> = _reviews

    private val _userHasWatched = MutableLiveData<Boolean>()
    val userHasWatched: LiveData<Boolean> = _userHasWatched

    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading

    private var loadedKey: String? = null
    private var loadJob: Job? = null
    private var refreshJob: Job? = null
    private var loadMoreJob: Job? = null
    private var currentPage = 1
    private var lastPage = 1
    private var allItems: List<ReviewItem> = emptyList()

    private val _isLoadingMore = MutableLiveData<Boolean>(false)
    val isLoadingMore: LiveData<Boolean> = _isLoadingMore

    /**
     * Kept in the view model so the tab/filters survive while the screen is alive,
     * and in SavedStateHandle so the active tab also survives process death.
     */
    var filterState: ReviewFilterState = ReviewFilterState()
        private set

    init {
        savedState.get<String>(KEY_SOURCE)?.let { source ->
            filterState = filterState.copy(source = source)
        }
    }

    private fun persistSource() {
        savedState[KEY_SOURCE] = filterState.source
    }

    /** Cache key includes the options, so a changed filter always refetches. */
    private fun currentKey(movieId: Int): String =
        "reviews|$movieId|${filterState.source}|${filterState.sort}|${filterState.ratingMode}|${filterState.exactRatingQuery ?: ""}|${filterState.minRatingQuery ?: ""}|${filterState.maxRatingQuery ?: ""}"

    fun loadReviews(movieId: Int) {
        val key = currentKey(movieId)
        if (loadJob?.isActive == true) return
        if (key == loadedKey && _reviews.value != null) {
            if (refreshJob?.isActive == true) return
            if (loadMoreJob?.isActive == true) return
            refreshJob = viewModelScope.launch {
                try {
                    fetchReviews(movieId)
                    loadedKey = key
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("ReviewsListVM", "Silent refresh failed", e)
                }
            }
            return
        }
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        loadJob = viewModelScope.launch {
            _isLoading.value = true
            try {
                fetchReviews(movieId)
                loadedKey = key
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ReviewsListVM", "Error loading reviews", e)
                if (_reviews.value == null) {
                    _reviews.postValue(emptyList())
                }
            } finally {
                if (isActive) _isLoading.postValue(false)
            }
        }
    }

    private suspend fun fetchReviews(movieId: Int) {
        val userId = prefs.getInt("userId", 0)
        android.util.Log.d("ReviewsListVM", "loadReviews: movieId=$movieId, userId=$userId")
        val slice = repository.getMovieReviewsPaged(
            movieId = movieId,
            page = 1,
            sort = filterState.sort,
            rating = filterState.exactRatingQuery,
            ratingMin = filterState.minRatingQuery,
            ratingMax = filterState.maxRatingQuery,
            filter = filterState.source,
            viewerUserId = userId.takeIf { it > 0 }
        )
        currentPage = slice.page
        lastPage = slice.lastPage
        android.util.Log.d("ReviewsListVM", "Got ${slice.items.size} reviews")
        allItems = slice.items.map { dto ->
            ReviewItem(
                id = dto.id,
                userId = dto.user.id,
                username = "@${dto.user.username}",
                userAvatar = dto.user.profile_photo ?: "",
                rating = dto.rating?.toFloat() ?: 0f,
                content = dto.content ?: "",
                timestamp = formatTimeAgo(dto.created_at),
                isSpoiler = dto.is_spoiler,
                isLiked = dto.is_liked
            )
        }
        _reviews.postValue(allItems)
        // Check if the current user has watched this movie
        val ratingResponse = if (userId > 0) repository.getRating(userId, movieId) else null
        _userHasWatched.postValue(ratingResponse?.is_watched ?: false)
    }

    /**
     * Infinite scroll: tarik halaman review berikutnya, akumulasi ke daftar.
     */
    fun loadMore(movieId: Int) {
        if (loadJob?.isActive == true || refreshJob?.isActive == true || loadMoreJob?.isActive == true) return
        if (_isLoadingMore.value == true) return
        if (currentPage >= lastPage) return
        if (loadedKey != currentKey(movieId)) return

        loadMoreJob = viewModelScope.launch {
            _isLoadingMore.postValue(true)
            try {
                val slice = repository.getMovieReviewsPaged(
                    movieId = movieId,
                    page = currentPage + 1,
                    sort = filterState.sort,
                    rating = filterState.exactRatingQuery,
                    ratingMin = filterState.minRatingQuery,
                    ratingMax = filterState.maxRatingQuery,
                    filter = filterState.source,
                    viewerUserId = prefs.getInt("userId", 0).takeIf { it > 0 }
                )
                if (slice.items.isEmpty()) {
                    lastPage = currentPage
                    return@launch
                }
                currentPage = slice.page
                lastPage = slice.lastPage
                allItems = allItems + slice.items.map { dto ->
                    ReviewItem(
                        id = dto.id,
                        userId = dto.user.id,
                        username = "@${dto.user.username}",
                        userAvatar = dto.user.profile_photo ?: "",
                        rating = dto.rating?.toFloat() ?: 0f,
                        content = dto.content ?: "",
                        timestamp = formatTimeAgo(dto.created_at),
                        isSpoiler = dto.is_spoiler,
                        isLiked = dto.is_liked
                    )
                }
                _reviews.postValue(allItems)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ReviewsListVM", "loadMore failed", e)
            } finally {
                if (isActive) _isLoadingMore.postValue(false)
            }
        }
    }

    /**
     * Applies the sheet's result and reloads page 1 with the new options.
     */
    fun applyFilters(movieId: Int, state: ReviewFilterState) {
        if (state == filterState && loadedKey == currentKey(movieId)) return
        filterState = state
        persistSource()
        reload(movieId)
    }

    /** Back to the default tab with "Most Liked" and no rating filter. */
    fun resetFilters(movieId: Int) {
        applyFilters(movieId, ReviewFilterState())
    }

    /** Switches the data source tab; sort and rating filter are kept. */
    fun selectSource(movieId: Int, source: String) {
        if (filterState.source == source) return
        filterState = filterState.copy(source = source)
        persistSource()
        reload(movieId)
    }

    private fun reload(movieId: Int) {
        loadJob?.cancel()
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        loadedKey = null
        currentPage = 1
        lastPage = 1
        allItems = emptyList()
        // Loading first, then clear: the old rows belong to the previous tab/filter.
        _isLoading.value = true
        _reviews.value = emptyList()
        _isLoadingMore.value = false

        loadJob = viewModelScope.launch {
            try {
                fetchReviews(movieId)
                loadedKey = currentKey(movieId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ReviewsListVM", "Error reloading reviews", e)
                _reviews.postValue(emptyList())
            } finally {
                if (isActive) _isLoading.postValue(false)
            }
        }
    }

    private fun formatTimeAgo(dateString: String): String {
        return try {
            val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
            val date = format.parse(dateString) ?: return dateString
            val diffMs = java.util.Date().time - date.time
            val diffDays = (diffMs / (1000 * 60 * 60 * 24)).toInt()
            when {
                diffDays == 0 -> "today"
                diffDays == 1 -> "1d ago"
                diffDays < 7 -> "${diffDays}d ago"
                diffDays < 30 -> "${diffDays / 7}w ago"
                diffDays < 365 -> "${diffDays / 30}mo ago"
                else -> "${diffDays / 365}y ago"
            }
        } catch (e: Exception) {
            dateString
        }
    }
}
