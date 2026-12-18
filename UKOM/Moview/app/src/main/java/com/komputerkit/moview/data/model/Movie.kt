package com.komputerkit.moview.data.model

import com.komputerkit.moview.data.api.CrewJobDto
import com.komputerkit.moview.data.api.StreamingServiceDto
import com.komputerkit.moview.data.api.TheatricalServiceDto

data class Movie(
    val id: Int,
    val title: String?,
    val posterUrl: String?,
    val averageRating: Float?,
    val genre: String?,
    val genres: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val releaseYear: Int?,
    val releasedAtRaw: String? = null,
    val activityAtRaw: String? = null,
    val primaryReleaseDate: String? = null,
    val popularity: Int? = null,
    val description: String?,
    val backdropUrl: String? = null,
    val trailerUrl: String? = null,
    val director: String? = null,
    val directorId: Int? = null,
    /** Every director of the film, in API order (shown comma-separated). */
    val directorNames: List<String> = emptyList(),
    /** Person ids matching [directorNames], used for per-name navigation. */
    val directorIds: List<Int> = emptyList(),
    val duration: String? = null,
    val pgRating: String? = null,
    val lsfRating: String? = null,
    val watchedCount: String? = null,
    val reviewCount: String? = null,
    val ratingDistribution: List<Int> = List(10) { 0 },  // 10 buckets: 0.5, 1.0, ..., 5.0
    val cast: List<CastMember> = emptyList(),
    val similarMovies: List<Movie> = emptyList(),
    val hasReview: Boolean = false,
    val reviewId: Int = 0,
    val userRating: Float = 0f,  // User's personal rating (0-5 in 0.5 steps)
    val isLiked: Boolean = false,  // Whether user has liked this movie
    val isInWatchlist: Boolean = false,  // Whether movie is in user's watchlist
    val streamingServices: List<StreamingServiceDto> = emptyList(),
    val theatricalServices: List<TheatricalServiceDto> = emptyList(),
    val crew: List<CrewJobDto> = emptyList(),
    val originalLanguage: String? = null,
    val originalTitle: String? = null,
    val themes: List<String> = emptyList(),
    val spokenLanguages: List<String> = emptyList(),
    val productionCountries: List<String> = emptyList(),
    val productionCompanies: List<String> = emptyList(),
    val releaseStatus: String? = null,  // "released" / "coming_soon"
    val movieReleases: List<MovieRelease> = emptyList(),
    val relatedMovies: List<Movie> = emptyList(),
    val favoriteId: Int? = null,
    val friendCount: Int = 0
)

data class CastMember(
    val id: Int,
    val name: String,
    val character: String,
    val photoUrl: String
)
