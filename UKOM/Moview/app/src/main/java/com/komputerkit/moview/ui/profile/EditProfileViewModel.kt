package com.komputerkit.moview.ui.profile

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.komputerkit.moview.data.api.UpdateFavoritesRequest
import com.komputerkit.moview.data.api.UpdateProfileRequest
import com.komputerkit.moview.data.model.Movie
import com.komputerkit.moview.data.repository.MovieRepository
import com.komputerkit.moview.util.applyCustomMedia
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class EditProfileUiState(
    val username: String = "",
    val bio: String = "",
    val location: String = "",
    val socialLink: String = "",
    val backdropEnabled: Boolean = false,
    /** Effective backdrop preview only. Derived with [ProfileBackdropResolver]. */
    val backdropUrl: String? = null,
    /**
     * User-chosen custom backdrop. MUST stay null unless the user explicitly
     * picked a backdrop, so it can never override favorite #1 by accident.
     */
    val customBackdropUrl: String? = null,
    /**
     * Film that was favorite #1 when [customBackdropUrl] was chosen. The custom
     * image only applies while that film is still #1, so moving another film to
     * position 1 falls back to the new #1's default backdrop.
     */
    val customBackdropFilmId: Int? = null,
    val profilePhotoUrl: String? = null,
    // Read-only account info (Setting tab).
    val email: String? = null,
    val joinedAt: String? = null,
    val authProvider: String? = null,
    val twoFactorEnabled: Boolean = false,
    val favoriteSlots: List<FavoriteSlot> = List(4) { FavoriteSlot(it, null) },
    val isLoading: Boolean = false
)

class EditProfileViewModel(application: Application) : AndroidViewModel(application) {
    
    private val repository = MovieRepository()
    private val prefs = application.getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
    
    private val _uiState = MutableStateFlow(EditProfileUiState())
    val uiState: StateFlow<EditProfileUiState> = _uiState.asStateFlow()
    
    init {
        loadProfile()
    }
    
    private fun loadProfile() {
        val userId = prefs.getInt("userId", 0)
        if (userId == 0) return
        
        _uiState.value = _uiState.value.copy(isLoading = true)
        
        viewModelScope.launch {
            try {
                // Get profile with favorites
                val profileResponse = repository.getUserProfile(userId)
                if (profileResponse == null) {
                    _uiState.value = _uiState.value.copy(isLoading = false)
                    return@launch
                }
                
                // Convert favorites to slots (4 slots total)
                val favoriteSlots = (0..3).map { index ->
                    val favorite = profileResponse.favorites.find { it.position == index + 1 }
                    if (favorite != null) {
                        val movie = Movie(
                            id = favorite.id,
                            title = favorite.title,
                            posterUrl = favorite.poster_path ?: "",
                            backdropUrl = favorite.backdrop_path ?: "",
                            averageRating = 0f,
                            genre = "",
                            releaseYear = favorite.year,
                            description = ""
                        )
                        FavoriteSlot(index, movie)
                    } else {
                        FavoriteSlot(index, null)
                    }
                }
                
                // Apply custom media (favorites-type) to favorite slot posters
                val favoriteIds = favoriteSlots.mapNotNull { it.movie?.id }.distinct()
                val favCustomMedia = if (favoriteIds.isNotEmpty()) repository.batchCustomMedia(userId, favoriteIds, "favorites") else emptyMap()
                val resolvedSlots = if (favCustomMedia.isNotEmpty()) favoriteSlots.map { slot ->
                    val movie = slot.movie ?: return@map slot
                    val entry = favCustomMedia[movie.id] ?: return@map slot
                    slot.copy(movie = listOf(movie).applyCustomMedia(mapOf(movie.id to entry)).first())
                } else favoriteSlots

                val loadedCustomBackdrop = profileResponse.profile.custom_backdrop_url
                    ?.takeIf { it.isNotBlank() }
                    ?: profileResponse.profile.backdrop_url
                        ?.takeIf { profileResponse.profile.backdrop_is_custom && it.isNotBlank() }

                // The stored custom image belongs to the film that sits at #1 in
                // the saved data: the backend drops the custom as soon as that
                // film leaves position 1.
                val loadedTop1FilmId = resolvedSlots
                    .firstOrNull { it.movie != null }?.movie?.id

                _uiState.value = EditProfileUiState(
                    username = profileResponse.user.username,
                    bio = profileResponse.profile.bio,
                    location = profileResponse.profile.location,
                    socialLink = profileResponse.profile.social_link ?: "",
                    backdropEnabled = profileResponse.profile.backdrop_enabled,
                    // Load ONLY the custom value into the draft (null when the
                    // user never picked one), so the header keeps following
                    // favorite #1. `backdrop_is_custom` + `backdrop_url` is the
                    // fallback for an older backend that has no field yet.
                    customBackdropUrl = loadedCustomBackdrop,
                    customBackdropFilmId = if (loadedCustomBackdrop != null) loadedTop1FilmId else null,
                    profilePhotoUrl = profileResponse.profile.profile_photo_url,
                    email = profileResponse.user.email,
                    joinedAt = profileResponse.user.joined_at,
                    authProvider = profileResponse.user.auth_provider,
                    twoFactorEnabled = profileResponse.user.two_factor_enabled,
                    favoriteSlots = resolvedSlots,
                    isLoading = false
                ).withDerivedBackdrop()
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value.copy(isLoading = false)
            }
        }
    }
    
    /** Recompute the preview from the single backdrop rule. */
    private fun EditProfileUiState.withDerivedBackdrop(): EditProfileUiState = copy(
        backdropUrl = if (backdropEnabled) {
            ProfileBackdropResolver.resolve(customBackdropUrl, customBackdropFilmId, favoriteSlots)
        } else {
            null
        }
    )

    /** Film currently at favorite #1 in the draft order. */
    private fun EditProfileUiState.draftTop1FilmId(): Int? =
        favoriteSlots.firstOrNull { it.movie != null }?.movie?.id

    /**
     * True when a custom backdrop is stored in the draft AND the film it was
     * chosen for is still favorite #1 (so the backend may keep it).
     */
    private fun EditProfileUiState.customBackdropStillApplies(): Boolean =
        customBackdropUrl != null &&
            customBackdropFilmId != null &&
            customBackdropFilmId == draftTop1FilmId()

    fun addFavoriteMovie(index: Int, movie: Movie) {
        if (index !in 0..3) return
        
        val updatedSlots = _uiState.value.favoriteSlots.toMutableList()
        updatedSlots[index] = FavoriteSlot(index, movie)
        
        _uiState.value = _uiState.value
            .copy(favoriteSlots = updatedSlots)
            .withDerivedBackdrop()
    }
    
    fun addFavoriteMovieById(index: Int, movieId: Int) {
        if (index !in 0..3) return
        
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            
            try {
                // Fetch full movie details from API
                val movieDetail = repository.getMovieDetail(movieId)
                
                if (movieDetail != null) {
                    // Add movie to favorites with full details (poster, backdrop, etc)
                    addFavoriteMovie(index, movieDetail)
                    
                    // Auto-enable the backdrop switch for the first favorite.
                    // The URL itself is never stored as custom: the preview is
                    // derived from favorite #1 unless the user picked a custom.
                    if (_uiState.value.favoriteSlots.count { it.movie != null } == 1 &&
                        !movieDetail.backdropUrl.isNullOrEmpty()
                    ) {
                        _uiState.value = _uiState.value
                            .copy(backdropEnabled = true)
                            .withDerivedBackdrop()
                    }
                } else {
                    // Fallback to placeholder if API fails
                    val movie = Movie(
                        id = movieId,
                        title = "Movie $movieId",
                        posterUrl = "",
                        backdropUrl = "",
                        averageRating = 0f,
                        genre = "",
                        releaseYear = 2024,
                        description = ""
                    )
                    addFavoriteMovie(index, movie)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _uiState.value = _uiState.value.copy(isLoading = false)
            }
        }
    }
    
    /** Commit a drag-reordered Top 4 (movies packed left, empty "+" right).
     *  Persisted with the rest of the profile on Save Changes. */
    fun setFavoriteOrder(slots: List<FavoriteSlot>) {
        _uiState.value = _uiState.value
            .copy(favoriteSlots = slots)
            .withDerivedBackdrop()
    }

    fun removeFavoriteMovie(index: Int) {
        if (index !in 0..3) return
        
        val updatedSlots = _uiState.value.favoriteSlots.toMutableList()
        updatedSlots[index] = FavoriteSlot(index, null)
        
        // Check if there are any favorites left. Only the switch is forced off
        // when the list is empty; the custom backdrop is never dropped here.
        val hasFavoritesLeft = updatedSlots.any { it.movie != null }
        
        _uiState.value = _uiState.value.copy(
            favoriteSlots = updatedSlots,
            backdropEnabled = if (hasFavoritesLeft) _uiState.value.backdropEnabled else false
        ).withDerivedBackdrop()
    }
    
    fun updateUsername(username: String) {
        _uiState.value = _uiState.value.copy(username = username)
    }
    
    fun updateBio(bio: String) {
        _uiState.value = _uiState.value.copy(bio = bio)
    }
    
    fun updateLocation(location: String) {
        _uiState.value = _uiState.value.copy(location = location)
    }
    
    fun updateSocialLink(socialLink: String) {
        _uiState.value = _uiState.value.copy(socialLink = socialLink)
    }
    
    fun updateBackdropEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value
            .copy(backdropEnabled = enabled)
            .withDerivedBackdrop()
    }
    
    suspend fun saveProfile(): Boolean {
        val userId = prefs.getInt("userId", 0)
        if (userId == 0) return false
        
        return try {
            val state = _uiState.value

            // 1. Favorites FIRST. The backend derives the profile backdrop from
            //    favorite #1 whenever favorites are written, so the new order
            //    must land before the profile request re-derives it.
            val favoriteIds = state.favoriteSlots.map { it.movie?.id }

            val favoritesSaved = repository.updateUserFavorites(
                userId,
                UpdateFavoritesRequest(favorites = favoriteIds)
            )
            if (!favoritesSaved) return false

            // 2. Profile fields, plus the custom backdrop state. A custom image
            //    is bound to the film that was favorite #1 when it was picked: it
            //    is sent back while that film is still #1, and explicitly cleared
            //    when another film took its place.
            val customApplies = state.customBackdropStillApplies()
            val clearCustomBackdrop = state.customBackdropUrl != null && !customApplies
            val profileRequest = UpdateProfileRequest(
                username = state.username,
                bio = state.bio,
                location = state.location,
                backdrop_enabled = state.backdropEnabled,
                social_link = state.socialLink,
                backdrop_path = if (customApplies) state.customBackdropUrl else null,
                backdrop_clear = clearCustomBackdrop
            )
            val profileResponse = repository.updateUserProfile(userId, profileRequest)

            // Update profile photo URL from response if available
            if (profileResponse?.success == true) {
                profileResponse.data?.profile_photo_url?.let { photoUrl ->
                    prefs.edit().putString("profilePhotoUrl", photoUrl).commit()
                    _uiState.value = _uiState.value.copy(profilePhotoUrl = photoUrl)
                    android.util.Log.d("EditProfileVM", "Updated profile photo URL from save: $photoUrl")
                }
            }

            // The custom image is now persisted (or cleared) by the server, so
            // the draft drops it once it no longer belongs to favorite #1.
            if (profileResponse?.success == true && clearCustomBackdrop) {
                _uiState.value = _uiState.value.copy(
                    customBackdropUrl = null,
                    customBackdropFilmId = null
                )
            }

            // Keep the local preview in sync with the effective backdrop:
            // a still-valid custom choice survives the save; otherwise the
            // default of favorite #1 wins.
            _uiState.value = _uiState.value.withDerivedBackdrop()

            // Update SharedPreferences username
            prefs.edit().putString("username", state.username).apply()

            profileResponse?.success == true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    fun uploadProfilePhoto(imageUri: android.net.Uri) {
        val userId = prefs.getInt("userId", 0)
        if (userId == 0) return
        
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            
            try {
                val photoUrl = repository.uploadProfilePhoto(userId, imageUri, getApplication())
                if (photoUrl != null) {
                    // Save to SharedPreferences
                    prefs.edit().putString("profilePhotoUrl", photoUrl).commit() // Use commit() for sync write
                    
                    // Update state with new photo URL
                    _uiState.value = _uiState.value.copy(profilePhotoUrl = photoUrl)
                    
                    android.util.Log.d("EditProfileVM", "Photo uploaded successfully: $photoUrl")
                } else {
                    android.util.Log.e("EditProfileVM", "Photo upload returned null")
                }
            } catch (e: Exception) {
                android.util.Log.e("EditProfileVM", "Photo upload failed", e)
                e.printStackTrace()
            } finally {
                _uiState.value = _uiState.value.copy(isLoading = false)
            }
        }
    }
    
    fun setDefaultProfilePhoto() {
        val userId = prefs.getInt("userId", 0)
        if (userId == 0) return
        
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            
            try {
                val success = repository.deleteProfilePhoto(userId)
                if (success) {
                    // Clear from SharedPreferences
                    prefs.edit().remove("profilePhotoUrl").apply()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _uiState.value = _uiState.value.copy(isLoading = false)
            }
        }
    }
    
    fun updateBackdrop(backdropPath: String) {
        val userId = prefs.getInt("userId", 0)
        if (userId == 0) return
        
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            
            try {
                val success = repository.updateUserBackdrop(userId, backdropPath)
                if (success) {
                    // Persisted by the server as the custom backdrop (the only
                    // writer of that field). The draft binds it to the film that
                    // is favorite #1 right now, so moving another film to #1
                    // afterwards falls back to that film's default.
                    _uiState.value = _uiState.value.copy(
                        customBackdropUrl = backdropPath,
                        customBackdropFilmId = _uiState.value.draftTop1FilmId(),
                        backdropEnabled = true
                    ).withDerivedBackdrop()
                    // Don't reload profile here to avoid overriding unsaved favorites
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _uiState.value = _uiState.value.copy(isLoading = false)
            }
        }
    }
}
