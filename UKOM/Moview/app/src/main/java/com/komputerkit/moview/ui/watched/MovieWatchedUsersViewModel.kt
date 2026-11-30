package com.komputerkit.moview.ui.watched

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.komputerkit.moview.data.repository.MovieRepository
import kotlinx.coroutines.launch

enum class WatchedUsersFilter(val apiValue: String) {
    EVERYONE("everyone"),
    LIKED("liked"),
    FRIENDS("friends")
}

class MovieWatchedUsersViewModel(
    application: Application,
    private val savedState: androidx.lifecycle.SavedStateHandle
) : AndroidViewModel(application) {

    /**
     * Selected tab (0 Everyone, 1 Liked, 2 Friends). -1 = not chosen yet, so the
     * screen can fall back to the tab it was opened with. Kept in SavedStateHandle
     * so it survives coming back from a detail screen, rotation and process death.
     */
    var tabPosition: Int
        get() = savedState.get<Int>("watched_users_tab") ?: -1
        set(value) {
            savedState["watched_users_tab"] = value
        }

    private val repository = MovieRepository()
    private val prefs = application.getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)

    private val _users = MutableLiveData<List<MovieWatchedUserItem>>(emptyList())
    val users: LiveData<List<MovieWatchedUserItem>> = _users

    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    fun loadUsers(movieId: Int, filter: WatchedUsersFilter, entrySource: String = "watched_by") {
        viewModelScope.launch {
            _isLoading.value = true

            val viewerUserId = prefs.getInt("userId", 0)
            val isWantToWatchFriends = entrySource == "want_to_watch" && filter == WatchedUsersFilter.FRIENDS

            _users.value = if (isWantToWatchFriends) {
                repository.getMovieFriendsWantToWatch(movieId, viewerUserId, 50).map { dto ->
                    MovieWatchedUserItem(
                        userId = dto.id,
                        username = dto.username,
                        profilePhoto = dto.profile_photo,
                        rating = null,
                        reviewId = null,
                        hasLike = false,
                        hasReview = false
                    )
                }
            } else {
                val dtoList = repository.getMovieWatchedUsers(movieId, filter.apiValue, viewerUserId)
                dtoList.map { dto ->
                    val reviewId = dto.review_id
                    MovieWatchedUserItem(
                        userId = dto.user.id,
                        username = dto.user.username,
                        profilePhoto = dto.user.profile_photo,
                        rating = dto.rating,
                        reviewId = reviewId,
                        hasLike = dto.has_like,
                        hasReview = (reviewId ?: 0) > 0
                    )
                }
            }

            _isLoading.value = false
        }
    }
}
