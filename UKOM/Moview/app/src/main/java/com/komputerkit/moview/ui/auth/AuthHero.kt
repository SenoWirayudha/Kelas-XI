package com.komputerkit.moview.ui.auth

import android.content.Context
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.komputerkit.moview.R
import com.komputerkit.moview.data.api.HeroCreditDto
import com.komputerkit.moview.data.repository.AuthRepository
import com.komputerkit.moview.util.ServerConfig

/**
 * Shared hero (backdrop + "Scene from ..." caption) loader for the auth
 * screens.
 *
 * Each screen's backdrop is bundled in the APK (drawable-nodpi) so it paints
 * on the very first frame, with no dark flash and no network wait. The final
 * image swaps in WITHOUT a crossfade so the ImageView is never animated or
 * re-measured while the keyboard/window is still settling on cold start.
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

        // Keep the crop mode fixed before any drawable is set.
        hero.scaleType = ImageView.ScaleType.CENTER_CROP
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
            .diskCacheStrategy(DiskCacheStrategy.ALL)
            .centerCrop()
            // No crossfade: the swap is instant so the header never scales
            // between the bundled bitmap and the downloaded one.
            .dontAnimate()
            .into(hero)
    }

    /**
     * Warms Glide's cache for every auth backdrop at app start. Called from
     * MainActivity.onCreate so the first auth screen already has the image
     * ready during a cold start.
     */
    fun preload(context: Context) {
        val appContext = context.applicationContext
        bundledBackdrops().forEach { resId ->
            Glide.with(appContext)
                .load(resId)
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .preload()
        }
    }

    private fun bundledBackdrops(): List<Int> = listOf(
        R.drawable.auth_backdrop_wildwood,
        R.drawable.auth_backdrop_register,
        R.drawable.auth_backdrop_forgot,
        R.drawable.auth_backdrop_otp
    )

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
