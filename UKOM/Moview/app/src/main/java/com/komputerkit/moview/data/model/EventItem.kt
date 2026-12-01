package com.komputerkit.moview.data.model

/** Event card on the Bioskop tab. */
data class EventItem(
    val id: Int,
    val title: String,
    val description: String?,
    val bannerUrl: String?,
    val startDate: String,
    val endDate: String,
    val cinemaName: String?,
    val startPrice: Double?,
    val saleStartsAt: String? = null,
    /** Server-computed (WIB): false while the sale window has not opened yet. */
    val salesOpen: Boolean = true,
    /** Server-computed (WIB): the festival is over (label "Selesai"). */
    val isFinished: Boolean = false
)

data class EventFilm(
    val title: String,
    val synopsis: String?,
    val posterUrl: String?,
    /** Length in minutes (shown as "158m" on the session line). */
    val durationMinutes: Int = 0,
    /** Film age rating ("R", "13+"); fallback when the session has none. */
    val ageRating: String? = null
)

data class EventSession(
    val id: Int,
    val startsAt: String,
    val sessionTitle: String?,
    val posterUrl: String?,
    val totalDurationMinutes: Int,
    val ageRating: String?,
    val isSurprise: Boolean = false,
    val films: List<EventFilm>,
    val minPrice: Double?,
    val maxPrice: Double?,
    val soldOut: Boolean,
    val status: String = "tersedia",
    /** Studio name shown next to the show time on the session card. */
    val studioName: String? = null,
    /** Studio type ("Regular", "Premiere", …) for the order summary. */
    val studioType: String? = null,
    /** Cinema city/name shown with the pin on the session card. */
    val location: String? = null
)

data class EventDetail(
    val id: Int,
    val title: String,
    val description: String?,
    val bannerUrl: String?,
    val startDate: String,
    val endDate: String,
    val cinemaName: String?,
    /** Street address of the venue, shown under its name in the header. */
    val cinemaAddress: String? = null,
    val saleStartsAt: String?,
    /** Server-computed (WIB): false while the sale window has not opened yet. */
    val salesOpen: Boolean = true,
    /** Dates (YYYY-MM-DD) that actually have a session; used for the default tab. */
    val availableDates: List<String> = emptyList(),
    /** Server-computed (WIB): the festival is over (label "Selesai"). */
    val isFinished: Boolean = false,
    val sessions: List<EventSession> = emptyList()
)
