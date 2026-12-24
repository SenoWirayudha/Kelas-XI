package com.komputerkit.moview.util

/**
 * Cinema screens show "Nama_program: Judul_film" when the film belongs to a program.
 * Social surfaces (review, diary, list, profile, search) keep the plain movie title,
 * so the DB title is never changed — the program name comes from the API.
 */
object CinemaTitle {
    fun format(title: String?, programName: String?): String {
        val movieTitle = title?.trim().orEmpty()
        val program = programName?.trim().orEmpty()
        return if (program.isEmpty()) movieTitle else "$program: $movieTitle"
    }
}
