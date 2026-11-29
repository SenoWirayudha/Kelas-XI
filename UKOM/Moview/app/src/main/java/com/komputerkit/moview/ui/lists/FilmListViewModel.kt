package com.komputerkit.moview.ui.lists

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.komputerkit.moview.data.api.AddListItemsRequest
import com.komputerkit.moview.data.api.AddListCommentRequest
import com.komputerkit.moview.data.api.CreateFilmListRequest
import com.komputerkit.moview.data.api.FilmListCommentDto
import com.komputerkit.moview.data.api.FilmListDto
import com.komputerkit.moview.data.api.FilmListItemDto
import com.komputerkit.moview.data.api.MovieApiService
import com.komputerkit.moview.data.api.ReorderListRequest
import com.komputerkit.moview.data.api.RetrofitClient
import com.komputerkit.moview.data.api.SetItemMediaRequest
import com.komputerkit.moview.data.api.UpdateFilmListRequest
import com.komputerkit.moview.data.model.ArtworkOption
import com.komputerkit.moview.data.model.Comment
import com.komputerkit.moview.data.model.FilmBackdropOption
import com.komputerkit.moview.data.model.FilmList
import com.komputerkit.moview.data.model.FilmListItem
import com.komputerkit.moview.data.model.MovieArtwork
import com.komputerkit.moview.data.model.Movie
import com.komputerkit.moview.data.repository.MovieRepository
import com.komputerkit.moview.util.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import retrofit2.HttpException

/**
 * Shared state for the four list screens. The discount-free API layer is dumb:
 * every rule (duplicates, ranking, visibility) is enforced server-side.
 */
class FilmListViewModel(application: Application) : AndroidViewModel(application) {

    private val api: MovieApiService = RetrofitClient.movieApiService
    private val repository = MovieRepository()
    private val prefs = application.getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)

    val currentUserId: Int get() = prefs.getInt("userId", 0)

    private val _lists = MutableLiveData<List<FilmList>>(emptyList())
    val lists: LiveData<List<FilmList>> = _lists

    private val _list = MutableLiveData<FilmList?>(null)
    val list: LiveData<FilmList?> = _list

    private val _error = MutableLiveData<String?>(null)
    val error: LiveData<String?> = _error

    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _isSaving = MutableLiveData(false)
    val isSaving: LiveData<Boolean> = _isSaving

    private val _saved = MutableLiveData(false)
    val saved: LiveData<Boolean> = _saved

    private val _artwork = MutableLiveData<MovieArtwork?>(null)
    val artwork: LiveData<MovieArtwork?> = _artwork

    private val _backdropMovies = MutableLiveData<List<FilmBackdropOption>>(emptyList())
    val backdropMovies: LiveData<List<FilmBackdropOption>> = _backdropMovies

    private val _comments = MutableLiveData<List<Comment>>(emptyList())
    val comments: LiveData<List<Comment>> = _comments

    private val _commentCount = MutableLiveData(0)
    val commentCount: LiveData<Int> = _commentCount

    /** Comment the next input answers (null = top-level comment). */
    private val _replyingTo = MutableLiveData<Comment?>(null)
    val replyingTo: LiveData<Comment?> = _replyingTo

    // ---- Lists overview -------------------------------------------------

    fun loadMyLists() {
        val userId = currentUserId
        if (userId <= 0) {
            _lists.value = emptyList()
            return
        }

        _isLoading.value = true
        viewModelScope.launch {
            try {
                val response = api.getUserLists(userId, userId)
                _lists.postValue(response.data.orEmpty().map { it.toModel() })
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                _isLoading.postValue(false)
            }
        }
    }

    fun loadListsOf(userId: Int) {
        if (userId <= 0) {
            _lists.value = emptyList()
            return
        }

        _isLoading.value = true
        viewModelScope.launch {
            try {
                val response = api.getUserLists(userId, currentUserId)
                _lists.postValue(response.data.orEmpty().map { it.toModel() })
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                _isLoading.postValue(false)
            }
        }
    }

    /**
     * Loads the user's own lists flagged with whether they already contain
     * [movieId] (used by "Add to List" to disable those rows).
     */
    fun loadMyListsForMovie(movieId: Int) {
        val userId = currentUserId
        if (userId <= 0) {
            _lists.value = emptyList()
            return
        }

        _isLoading.value = true
        viewModelScope.launch {
            try {
                val response = api.getUserLists(userId, userId, movieId.takeIf { it > 0 })
                _lists.postValue(response.data.orEmpty().map { it.toModel() })
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                _isLoading.postValue(false)
            }
        }
    }

    // ---- Lists containing a film -----------------------------------------

    private val _movieLists = MutableLiveData<List<FilmList>>(emptyList())
    val movieLists: LiveData<List<FilmList>> = _movieLists

    /** Total public lists holding a film, for the Film Detail "LISTS" card. */
    private val _movieListCount = MutableLiveData<Int?>(null)
    val movieListCount: LiveData<Int?> = _movieListCount

    /** Lightweight count for the detail card: public lists only. */
    fun loadMovieListCount(movieId: Int) {
        if (movieId <= 0) return
        viewModelScope.launch {
            try {
                val response = api.getMovieLists(
                    movieId = movieId,
                    viewerId = currentUserId,
                    scope = "all"
                )
                // Scope "all" also returns the viewer's own private lists; the
                // card only counts public ones.
                val all = response.data.orEmpty()
                val privateMine = all.count { it.visibility == FilmList.VISIBILITY_PRIVATE }
                val total = response.total ?: all.size
                _movieListCount.postValue((total - privateMine).coerceAtLeast(0))
            } catch (e: Exception) {
                _movieListCount.postValue(null)
            }
        }
    }

    /** Active source tab for the Lists screen of a film. */
    var listsScope: String = SCOPE_ALL
        private set

    /** Active sort for that screen (default: latest first). */
    var listsSort: String = SORT_LATEST
        private set

    /**
     * Lists that contain [movieId] for the chosen [scope], ordered by [sort].
     * Scope/sort live here so switching tabs never resets the sort.
     */
    fun loadListsForMovie(
        movieId: Int,
        scope: String = listsScope,
        sort: String = listsSort,
        clearFirst: Boolean = true
    ) {
        listsScope = scope
        listsSort = sort
        _isLoading.value = true
        if (clearFirst) _movieLists.value = emptyList()
        viewModelScope.launch {
            try {
                val response = api.getMovieLists(
                    movieId = movieId,
                    viewerId = currentUserId,
                    scope = scope,
                    sort = sort
                )
                // Mapping happens off the main thread so the tab switch stays smooth.
                val lists = withContext(Dispatchers.Default) {
                    response.data.orEmpty().map { it.toModel() }
                }
                _movieLists.postValue(lists)
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                _isLoading.postValue(false)
            }
        }
    }

    fun clearMovieLists() {
        _movieLists.value = emptyList()
    }

    // ---- Add to List ----------------------------------------------------

    /** How many lists received the film; null until an add run finishes. */
    private val _addResult = MutableLiveData<Int?>(null)
    val addResult: LiveData<Int?> = _addResult

    /**
     * Appends the film to every selected list. Lists that already contain it
     * are filtered out in the UI, so each call is a fresh add.
     */
    fun addMovieToLists(movieId: Int, listIds: List<Int>) {
        val userId = currentUserId
        if (userId <= 0 || movieId <= 0 || listIds.isEmpty()) {
            _addResult.value = 0
            return
        }

        viewModelScope.launch {
            var added = 0
            for (listId in listIds) {
                try {
                    api.addFilmListItems(userId, listId, AddListItemsRequest(listOf(movieId)))
                    added++
                } catch (e: Exception) {
                    _error.postValue(messageOf(e))
                }
            }
            _addResult.postValue(added)
        }
    }

    fun clearAddResult() {
        _addResult.value = null
    }

    fun deleteList(listId: Int) {
        val userId = currentUserId
        viewModelScope.launch {
            try {
                api.deleteFilmList(userId, listId)
                _lists.postValue(_lists.value.orEmpty().filterNot { it.id == listId })
                _saved.postValue(true)
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            }
        }
    }

    // ---- Editor ---------------------------------------------------------

    /** Loads the list into `list` so the editor can prefill its fields. */
    fun loadList(listId: Int) {
        _isLoading.value = true
        viewModelScope.launch {
            try {
                val response = api.getFilmList(listId, currentUserId)
                _list.postValue(response.data?.toModel())
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                _isLoading.postValue(false)
            }
        }
    }

    fun saveList(
        listId: Int?,
        title: String,
        description: String?,
        type: String,
        visibility: String,
        useBackdrop: Boolean = false,
        movieIds: List<Int> = emptyList(),
        backdropMediaId: Int? = null
    ) {
        if (title.isBlank()) {
            _error.value = "Judul list wajib diisi."
            return
        }

        val userId = currentUserId
        _isSaving.value = true
        viewModelScope.launch {
            try {
                val response = if (listId == null || listId <= 0) {
                    // Films are sent with the create call: the list and its first
                    // line-up are written in one transaction.
                    api.createFilmList(
                        userId,
                        CreateFilmListRequest(
                            title = title.trim(),
                            description = description?.takeIf { it.isNotBlank() },
                            type = type,
                            visibility = visibility,
                            movie_ids = movieIds.takeIf { it.isNotEmpty() },
                            backdrop_media_id = backdropMediaId,
                            use_backdrop = useBackdrop
                        )
                    )
                } else {
                    // Editing sends the whole line-up: the server replaces it,
                    // including ranking order.
                    api.updateFilmList(
                        userId,
                        listId,
                        UpdateFilmListRequest(
                            title = title.trim(),
                            description = description?.takeIf { it.isNotBlank() },
                            type = type,
                            visibility = visibility,
                            use_backdrop = useBackdrop,
                            movie_ids = movieIds,
                            backdrop_media_id = backdropMediaId
                        )
                    )
                }

                if (response.success) {
                    response.data?.let { _list.postValue(it.toModel()) }
                    _saved.postValue(true)
                } else {
                    _error.postValue(response.message ?: "Gagal menyimpan list.")
                }
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                _isSaving.postValue(false)
            }
        }
    }

    fun clearSaved() {
        _saved.value = false
    }

    // ---- Detail ---------------------------------------------------------

    fun loadDetail(listId: Int) {
        _isLoading.value = true
        viewModelScope.launch {
            try {
                val response = api.getFilmList(listId, currentUserId)
                // Mapping a long line-up is CPU work: keep it off the main
                // thread so the enter/exit transition stays smooth.
                val model = withContext(Dispatchers.Default) { response.data?.toModel() }
                _list.postValue(model)
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                _isLoading.postValue(false)
            }
        }
    }

    // ---- List likes -----------------------------------------------------

    private val _listLiked = MutableLiveData(false)
    val listLiked: LiveData<Boolean> = _listLiked

    private val _listLikeCount = MutableLiveData(0)
    val listLikeCount: LiveData<Int> = _listLikeCount

    /** Guards double taps while a toggle request is in flight. */
    private var likeRequestInFlight = false

    /** Reads the viewer's like state for a list. Silent no-op without a session. */
    fun loadListLike(listId: Int) {
        val userId = currentUserId
        if (userId <= 0 || listId <= 0) return
        viewModelScope.launch {
            try {
                val response = api.checkListLike(userId, listId)
                response.data?.let {
                    _listLiked.postValue(it.is_liked)
                    _listLikeCount.postValue(it.like_count)
                }
            } catch (e: Exception) {
                // Non-fatal: the header keeps its last known state.
            }
        }
    }

    /** Like/unlike a list. The server response is the source of truth. */
    fun toggleListLike(listId: Int) {
        val userId = currentUserId
        if (userId <= 0 || listId <= 0 || likeRequestInFlight) return
        // Own list can't be liked (UI disables the button; backend rejects too).
        if (list.value?.userId == userId) return
        likeRequestInFlight = true
        viewModelScope.launch {
            try {
                val response = api.toggleListLike(userId, listId)
                if (response.success) {
                    response.data?.let {
                        _listLiked.postValue(it.is_liked)
                        _listLikeCount.postValue(it.like_count)
                    }
                } else {
                    _error.postValue(response.message ?: "Gagal menyukai list.")
                }
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                likeRequestInFlight = false
            }
        }
    }

    /** Pin/unpin a list (owner only). The 2-list cap message arrives via [error]. */
    fun setPinned(listId: Int, pinned: Boolean, onSuccess: (() -> Unit)? = null) {
        val userId = currentUserId
        if (userId <= 0 || listId <= 0) return
        viewModelScope.launch {
            try {
                val response = if (pinned) {
                    api.pinList(userId, listId)
                } else {
                    api.unpinList(userId, listId)
                }
                if (response.success) {
                    if (onSuccess != null) {
                        onSuccess()
                    } else {
                        // Reload so the header pin indicator and menu label follow.
                        loadDetail(listId)
                    }
                } else {
                    _error.postValue(response.message ?: "Gagal mengubah status pin.")
                }
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            }
        }
    }

    fun addFilms(listId: Int, movieIds: List<Int>) {
        if (movieIds.isEmpty()) return
        _isSaving.value = true
        viewModelScope.launch {
            try {
                val response = api.addFilmListItems(currentUserId, listId, AddListItemsRequest(movieIds))
                response.data?.let { _list.postValue(it.toModel()) }
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                _isSaving.postValue(false)
            }
        }
    }

    fun removeFilm(listId: Int, movieId: Int) {
        viewModelScope.launch {
            try {
                val response = api.removeFilmListItem(currentUserId, listId, movieId)
                response.data?.let { _list.postValue(it.toModel()) }
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            }
        }
    }

    /** Persists a drag result; the UI already shows the new order optimistically. */
    fun reorder(listId: Int, ordered: List<FilmListItem>) {
        _list.postValue(_list.value?.copy(items = ordered))

        viewModelScope.launch {
            try {
                api.reorderFilmList(currentUserId, listId, ReorderListRequest(ordered.map { it.movieId }))
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
                // Resync from the server so the UI cannot drift from the truth.
                loadDetail(listId)
            }
        }
    }

    fun toggleBackdrop(listId: Int, enabled: Boolean) {
        val current = _list.value ?: return
        _list.value = current.copy(useBackdrop = enabled)

        viewModelScope.launch {
            try {
                val response = api.updateFilmList(
                    currentUserId,
                    listId,
                    UpdateFilmListRequest(
                        title = current.title,
                        description = current.description,
                        type = current.type,
                        visibility = current.visibility,
                        use_backdrop = enabled
                    )
                )
                response.data?.let { _list.postValue(it.toModel()) }
            } catch (e: Exception) {
                _list.postValue(current)
                _error.postValue(messageOf(e))
            }
        }
    }

    // ---- Comments -------------------------------------------------------

    fun loadComments(listId: Int) {
        viewModelScope.launch {
            try {
                val response = api.getListComments(listId, currentUserId)
                val mapped = response.data.orEmpty().map { it.toComment() }
                _comments.postValue(mapped)
                // Same count the review sheet shows: replies included.
                _commentCount.postValue(mapped.sumOf { 1 + it.replies.size })
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            }
        }
    }

    /** Maps a list comment (and its nested replies) into the shared comment model. */
    private fun FilmListCommentDto.toComment(): Comment = Comment(
        id = id,
        // Lists have no review; 0 keeps the review-only actions inert.
        reviewId = 0,
        userId = user?.id ?: 0,
        username = user?.username.orEmpty(),
        userAvatar = user?.profile_photo?.let { ServerConfig.fixUrl(it) }.orEmpty(),
        commentText = content,
        timeAgo = time_ago.orEmpty(),
        likeCount = 0,
        parentId = parent_id,
        replies = replies.orEmpty().map { it.toComment() }.toMutableList(),
        status = status
    )

    fun setReplyTarget(comment: Comment) {
        _replyingTo.value = comment
    }

    fun clearReplyTarget() {
        _replyingTo.value = null
    }

    fun addComment(listId: Int, content: String) {
        val text = content.trim()
        if (text.isEmpty()) {
            _error.value = "Komentar tidak boleh kosong."
            return
        }

        // Null for a plain comment, the parent id when the input is in reply mode.
        val parentId = _replyingTo.value?.id

        viewModelScope.launch {
            try {
                val response = api.addListComment(
                    currentUserId,
                    listId,
                    AddListCommentRequest(text, parentId)
                )
                if (response.success) {
                    _replyingTo.postValue(null)
                    loadComments(listId)
                } else {
                    _error.postValue(response.message ?: "Gagal mengirim komentar.")
                }
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            }
        }
    }

    fun deleteComment(listId: Int, commentId: Int) {
        viewModelScope.launch {
            try {
                api.deleteListComment(currentUserId, listId, commentId)
                loadComments(listId)
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            }
        }
    }

    fun flagComment(listId: Int, commentId: Int, reason: String? = null, detail: String? = null) {
        viewModelScope.launch {
            try {
                api.flagListComment(
                    currentUserId,
                    listId,
                    commentId,
                    com.komputerkit.moview.data.api.FlagContentRequest(reason = reason, detail = detail)
                )
                loadComments(listId)
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            }
        }
    }

    // ---- Artwork --------------------------------------------------------

    fun loadArtwork(listId: Int) {
        viewModelScope.launch {
            try {
                val response = api.getListBackdropMovies(listId, currentUserId)
                _backdropMovies.postValue(
                    response.data.orEmpty().map { dto ->
                        FilmBackdropOption(
                            movieId = dto.movie_id,
                            title = dto.title,
                            backdrops = dto.backdrops.orEmpty().map {
                                ArtworkOption(it.id, ServerConfig.fixUrl(it.url))
                            }
                        )
                    }
                )
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            }
        }
    }

    fun loadMovieArtwork(movieId: Int) {
        _artwork.value = null
        viewModelScope.launch {
            try {
                val response = api.getMovieArtwork(movieId)
                response.data?.let { dto ->
                    _artwork.postValue(
                        MovieArtwork(
                            posters = dto.posters.orEmpty().map {
                                ArtworkOption(it.id, ServerConfig.fixUrl(it.url))
                            },
                            backdrops = dto.backdrops.orEmpty().map {
                                ArtworkOption(it.id, ServerConfig.fixUrl(it.url))
                            }
                        )
                    )
                }
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            }
        }
    }

    /** Null clears the choice and restores the film's default artwork. */
    fun setItemMedia(listId: Int, movieId: Int, posterMediaId: Int?, backdropMediaId: Int?) {
        _isSaving.value = true
        viewModelScope.launch {
            try {
                val response = api.setFilmListItemMedia(
                    currentUserId,
                    listId,
                    movieId,
                    SetItemMediaRequest(posterMediaId, backdropMediaId)
                )
                response.data?.let { _list.postValue(it.toModel()) }
            } catch (e: Exception) {
                _error.postValue(messageOf(e))
            } finally {
                _isSaving.postValue(false)
            }
        }
    }

    /** Search for the film picker (reuses the global search endpoint). */
    suspend fun searchMovies(query: String): List<Movie> {
        val response = repository.search(query, "movies") ?: return emptyList()
        return response.movies.orEmpty().map { dto ->
            Movie(
                id = dto.id,
                title = dto.title,
                posterUrl = dto.poster_path?.let { ServerConfig.fixUrl(it) },
                averageRating = dto.average_rating ?: 0f,
                genre = dto.genres?.joinToString(", ") ?: "",
                releaseYear = dto.year,
                description = ""
            )
        }
    }

    fun clearError() {
        _error.value = null
    }

    private fun messageOf(e: Exception): String {
        if (e is HttpException) {
            val raw = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val parsed = runCatching { JSONObject(raw).optString("message") }.getOrNull()
                if (!parsed.isNullOrBlank()) return parsed
                return raw
            }
            return e.message()
        }
        return e.message ?: "Terjadi kesalahan jaringan."
    }

    private fun FilmListDto.toModel() = FilmList(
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
        posterUrls = poster_urls.orEmpty().mapNotNull { url -> url.takeIf { it.isNotBlank() }?.let { ServerConfig.fixUrl(it) } },
        containsMovie = contains_movie,
        isPinned = is_pinned,
        items = items.orEmpty().map { it.toModel() }
    )

    private fun FilmListItemDto.toModel() = FilmListItem(
        movieId = movie_id,
        position = position,
        title = title,
        releaseYear = release_year,
        ageRating = age_rating,
        posterUrl = poster_url?.let { ServerConfig.fixUrl(it) },
        backdropUrl = backdrop_url?.let { ServerConfig.fixUrl(it) },
        customPoster = custom_poster,
        customBackdrop = custom_backdrop,
        posterMediaId = poster_media_id,
        backdropMediaId = backdrop_media_id,
        duration = duration,
        watchedCount = watched_count,
        averageRating = average_rating,
        userRating = user_rating,
        addedAt = added_at,
        genres = genres.orEmpty(),
        themes = themes.orEmpty(),
        countries = countries.orEmpty(),
        languages = languages.orEmpty(),
        productionHouses = production_houses.orEmpty()
    )

    companion object {
        /** Values match the `scope` query parameter of GET /movies/{id}/lists. */
        const val SCOPE_ALL = "all"
        const val SCOPE_FRIENDS = "friends"
        const val SCOPE_OWN = "own"
        const val SCOPE_LIKED = "liked"
        const val SCOPE_OFFICIAL = "official"

        /** Values match the `sort` query parameter. */
        const val SORT_LATEST = "latest"
        const val SORT_EARLIEST = "earliest"
        const val SORT_POPULAR = "popular"
    }
}
