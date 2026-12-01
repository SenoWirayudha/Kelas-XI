package com.komputerkit.moview.ui.auth

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.komputerkit.moview.util.showSnackbar
import com.komputerkit.moview.util.showSnackbarWithAction
import com.komputerkit.moview.util.SnackbarType
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.FragmentLoginBinding
import com.komputerkit.moview.data.repository.AuthRepository
import com.komputerkit.moview.util.AuthSession
import com.komputerkit.moview.util.ErrorMessage
import com.komputerkit.moview.util.ServerConfig
import com.komputerkit.moview.util.TurnstileWebView
import com.komputerkit.moview.util.hideImeAndThen
import com.komputerkit.moview.util.loadBackdrop
import com.komputerkit.moview.util.WindowInsetsHelper
import kotlinx.coroutines.launch

class LoginFragment : Fragment() {

    private var _binding: FragmentLoginBinding? = null
    private val binding get() = _binding!!

    private var isPasswordVisible = false
    private val authRepository = AuthRepository()

    private var turnstile: TurnstileWebView? = null
    private var turnstileToken = ""
    private var isLoading = false

    private lateinit var googleSignInClient: GoogleSignInClient

    private val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val account = task.getResult(ApiException::class.java)
                val email = account.email ?: ""
                val displayName = account.displayName ?: account.givenName ?: "User"
                val googleId = account.id ?: ""

                if (email.isBlank() || googleId.isBlank()) {
                    showGoogleLoading(false)
                    showSnackbar("Gagal mendapatkan data akun Google", SnackbarType.ERROR)
                    return@registerForActivityResult
                }

                sendGoogleLoginToBackend(email, displayName, googleId)
            } catch (e: ApiException) {
                showGoogleLoading(false)
                Log.e("LoginFragment", "Google sign in failed: ${e.statusCode}", e)
                val msg = when (e.statusCode) {
                    10 -> "Konfigurasi Google Sign-In belum lengkap (code 10)"
                    12501 -> "Login dibatalkan"
                    else -> "Google Sign-In gagal (code ${e.statusCode})"
                }
                showSnackbar(msg, SnackbarType.ERROR)
            }
        } else {
            showGoogleLoading(false)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLoginBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Hero image: backdrop id 490 of film id 100 (bright & vivid, no dark overlay)
        binding.ivHero.loadBackdrop(
            ServerConfig.resolveStorageUrl("movies/100/backdrop/8oNbq20Y52DRycx5JyAei9VA9YyifDiQX4DRXLxx.webp")
        )
        loadHeroCredit()
        adjustHeroGuideline()

        // Keep the bottom of the page above the navigation bar so the link is reachable.
        // The hero itself bleeds behind the status bar (no top padding).
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bottom)
            insets
        }
        applyImmersiveStatusBar(true)

        setupGoogleSignIn()
        setupClickListeners()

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
    }

    // Edge-to-edge: let the bright hero bleed behind the status bar (transparent).
    // The hero has no dark overlay, so use dark status bar icons for readability.
    // Applied on onResume and restored on onPause, because a fragment's onDestroyView
    // runs AFTER the next fragment's onViewCreated — restoring there would clobber the
    // incoming page's edge-to-edge state.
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

    private fun setupGoogleSignIn() {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestProfile()
            .requestId()
            .build()
        googleSignInClient = GoogleSignIn.getClient(requireActivity(), gso)
    }

    /** Backdrop is ~38% of the screen on common phones (360x800dp) so the
     *  Google button stays visible without scrolling; shorter screens shrink
     *  ONLY the backdrop down to a 25% floor (fields/buttons stay full size). */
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
                val credit = credits.login ?: return@onSuccess
                if (credit.title != null && credit.year != null) {
                    binding.tvHeroCredit.text = "Scene from ${credit.title} (${credit.year})"
                    binding.tvHeroCredit.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun setupClickListeners() {
        binding.btnTogglePassword.setOnClickListener {
            togglePasswordVisibility()
        }

        binding.btnLogin.setOnClickListener {
            performLogin()
        }

        binding.btnGoogleSignIn.setOnClickListener {
            performGoogleSignIn()
        }

        binding.tvSignUp.setOnClickListener {
            findNavController().navigate(R.id.action_login_to_signUp)
        }

        binding.tvForgotPassword.setOnClickListener {
            findNavController().navigate(R.id.action_login_to_forgotPassword)
        }
    }

    private fun performGoogleSignIn() {
        showGoogleLoading(true)
        googleSignInClient.signOut().addOnCompleteListener {
            googleSignInLauncher.launch(googleSignInClient.signInIntent)
        }
    }

    private fun sendGoogleLoginToBackend(email: String, displayName: String, googleId: String) {
        lifecycleScope.launch {
            val result = authRepository.googleLogin(email, displayName, googleId)
            result.onSuccess { loginData ->
                saveLoginState(loginData.email, loginData.username, loginData.token, loginData.userId, provider = "google")
                showGoogleLoading(false)
                showSnackbar("Selamat datang, ${loginData.username}!", SnackbarType.SUCCESS)
                // Never hand over to Home while the IME is still up.
                binding.root.hideImeAndThen {
                    findNavController().navigate(R.id.action_login_to_home)
                }
            }.onFailure { error ->
                showGoogleLoading(false)
                ErrorMessage.fromApi(error, "Login Google gagal. Coba lagi.")?.let { message ->
                    showSnackbar(message, SnackbarType.ERROR)
                }
            }
        }
    }

    private fun showGoogleLoading(isLoading: Boolean) {
        binding.btnGoogleSignIn.isEnabled = !isLoading
        binding.btnGoogleSignIn.text = if (isLoading) "Menghubungkan..." else "Login dengan Google"
    }
    
    private fun togglePasswordVisibility() {
        isPasswordVisible = !isPasswordVisible
        if (isPasswordVisible) {
            binding.etPassword.inputType = InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            binding.btnTogglePassword.setImageResource(R.drawable.ic_visibility)
        } else {
            binding.etPassword.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            binding.btnTogglePassword.setImageResource(R.drawable.ic_visibility_off)
        }
        // Move cursor to end
        binding.etPassword.setSelection(binding.etPassword.text.length)
    }
    
    private fun performLogin() {
        val identifierInput = binding.etEmail.text.toString().trim()
        // "@username" shorthand: the "@" is not part of the username.
        val identifier = identifierInput.trimStart('@')
        val password = binding.etPassword.text.toString()

        // Validate inputs — errors surface via Snackbar (no inline error icons)
        when {
            identifier.isEmpty() -> {
                showSnackbar("Email atau username wajib diisi", SnackbarType.ERROR)
                return
            }
            identifier.contains("@") -> {
                if (!android.util.Patterns.EMAIL_ADDRESS.matcher(identifier).matches()) {
                    showSnackbar("Masukkan email yang valid", SnackbarType.ERROR)
                    return
                }
            }
            identifier.length < 3 -> {
                showSnackbar("Username minimal 3 karakter", SnackbarType.ERROR)
                return
            }
        }

        if (password.isEmpty()) {
            showSnackbar("Password wajib diisi", SnackbarType.ERROR)
            return
        }

        if (turnstile?.hasSiteKey == true && turnstileToken.isBlank()) {
            showSnackbar("Selesaikan verifikasi keamanan dulu", SnackbarType.ERROR)
            return
        }

        // Show loading state
        showLoading(true)

        // Perform API login
        lifecycleScope.launch {
            val result = authRepository.login(
                identifier,
                password,
                turnstileToken.takeIf { it.isNotBlank() }
            )

            // A Turnstile token is single-use: always drop it after a submit.
            turnstile?.reset()

            result.onSuccess { loginData ->
                // Save login state
                saveLoginState(loginData.email, loginData.username, loginData.token, loginData.userId, provider = "email")

                showLoading(false)
                showSnackbar("Selamat datang, ${loginData.username}!", SnackbarType.SUCCESS)

                // Navigate to home once the keyboard is actually closed.
                binding.root.hideImeAndThen {
                    findNavController().navigate(R.id.action_login_to_home)
                }
            }.onFailure { error ->
                showLoading(false)
                // One generic 401 covers both a wrong identifier and a wrong
                // password — ErrorMessage maps it to a single message.
                ErrorMessage.fromApi(error, "Email/username atau password salah")?.let { message ->
                    showSnackbar(message, SnackbarType.ERROR)
                }
            }
        }
    }
    
    private fun saveLoginState(
        email: String,
        username: String,
        token: String,
        userId: Int,
        provider: String = "email"
    ) {
        val sharedPrefs = requireContext().getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
        // Keep the in-memory token in sync so the API client can attach it.
        AuthSession.set(token)
        sharedPrefs.edit().apply {
            putBoolean("isLoggedIn", true)
            putString("userEmail", email)
            putString("username", username)
            putString("authToken", token)
            putInt("userId", userId)
            // Which auth method created this session (email/password vs Google)
            // — Edit Profile uses it to gate Change Password / deletion proof.
            putString("accountProvider", provider)
            apply()
        }
    }
    
    private fun showLoading(isLoading: Boolean) {
        this.isLoading = isLoading
        if (isLoading) {
            binding.btnLogin.text = ""
            binding.progressBar.visibility = View.VISIBLE
            binding.tvLoginStatus.visibility = View.VISIBLE
            binding.btnLogin.isEnabled = false
        } else {
            binding.btnLogin.text = "Log In"
            binding.progressBar.visibility = View.GONE
            binding.tvLoginStatus.visibility = View.GONE
            updateSubmitEnabled()
        }
    }

    /** Submit stays disabled until the CAPTCHA (when enabled) has a token. */
    private fun updateSubmitEnabled() {
        val captchaReady = turnstile?.hasSiteKey != true || turnstileToken.isNotBlank()
        binding.btnLogin.isEnabled = !isLoading && captchaReady
    }

    override fun onDestroyView() {
        turnstile?.destroy()
        turnstile = null
        super.onDestroyView()
        _binding = null
    }
}
