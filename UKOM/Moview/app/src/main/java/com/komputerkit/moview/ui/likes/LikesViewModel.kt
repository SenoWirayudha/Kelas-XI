package com.komputerkit.moview.ui.likes

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.komputerkit.moview.data.model.FilmList
import com.komputerkit.moview.data.model.Movie
import com.komputerkit.moview.data.model.Review
import com.komputerkit.moview.data.repository.MovieRepository
import com.komputerkit.moview.ui.common.DurationFilter
import com.komputerkit.moview.ui.common.FilterSheetDialog
import com.komputerkit.moview.ui.common.MovieFilterState
import com.komputerkit.moview.ui.common.MovieFilterUtils
import com.komputerkit.moview.ui.common.MovieSortMode
import com.komputerkit.moview.ui.common.RatingSource
import com.komputerkit.moview.util.applyCustomMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LikesViewModel(
    application: Application,
    private val savedState: SavedStateHandle
) : AndroidViewModel(application) {

    /**
     * Selected tab (0 Films, 1 Reviews, 2 Lists): the one source of truth the tab
     * indicator and the content both read. Kept in SavedStateHandle so it survives
     * coming back from a detail screen, rotation and process death. Leaving the
     * screen discards it (new ViewModel), which is why re-entering starts on Films.
     */
    var tabPosition: Int
        get() = savedState.get<Int>(KEY_TAB) ?: 0
        set(value) {
            savedState[KEY_TAB] = value
        }

    /** First visible row + top offset of a tab's list (null when never scrolled). */
    fun savedScroll(tab: Int): Pair<Int, Int>? {
        val raw = savedState.get<IntArray>("likes_scroll_$tab") ?: return null
        if (raw.size < 2) return null
        return raw[0] to raw[1]
    }

    fun storeScroll(tab: Int, position: Int, offset: Int) {
        savedState["likes_scroll_$tab"] = intArrayOf(position, offset)
    }

    private companion object {
        const val KEY_TAB = "likes_tab_position"
    }
    
    private val repository = MovieRepository()
    private val prefs = application.getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)

    private var loadedKey: String? = null
    private var loadJob: Job? = null
    private var refreshJob: Job? = null
    private var loadMoreJob: Job? = null
    private var currentPage = 1
    private var lastPage = 1
    
    private var allLikes: List<Movie> = emptyList()
    
    private val _likes = MutableLiveData<List<Movie>>()
    val likes: LiveData<List<Movie>> = _likes
    
    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading

    private val _isLoadingMore = MutableLiveData<Boolean>(false)
    val isLoadingMore: LiveData<Boolean> = _isLoadingMore

    private val _genres = MutableLiveData<List<String>>(emptyList())
    val genres: LiveData<List<String>> = _genres

    private val _countries = MutableLiveData<List<String>>(emptyList())
    val countries: LiveData<List<String>> = _countries

    private val _languages = MutableLiveData<List<String>>(emptyList())
    val languages: LiveData<List<String>> = _languages

    private val _themes = MutableLiveData<List<String>>(emptyList())
    val themes: LiveData<List<String>> = _themes

    private var filterState = MovieFilterState()
    
    fun loadLikes(userId: Int) {
        if (userId == 0) {
            _likes.value = emptyList()
            return
        }

        val key = "likes|$userId"
        if (loadJob?.isActive == true) return
        if (key == loadedKey && _likes.value != null) {
            if (refreshJob?.isActive == true) return
            if (loadMoreJob?.isActive == true) return
            refreshJob = viewModelScope.launch {
                try {
                    fetchLikes(userId)
                    loadedKey = key
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            return
        }
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        loadJob = viewModelScope.launch {
            _isLoading.value = true
            try {
                fetchLikes(userId)
                loadedKey = key
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                _likes.postValue(emptyList())
            } finally {
                if (isActive) _isLoading.postValue(false)
            }
        }
    }

    private suspend fun fetchLikes(userId: Int) {
        val slice = repository.getUserLikesPaged(userId, 1)
        currentPage = slice.page
        lastPage = slice.lastPage
        val rawLikes = slice.items
        val customMedia = repository.batchCustomMedia(userId, rawLikes.map { it.id }, "films")
        allLikes = rawLikes.applyCustomMedia(customMedia)
        val options = repository.getFilterOptions()
        _genres.postValue(options.genres)
        _countries.postValue(options.countries)
        _languages.postValue(options.languages)
        _themes.postValue(options.themes)
        _likes.postValue(MovieFilterUtils.applyFilters(allLikes, filterState))
    }

    /**
     * Infinite scroll: tarik halaman berikutnya, akumulasi, terapkan ulang filter.
     */
    fun loadMore(userId: Int) {
        if (userId == 0) return
        if (loadJob?.isActive == true || refreshJob?.isActive == true || loadMoreJob?.isActive == true) return
        if (_isLoadingMore.value == true) return
        if (currentPage >= lastPage) return
        if (loadedKey != "likes|$userId") return

        loadMoreJob = viewModelScope.launch {
            _isLoadingMore.postValue(true)
            try {
                val slice = repository.getUserLikesPaged(userId, currentPage + 1)
                if (slice.items.isEmpty()) {
                    lastPage = currentPage
                    return@launch
                }
                val customMedia = repository.batchCustomMedia(userId, slice.items.map { it.id }, "films")
                val newItems = slice.items.applyCustomMedia(customMedia)
                currentPage = slice.page
                lastPage = slice.lastPage
                allLikes = allLikes + newItems
                applyCurrentFilters()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                if (isActive) _isLoadingMore.postValue(false)
            }
        }
    }
    
    private fun applyCurrentFilters() {
        _likes.value = MovieFilterUtils.applyFilters(allLikes, filterState)
    }

    fun sortByDateLiked() {
        filterState = filterState.copy(sortMode = MovieSortMode.DATE)
        applyCurrentFilters()
    }
    
    /** Popularitas (All Time): most watched across all users. */
    fun sortByPopularity() {
        filterState = filterState.copy(sortMode = MovieSortMode.POPULARITY)
        applyCurrentFilters()
    }

    fun currentSortChoice(): String? =
        if (filterState.sortMode == MovieSortMode.POPULARITY) FilterSheetDialog.SORT_POPULARITY_ALL_TIME else null
    fun sortByReleaseYear(descending: Boolean) {
        filterState = filterState.copy(
            sortMode = MovieSortMode.RELEASE_YEAR,
            releaseYearDescending = descending
        )
        applyCurrentFilters()
    }
    
    fun sortByHighestRated(source: RatingSource) {
        filterState = filterState.copy(
            sortMode = MovieSortMode.RATING,
            ratingSource = source,
            ratingDescending = true
        )
        applyCurrentFilters()
    }

    fun sortByLowestRated(source: RatingSource) {
        filterState = filterState.copy(
            sortMode = MovieSortMode.RATING,
            ratingSource = source,
            ratingDescending = false
        )
        applyCurrentFilters()
    }

    fun setYear(year: Int?) {
        filterState = filterState.copy(selectedYear = year)
        applyCurrentFilters()
    }

    fun setGenre(genre: String?) {
        filterState = filterState.copy(selectedGenre = genre)
        applyCurrentFilters()
    }

    fun currentGenre(): String? = filterState.selectedGenre
    fun currentCountry(): String? = filterState.selectedCountry
    fun currentLanguage(): String? = filterState.selectedLanguage
    fun currentTheme(): String? = filterState.selectedTheme
    fun currentYear(): Int? = filterState.selectedYear

    fun currentDateChoice(): String? =
        if (filterState.sortMode == MovieSortMode.DATE) "Date Liked" else null

    fun currentReleaseYearChoice(): String? = when {
        filterState.sortMode != MovieSortMode.RELEASE_YEAR -> null
        filterState.releaseYearDescending -> "Newest First"
        else -> "Earliest First"
    }

    fun currentRatingChoice(): String? {
        if (filterState.sortMode != MovieSortMode.RATING) return null
        return if (filterState.ratingDescending) {
            "Highest Rated: ${if (filterState.ratingSource == RatingSource.AVERAGE) "Average" else "Your"}"
        } else {
            "Lowest Rated: ${if (filterState.ratingSource == RatingSource.AVERAGE) "Average" else "Your"}"
        }
    }

    fun availableYears(): List<String> =
        allLikes.mapNotNull { it.releaseYear }.distinct().sortedDescending().map { it.toString() }

    fun setCountry(country: String?) {
        filterState = filterState.copy(selectedCountry = country)
        applyCurrentFilters()
    }

    fun setLanguage(language: String?) {
        filterState = filterState.copy(selectedLanguage = language)
        applyCurrentFilters()
    }

    fun setTheme(theme: String?) {
        filterState = filterState.copy(selectedTheme = theme)
        applyCurrentFilters()
    }
    fun setProductionHouse(house: String?) {
        filterState = filterState.copy(selectedProductionHouse = house)
        applyCurrentFilters()
    }

    fun setDurationFilter(duration: DurationFilter?) {
        filterState = filterState.copy(durationFilter = duration)
        applyCurrentFilters()
    }

    fun currentProductionHouse(): String? = filterState.selectedProductionHouse

    fun currentDurationChoice(): String? = when (filterState.durationFilter) {
        DurationFilter.FEATURE_LENGTH -> FilterSheetDialog.DURATION_FEATURE
        DurationFilter.SHORT_FILM -> FilterSheetDialog.DURATION_SHORT
        null -> null
    }

    /** True when at least one loaded film carries a duration (otherwise hide the option). */
    fun supportsDurationFilter(): Boolean = allLikes.any { !it.duration.isNullOrBlank() }

    /** True when the page's payload carries watched counts (Popularity sort). */
    fun supportsPopularitySort(): Boolean = allLikes.any { it.popularity != null }
    fun availableProductionHouses(): List<String> =
        allLikes.flatMap { it.productionCompanies }.distinct().sorted()

    // ---- Liked reviews / lists (the other two tabs on this screen) --------

    private val _likedReviews = MutableLiveData<List<Review>>(emptyList())
    val likedReviews: LiveData<List<Review>> = _likedReviews

    private val _likedLists = MutableLiveData<List<FilmList>>(emptyList())
    val likedLists: LiveData<List<FilmList>> = _likedLists

    private val _isLoadingReviews = MutableLiveData(false)
    val isLoadingReviews: LiveData<Boolean> = _isLoadingReviews

    private val _isLoadingMoreReviews = MutableLiveData(false)
    val isLoadingMoreReviews: LiveData<Boolean> = _isLoadingMoreReviews

    private val _isLoadingLists = MutableLiveData(false)
    val isLoadingLists: LiveData<Boolean> = _isLoadingLists

    private val _isLoadingMoreLists = MutableLiveData(false)
    val isLoadingMoreLists: LiveData<Boolean> = _isLoadingMoreLists

    private var reviewsPage = 1
    private var reviewsLastPage = 1
    private var listsPage = 1
    private var listsLastPage = 1

    private var reviewsLoadedKey: String? = null
    private var listsLoadedKey: String? = null
    private var reviewsJob: Job? = null
    private var reviewsMoreJob: Job? = null
    private var listsJob: Job? = null
    private var listsMoreJob: Job? = null

    /** First page of the "Liked → Reviews" tab. No-op once that page is loaded. */
    fun loadLikedReviews(userId: Int, force: Boolean = false) {
        if (userId == 0) {
            _likedReviews.value = emptyList()
            return
        }
        val key = "liked-reviews|$userId"
        if (!force && key == reviewsLoadedKey) return
        if (reviewsJob?.isActive == true) return

        reviewsMoreJob?.cancel()
        reviewsJob = viewModelScope.launch {
            _isLoadingReviews.value = true
            try {
                val slice = repository.getLikedReviewsPaged(userId, 1)
                reviewsPage = slice.page
                reviewsLastPage = slice.lastPage
                _likedReviews.postValue(slice.items)
                reviewsLoadedKey = key
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                _likedReviews.postValue(emptyList())
            } finally {
                if (isActive) _isLoadingReviews.postValue(false)
            }
        }
    }

    fun loadMoreLikedReviews(userId: Int) {
        if (userId == 0) return
        if (reviewsJob?.isActive == true || reviewsMoreJob?.isActive == true) return
        if (_isLoadingMoreReviews.value == true) return
        if (reviewsPage >= reviewsLastPage) return

        reviewsMoreJob = viewModelScope.launch {
            _isLoadingMoreReviews.postValue(true)
            try {
                val slice = repository.getLikedReviewsPaged(userId, reviewsPage + 1)
                if (slice.items.isEmpty()) {
                    reviewsLastPage = reviewsPage
                    return@launch
                }
                reviewsPage = slice.page
                reviewsLastPage = slice.lastPage
                _likedReviews.postValue(_likedReviews.value.orEmpty() + slice.items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                if (isActive) _isLoadingMoreReviews.postValue(false)
            }
        }
    }

    /** First page of the "Liked → Lists" tab. No-op once that page is loaded. */
    fun loadLikedLists(userId: Int, force: Boolean = false) {
        if (userId == 0) {
            _likedLists.value = emptyList()
            return
        }
        val key = "liked-lists|$userId"
        if (!force && key == listsLoadedKey) return
        if (listsJob?.isActive == true) return

        listsMoreJob?.cancel()
        listsJob = viewModelScope.launch {
            _isLoadingLists.value = true
            try {
                val slice = repository.getLikedListsPaged(userId, 1)
                listsPage = slice.page
                listsLastPage = slice.lastPage
                _likedLists.postValue(slice.items)
                listsLoadedKey = key
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                _likedLists.postValue(emptyList())
            } finally {
                if (isActive) _isLoadingLists.postValue(false)
            }
        }
    }

    fun loadMoreLikedLists(userId: Int) {
        if (userId == 0) return
        if (listsJob?.isActive == true || listsMoreJob?.isActive == true) return
        if (_isLoadingMoreLists.value == true) return
        if (listsPage >= listsLastPage) return

        listsMoreJob = viewModelScope.launch {
            _isLoadingMoreLists.postValue(true)
            try {
                val slice = repository.getLikedListsPaged(userId, listsPage + 1)
                if (slice.items.isEmpty()) {
                    listsLastPage = listsPage
                    return@launch
                }
                listsPage = slice.page
                listsLastPage = slice.lastPage
                _likedLists.postValue(_likedLists.value.orEmpty() + slice.items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                if (isActive) _isLoadingMoreLists.postValue(false)
            }
        }
    }
}
