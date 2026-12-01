package com.komputerkit.moview.ui.auth

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.komputerkit.moview.util.showSnackbar
import com.komputerkit.moview.util.showSnackbarWithAction
import com.komputerkit.moview.util.SnackbarType
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.FragmentForgotPasswordBinding
import com.komputerkit.moview.data.repository.AuthRepository
import com.komputerkit.moview.util.ErrorMessage
import com.komputerkit.moview.util.ServerConfig
import com.komputerkit.moview.util.TurnstileWebView
import com.komputerkit.moview.util.loadBackdrop
import com.komputerkit.moview.util.WindowInsetsHelper
import kotlinx.coroutines.launch

class ForgotPasswordFragment : Fragment() {

    private var _binding: FragmentForgotPasswordBinding? = null
    private val binding get() = _binding!!

    private val authRepository = AuthRepository()

    private var turnstile: TurnstileWebView? = null
    private var turnstileToken = ""
    private var isLoading = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentForgotPasswordBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Hero image: backdrop id 504 of film id 63, same treatment as Login/Register
        binding.ivHero.loadBackdrop(
            ServerConfig.resolveStorageUrl("movies/63/backdrop/wNV04rwch6nbB4u0lv11qAVSIGTaYZp9rCpjUJnL.webp")
        )

        // Keep the bottom of the page above the navigation bar.
        // The hero itself bleeds behind the status bar (no top padding).
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bars.bottom)
            // Keep the back button clear of the status bar overlaying the hero.
            val lp = binding.btnBackContainer.layoutParams as ConstraintLayout.LayoutParams
            lp.topMargin = bars.top + (8 * resources.displayMetrics.density).toInt()
            binding.btnBackContainer.layoutParams = lp
            insets
        }
        applyImmersiveStatusBar(true)

        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnSend.setOnClickListener {
            performForgotPassword()
        }

        binding.btnBackToLogin.setOnClickListener {
            findNavController().navigateUp()
        }

        // CAPTCHA widget (hidden when the backend has no site key configured).
        turnstile = TurnstileWebView(
            binding.webTurnstile,
            onTokenChanged = { token ->
                turnstileToken = token
                updateSubmitEnabled()
            },
            onReadyChanged = { updateSubmitEnabled() },
            onError = { code ->
                // Show the real error code so the cause is visible (e.g. 110200).
                showSnackbarWithAction(
                    "Verifikasi gagal (kode: $code)",
                    "Coba lagi",
                    SnackbarType.ERROR
                ) { turnstile?.reset() }
            }
        )
        updateSubmitEnabled()

        loadHeroCredit()
        adjustHeroGuideline()
    }

    /** Backdrop is ~38% of the screen on common phones (360x800dp); shorter
     *  screens shrink ONLY the backdrop down to a 25% floor. */
    private fun adjustHeroGuideline() {
        val heightDp = resources.displayMetrics.heightPixels / resources.displayMetrics.density
        val percent = (0.25f + (heightDp - 640f) * 0.13f / 160f).coerceIn(0.25f, 0.38f)
        val lp = binding.guidelineHero.layoutParams as ConstraintLayout.LayoutParams
        lp.guidePercent = percent
        binding.guidelineHero.layoutParams = lp
    }

    /** "Scene from [Title] ([Year])" in the hero's bottom-left corner. */
    private fun loadHeroCredit() {
        viewLifecycleOwner.lifecycleScope.launch {
            authRepository.authHeroCredits().onSuccess { credits ->
                val credit = credits.forgot ?: return@onSuccess
                if (credit.title != null && credit.year != null) {
                    binding.tvHeroCredit.text = "Scene from ${credit.title} (${credit.year})"
                    binding.tvHeroCredit.visibility = View.VISIBLE
                }
            }
        }
    }

    // Edge-to-edge pattern shared with Login/SignUp: applied on onResume and
    // restored on onPause so transitions between auth pages never clobber
    // each other's status bar state.
    private fun applyImmersiveStatusBar(immersive: Boolean) {
        WindowInsetsHelper.applyImmersiveWindow(
            requireActivity(),
            immersive = immersive,
            darkStatusBarIcons = true,
            includeNavigationBar = true
        )
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveStatusBar(true)
    }

    override fun onPause() {
        applyImmersiveStatusBar(false)
        super.onPause()
    }

    private fun performForgotPassword() {
        val email = binding.etEmail.text.toString().trim()

        // Validate inputs — errors surface via Snackbar (no inline error icons)
        when {
            email.isEmpty() -> {
                showSnackbar("Email wajib diisi", SnackbarType.ERROR)
                return
            }
            !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches() -> {
                showSnackbar("Masukkan email yang valid", SnackbarType.ERROR)
                return
            }
        }

        if (turnstile?.hasSiteKey == true && turnstileToken.isBlank()) {
            showSnackbar("Selesaikan verifikasi keamanan dulu", SnackbarType.ERROR)
            return
        }

        showLoading(true)

        lifecycleScope.launch {
            val result = authRepository.forgotPassword(
                email,
                turnstileToken.takeIf { it.isNotBlank() }
            )

            // A Turnstile token is single-use: always drop it after a submit.
            turnstile?.reset()

            result.onSuccess {
                showLoading(false)
                showConfirmation()
            }.onFailure { error ->
                showLoading(false)
                ErrorMessage.fromApi(error, "Gagal mengirim link reset. Coba lagi.")?.let { message ->
                    showSnackbar(message, SnackbarType.ERROR)
                }
            }
        }
    }

    private fun showLoading(isLoading: Boolean) {
        this.isLoading = isLoading
        if (isLoading) {
            binding.btnSend.text = ""
            binding.progressBar.visibility = View.VISIBLE
            binding.tvSendStatus.visibility = View.VISIBLE
            binding.btnSend.isEnabled = false
        } else {
            binding.btnSend.text = "Kirim Link Reset"
            binding.progressBar.visibility = View.GONE
            binding.tvSendStatus.visibility = View.GONE
            updateSubmitEnabled()
        }
    }

    /** Submit stays disabled until the CAPTCHA (when enabled) has a token. */
    private fun updateSubmitEnabled() {
        val captchaReady = turnstile?.hasSiteKey != true || turnstileToken.isNotBlank()
        binding.btnSend.isEnabled = !isLoading && captchaReady
    }

    /**
     * Deliberately generic (the backend never reveals whether the email is
     * registered) to avoid user enumeration.
     */
    private fun showConfirmation() {
        binding.cardIcon.visibility = View.GONE
        binding.tvTitle.visibility = View.GONE
        binding.tvSubtitle.visibility = View.GONE
        binding.cardEmail.visibility = View.GONE
        binding.btnSend.visibility = View.GONE
        binding.webTurnstile.visibility = View.GONE
        binding.layoutConfirmation.visibility = View.VISIBLE
    }

    override fun onDestroyView() {
        turnstile?.destroy()
        turnstile = null
        super.onDestroyView()
        _binding = null
    }
}
