package com.komputerkit.moview.data.model

import com.komputerkit.moview.data.api.FilmListDto
import com.komputerkit.moview.data.api.FilmListItemDto
import com.komputerkit.moview.util.ServerConfig

/**
 * Shared DTO → model mapping for film lists.
 *
 * Lives here (instead of inside one ViewModel) so every screen that shows the
 * list row builds it the same way: the film's Lists screen, the profile's
 * "Liked → Lists" tab, and the other list surfaces.
 */
fun FilmListDto.toModel() = FilmList(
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
    isPinned = is_pinned,
    items = items.orEmpty().map { it.toModel() }
)

fun FilmListItemDto.toModel() = FilmListItem(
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
