package com.komputerkit.moview.ui.auth

import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.komputerkit.moview.R
import com.komputerkit.moview.data.api.HeroCreditDto
import com.komputerkit.moview.data.repository.AuthRepository
import com.komputerkit.moview.util.ServerConfig

/**
 * Shared hero (backdrop + "Scene from ..." caption) loader for the auth
 * screens other than Login.
 *
 * Each screen's backdrop is bundled in the APK (drawable-nodpi) exactly like
 * Login's Wildwood: it paints on the very first frame, so there is no dark
 * flash and no network wait. The image is the database backdrop of that
 * screen's backdrop id (TMDB w1280 for the TMDB ones).
 *
 * The backend (auth-hero-credits) is still consulted afterwards so the credit
 * follows the DB film row, and Glide caches that HD image on disk+memory
 * (DiskCacheStrategy.ALL) for later visits.
 */
internal object AuthHero {

    /** Backend page keys (must match auth-hero-credits payload keys). */
    const val PAGE_REGISTER = "register"
    const val PAGE_FORGOT = "forgot"
    const val PAGE_OTP = "otp"

    /**
     * Applies this screen's bundled backdrop + caption immediately, then
     * refreshes them from the backend. Call from the fragment's lifecycleScope
     * so the result is dropped when the view is gone.
     */
    suspend fun load(hero: ImageView, caption: TextView, page: String) {
        val bundled = bundledBackdrop(page) ?: return

        // Instant first frame — same behaviour as Login's Wildwood.
        hero.setImageResource(bundled)
        caption.text = bundledCaption(page)

        val credits = AuthRepository().authHeroCredits().getOrNull() ?: return
        val film = when (page) {
            PAGE_REGISTER -> credits.register
            PAGE_FORGOT -> credits.forgot
            PAGE_OTP -> credits.otp
            else -> null
        } ?: return

        captionText(film)?.let { caption.text = it }

        val url = film.backdrop_url?.takeIf { it.isNotBlank() } ?: return
        Glide.with(hero)
            .load(ServerConfig.fixUrl(url))
            .placeholder(bundled)
            .error(bundled)
            .diskCacheStrategy(DiskCacheStrategy.ALL)
            .centerCrop()
            .transition(DrawableTransitionOptions.withCrossFade(200))
            .into(hero)
    }

    @DrawableRes
    private fun bundledBackdrop(page: String): Int? = when (page) {
        PAGE_REGISTER -> R.drawable.auth_backdrop_register
        PAGE_FORGOT -> R.drawable.auth_backdrop_forgot
        PAGE_OTP -> R.drawable.auth_backdrop_otp
        else -> null
    }

    /** Caption for the bundled artwork, replaced by the DB credit when loaded. */
    private fun bundledCaption(page: String): String = when (page) {
        PAGE_REGISTER -> "Scene from Parasite (2019)"
        PAGE_FORGOT -> "Scene from Kiki's Delivery Service (1989)"
        PAGE_OTP -> "Scene from The Grand Budapest Hotel (2014)"
        else -> ""
    }

    /** "Scene from Title (Year)", or null when the DB row has no title. */
    private fun captionText(film: HeroCreditDto): String? {
        val title = film.title?.trim().orEmpty()
        if (title.isEmpty()) return null
        val year = film.year
        return if (year != null && year > 0) {
            "Scene from $title ($year)"
        } else {
            "Scene from $title"
        }
    }
}
