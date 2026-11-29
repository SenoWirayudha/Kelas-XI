package com.komputerkit.moview.ui.profile

/**
 * Single rule for the profile backdrop, shared by the profile page, the Edit
 * Profile header and its draft/save preview:
 *
 *  1. a custom backdrop wins ONLY while the film it was chosen for still sits
 *     at favorite #1 (the custom image is bound to that film);
 *  2. otherwise use the default backdrop of favorite #1 in the given order.
 *
 * `customBackdropUrl` is the ONLY thing stored in `user_profiles.backdrop_path`
 * (null when the user has no custom backdrop), so reordering favorites changes
 * the backdrop whenever the owner of the custom image leaves position 1.
 */
object ProfileBackdropResolver {

    /**
     * @param customBackdropUrl stored/picked custom image, null when none.
     * @param customFilmId film that was at favorite #1 when the custom image was
     *   chosen. The custom image only applies while that film is still #1.
     * @param favoriteSlots favorites in the current (draft) order.
     */
    fun resolve(
        customBackdropUrl: String?,
        customFilmId: Int?,
        favoriteSlots: List<FavoriteSlot>
    ): String? {
        val top1Id = favoriteSlots.firstOrNull { it.movie != null }?.movie?.id
        val custom = customBackdropUrl?.takeIf { it.isNotBlank() }

        val customStillApplies = custom != null &&
            customFilmId != null &&
            top1Id != null &&
            customFilmId == top1Id

        return if (customStillApplies) custom else favoriteDefault(favoriteSlots)
    }

    /** Default backdrop of favorite #1 in the given order. */
    fun favoriteDefault(favoriteSlots: List<FavoriteSlot>): String? =
        favoriteSlots
            .firstOrNull { it.movie != null }
            ?.movie?.backdropUrl
            ?.takeIf { it.isNotBlank() }
}
