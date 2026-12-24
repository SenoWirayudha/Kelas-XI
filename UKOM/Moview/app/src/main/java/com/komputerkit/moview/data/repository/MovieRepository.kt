package com.komputerkit.moview.data.repository

import android.util.Log
import com.komputerkit.moview.data.api.MovieCardDto
import com.komputerkit.moview.data.api.MovieReviewDto
import com.komputerkit.moview.data.api.MovieSimpleUserDto
import com.komputerkit.moview.data.api.MovieWatchedUserDto
import com.komputerkit.moview.data.api.RetrofitClient
import com.komputerkit.moview.data.api.ReviewCommentDto
import com.komputerkit.moview.data.api.SearchResponse
import com.komputerkit.moview.data.api.SaveReviewResult
import com.komputerkit.moview.data.api.UserProfileResponse
import com.komputerkit.moview.data.model.FriendActivity
import com.komputerkit.moview.data.model.Movie
import com.komputerkit.moview.data.model.TheatricalMovie
import com.komputerkit.moview.data.model.LikedReview
import com.komputerkit.moview.data.model.FilmList
import com.komputerkit.moview.data.model.Review
import com.komputerkit.moview.data.model.toModel
import com.komputerkit.moview.data.model.User
import com.komputerkit.moview.data.model.Notification
import com.komputerkit.moview.data.model.NotificationType
import com.komputerkit.moview.data.model.NotificationSection
import com.komputerkit.moview.util.ServerConfig
import com.komputerkit.moview.util.TmdbImageUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.asRequestBody

class MovieRepository {
    
    private val apiService = RetrofitClient.movieApiService
    
    // Konversi dari DTO ke Model
    private fun MovieCardDto.toMovie(): Movie {
        val posterUrl = ServerConfig.resolveStorageUrl(this.poster_path)
        val safeGenres = this.genres ?: emptyList()
        
        return Movie(
            id = this.id,
            title = this.title ?: "Unknown",
            posterUrl = posterUrl,
            averageRating = this.average_rating ?: 0f,
            genre = safeGenres.joinToString(", "),
            genres = safeGenres,
            countries = this.countries ?: emptyList(),
            languages = this.languages ?: emptyList(),
            themes = this.themes ?: emptyList(),
            releaseYear = this.year,
            primaryReleaseDate = this.primary_release_date,
            popularity = this.watched_count,
            productionCompanies = this.production_houses.orEmpty(),
            duration = this.duration,
            description = "",
            hasReview = false,
            reviewId = 0,
            userRating = 0f,
            friendCount = this.friend_count ?: 0
        )
    }
    
    // Ambil data dari API
    suspend fun getPopularMoviesThisWeek(): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getHome()
            if (response.success && response.data != null) {
                val fromHome = response.data.popular_this_week.map { it.toMovie() }
                if (fromHome.isNotEmpty()) {
                    fromHome
                } else {
                    val fallback = apiService.getPopularThisWeek(limit = 10)
                    if (fallback.success && fallback.data != null) {
                        fallback.data.map { it.toMovie() }
                    } else {
                        emptyList()
                    }
                }
            } else {
                val fallback = apiService.getPopularThisWeek(limit = 10)
                if (fallback.success && fallback.data != null) {
                    fallback.data.map { it.toMovie() }
                } else {
                    emptyList()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            try {
                val fallback = apiService.getPopularThisWeek(limit = 10)
                if (fallback.success && fallback.data != null) {
                    fallback.data.map { it.toMovie() }
                } else {
                    emptyList()
                }
            } catch (fallbackError: Exception) {
                fallbackError.printStackTrace()
                emptyList()
            }
        }
    }
    
    // Get top popular movies this week with limit (for "See All" page)
    suspend fun getPopularMoviesThisWeekAll(limit: Int = 50): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getPopularThisWeek(limit = limit)
            if (response.success && response.data != null) {
                response.data.map { it.toMovie() }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    // Get top popular movies with limit (for "See All" page)
    suspend fun getPopularMovies(limit: Int = 50): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getPopular(page = 1, perPage = limit)
            if (response.success && response.data != null) {
                response.data.map { it.toMovie() }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    // Deprecated - use getFriendsActivity(userId) instead
    suspend fun getFriendActivities(): List<FriendActivity> = withContext(Dispatchers.IO) {
        // This method is deprecated, returns empty list
        emptyList()
    }
    
    suspend fun search(query: String, type: String, page: Int = 1): SearchResponse? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.search(query, type, page = page, perPage = PAGE_SIZE)
            if (response.success && response.data != null) {
                response.data
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    
    suspend fun getUserProfile(userId: Int, viewerId: Int? = null): UserProfileResponse? = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "=== Calling API getUserProfile for userId: $userId ===")
            val response = apiService.getUserProfile(userId, viewerId)
            android.util.Log.d("MovieRepository", "API Response - success: ${response.success}")
            android.util.Log.d("MovieRepository", "API Response - data: ${response.data}")
            
            if (response.success && response.data != null) {
                android.util.Log.d("MovieRepository", "Returning profile data")
                response.data
            } else {
                android.util.Log.e("MovieRepository", "Response not successful or data is null")
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "!!! EXCEPTION in getUserProfile !!!", e)
            android.util.Log.e("MovieRepository", "Error: ${e.message}")
            e.printStackTrace()
            null
        }
    }
    
    suspend fun updateUserProfile(userId: Int, request: com.komputerkit.moview.data.api.UpdateProfileRequest): com.komputerkit.moview.data.api.ApiResponse<com.komputerkit.moview.data.api.ProfilePhotoResponse>? = withContext(Dispatchers.IO) {
        try {
            apiService.updateUserProfile(userId, request)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    
    suspend fun updateUserFavorites(userId: Int, request: com.komputerkit.moview.data.api.UpdateFavoritesRequest): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.updateUserFavorites(userId, request)
            response.success
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    suspend fun uploadProfilePhoto(userId: Int, imageUri: android.net.Uri, context: android.content.Context): String? = withContext(Dispatchers.IO) {
        try {
            val file = java.io.File(context.cacheDir, "profile_photo_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(imageUri)?.use { input ->
                file.outputStream().use { output -> 
                    input.copyTo(output) 
                }
            }
            
            val requestBody = file.asRequestBody("image/*".toMediaTypeOrNull())
            val part = okhttp3.MultipartBody.Part.createFormData("photo", file.name, requestBody)
            
            val response = apiService.uploadProfilePhoto(userId, part)
            file.delete() // Clean up temp file
            
            if (response.success && response.data != null) {
                response.data.profile_photo_url
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    
    suspend fun deleteProfilePhoto(userId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.deleteProfilePhoto(userId)
            response.success
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    suspend fun updateUserBackdrop(userId: Int, backdropPath: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = com.komputerkit.moview.data.api.UpdateBackdropRequest(backdrop_path = backdropPath)
            val response = apiService.updateUserBackdrop(userId, request)
            response.success
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    suspend fun getUserFilms(userId: Int): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserFilms(userId)
            if (response.success && response.data != null) {
                // Get all user reviews once for efficiency
                val userReviews = getUserReviews(userId)
                
                response.data.map { filmDto ->
                    Log.d("MovieRepository", "Film: ${filmDto.title}, is_liked=${filmDto.is_liked}, rating=${filmDto.rating}")
                    
                    // Check if user has review for this film
                    val review = userReviews.find { it.id == filmDto.id }
                    
                    Movie(
                        id = filmDto.id,
                        title = filmDto.title,
                        releaseYear = filmDto.year,
                        posterUrl = filmDto.poster_path ?: "",
                        userRating = filmDto.rating ?: 0f,
                        averageRating = filmDto.average_rating ?: 0f,
                        genre = filmDto.genres.joinToString(", "),
                        genres = filmDto.genres,
                        countries = filmDto.countries,
                        languages = filmDto.languages,
                        themes = filmDto.themes,
                        activityAtRaw = filmDto.rated_at,
                        primaryReleaseDate = filmDto.primary_release_date,
                        description = "",
                        hasReview = review != null,
                        reviewId = review?.review_id ?: 0,
                        isLiked = filmDto.is_liked ?: false,
                        isInWatchlist = filmDto.is_in_watchlist ?: false
                    )
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    suspend fun getUserDiary(userId: Int): List<com.komputerkit.moview.data.model.DiaryEntry> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserDiary(userId)
            if (response.success && response.data != null) {
                response.data.map { dto ->
                    // Build full URL for poster
                    val posterUrl = ServerConfig.resolveStorageUrl(dto.poster_path)
                    
                    val movie = Movie(
                        id = dto.movie_id,
                        title = dto.title,
                        releaseYear = dto.year.toIntOrNull() ?: 0,
                        posterUrl = posterUrl,
                        userRating = dto.rating?.toFloat() ?: 0f,
                        averageRating = 0f,
                        genre = "",
                        description = dto.note ?: "",
                        hasReview = dto.type == "review",
                        reviewId = dto.review_id ?: 0
                    )
                    
                    com.komputerkit.moview.data.model.DiaryEntry(
                        id = dto.diary_id,
                        movie = movie,
                        watchedDate = dto.watched_at,
                        dateLabel = formatDiaryDate(dto.watched_at),
                        monthYear = formatMonthYear(dto.watched_at),
                        rating = dto.rating ?: 0f,
                        hasReview = dto.type == "review",
                        isLiked = dto.is_liked,
                        isRewatched = dto.is_rewatched,
                        reviewId = dto.review_id
                    )
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting diary: ${e.message}", e)
            emptyList()
        }
    }
    
    suspend fun getWatchCount(userId: Int, movieId: Int): Int = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getWatchCount(userId, movieId)
            if (response.success && response.data != null) {
                response.data.watch_count
            } else {
                0
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting watch count: ${e.message}", e)
            0
        }
    }

    suspend fun getWatchInfo(userId: Int, movieId: Int): com.komputerkit.moview.data.api.WatchCountDto? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getWatchCount(userId, movieId)
            if (response.success) response.data else null
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting watch info: ${e.message}", e)
            null
        }
    }
    
    private fun formatDiaryDate(dateString: String): String {
        return try {
            val parts = dateString.split("-")
            if (parts.size == 3) {
                val day = parts[2]
                "${day.toIntOrNull() ?: 1}"
            } else {
                dateString
            }
        } catch (e: Exception) {
            dateString
        }
    }
    
    private fun formatMonthYear(dateString: String): String {
        return try {
            val parts = dateString.split("-")
            if (parts.size == 3) {
                val year = parts[0]
                val month = parts[1]
                val monthName = when (month) {
                    "01" -> "Januari"
                    "02" -> "Februari"
                    "03" -> "Maret"
                    "04" -> "April"
                    "05" -> "Mei"
                    "06" -> "Juni"
                    "07" -> "Juli"
                    "08" -> "Agustus"
                    "09" -> "September"
                    "10" -> "Oktober"
                    "11" -> "November"
                    "12" -> "Desember"
                    else -> month
                }
                "$monthName $year"
            } else {
                dateString
            }
        } catch (e: Exception) {
            dateString
        }
    }
    
    suspend fun getUserWatchlist(userId: Int): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserWatchlist(userId)
            if (response.success && response.data != null) {
                response.data.map { filmDto ->
                    Movie(
                        id = filmDto.id,
                        title = filmDto.title,
                        releaseYear = filmDto.year,
                        posterUrl = filmDto.poster_path ?: "",
                        averageRating = filmDto.average_rating ?: 0f,
                        genre = filmDto.genres.joinToString(", "),
                        genres = filmDto.genres,
                        countries = filmDto.countries,
                        languages = filmDto.languages,
                        themes = filmDto.themes,
                        activityAtRaw = filmDto.added_at,
                        primaryReleaseDate = filmDto.primary_release_date,
                        description = "",
                        duration = filmDto.duration,
                        popularity = filmDto.watched_count,
                        productionCompanies = filmDto.production_houses.orEmpty(),
                        hasReview = false,
                        reviewId = 0,
                        userRating = filmDto.rating ?: 0f
                    )
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    suspend fun getUserLikes(userId: Int): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserLikes(userId)
            if (response.success && response.data != null) {
                // Get all user reviews once for efficiency
                val userReviews = getUserReviews(userId)
                
                response.data.map { filmDto ->
                    // Format poster URL
                    val posterUrl = ServerConfig.resolveStorageUrl(filmDto.poster_path)
                    
                    // Check if user has review for this film
                    val review = userReviews.find { it.id == filmDto.id }
                    
                    Movie(
                        id = filmDto.id,
                        title = filmDto.title,
                        releaseYear = filmDto.year,
                        posterUrl = posterUrl,
                        averageRating = filmDto.average_rating ?: 0f,
                        genre = filmDto.genres.joinToString(", "),
                        genres = filmDto.genres,
                        countries = filmDto.countries,
                        languages = filmDto.languages,
                        themes = filmDto.themes,
                        activityAtRaw = filmDto.liked_at,
                        primaryReleaseDate = filmDto.primary_release_date,
                        description = "",
                        duration = filmDto.duration,
                        popularity = filmDto.watched_count,
                        productionCompanies = filmDto.production_houses.orEmpty(),
                        hasReview = review != null,
                        reviewId = review?.review_id ?: 0,
                        userRating = filmDto.rating ?: 0f,  // Now uses user's rating from ratings table
                        isLiked = true  // All films in likes are liked
                    )
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    suspend fun getUserReviews(userId: Int): List<com.komputerkit.moview.data.api.UserReviewDto> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserReviews(userId)
            if (response.success && response.data != null) {
                response.data
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    suspend fun getPopularReviews(limit: Int = 10): com.komputerkit.moview.data.api.ApiResponse<List<com.komputerkit.moview.data.api.UserReviewDto>>? = withContext(Dispatchers.IO) {
        try {
            apiService.getPopularReviews(limit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** Reviews written by the users this account follows (Home > "New from friends"). */
    suspend fun getReviewsFromFriends(userId: Int, limit: Int = 10): com.komputerkit.moview.data.api.ApiResponse<List<com.komputerkit.moview.data.api.UserReviewDto>>? = withContext(Dispatchers.IO) {
        try {
            apiService.getReviewsFromFriends(userId, limit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** Home > List sections (popular this week / new from friends / popular with friends). */
    suspend fun getHomeListSections(userId: Int, limit: Int = 10): com.komputerkit.moview.data.api.HomeListSectionsDto? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getHomeListSections(userId, limit)
            if (response.success) response.data else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun getPopularWithFriends(userId: Int): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getPopularWithFriends(userId)
            if (response.success && response.data != null) {
                response.data.map { it.toMovie() }
            } else {
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getFilmInterest(userId: Int): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getFilmInterest(userId)
            if (response.success && response.data != null) {
                response.data.map { it.toMovie() }
            } else {
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    suspend fun getUserReviewForMovie(userId: Int, movieId: Int): com.komputerkit.moview.data.api.UserReviewDto? = withContext(Dispatchers.IO) {
        try {
            val reviews = getUserReviews(userId)
            reviews.find { it.id == movieId }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun getFilterOptions(): com.komputerkit.moview.data.api.FilterOptionsDto = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getFilterOptions()
            if (response.success && response.data != null) {
                response.data
            } else {
                com.komputerkit.moview.data.api.FilterOptionsDto()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            com.komputerkit.moview.data.api.FilterOptionsDto()
        }
    }

    companion object {
        const val PAGE_SIZE = 20

        @Volatile
        private var cachedCountryCode: String? = null
        @Volatile
        private var geoCountryLoaded = false
    }

    /**
     * Detect user country (ISO code) via backend IP geolocation.
     * Cached per process; returns null when detection is unavailable
     * (callers should then treat availability as unrestricted).
     */
    suspend fun getGeoCountry(): String? {
        if (geoCountryLoaded) return cachedCountryCode
        cachedCountryCode = try {
            val response = apiService.getGeoCountry()
            if (response.success) response.data?.country_code else null
        } catch (e: Exception) {
            android.util.Log.w("MovieRepository", "geo country detection failed: ${e.message}")
            null
        }
        geoCountryLoaded = true
        return cachedCountryCode
    }

    /** Festival events (published, not finished). */
    suspend fun getEvents(): List<com.komputerkit.moview.data.model.EventItem> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getEvents()
            response.data?.map { dto ->
                com.komputerkit.moview.data.model.EventItem(
                    id = dto.id,
                    title = dto.judul,
                    description = dto.deskripsi,
                    bannerUrl = dto.banner_url?.let { ServerConfig.fixUrl(it) },
                    startDate = dto.tanggal_mulai,
                    endDate = dto.tanggal_selesai,
                    cinemaName = dto.nama_bioskop,
                    startPrice = dto.harga_mulai,
                    saleStartsAt = dto.sale_starts_at,
                    salesOpen = dto.penjualan_dibuka ?: true,
                    isFinished = dto.selesai || dto.status_event == "selesai"
                )
            } ?: emptyList()
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    /** Server-side re-check before opening the seat picker. */
    suspend fun getEventSessionStatus(sessionId: Int): com.komputerkit.moview.data.api.EventSessionStatusDto? =
        withContext(Dispatchers.IO) {
            try {
                val response = apiService.getEventSessionStatus(sessionId)
                if (response.success) response.data else null
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }

    suspend fun getEventDetail(eventId: Int): com.komputerkit.moview.data.model.EventDetail? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getEventDetail(eventId)
            response.data?.let { dto ->
                com.komputerkit.moview.data.model.EventDetail(
                    id = dto.id,
                    title = dto.judul,
                    description = dto.deskripsi,
                    bannerUrl = dto.banner_url?.let { ServerConfig.fixUrl(it) },
                    startDate = dto.tanggal_mulai,
                    endDate = dto.tanggal_selesai,
                    cinemaName = dto.nama_bioskop,
                    cinemaAddress = dto.alamat_bioskop,
                    saleStartsAt = dto.sale_starts_at,
                    salesOpen = dto.penjualan_dibuka ?: true,
                    isFinished = dto.selesai || dto.status_event == "selesai",
                    availableDates = dto.tanggal_sesi,
                    sessions = dto.sessions.map { it.toModel() }
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Sessions of one date (YYYY-MM-DD). The screen fetches each date once and
     * keeps it in memory, so switching dates is instant after the first look.
     */
    suspend fun getEventSessions(eventId: Int, date: String): List<com.komputerkit.moview.data.model.EventSession>? =
        withContext(Dispatchers.IO) {
            try {
                val response = apiService.getEventSessions(eventId, date)
                if (response.success) response.data.orEmpty().map { it.toModel() } else null
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }

    private fun com.komputerkit.moview.data.api.EventSessionDto.toModel() =
        com.komputerkit.moview.data.model.EventSession(
            id = id,
            startsAt = starts_at,
            sessionTitle = judul_sesi,
            posterUrl = poster_url?.let { ServerConfig.fixUrl(it) },
            totalDurationMinutes = durasi_total_menit,
            ageRating = usia,
            isSurprise = is_surprise,
            films = films.map { f ->
                com.komputerkit.moview.data.model.EventFilm(
                    title = f.judul,
                    synopsis = f.sinopsis,
                    posterUrl = f.poster_url?.let { ServerConfig.fixUrl(it) },
                    durationMinutes = f.durasi_menit,
                    ageRating = f.usia
                )
            },
            minPrice = harga_min,
            maxPrice = harga_maks,
            soldOut = sold_out,
            status = status ?: if (sold_out) "sold_out" else "tersedia",
            studioName = nama_studio,
            studioType = tipe_studio,
            location = lokasi
        )

    suspend fun getReviewDetail(userId: Int, reviewId: Int): com.komputerkit.moview.data.api.ReviewDetailDto? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getReviewDetail(userId, reviewId)
            if (response.success && response.data != null) {
                response.data
            } else {
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting review detail: ${e.message}", e)
            e.printStackTrace()
            null
        }
    }
    
    suspend fun getDiaryDetail(userId: Int, diaryId: Int): com.komputerkit.moview.data.api.ReviewDetailDto? = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "getDiaryDetail: userId=$userId, diaryId=$diaryId")
            val response = apiService.getDiaryDetail(userId, diaryId)
            android.util.Log.d("MovieRepository", "getDiaryDetail response: success=${response.success}, data=${response.data}")
            if (response.success && response.data != null) {
                response.data
            } else {
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting diary detail: ${e.message}", e)
            e.printStackTrace()
            null
        }
    }
    
    suspend fun deleteReview(userId: Int, reviewId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.deleteReview(userId, reviewId)
            response.success
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error deleting review: ${e.message}", e)
            false
        }
    }
    
    suspend fun deleteDiary(userId: Int, diaryId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.deleteDiary(userId, diaryId)
            response.success
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error deleting diary: ${e.message}", e)
            false
        }
    }
    
    suspend fun flagReview(userId: Int, reviewId: Int, reason: String? = null, detail: String? = null): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.flagReview(
                userId,
                reviewId,
                com.komputerkit.moview.data.api.FlagContentRequest(reason = reason, detail = detail)
            )
            response.success
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error flagging review: ${e.message}", e)
            false
        }
    }
    
    suspend fun getReviewComments(reviewId: Int): List<com.komputerkit.moview.data.model.Comment> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getReviewComments(reviewId)
            if (response.success && response.data != null) {
                response.data.map { dto -> mapDtoToComment(dto) }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting comments: ${e.message}", e)
            emptyList()
        }
    }
    
    private fun mapDtoToComment(dto: ReviewCommentDto): com.komputerkit.moview.data.model.Comment {
        // Build profile photo URL
        val profilePhotoUrl = ServerConfig.resolveStorageUrl(dto.profile_photo)
        
        // Recursively map replies
        val replies = dto.replies?.map { replyDto -> mapDtoToComment(replyDto) }?.toMutableList() ?: mutableListOf()
        
        return com.komputerkit.moview.data.model.Comment(
            id = dto.id,
            reviewId = dto.review_id,
            userId = dto.user_id,
            username = dto.display_name ?: dto.username,
            userAvatar = profilePhotoUrl,
            commentText = dto.content,
            timeAgo = formatCommentTime(dto.created_at),
            likeCount = 0,  // TODO: Implement comment likes
            parentId = dto.parent_id,
            status = dto.status,
            replies = replies
        )
    }
    
    suspend fun addReviewComment(userId: Int, reviewId: Int, commentText: String, parentId: Int? = null): com.komputerkit.moview.data.model.Comment? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.addReviewComment(userId, reviewId, commentText, parentId)
            if (response.success && response.data != null) {
                val dto = response.data
                
                // Build profile photo URL
                val profilePhotoUrl = ServerConfig.resolveStorageUrl(dto.profile_photo)
                
                com.komputerkit.moview.data.model.Comment(
                    id = dto.id,
                    reviewId = dto.review_id,
                    userId = dto.user_id,
                    username = dto.display_name ?: dto.username,
                    userAvatar = profilePhotoUrl,
                    commentText = dto.content,
                    timeAgo = "Just now",
                    likeCount = 0,
                    parentId = dto.parent_id,
                    status = dto.status
                )
            } else {
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error adding comment: ${e.message}", e)
            null
        }
    }
    
    suspend fun deleteReviewComment(userId: Int, commentId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.deleteReviewComment(userId, commentId)
            response.success
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error deleting comment: ${e.message}", e)
            false
        }
    }
    
    suspend fun flagReviewComment(userId: Int, commentId: Int, reason: String? = null, detail: String? = null): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.flagReviewComment(
                userId,
                commentId,
                com.komputerkit.moview.data.api.FlagContentRequest(reason = reason, detail = detail)
            )
            response.success
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error flagging comment: ${e.message}", e)
            false
        }
    }
    
    suspend fun toggleReviewLike(userId: Int, reviewId: Int): Pair<Boolean, Int>? = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "Toggling review like: userId=$userId, reviewId=$reviewId")
            val response = apiService.toggleReviewLike(userId, reviewId)
            if (response.success && response.data != null) {
                android.util.Log.d("MovieRepository", "Review like toggled: isLiked=${response.data.is_liked}, count=${response.data.like_count}")
                Pair(response.data.is_liked, response.data.like_count)
            } else {
                android.util.Log.e("MovieRepository", "Failed to toggle review like: ${response.message}")
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error toggling review like: ${e.message}", e)
            null
        }
    }
    
    suspend fun checkReviewLike(userId: Int, reviewId: Int): Pair<Boolean, Int>? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.checkReviewLike(userId, reviewId)
            if (response.success && response.data != null) {
                Pair(response.data.is_liked, response.data.like_count)
            } else {
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error checking review like: ${e.message}", e)
            null
        }
    }
    
    suspend fun getLikedReviewsForMovie(userId: Int, movieId: Int): List<LikedReview> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getLikedReviewsForMovie(userId, movieId)
            if (response.success && response.data != null) {
                response.data.map { dto ->
                    LikedReview(
                        reviewId = dto.review_id,
                        userId = dto.user_id,
                        username = dto.username,
                        displayName = dto.display_name,
                        profilePhoto = dto.profile_photo,
                        rating = dto.rating
                    )
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting liked reviews for movie: ${e.message}", e)
            emptyList()
        }
    }
    
    /**
     * Check if user has rewatch for a specific film (2+ diary entries)
     */
    suspend fun hasRewatch(userId: Int, filmId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.hasRewatch(userId, filmId)
            response.success && response.data?.has_rewatch == true
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error checking rewatch: ${e.message}", e)
            false
        }
    }
    
    /**
     * Get user's activity (diary + reviews) for a specific film
     */
    suspend fun getUserFilmActivity(userId: Int, filmId: Int): com.komputerkit.moview.data.api.UserFilmActivityResponse? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserFilmActivity(userId, filmId)
            if (response.success && response.data != null) {
                response.data
            } else {
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting user film activity: ${e.message}", e)
            null
        }
    }
    
    private fun formatCommentTime(dateString: String): String {
        return try {
            val inputFormat = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
            val date = inputFormat.parse(dateString)
            if (date != null) {
                val now = java.util.Date()
                val diff = now.time - date.time
                val seconds = diff / 1000
                val minutes = seconds / 60
                val hours = minutes / 60
                val days = hours / 24
                
                when {
                    seconds < 60 -> "Just now"
                    minutes < 60 -> "${minutes}m ago"
                    hours < 24 -> "${hours}h ago"
                    days < 7 -> "${days}d ago"
                    else -> {
                        val outputFormat = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault())
                        outputFormat.format(date)
                    }
                }
            } else {
                "Recently"
            }
        } catch (e: Exception) {
            "Recently"
        }
    }
    
    suspend fun updateReview(
        userId: Int,
        reviewId: Int,
        reviewText: String,
        rating: Float,
        containsSpoilers: Boolean,
        watchedAt: String? = null
    ): SaveReviewResult = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "updateReview: userId=$userId, reviewId=$reviewId, rating=$rating, watchedAt=$watchedAt")
            val response = apiService.updateReview(userId, reviewId, reviewText, rating, if (containsSpoilers) 1 else 0, watchedAt)
            android.util.Log.d("MovieRepository", "updateReview response: success=${response.success}")
            SaveReviewResult(success = response.success, message = response.message)
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error updating review: ${e.message}", e)
            e.printStackTrace()
            SaveReviewResult(false, message = e.message)
        }
    }
    
    suspend fun getUserFollowers(userId: Int, viewerId: Int = 0): List<com.komputerkit.moview.data.api.UserFollowDto> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserFollowers(userId, viewerId.takeIf { it > 0 })
            if (response.success && response.data != null) {
                response.data
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    suspend fun getUserFollowing(userId: Int, viewerId: Int = 0): List<com.komputerkit.moview.data.api.UserFollowDto> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserFollowing(userId, viewerId.takeIf { it > 0 })
            if (response.success && response.data != null) {
                response.data
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    suspend fun getFriendsActivity(userId: Int): List<FriendActivity> = withContext(Dispatchers.IO) {
        var lastException: Exception? = null
        repeat(3) { attempt ->
            try {
                val response = apiService.getFriendsActivity(userId)
                if (response.success && response.data != null) {
                    return@withContext response.data.map { dto ->
                        FriendActivity(
                            id = dto.id,
                            activityType = dto.activity_type,
                            user = User(
                                id = dto.user.id,
                                username = dto.user.username,
                                profilePhotoUrl = dto.user.profile_photo ?: ""
                            ),
                            movie = Movie(
                                id = dto.movie.id,
                                title = dto.movie.title,
                                posterUrl = dto.movie.poster_path,
                                averageRating = null,
                                genre = null,
                                releaseYear = dto.movie.year,
                                description = null
                            ),
                            rating = dto.rating,
                            likeCount = dto.like_count,
                            isRewatch = dto.is_rewatched,
                            hasReview = dto.has_review,
                            reviewId = dto.review_id,
                            diaryId = dto.diary_id,
                            reviewText = "",
                            timestamp = dto.timestamp
                        )
                    }
                }
                return@withContext emptyList()
            } catch (e: java.io.EOFException) {
                android.util.Log.w("MovieRepository", "EOFException on getFriendsActivity attempt ${attempt + 1}, retrying...", e)
                lastException = e
                if (attempt < 2) kotlinx.coroutines.delay(300L)
            } catch (e: Exception) {
                android.util.Log.e("MovieRepository", "Error fetching friends activity", e)
                e.printStackTrace()
                return@withContext emptyList()
            }
        }
        android.util.Log.e("MovieRepository", "getFriendsActivity failed after 3 attempts", lastException)
        emptyList()
    }
    
    suspend fun getAllFriendsActivity(userId: Int): List<FriendActivity> = withContext(Dispatchers.IO) {
        var lastException: Exception? = null
        repeat(3) { attempt ->
            try {
                val response = apiService.getAllFriendsActivity(userId)
                if (response.success && response.data != null) {
                    return@withContext response.data.map { dto ->
                        FriendActivity(
                            id = dto.id,
                            activityType = dto.activity_type,
                            user = User(
                                id = dto.user.id,
                                username = dto.user.username,
                                profilePhotoUrl = dto.user.profile_photo ?: ""
                            ),
                            movie = Movie(
                                id = dto.movie.id,
                                title = dto.movie.title,
                                posterUrl = dto.movie.poster_path,
                                averageRating = null,
                                genre = null,
                                releaseYear = dto.movie.year,
                                description = null
                            ),
                            rating = dto.rating,
                            likeCount = dto.like_count,
                            isRewatch = dto.is_rewatched,
                            hasReview = dto.has_review,
                            reviewId = dto.review_id,
                            diaryId = dto.diary_id,
                            reviewText = "",
                            timestamp = dto.timestamp
                        )
                    }
                }
                return@withContext emptyList()
            } catch (e: java.io.EOFException) {
                android.util.Log.w("MovieRepository", "EOFException on getAllFriendsActivity attempt ${attempt + 1}, retrying...", e)
                lastException = e
                if (attempt < 2) kotlinx.coroutines.delay(300L)
            } catch (e: Exception) {
                android.util.Log.e("MovieRepository", "Error fetching all friends activity", e)
                e.printStackTrace()
                return@withContext emptyList()
            }
        }
        android.util.Log.e("MovieRepository", "getAllFriendsActivity failed after 3 attempts", lastException)
        emptyList()
    }
    
    suspend fun followUser(userId: Int, targetUserId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "Following user: currentUser=$userId, target=$targetUserId")
            val response = apiService.followUser(userId, targetUserId)
            android.util.Log.d("MovieRepository", "Follow response: success=${response.success}, message=${response.message}")
            response.success
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error following user", e)
            e.printStackTrace()
            false
        }
    }
    
    suspend fun unfollowUser(userId: Int, targetUserId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "Unfollowing user: currentUser=$userId, target=$targetUserId")
            val response = apiService.unfollowUser(userId, targetUserId)
            android.util.Log.d("MovieRepository", "Unfollow response: success=${response.success}, message=${response.message}")
            response.success
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error unfollowing user", e)
            e.printStackTrace()
            false
        }
    }
    
    suspend fun isFollowing(userId: Int, targetUserId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "Checking follow status: currentUser=$userId, target=$targetUserId")
            val response = apiService.isFollowing(userId, targetUserId)
            val isFollowing = response.success && response.data?.isFollowing == true
            android.util.Log.d("MovieRepository", "Follow status: isFollowing=$isFollowing")
            isFollowing
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error checking follow status", e)
            e.printStackTrace()
            false
        }
    }

    suspend fun getMovieDetail(movieId: Int): Movie? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getMovieDetail(movieId)
            if (response.success && response.data != null) {
                val movie = response.data
                
                // Combine directors into crew list as "Director" job
                val directorsAsCrew = if (movie.directors?.isNotEmpty() == true) {
                    listOf(
                        com.komputerkit.moview.data.api.CrewJobDto(
                            job = "Director",
                            people = movie.directors.map { director ->
                                com.komputerkit.moview.data.api.CrewPersonDto(
                                    id = director.id,
                                    name = director.name,
                                    photo_url = director.photo_url
                                )
                            }
                        )
                    )
                } else {
                    emptyList()
                }
                
                // Merge directors at the beginning of crew list
                val fullCrew = directorsAsCrew + (movie.crew ?: emptyList())
                val directors = movie.directors.orEmpty().mapNotNull { director ->
                    val name = director.name.trim()
                    if (name.isEmpty()) null else name to director.id
                }
                
                Movie(
                    id = movie.id,
                    title = movie.title,
                    posterUrl = movie.poster_path,
                    backdropUrl = movie.backdrop_path,
                    trailerUrl = movie.trailer_url,
                    averageRating = movie.statistics?.average_rating,
                    genre = movie.genres?.joinToString(", "),
                    releaseYear = movie.year,
                    description = movie.synopsis,
                    director = directors.firstOrNull()?.first,
                    directorId = directors.firstOrNull()?.second,
                    directorNames = directors.map { it.first },
                    directorIds = directors.map { it.second },
                    duration = movie.duration,
                    pgRating = movie.rating,
                    lsfRating = movie.lsf_rating,
                    watchedCount = movie.statistics?.watched_count?.toString(),
                    reviewCount = movie.statistics?.reviews_count?.toString(),
                    ratingDistribution = buildRatingDistribution(movie.statistics?.rating_distribution),
                    cast = movie.cast?.map { cast ->
                        com.komputerkit.moview.data.model.CastMember(
                            id = cast.id,
                            name = cast.name,
                            character = cast.character,
                            photoUrl = cast.photo_url ?: ""
                        )
                    } ?: emptyList(),
                    hasReview = false,
                    reviewId = 0,
                    userRating = 0f,
                    streamingServices = movie.streaming_services ?: emptyList(),
                    theatricalServices = movie.theatrical_services ?: emptyList(),
                    crew = fullCrew,
                    originalLanguage = movie.details?.original_language,
                    originalTitle = movie.original_title,
                    themes = movie.themes ?: emptyList(),
                    spokenLanguages = movie.details?.spoken_languages ?: emptyList(),
                    productionCountries = movie.details?.production_countries ?: emptyList(),
                    productionCompanies = movie.details?.production_companies ?: emptyList(),
                    releaseStatus = movie.release_status,
                    movieReleases = movie.movie_releases?.map { release ->
                        com.komputerkit.moview.data.model.MovieRelease(
                            type = release.type,
                            typeLabel = release.type_label,
                            countryCode = release.country_code,
                            countryName = release.country_name,
                            flagEmoji = release.flag_emoji,
                            name = release.name,
                            releaseDate = release.release_date
                        )
                    } ?: emptyList(),
                    relatedMovies = movie.related_movies?.map { rm ->
                        Movie(
                            id = rm.id,
                            title = rm.title,
                            originalTitle = rm.original_title,
                            posterUrl = rm.poster_path,
                            backdropUrl = rm.backdrop_path,
                            releaseYear = rm.year,
                            averageRating = null,
                            genre = null,
                            description = null
                        )
                    } ?: emptyList(),
                    similarMovies = movie.similar_movies?.map { sm ->
                        Movie(
                            id = sm.id,
                            title = sm.title,
                            originalTitle = sm.original_title,
                            posterUrl = sm.poster_path,
                            backdropUrl = sm.backdrop_path,
                            releaseYear = sm.year,
                            averageRating = null,
                            genre = null,
                            description = null
                        )
                    } ?: emptyList()
                )
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    
    suspend fun getPersonDetail(personId: Int): com.komputerkit.moview.data.api.PersonDetailDto? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getPersonDetail(personId)
            if (response.success && response.data != null) {
                response.data
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    
    suspend fun getFilmsByCategory(categoryType: String, categoryValue: String): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getFilmsByCategory(categoryType, categoryValue)
            if (response.success && response.data != null) {
                response.data.map { it.toMovie() }
            } else {
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
    
    suspend fun getMovieMedia(movieId: Int): com.komputerkit.moview.data.api.MovieMediaDto? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getMovieMedia(movieId)
            if (response.success && response.data != null) {
                response.data
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    
    // FALLBACK: Data dummy untuk development (akan dihapus nanti)
    fun getPopularMoviesThisWeekDummy(): List<Movie> {
        return listOf(
            Movie(
                id = 1,
                title = "The Shawshank Redemption",
                posterUrl = TmdbImageUrl.getPosterUrl("/q6y0Go1tsGEsmtFryDOJo3dEmqu.jpg") ?: "",
                averageRating = 4.8f,
                genre = "Drama",
                releaseYear = 1994,
                description = "Two imprisoned men bond over a number of years, finding solace and eventual redemption through acts of common decency.",
                hasReview = true,
                reviewId = 1,
                userRating = 5f
            ),
            Movie(
                id = 2,
                title = "The Godfather",
                posterUrl = TmdbImageUrl.getPosterUrl("/3bhkrj58Vtu7enYsRolD1fZdja1.jpg") ?: "",
                averageRating = 4.7f,
                genre = "Crime, Drama",
                releaseYear = 1972,
                description = "The aging patriarch of an organized crime dynasty transfers control of his clandestine empire to his reluctant son.",
                hasReview = false,
                reviewId = 0,
                userRating = 4.5f
            ),
            Movie(
                id = 3,
                title = "The Dark Knight",
                posterUrl = TmdbImageUrl.getPosterUrl(TmdbImageUrl.Sample.POSTER_DARK_KNIGHT) ?: "",
                averageRating = 4.6f,
                genre = "Action, Crime",
                releaseYear = 2008,
                description = "When the menace known as the Joker wreaks havoc and chaos on the people of Gotham, Batman must accept one of the greatest psychological and physical tests.",
                hasReview = true,
                reviewId = 3,
                userRating = 4f
            ),
            Movie(
                id = 4,
                title = "Pulp Fiction",
                posterUrl = TmdbImageUrl.getPosterUrl("/dRaGv7snvPZH0QXKNGSuPOK0Nzq.jpg") ?: "",
                averageRating = 4.5f,
                genre = "Crime, Drama",
                releaseYear = 1994,
                description = "The lives of two mob hitmen, a boxer, a gangster and his wife intertwine in four tales of violence and redemption.",
                hasReview = false,
                reviewId = 0,
                userRating = 3.5f
            ),
            Movie(
                id = 5,
                title = "Forrest Gump",
                posterUrl = TmdbImageUrl.getPosterUrl("/arw2vcBveWOVZr6pxd9XTd1TdQa.jpg") ?: "",
                averageRating = 4.4f,
                genre = "Drama, Romance",
                releaseYear = 1994,
                description = "The presidencies of Kennedy and Johnson, the Vietnam War, and other historical events unfold from the perspective of an Alabama man.",
                hasReview = true,
                reviewId = 2,
                userRating = 5f
            ),
            Movie(
                id = 6,
                title = "Inception",
                posterUrl = TmdbImageUrl.getPosterUrl(TmdbImageUrl.Sample.POSTER_INCEPTION) ?: "",
                averageRating = 4.5f,
                genre = "Action, Sci-Fi",
                releaseYear = 2010,
                description = "A thief who steals corporate secrets through the use of dream-sharing technology is given the inverse task of planting an idea.",
                hasReview = false,
                reviewId = 0,
                userRating = 3f
            ),
            Movie(
                id = 7,
                title = "The Matrix",
                posterUrl = TmdbImageUrl.getPosterUrl("/f89U3ADr1oiB1s9GkdPOEpXUk5H.jpg") ?: "",
                averageRating = 4.4f,
                genre = "Action, Sci-Fi",
                releaseYear = 1999,
                description = "A computer hacker learns from mysterious rebels about the true nature of his reality and his role in the war against its controllers.",
                hasReview = false,
                reviewId = 0,
                userRating = 4.5f
            ),
            Movie(
                id = 8,
                title = "Interstellar",
                posterUrl = TmdbImageUrl.getPosterUrl(TmdbImageUrl.Sample.POSTER_INTERSTELLAR) ?: "",
                averageRating = 4.6f,
                genre = "Adventure, Drama, Sci-Fi",
                releaseYear = 2014,
                description = "A team of explorers travel through a wormhole in space in an attempt to ensure humanity's survival.",
                hasReview = true,
                reviewId = 4,
                userRating = 5f
            )
        )
    }
    
    fun getFriendActivitiesDummy(): List<FriendActivity> {
        val users = listOf(
            User(
                id = 1,
                username = "john_cinema",
                profilePhotoUrl = TmdbImageUrl.getProfileUrl("/hUh4ugq6UUTUC03pKshXdQqKcR.jpg") ?: "",
                email = "john@example.com",
                bio = "Movie enthusiast"
            ),
            User(
                id = 2,
                username = "sarah_films",
                profilePhotoUrl = TmdbImageUrl.getProfileUrl("/kU3B75TyRiCgE270EyZnHjfivoq.jpg") ?: "",
                email = "sarah@example.com",
                bio = "Love classic movies"
            ),
            User(
                id = 3,
                username = "mike_reviews",
                profilePhotoUrl = TmdbImageUrl.getProfileUrl("/d81K0RH8UX7tZj49tZaQhZ9ewH.jpg") ?: "",
                email = "mike@example.com",
                bio = "Professional movie critic"
            ),
            User(
                id = 4,
                username = "emma_movie",
                profilePhotoUrl = TmdbImageUrl.getProfileUrl("/e8SEXyV7heKWX1GhNbF7SbPWjH.jpg") ?: "",
                email = "emma@example.com",
                bio = "Sci-fi fan"
            ),
            User(
                id = 5,
                username = "david_watch",
                profilePhotoUrl = TmdbImageUrl.getProfileUrl("/bOlYWhVuOiU6azC4Bw6zlXZ5QTC.jpg") ?: "",
                email = "david@example.com",
                bio = "Weekend movie watcher"
            )
        )
        
        val movies = getPopularMoviesThisWeekDummy()
        
        return listOf(
            FriendActivity(
                id = 1,
                activityType = "review",
                user = users[0],
                movie = movies[0],
                rating = 5.0f,
                likeCount = 24,
                isRewatch = false,
                hasReview = true,
                reviewId = 1,
                diaryId = 0,
                reviewText = "Absolutely masterpiece! The story keeps you engaged from start to finish.",
                timestamp = System.currentTimeMillis() - 3600000 // 1 hour ago
            ),
            FriendActivity(
                id = 2,
                activityType = "diary",
                user = users[1],
                movie = movies[2],
                rating = 4.5f,
                likeCount = 18,
                isRewatch = true,
                hasReview = false,
                reviewId = 0,
                diaryId = 2,
                timestamp = System.currentTimeMillis() - 7200000 // 2 hours ago
            ),
            FriendActivity(
                id = 3,
                activityType = "review",
                user = users[2],
                movie = movies[5],
                rating = 4.8f,
                likeCount = 32,
                isRewatch = false,
                hasReview = true,
                reviewId = 3,
                diaryId = 0,
                reviewText = "Mind-bending and visually stunning. Nolan at his best!",
                timestamp = System.currentTimeMillis() - 10800000 // 3 hours ago
            ),
            FriendActivity(
                id = 4,
                activityType = "review",
                user = users[3],
                movie = movies[7],
                rating = 5.0f,
                likeCount = 45,
                isRewatch = true,
                hasReview = true,
                reviewId = 4,
                diaryId = 0,
                reviewText = "Watched it for the 3rd time and still amazed by the emotional depth and scientific accuracy.",
                timestamp = System.currentTimeMillis() - 14400000 // 4 hours ago
            ),
            FriendActivity(
                id = 5,
                activityType = "diary",
                user = users[4],
                movie = movies[4],
                rating = 4.0f,
                likeCount = 12,
                isRewatch = false,
                hasReview = false,
                reviewId = 0,
                diaryId = 5,
                timestamp = System.currentTimeMillis() - 18000000 // 5 hours ago
            ),
            FriendActivity(
                id = 6,
                activityType = "review",
                user = users[0],
                movie = movies[3],
                rating = 4.7f,
                likeCount = 28,
                isRewatch = true,
                hasReview = true,
                reviewId = 6,
                diaryId = 0,
                reviewText = "Tarantino's storytelling is unmatched. Every scene is iconic.",
                timestamp = System.currentTimeMillis() - 21600000 // 6 hours ago
            )
        )
    }
    
    fun getNotifications(): List<Notification> {
        // This method is synchronous but needs to be replaced with suspend function
        // For now, return empty list and use the new suspend function
        return emptyList()
    }
    
    suspend fun getNotificationsAsync(userId: Int): List<Notification> = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "Fetching notifications for user: $userId")
            val response = apiService.getNotifications(userId)
            android.util.Log.d("MovieRepository", "Response success: ${response.success}, data: ${response.data}")
            
            if (response.success && response.data != null) {
                val allNotifications = mutableListOf<Notification>()
                
                android.util.Log.d("MovieRepository", "Today: ${response.data.today.size}, Yesterday: ${response.data.yesterday.size}, Last week: ${response.data.last_week.size}")
                
                // Process each section
                response.data.today.forEach { dto ->
                    allNotifications.add(mapDtoToNotification(dto))
                }
                response.data.yesterday.forEach { dto ->
                    allNotifications.add(mapDtoToNotification(dto))
                }
                response.data.last_week.forEach { dto ->
                    allNotifications.add(mapDtoToNotification(dto))
                }
                
                android.util.Log.d("MovieRepository", "Total notifications: ${allNotifications.size}")
                allNotifications
            } else {
                android.util.Log.e("MovieRepository", "Response not successful or data is null")
                emptyList()
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting notifications: ${e.message}", e)
            e.printStackTrace()
            emptyList()
        }
    }
    
    private fun mapDtoToNotification(dto: com.komputerkit.moview.data.api.NotificationDto): Notification {
        return Notification(
            id = dto.id,
            userId = dto.user_id,
            actorId = dto.actor_id,
            userName = dto.actor_display_name ?: dto.actor_username,
            userAvatar = dto.actor_profile_photo ?: "",
            message = dto.message,
            time = dto.time_ago,
            moviePoster = dto.movie_poster,
            movieTitle = dto.movie_title,
            filmId = dto.film_id,
            relatedId = dto.related_id,
            reviewId = dto.review_id,
            commentContent = dto.comment_content,
            rating = dto.rating,
            listId = dto.list_id,
            listTitle = dto.list_title,
            isRead = dto.is_read,
            type = NotificationType.fromString(dto.type),
            section = NotificationSection.fromString(dto.section)
        )
    }
    
    suspend fun getUnreadNotificationCount(userId: Int): Int = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUnreadNotificationCount(userId)
            if (response.success) response.data?.unread_count ?: 0 else 0
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting unread count: ${e.message}", e)
            0
        }
    }

    suspend fun markNotificationAsRead(userId: Int, notificationId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.markNotificationAsRead(userId, notificationId)
            response.success
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error marking notification as read: ${e.message}", e)
            false
        }
    }
    
    suspend fun markAllNotificationsAsRead(userId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.markAllNotificationsAsRead(userId)
            response.success
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error marking all notifications as read: ${e.message}", e)
            false
        }
    }
    
    fun getMovies(): List<Movie> {
        return getPopularMoviesThisWeekDummy()
    }
    
    fun getDiaryEntries(): List<com.komputerkit.moview.data.model.DiaryEntry> {
        val movies = getPopularMoviesThisWeekDummy()
        return listOf(
            com.komputerkit.moview.data.model.DiaryEntry(
                id = 1,
                movie = movies[0],
                watchedDate = "2023-10-14",
                dateLabel = "14 Oct",
                monthYear = "OCTOBER 2023",
                rating = 5.0f,
                hasReview = true,
                isLiked = true
            ),
            com.komputerkit.moview.data.model.DiaryEntry(
                id = 2,
                movie = movies[1],
                watchedDate = "2023-10-12",
                dateLabel = "12 Oct",
                monthYear = "OCTOBER 2023",
                rating = 4.0f,
                hasReview = false,
                isLiked = false
            ),
            com.komputerkit.moview.data.model.DiaryEntry(
                id = 3,
                movie = movies[2],
                watchedDate = "2023-10-08",
                dateLabel = "08 Oct",
                monthYear = "OCTOBER 2023",
                rating = 5.0f,
                hasReview = true,
                isLiked = true
            ),
            com.komputerkit.moview.data.model.DiaryEntry(
                id = 4,
                movie = movies[3],
                watchedDate = "2023-10-05",
                dateLabel = "05 Oct",
                monthYear = "OCTOBER 2023",
                rating = 4.0f,
                hasReview = false,
                isLiked = false
            ),
            com.komputerkit.moview.data.model.DiaryEntry(
                id = 5,
                movie = movies[4],
                watchedDate = "2023-09-28",
                dateLabel = "28 Sep",
                monthYear = "SEPTEMBER 2023",
                rating = 5.0f,
                hasReview = true,
                isLiked = true
            ),
            com.komputerkit.moview.data.model.DiaryEntry(
                id = 6,
                movie = movies[0],
                watchedDate = "2023-09-22",
                dateLabel = "22 Sep",
                monthYear = "SEPTEMBER 2023",
                rating = 4.0f,
                hasReview = false,
                isLiked = false
            ),
            com.komputerkit.moview.data.model.DiaryEntry(
                id = 7,
                movie = movies[1],
                watchedDate = "2023-09-15",
                dateLabel = "15 Sep",
                monthYear = "SEPTEMBER 2023",
                rating = 5.0f,
                hasReview = true,
                isLiked = true
            ),
            com.komputerkit.moview.data.model.DiaryEntry(
                id = 8,
                movie = movies[2],
                watchedDate = "2023-09-10",
                dateLabel = "10 Sep",
                monthYear = "SEPTEMBER 2023",
                rating = 3.0f,
                hasReview = false,
                isLiked = false
            )
        )
    }
    
    fun getReviews(): List<com.komputerkit.moview.data.model.Review> {
        val movies = getPopularMoviesThisWeekDummy()
        return listOf(
            com.komputerkit.moview.data.model.Review(
                id = 1,
                movie = movies[0],
                rating = 9.0f,
                reviewText = "A visual masterpiece that surpasses the first part in every way. The scale and ambition of this film is breathtaking, with stunning cinematography and powerful performances.",
                reviewDate = "2024-03-15",
                dateLabel = "Mar 15, 2024"
            ),
            com.komputerkit.moview.data.model.Review(
                id = 2,
                movie = movies[1],
                rating = 10.0f,
                reviewText = "Absolutely chaotic and beautiful. I cried laughing and then just cried. A mind-bending journey through the multiverse that somehow feels deeply personal and universally relatable.",
                reviewDate = "2023-01-10",
                dateLabel = "Jan 10, 2023"
            ),
            com.komputerkit.moview.data.model.Review(
                id = 3,
                movie = movies[2],
                rating = 8.5f,
                reviewText = "Finally a detective story. Pattinson is a great dark knight, and the atmosphere is perfect. The noir aesthetic combined with modern sensibilities creates something truly unique.",
                reviewDate = "2022-04-05",
                dateLabel = "Apr 05, 2022"
            ),
            com.komputerkit.moview.data.model.Review(
                id = 4,
                movie = movies[3],
                rating = 9.5f,
                reviewText = "Nolan does it again. The tension during the Trinity test sequence was palpable. A masterful blend of historical drama and psychological thriller that left me speechless.",
                reviewDate = "2023-07-22",
                dateLabel = "Jul 22, 2023"
            )
        )
    }
    
    fun getWatchlistItems(): List<com.komputerkit.moview.data.model.WatchlistItem> {
        val movies = getPopularMoviesThisWeekDummy()
        return listOf(
            com.komputerkit.moview.data.model.WatchlistItem(
                id = 1,
                movie = movies[0].copy(
                    id = 10,
                    title = "The Dark Horizon",
                    posterUrl = TmdbImageUrl.getPosterUrl(TmdbImageUrl.Sample.POSTER_BATMAN_BEGINS) ?: "",
                    releaseYear = 2024,
                    averageRating = 8.4f
                ),
                addedDate = "2024-01-05",
                isWatched = false
            ),
            com.komputerkit.moview.data.model.WatchlistItem(
                id = 2,
                movie = movies[1].copy(
                    id = 11,
                    title = "Cyber City 2099",
                    posterUrl = TmdbImageUrl.getPosterUrl(TmdbImageUrl.Sample.POSTER_TENET) ?: "",
                    releaseYear = 2023,
                    averageRating = 0f
                ),
                addedDate = "2024-01-04",
                isWatched = false
            ),
            com.komputerkit.moview.data.model.WatchlistItem(
                id = 3,
                movie = movies[2].copy(
                    id = 12,
                    title = "Prism",
                    posterUrl = TmdbImageUrl.getPosterUrl(TmdbImageUrl.Sample.POSTER_DUNE) ?: "",
                    releaseYear = 2022,
                    averageRating = 9.1f
                ),
                addedDate = "2024-01-03",
                isWatched = false
            ),
            com.komputerkit.moview.data.model.WatchlistItem(
                id = 4,
                movie = movies[3].copy(
                    id = 13,
                    title = "The Silent Woods",
                    posterUrl = TmdbImageUrl.getPosterUrl(TmdbImageUrl.Sample.POSTER_DUNKIRK) ?: "",
                    releaseYear = 2024,
                    averageRating = 0f
                ),
                addedDate = "2024-01-02",
                isWatched = false
            ),
            com.komputerkit.moview.data.model.WatchlistItem(
                id = 5,
                movie = movies[4].copy(
                    id = 14,
                    title = "Echoes of Time",
                    posterUrl = TmdbImageUrl.getPosterUrl("/f89U3ADr1oiB1s9GkdPOEpXUk5H.jpg") ?: "",
                    releaseYear = 1984,
                    averageRating = 0f
                ),
                addedDate = "2023-12-28",
                isWatched = false
            ),
            com.komputerkit.moview.data.model.WatchlistItem(
                id = 6,
                movie = movies[0].copy(
                    id = 15,
                    title = "Autumn Leaves",
                    posterUrl = TmdbImageUrl.getPosterUrl("/arw2vcBveWOVZr6pxd9XTd1TdQa.jpg") ?: "",
                    releaseYear = 2021,
                    averageRating = 7.8f
                ),
                addedDate = "2023-12-25",
                isWatched = false
            ),
            com.komputerkit.moview.data.model.WatchlistItem(
                id = 7,
                movie = movies[1].copy(
                    id = 16,
                    title = "System Core",
                    posterUrl = TmdbImageUrl.getPosterUrl("/dRaGv7snvPZH0QXKNGSuPOK0Nzq.jpg") ?: "",
                    releaseYear = 2026,
                    averageRating = 0f
                ),
                addedDate = "2023-12-20",
                isWatched = false
            ),
            com.komputerkit.moview.data.model.WatchlistItem(
                id = 8,
                movie = movies[2].copy(
                    id = 17,
                    title = "Deep Dive",
                    posterUrl = TmdbImageUrl.getPosterUrl("/q6y0Go1tsGEsmtFryDOJo3dEmqu.jpg") ?: "",
                    releaseYear = 2023,
                    averageRating = 0f
                ),
                addedDate = "2023-12-15",
                isWatched = false
            )
        )
    }
    
    fun getFollowers(): List<com.komputerkit.moview.data.model.UserProfile> {
        return listOf(
            com.komputerkit.moview.data.model.UserProfile(
                id = 1,
                username = "MovieBuff99",
                avatarUrl = TmdbImageUrl.getProfileUrl("/hUh4ugq6UUTUC03pKshXdQqKcR.jpg") ?: "",
                bio = "Follows you"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 2,
                username = "SarahFilms",
                avatarUrl = TmdbImageUrl.getProfileUrl("/kU3B75TyRiCgE270EyZnHjfivoq.jpg") ?: "",
                bio = "Reviewer at Letterboxd"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 3,
                username = "ActionHero",
                avatarUrl = TmdbImageUrl.getProfileUrl("/d81K0RH8UX7tZj49tZaQhZ9ewH.jpg") ?: "",
                bio = "Follows you"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 4,
                username = "Cinephile2024",
                avatarUrl = TmdbImageUrl.getProfileUrl("/e8SEXyV7heKWX1GhNbF7SbPWjH.jpg") ?: "",
                bio = "Follows you"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 5,
                username = "DirectorCut",
                avatarUrl = TmdbImageUrl.getProfileUrl("/bOlYWhVuOiU6azC4Bw6zlXZ5QTC.jpg") ?: "",
                bio = "24 Mutual friends"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 6,
                username = "NoirFanatic",
                avatarUrl = TmdbImageUrl.getProfileUrl("/hUh4ugq6UUTUC03pKshXdQqKcR.jpg") ?: "",
                bio = "Follows you"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 7,
                username = "SciFiGuru",
                avatarUrl = TmdbImageUrl.getProfileUrl("/kU3B75TyRiCgE270EyZnHjfivoq.jpg") ?: "",
                bio = "Sci-fi enthusiast"
            )
        )
    }
    
    fun getFollowing(): List<com.komputerkit.moview.data.model.UserProfile> {
        return listOf(
            com.komputerkit.moview.data.model.UserProfile(
                id = 11,
                username = "Sarah Connor",
                avatarUrl = TmdbImageUrl.getProfileUrl("/d81K0RH8UX7tZj49tZaQhZ9ewH.jpg") ?: "",
                bio = "@sarahc • 42 reviews"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 12,
                username = "Marty McFly",
                avatarUrl = TmdbImageUrl.getProfileUrl("/e8SEXyV7heKWX1GhNbF7SbPWjH.jpg") ?: "",
                bio = "@timetraveler • 128 reviews"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 13,
                username = "Ellen Ripley",
                avatarUrl = TmdbImageUrl.getProfileUrl("/bOlYWhVuOiU6azC4Bw6zlXZ5QTC.jpg") ?: "",
                bio = "@nostromo_offi... • 89 reviews"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 14,
                username = "Thomas Anderson",
                avatarUrl = TmdbImageUrl.getProfileUrl("/hUh4ugq6UUTUC03pKshXdQqKcR.jpg") ?: "",
                bio = "@neo_one • 15 reviews"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 15,
                username = "Furiosa",
                avatarUrl = TmdbImageUrl.getProfileUrl("/kU3B75TyRiCgE270EyZnHjfivoq.jpg") ?: "",
                bio = "@imperator • 33 reviews"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 16,
                username = "Tony Stark",
                avatarUrl = TmdbImageUrl.getProfileUrl("/d81K0RH8UX7tZj49tZaQhZ9ewH.jpg") ?: "",
                bio = "@ironman • 1,024 reviews"
            ),
            com.komputerkit.moview.data.model.UserProfile(
                id = 17,
                username = "Rick Deckard",
                avatarUrl = TmdbImageUrl.getProfileUrl("/e8SEXyV7heKWX1GhNbF7SbPWjH.jpg") ?: "",
                bio = "@bladerunner • 0 reviews"
            )
        )
    }
    
    // Rating functions
    private fun buildRatingDistribution(distribution: Map<String, Int>?): List<Int> {
        val buckets = mutableListOf<Int>()
        for (n in 1..10) {
            val i = n * 0.5
            buckets.add(distribution?.get(bucketKey(i)) ?: 0)
        }
        return buckets
    }

    private fun bucketKey(value: Double): String {
        return if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
    }

    suspend fun saveRating(userId: Int, movieId: Int, rating: Float): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = com.komputerkit.moview.data.api.SaveRatingRequest(rating = rating)
            val response = apiService.saveRating(userId, movieId, request)
            response.success
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    suspend fun getRating(userId: Int, movieId: Int): com.komputerkit.moview.data.api.RatingResponse? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getRating(userId, movieId)
            if (response.success && response.data != null) {
                response.data
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    
    suspend fun deleteRating(userId: Int, movieId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.deleteRating(userId, movieId)
            response.success
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    suspend fun toggleLike(userId: Int, movieId: Int): Boolean? = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "toggleLike: userId=$userId, movieId=$movieId")
            val response = apiService.toggleLike(userId, movieId)
            android.util.Log.d("MovieRepository", "toggleLike response: success=${response.success}, data=${response.data}")
            if (response.success && response.data != null) {
                android.util.Log.d("MovieRepository", "toggleLike result: is_liked=${response.data.is_liked}")
                response.data.is_liked
            } else {
                android.util.Log.e("MovieRepository", "toggleLike failed: success=${response.success}")
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "toggleLike exception: ${e.message}", e)
            e.printStackTrace()
            null
        }
    }
    
    suspend fun checkLike(userId: Int, movieId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "checkLike: userId=$userId, movieId=$movieId")
            val response = apiService.checkLike(userId, movieId)
            android.util.Log.d("MovieRepository", "checkLike response: success=${response.success}, is_liked=${response.data?.is_liked}")
            response.success && response.data?.is_liked == true
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "checkLike exception: ${e.message}", e)
            e.printStackTrace()
            false
        }
    }
    
    suspend fun toggleWatchlist(userId: Int, movieId: Int): Boolean? = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "toggleWatchlist: userId=$userId, movieId=$movieId")
            val response = apiService.toggleWatchlist(userId, movieId)
            android.util.Log.d("MovieRepository", "toggleWatchlist response: success=${response.success}, data=${response.data}")
            if (response.success && response.data != null) {
                android.util.Log.d("MovieRepository", "toggleWatchlist result: is_in_watchlist=${response.data.is_in_watchlist}")
                response.data.is_in_watchlist
            } else {
                android.util.Log.e("MovieRepository", "toggleWatchlist failed: success=${response.success}")
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "toggleWatchlist exception: ${e.message}", e)
            e.printStackTrace()
            null
        }
    }
    
    suspend fun checkWatchlist(userId: Int, movieId: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "checkWatchlist: userId=$userId, movieId=$movieId")
            val response = apiService.checkWatchlist(userId, movieId)
            android.util.Log.d("MovieRepository", "checkWatchlist response: success=${response.success}, is_in_watchlist=${response.data?.is_in_watchlist}")
            response.success && response.data?.is_in_watchlist == true
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "checkWatchlist exception: ${e.message}", e)
            e.printStackTrace()
            false
        }
    }
    
    suspend fun saveReview(
        userId: Int,
        filmId: Int,
        reviewText: String,
        rating: Float,
        containsSpoilers: Boolean,
        watchedAt: String? = null,
        isRewatch: Boolean = false,
        diaryId: Int = 0
    ): SaveReviewResult = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("MovieRepository", "saveReview: userId=$userId, filmId=$filmId, rating=$rating, spoilers=$containsSpoilers, watchedAt=$watchedAt, isRewatch=$isRewatch, diaryId=$diaryId")
            val response = apiService.saveReview(userId, filmId, reviewText, rating, if (containsSpoilers) 1 else 0, watchedAt, if (isRewatch) 1 else 0, diaryId.takeIf { it > 0 })
            android.util.Log.d("MovieRepository", "saveReview response: success=${response.success}, reviewId=${response.review_id}, diaryId=${response.diary_id}")
            SaveReviewResult(
                success = response.success,
                diaryId = response.diary_id ?: 0,
                reviewId = response.review_id,
                message = response.message
            )
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "saveReview exception: ${e.message}", e)
            e.printStackTrace()
            SaveReviewResult(false, 0, null, e.message)
        }
    }

    suspend fun getNowShowingMovies(limit: Int = 10): List<TheatricalMovie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getNowShowing(limit = limit)
            if (response.success && response.data != null) {
                response.data.map { dto ->
                    TheatricalMovie(
                        id = dto.id,
                        title = dto.title,
                        programName = dto.program_name,
                        posterUrl = dto.poster,
                        releaseDate = dto.release_date,
                        isPreorder = dto.is_preorder,
                        hasSchedule = dto.has_schedule,
                        genre = dto.genre,
                        year = dto.year,
                        ageRating = dto.age_rating,
                        lsfRating = dto.lsf_rating
                    )
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getPreorderMovies(limit: Int = 0): List<TheatricalMovie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getPreorder(limit = limit)
            if (response.success && response.data != null) {
                response.data.map { dto ->
                    TheatricalMovie(
                        id = dto.id,
                        title = dto.title,
                        programName = dto.program_name,
                        posterUrl = dto.poster,
                        releaseDate = dto.release_date,
                        isPreorder = dto.is_preorder,
                        hasSchedule = dto.has_schedule,
                        genre = dto.genre,
                        year = dto.year,
                        ageRating = dto.age_rating,
                        lsfRating = dto.lsf_rating
                    )
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getUpcomingMovies(): List<TheatricalMovie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUpcoming()
            if (response.success && response.data != null) {
                response.data.map { dto ->
                    TheatricalMovie(
                        id = dto.id,
                        title = dto.title,
                        programName = dto.program_name,
                        posterUrl = dto.poster,
                        releaseDate = dto.release_date,
                        isPreorder = dto.is_preorder,
                        hasSchedule = dto.has_schedule,
                        genre = dto.genre,
                        year = dto.year,
                        ageRating = dto.age_rating,
                        lsfRating = dto.lsf_rating
                    )
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getComingSoonMovies(): List<TheatricalMovie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getComingSoon()
            if (response.success && response.data != null) {
                response.data.map { dto ->
                    TheatricalMovie(
                        id = dto.id,
                        title = dto.title,
                        programName = dto.program_name,
                        posterUrl = dto.poster,
                        releaseDate = dto.release_date,
                        isPreorder = dto.is_preorder,
                        hasSchedule = dto.has_schedule,
                        genre = dto.genre,
                        year = dto.year,
                        ageRating = dto.age_rating,
                        lsfRating = dto.lsf_rating,
                        releaseType = dto.release_type,
                        countryCode = dto.country_code,
                        countryName = dto.country_name
                    )
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getAcademyAwardMovies(): List<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getAcademyAwardNominees()
            if (response.success && response.data != null) {
                response.data.map { it.toMovie() }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getMovieReviews(movieId: Int): List<MovieReviewDto> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getMovieReviews(movieId)
            if (response.success) response.data else emptyList()
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getMovieWatchedUsers(
        movieId: Int,
        filter: String,
        viewerUserId: Int,
        limit: Int? = null,
        prioritizeReview: Boolean? = null
    ): List<MovieWatchedUserDto> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getMovieWatchedUsers(
                id = movieId,
                filter = filter,
                viewerUserId = viewerUserId.takeIf { it > 0 },
                limit = limit,
                prioritizeReview = prioritizeReview
            )
            if (response.success && response.data != null) response.data else emptyList()
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getMovieFriendsWantToWatch(
        movieId: Int,
        viewerUserId: Int,
        limit: Int = 10
    ): List<MovieSimpleUserDto> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getMovieFriendsWantToWatch(
                id = movieId,
                viewerUserId = viewerUserId.takeIf { it > 0 },
                limit = limit
            )
            if (response.success && response.data != null) response.data else emptyList()
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getCustomMedia(
        userId: Int,
        movieId: Int,
        type: String = "films",
        diariesId: Int? = null,
        favoriteId: Int? = null
    ): Map<String, com.komputerkit.moview.data.api.ChangeMediaResponseDto?> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getCustomMedia(userId, movieId, type, diariesId, favoriteId)
            if (response.success && response.data != null) response.data else emptyMap()
        } catch (e: Exception) {
            e.printStackTrace()
            emptyMap()
        }
    }

    suspend fun saveChangeMedia(
        userId: Int,
        filmId: Int,
        mediaId: Int,
        type: String = "films",
        diariesId: Int? = null,
        favoriteId: Int? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.setChangeMedia(
                userId,
                com.komputerkit.moview.data.api.ChangeMediaRequest(
                    film_id = filmId,
                    media_id = mediaId,
                    type = type,
                    diaries_id = diariesId,
                    favorite_id = favoriteId
                )
            )
            response.success
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    suspend fun batchCustomMedia(
        userId: Int,
        filmIds: List<Int>,
        type: String = "films"
    ): Map<Int, com.komputerkit.moview.data.api.DisplayMediaEntry> = withContext(Dispatchers.IO) {
        if (filmIds.isEmpty()) return@withContext emptyMap()
        try {
            val response = apiService.batchDisplayMedia(
                userId,
                com.komputerkit.moview.data.api.BatchDisplayMediaRequest(film_ids = filmIds, type = type)
            )
            if (response.success && response.data != null) {
                response.data.mapKeys { it.key.toInt() }
            } else emptyMap()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            emptyMap()
        }
    }

    suspend fun getDisplayMedia(
        movieId: Int,
        viewerUserId: Int? = null,
        type: String = "films",
        diariesId: Int? = null,
        favoriteId: Int? = null
    ): com.komputerkit.moview.data.api.DisplayMediaEntry? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getDisplayMedia(movieId, viewerUserId, type, diariesId, favoriteId)
            if (response.success) response.data else null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // ===================== PAGINATION (infinite scroll) =====================
    // Halaman dikirim sebagai param opsional; tanpa ?page= backend mengembalikan
    // seluruh data (mode lama). items kosong => VM menganggap sudah halaman akhir.

    suspend fun getFilmsByCategoryPaged(
        categoryType: String,
        categoryValue: String,
        page: Int
    ): PagedSlice<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getFilmsByCategory(
                categoryType, categoryValue, page = page, perPage = PAGE_SIZE
            )
            if (response.success && response.data != null) {
                PagedSlice(
                    items = response.data.map { it.toMovie() },
                    page = response.pagination?.current_page ?: page,
                    lastPage = response.pagination?.last_page ?: page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    suspend fun getUserFilmsPaged(userId: Int, page: Int): PagedSlice<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserFilms(userId, page = page, perPage = PAGE_SIZE)
            if (response.success && response.data != null) {
                val userReviews = getUserReviews(userId)
                PagedSlice(
                    items = response.data.map { filmDto ->
                        val review = userReviews.find { it.id == filmDto.id }
                        Movie(
                            id = filmDto.id,
                            title = filmDto.title,
                            releaseYear = filmDto.year,
                            posterUrl = filmDto.poster_path ?: "",
                            userRating = filmDto.rating ?: 0f,
                            averageRating = filmDto.average_rating ?: 0f,
                            genre = filmDto.genres.joinToString(", "),
                            genres = filmDto.genres,
                            countries = filmDto.countries,
                            languages = filmDto.languages,
                            themes = filmDto.themes,
                            activityAtRaw = filmDto.rated_at,
                            primaryReleaseDate = filmDto.primary_release_date,
                            description = "",
                            duration = filmDto.duration,
                            popularity = filmDto.watched_count,
                            productionCompanies = filmDto.production_houses.orEmpty(),
                            hasReview = review != null,
                            reviewId = review?.review_id ?: 0,
                            isLiked = filmDto.is_liked ?: false,
                            isInWatchlist = filmDto.is_in_watchlist ?: false
                        )
                    },
                    page = response.pagination?.current_page ?: page,
                    lastPage = response.pagination?.last_page ?: page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    suspend fun getUserDiaryPaged(userId: Int, page: Int): PagedSlice<com.komputerkit.moview.data.model.DiaryEntry> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserDiary(userId, page = page, perPage = PAGE_SIZE)
            if (response.success && response.data != null) {
                PagedSlice(
                    items = response.data.map { dto ->
                        val posterUrl = ServerConfig.resolveStorageUrl(dto.poster_path)
                        val movie = Movie(
                            id = dto.movie_id,
                            title = dto.title,
                            releaseYear = dto.year.toIntOrNull() ?: 0,
                            posterUrl = posterUrl,
                            userRating = dto.rating?.toFloat() ?: 0f,
                            averageRating = 0f,
                            genre = "",
                            description = dto.note ?: "",
                            hasReview = dto.type == "review",
                            reviewId = dto.review_id ?: 0
                        )
                        com.komputerkit.moview.data.model.DiaryEntry(
                            id = dto.diary_id,
                            movie = movie,
                            watchedDate = dto.watched_at,
                            dateLabel = formatDiaryDate(dto.watched_at),
                            monthYear = formatMonthYear(dto.watched_at),
                            rating = dto.rating ?: 0f,
                            hasReview = dto.type == "review",
                            isLiked = dto.is_liked,
                            isRewatched = dto.is_rewatched,
                            reviewId = dto.review_id
                        )
                    },
                    page = response.pagination?.current_page ?: page,
                    lastPage = response.pagination?.last_page ?: page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("MovieRepository", "Error getting diary page: ${e.message}", e)
            PagedSlice(emptyList(), page, page)
        }
    }

    suspend fun getUserWatchlistPaged(userId: Int, page: Int): PagedSlice<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserWatchlist(userId, page = page, perPage = PAGE_SIZE)
            if (response.success && response.data != null) {
                PagedSlice(
                    items = response.data.map { filmDto ->
                        Movie(
                            id = filmDto.id,
                            title = filmDto.title,
                            releaseYear = filmDto.year,
                            posterUrl = filmDto.poster_path ?: "",
                            averageRating = filmDto.average_rating ?: 0f,
                            genre = filmDto.genres.joinToString(", "),
                            genres = filmDto.genres,
                            countries = filmDto.countries,
                            languages = filmDto.languages,
                            themes = filmDto.themes,
                            activityAtRaw = filmDto.added_at,
                            primaryReleaseDate = filmDto.primary_release_date,
                            description = "",
                            duration = filmDto.duration,
                            popularity = filmDto.watched_count,
                            productionCompanies = filmDto.production_houses.orEmpty(),
                            hasReview = false,
                            reviewId = 0,
                            userRating = filmDto.rating ?: 0f
                        )
                    },
                    page = response.pagination?.current_page ?: page,
                    lastPage = response.pagination?.last_page ?: page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    /**
     * Reviews this user liked (other people's, any film) — the profile's
     * "Liked → Reviews" tab. Rows are mapped exactly like the My Reviews screen
     * so the same row component can render them.
     */
    suspend fun getLikedReviewsPaged(userId: Int, page: Int): PagedSlice<Review> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserLikedReviews(userId, page = page, perPage = PAGE_SIZE)
            if (response.success && response.data != null) {
                val items = response.data.map { dto ->
                    val movie = Movie(
                        id = dto.id,
                        title = dto.title,
                        posterUrl = ServerConfig.resolveStorageUrl(dto.poster_path),
                        averageRating = dto.rating ?: 0f,
                        genre = "",
                        releaseYear = dto.year.toIntOrNull() ?: 0,
                        description = "",
                        backdropUrl = dto.backdrop_path?.takeIf { it.isNotBlank() }
                            ?.let { ServerConfig.resolveStorageUrl(it) }
                    )

                    Review(
                        id = dto.review_id,
                        movie = movie,
                        rating = dto.rating ?: 0f,
                        reviewText = dto.content,
                        reviewDate = dto.watched_at ?: dto.created_at,
                        dateLabel = "",
                        // The liked review belongs to its author, not the viewer.
                        userId = dto.user_id,
                        userName = dto.display_name ?: dto.username.orEmpty(),
                        userAvatar = dto.profile_photo.orEmpty(),
                        authorIsOfficial = dto.is_official,
                        movieId = dto.id,
                        isLiked = dto.is_liked,
                        isRewatch = dto.is_rewatched,
                        isSpoiler = dto.is_spoiler,
                        diaryId = dto.diary_id
                    )
                }
                PagedSlice(
                    items = items,
                    page = response.pagination?.current_page ?: page,
                    lastPage = response.pagination?.last_page ?: page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    /**
     * Public lists this user liked — the profile's "Liked → Lists" tab.
     * Same row shape as the film's Lists screen, so the same row component is
     * reused.
     */
    suspend fun getLikedListsPaged(userId: Int, page: Int): PagedSlice<FilmList> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserLikedLists(userId, page = page, perPage = PAGE_SIZE)
            if (response.success && response.data != null) {
                PagedSlice(
                    items = response.data.map { it.toModel() },
                    page = response.pagination?.current_page ?: page,
                    lastPage = response.pagination?.last_page ?: page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    suspend fun getUserLikesPaged(userId: Int, page: Int): PagedSlice<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUserLikes(userId, page = page, perPage = PAGE_SIZE)
            if (response.success && response.data != null) {
                val userReviews = getUserReviews(userId)
                PagedSlice(
                    items = response.data.map { filmDto ->
                        val posterUrl = ServerConfig.resolveStorageUrl(filmDto.poster_path)
                        val review = userReviews.find { it.id == filmDto.id }
                        Movie(
                            id = filmDto.id,
                            title = filmDto.title,
                            releaseYear = filmDto.year,
                            posterUrl = posterUrl,
                            averageRating = filmDto.average_rating ?: 0f,
                            genre = filmDto.genres.joinToString(", "),
                            genres = filmDto.genres,
                            countries = filmDto.countries,
                            languages = filmDto.languages,
                            themes = filmDto.themes,
                            activityAtRaw = filmDto.liked_at,
                            primaryReleaseDate = filmDto.primary_release_date,
                            description = "",
                            duration = filmDto.duration,
                            popularity = filmDto.watched_count,
                            productionCompanies = filmDto.production_houses.orEmpty(),
                            hasReview = review != null,
                            reviewId = review?.review_id ?: 0,
                            userRating = filmDto.rating ?: 0f,
                            isLiked = true
                        )
                    },
                    page = response.pagination?.current_page ?: page,
                    lastPage = response.pagination?.last_page ?: page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    suspend fun getAllFriendsActivityPaged(userId: Int, page: Int): PagedSlice<FriendActivity> = withContext(Dispatchers.IO) {
        var lastException: Exception? = null
        repeat(3) { attempt ->
            try {
                val response = apiService.getAllFriendsActivity(userId, page = page, perPage = PAGE_SIZE)
                if (response.success && response.data != null) {
                    return@withContext PagedSlice(
                        items = response.data.map { dto ->
                            FriendActivity(
                                id = dto.id,
                                activityType = dto.activity_type,
                                user = User(
                                    id = dto.user.id,
                                    username = dto.user.username,
                                    profilePhotoUrl = dto.user.profile_photo ?: ""
                                ),
                                movie = Movie(
                                    id = dto.movie.id,
                                    title = dto.movie.title,
                                    posterUrl = dto.movie.poster_path,
                                    averageRating = null,
                                    genre = null,
                                    releaseYear = dto.movie.year,
                                    description = null
                                ),
                                rating = dto.rating,
                                likeCount = dto.like_count,
                                isRewatch = dto.is_rewatched,
                                hasReview = dto.has_review,
                                reviewId = dto.review_id,
                                diaryId = dto.diary_id,
                                reviewText = "",
                                timestamp = dto.timestamp
                            )
                        },
                        page = response.pagination?.current_page ?: page,
                        lastPage = response.pagination?.last_page ?: page
                    )
                }
                return@withContext PagedSlice(emptyList(), page, page)
            } catch (e: java.io.EOFException) {
                android.util.Log.w("MovieRepository", "EOFException on getAllFriendsActivityPaged attempt ${attempt + 1}, retrying...", e)
                lastException = e
                if (attempt < 2) kotlinx.coroutines.delay(300L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("MovieRepository", "Error fetching friends activity page", e)
                return@withContext PagedSlice(emptyList(), page, page)
            }
        }
        android.util.Log.e("MovieRepository", "getAllFriendsActivityPaged failed after 3 attempts", lastException)
        PagedSlice(emptyList(), page, page)
    }

    suspend fun getMovieReviewsPaged(
        movieId: Int,
        page: Int,
        sort: String? = null,
        /** Exact star value (0.5 - 5.0); null = no exact filter. */
        rating: Float? = null,
        /** Inclusive range bounds (0.5 - 5.0). */
        ratingMin: Float? = null,
        ratingMax: Float? = null,
        /** all | friends | own | liked - the review source tab. */
        filter: String? = null,
        viewerUserId: Int? = null
    ): PagedSlice<MovieReviewDto> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getMovieReviews(
                movieId,
                page = page,
                perPage = PAGE_SIZE,
                sort = sort,
                rating = rating,
                ratingMin = ratingMin,
                ratingMax = ratingMax,
                filter = filter,
                viewerUserId = viewerUserId
            )
            PagedSlice(
                items = if (response.success) response.data else emptyList(),
                page = response.pagination.current_page,
                lastPage = response.pagination.last_page
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    /** "Popular This Week" grid (See All), paged. */
    suspend fun getPopularMoviesThisWeekPaged(page: Int): PagedSlice<Movie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getPopularThisWeekPaged(page = page, perPage = PAGE_SIZE)
            if (response.success) {
                PagedSlice(
                    items = response.data.map { it.toMovie() },
                    page = response.pagination.current_page,
                    lastPage = response.pagination.last_page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    suspend fun getNowShowingPaged(page: Int): PagedSlice<TheatricalMovie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getNowShowingPaged(page = page, perPage = PAGE_SIZE)
            if (response.success) {
                PagedSlice(
                    items = response.data.map { it.toTheatricalMovie() },
                    page = response.pagination.current_page,
                    lastPage = response.pagination.last_page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    suspend fun getUpcomingPaged(page: Int): PagedSlice<TheatricalMovie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getUpcomingPaged(page = page, perPage = PAGE_SIZE)
            if (response.success) {
                PagedSlice(
                    items = response.data.map { it.toTheatricalMovie() },
                    page = response.pagination.current_page,
                    lastPage = response.pagination.last_page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    suspend fun getComingSoonPaged(page: Int): PagedSlice<TheatricalMovie> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getComingSoonPaged(page = page, perPage = PAGE_SIZE)
            if (response.success) {
                PagedSlice(
                    items = response.data.map { it.toTheatricalMovie() },
                    page = response.pagination.current_page,
                    lastPage = response.pagination.last_page
                )
            } else {
                PagedSlice(emptyList(), page, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            PagedSlice(emptyList(), page, page)
        }
    }

    private fun com.komputerkit.moview.data.api.TheatricalMovieDto.toTheatricalMovie(): TheatricalMovie =
        TheatricalMovie(
            id = id,
            title = title,
            programName = program_name,
            posterUrl = poster,
            releaseDate = release_date,
            isPreorder = is_preorder,
            hasSchedule = has_schedule,
            genre = genre,
            year = year,
            ageRating = age_rating,
            lsfRating = lsf_rating,
            releaseType = release_type,
            countryCode = country_code,
            countryName = country_name
        )
}

data class PagedSlice<T>(
    val items: List<T>,
    val page: Int,
    val lastPage: Int
)
