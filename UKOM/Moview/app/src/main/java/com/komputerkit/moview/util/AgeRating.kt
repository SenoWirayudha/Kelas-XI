package com.komputerkit.moview.util

/**
 * Age classification shown across the app.
 *
 * Priority: LSF (Indonesian) classification first, then the existing
 * international age rating. When neither is filled the film has no badge.
 */
object AgeRating {

    /** International values that mean "not classified" and never render. */
    private val UNRATED = setOf("nr", "not rated")

    fun display(lsfRating: String?, ageRating: String?): String? {
        val lsf = lsfRating?.trim().orEmpty()
        if (lsf.isNotEmpty()) return lsf

        val age = ageRating?.trim().orEmpty()
        if (age.isEmpty() || UNRATED.contains(age.lowercase())) return null

        return age
    }

    /**
     * The ID check at the door only applies to Indonesian LSF 21+, never to
     * an international rating.
     */
    fun isLsf21Plus(lsfRating: String?): Boolean = lsfRating?.trim() == "21+"
}
