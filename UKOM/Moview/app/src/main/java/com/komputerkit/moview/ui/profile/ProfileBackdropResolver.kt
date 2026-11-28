package com.komputerkit.moview.ui.profile

/**
 * Single rule for the profile backdrop, shared by the Edit Profile header and
 * its draft/save preview:
 *
 *  1. a custom backdrop (saved, or picked in the current draft) wins;
 *  2. otherwise use the default backdrop of favorite #1 in the draft order.
 *
 * Keeping this in one place prevents the header from re-deriving the default
 * after the custom value was dropped or loaded out of order.
 */
object ProfileBackdropResolver {

    fun resolve(customBackdropUrl: String?, favoriteSlots: List<FavoriteSlot>): String? {
        customBackdropUrl?.takeIf { it.isNotBlank() }?.let { return it }

        return favoriteSlots
            .firstOrNull { it.movie != null }
            ?.movie?.backdropUrl
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * Legacy-safe custom detection for data saved before `backdrop_is_custom`
     * existed: a stored image that is not the default of favorite #1 can only
     * be a custom choice. Returns the custom URL or null.
     */
    fun detectCustom(
        savedBackdropUrl: String?,
        favoriteSlots: List<FavoriteSlot>,
        isCustomFlag: Boolean
    ): String? {
        val saved = savedBackdropUrl?.takeIf { it.isNotBlank() } ?: return null
        if (isCustomFlag) return saved

        val favoriteDefault = favoriteSlots
            .firstOrNull { it.movie != null }
            ?.movie?.backdropUrl
            ?.takeIf { it.isNotBlank() }

        return if (saved != favoriteDefault) saved else null
    }
}
