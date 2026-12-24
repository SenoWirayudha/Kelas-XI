package com.komputerkit.moview.ui.auth

import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.CountDownTimer
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.komputerkit.moview.ui.common.AppBottomSheet
import com.komputerkit.moview.util.showSnackbar
import com.komputerkit.moview.util.SnackbarType
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.FragmentVerifyOtpBinding
import com.komputerkit.moview.data.repository.AuthRepository
import com.komputerkit.moview.util.ErrorMessage
import com.komputerkit.moview.util.AuthSession
import com.komputerkit.moview.util.hideImeAndThen
import com.komputerkit.moview.util.WindowInsetsHelper
import kotlinx.coroutines.launch

/**
 * Register step 2: asks for the 6-digit code emailed by the backend.
 * The account only becomes active (and the session starts) after the code
 * verifies; resend has a 60-second cooldown handled by the server.
 *
 * Hardened: the pending verification (email, purpose, absolute expiry + resend
 * timestamps) is persisted locally so the app returns here after a process
 * death or an email-app round-trip; the typed code survives recreation via a
 * ViewModel + savedInstanceState; countdowns are derived from absolute
 * timestamps so they never reset on relaunch; both action buttons are inert
 * while a request is in flight; leaving (system back or the back button) is
 * guarded by a confirmation.
 */
class VerifyOtpFragment : Fragment() {

    private var _binding: FragmentVerifyOtpBinding? = null
    private val binding get() = _binding!!

    private val authRepository = AuthRepository()

    private lateinit var viewModel: VerifyOtpViewModel

    private var email: String = ""
    private var purpose: OtpPurpose = OtpPurpose.REGISTER
    /** Short-lived temporary token returned by a 2FA login challenge. */
    private var twoFactorToken: String = ""
    /** Set once the screen is done (success / cancel / expiry) so a re-created
     *  view never re-arms the pending state we just cleared. */
    private var exited: Boolean = false
    private var resendTimer: CountDownTimer? = null
    private var otpHasError: Boolean = false
    private var isVerifying: Boolean = false
    private var isResending: Boolean = false
    private var backCallback: OnBackPressedCallback? = null
    /** 2FA settings flow: true while the current-password condition is shown. */
    private var passwordStage: Boolean = false
    private var isSendingCode: Boolean = false
    private var currentPasswordVisible: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(this)[VerifyOtpViewModel::class.java]
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentVerifyOtpBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (!resolveEmail(savedInstanceState)) {
            // Nothing to verify (no args, no surviving local state) — leave
            // with a clear message instead of crashing on an empty email.
            return
        }

        binding.tvOtpEmail.text = email
        applyPurposeCopy()
        applyStageViews()
        setupOtpInput()
        if (!passwordStage) {
            restoreOtpText(savedInstanceState)
        }

        // Hero: bundled placeholder instantly, then the OTP film's backdrop
        // (database id -> TMDB w1280) + its "Scene from ..." caption.
        viewLifecycleOwner.lifecycleScope.launch {
            AuthHero.load(binding.ivHero, binding.tvHeroCredit, AuthHero.PAGE_OTP)
        }

        setupImmersiveStatusBar()
        setupClickListeners()

        // No Turnstile on this screen: resend is protected by the server-side
        // 60-second cooldown + hourly cap instead of a CAPTCHA widget.

        // Countdown is derived from the persisted absolute timestamp, so it
        // is correct after backgrounding/relaunch (never restarts at 60s).
        startResendCooldownFromStore()
    }

    private fun isTwoFactorAction(): Boolean =
        purpose == OtpPurpose.TWO_FACTOR_ENABLE || purpose == OtpPurpose.TWO_FACTOR_DISABLE

    /** Shows either the password condition or the OTP condition. */
    private fun applyStageViews() {
        if (_binding == null) return
        val showPassword = passwordStage && isTwoFactorAction()
        binding.cardPassword.visibility = if (showPassword) View.VISIBLE else View.GONE
        binding.btnSendCode.visibility = if (showPassword) View.VISIBLE else View.GONE
        binding.otpView.visibility = if (showPassword) View.GONE else View.VISIBLE
        binding.btnVerify.visibility = if (showPassword) View.GONE else View.VISIBLE
        binding.btnResend.visibility = if (showPassword) View.GONE else View.VISIBLE
        binding.tvOtpError.visibility = View.GONE
        binding.progressBar.visibility = View.GONE
        binding.tvVerifyStatus.visibility = View.GONE
        if (showPassword) {
            focusPasswordInput()
        } else {
            focusOtpInput()
        }
    }

    /** Purpose-specific title/subtitle chosen from string resources. */
    private fun applyPurposeCopy() {
        if (_binding == null) return
        if (passwordStage && isTwoFactorAction()) {
            binding.tvTitle.text = getString(
                when (purpose) {
                    OtpPurpose.TWO_FACTOR_ENABLE -> R.string.otp_title_enable_2fa
                    OtpPurpose.TWO_FACTOR_DISABLE -> R.string.otp_title_disable_2fa
                    else -> R.string.otp_title_login_2fa
                }
            )
            binding.tvSubtitle.text = getString(R.string.otp_password_instruction)
            return
        }
        when (purpose) {
            OtpPurpose.LOGIN_2FA -> {
                binding.tvTitle.text = getString(R.string.otp_title_login_2fa)
                binding.tvSubtitle.text = getString(R.string.otp_subtitle_login_2fa)
            }
            OtpPurpose.TWO_FACTOR_ENABLE -> {
                binding.tvTitle.text = getString(R.string.otp_title_enable_2fa)
                binding.tvSubtitle.text = getString(R.string.otp_subtitle_code_sent_to)
            }
            OtpPurpose.TWO_FACTOR_DISABLE -> {
                binding.tvTitle.text = getString(R.string.otp_title_disable_2fa)
                binding.tvSubtitle.text = getString(R.string.otp_subtitle_code_sent_to)
            }
            OtpPurpose.REGISTER -> {
                binding.tvTitle.text = getString(R.string.otp_title_register)
                binding.tvSubtitle.text = getString(R.string.otp_subtitle_register)
            }
            OtpPurpose.DELETE_ACCOUNT -> {
                binding.tvTitle.text = getString(R.string.otp_title_delete_account)
                binding.tvSubtitle.text = getString(R.string.otp_subtitle_code_sent_to)
            }
        }
    }

    /**
     * Resolves the email + purpose to verify. Prefers the navigation arguments,
     * falls back to the locally-persisted pending state (process death /
     * relaunch), and finally leaves for Login with a Snackbar when neither
     * exists. Returns false when the screen cannot be shown.
     */
    private fun resolveEmail(savedInstanceState: Bundle?): Boolean {
        email = arguments?.getString("email").orEmpty()
        twoFactorToken = arguments?.getString("two_factor_token").orEmpty()
        val args = arguments
        // `purpose` is the canonical arg; `flow` is kept for older call sites.
        val requested = OtpPurpose.fromWire(args?.getString("purpose"))
            ?: OtpPurpose.fromWire(args?.getString("flow"))

        if (email.isEmpty()) {
            // No args — restore the pending verification if one survived.
            val state = OtpStateStore.getValid(requireContext())
            if (state != null && state.purpose != null) {
                email = state.email
                purpose = state.purpose!!
                return true
            }
            // Nothing pending — do not crash; return to Login.
            showSnackbar("Sesi verifikasi tidak ditemukan. Silakan login kembali.", SnackbarType.ERROR)
            goToLogin()
            return false
        }

        if (requested == null) {
            // Unknown purpose (e.g. a stale argument from an older build):
            // never guess an action — drop the state and go back to Login.
            exited = true
            OtpStateStore.clear(requireContext())
            showSnackbar("Sesi verifikasi tidak valid. Silakan ulangi dari awal.", SnackbarType.ERROR)
            goToLogin()
            return false
        }
        purpose = requested

        // Email came from arguments. Persist it so a later process death can
        // resume here — but only on a FRESH entry (a configuration change
        // re-runs onViewCreated with the same args and must not reset the
        // expiry/cooldown timestamps).
        val existing = OtpStateStore.peek(requireContext())
        val existingValid = existing != null &&
            existing.email == email &&
            existing.flow == purpose.wire &&
            System.currentTimeMillis() <= existing.expiresAt

        if (purpose == OtpPurpose.TWO_FACTOR_ENABLE || purpose == OtpPurpose.TWO_FACTOR_DISABLE) {
            // Setting flow starts in the Password condition. A still-valid OTP
            // state (config change / process death during the OTP condition)
            // keeps the screen on the OTP condition instead.
            passwordStage = savedInstanceState?.getBoolean(STATE_PASSWORD_STAGE)
                ?: !existingValid
        } else {
            passwordStage = false
            if (!exited && (existing == null || existing.email != email || existing.flow != purpose.wire)) {
                OtpStateStore.save(requireContext(), email, purpose)
            }
        }
        return true
    }

    private fun setupImmersiveStatusBar() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            // Include the IME so the page grows while the keyboard is open —
            // the Verifikasi button stays reachable by scrolling.
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bars.bottom + ime.bottom)
            val lp = binding.btnBackContainer.layoutParams as ConstraintLayout.LayoutParams
            lp.topMargin = bars.top + (8 * resources.displayMetrics.density).toInt()
            binding.btnBackContainer.layoutParams = lp
            insets
        }
        applyImmersiveStatusBar(true)
    }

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
        // This screen HAS a text input, so it is the only place that keeps the
        // resize mode. Home forces ADJUST_NOTHING when it becomes visible.
        requireActivity().window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        // The user may have sat in the email app past the OTP's lifetime —
        // clear the (now-expired) state and leave rather than sit here.
        checkStillValid()
    }

    override fun onPause() {
        applyImmersiveStatusBar(false)
        super.onPause()
    }

    /**
     * Hides the keyboard and runs [action] only once the IME insets are really
     * gone (with a short fallback).
     */
    private fun afterKeyboardHidden(timeoutMs: Long = 300L, action: () -> Unit) {
        if (_binding == null) return
        binding.root.hideImeAndThen(timeoutMs, action)
    }

    /** Clears + leaves if the pending OTP expired while we were backgrounded. */
    private fun checkStillValid() {
        if (_binding == null || email.isEmpty()) return
        val state = OtpStateStore.peek(requireContext()) ?: return
        if (System.currentTimeMillis() > state.expiresAt) {
            exited = true
            OtpStateStore.clear(requireContext())
            viewModel.updateOtp("")
            when (purpose) {
                OtpPurpose.REGISTER -> {
                    showSnackbar(
                        "Kode OTP kedaluwarsa. Silakan daftar ulang untuk mendapatkan kode baru.",
                        SnackbarType.ERROR
                    )
                    goToLogin()
                }
                OtpPurpose.LOGIN_2FA -> {
                    showSnackbar(
                        "Kode OTP kedaluwarsa. Silakan login kembali untuk mendapatkan kode baru.",
                        SnackbarType.ERROR
                    )
                    goToLogin()
                }
                else -> {
                    com.komputerkit.moview.ui.profile.TwoFactorFlowStore.clear()
                    showSnackbar(
                        "Kode OTP kedaluwarsa. Silakan minta kode baru dari Pengaturan profil.",
                        SnackbarType.ERROR
                    )
                    findNavController().navigateUp()
                }
            }
        }
    }

    private fun setupOtpInput() {
        // The library calls setTextIsSelectable(false) in OtpView's constructor,
        // which forces focusable=false, focusableInTouchMode=false and
        // cursorVisible=false AFTER the XML attributes are applied. A tap can
        // therefore never focus the view, so the keyboard never opens (other
        // fields in the app are plain EditTexts without that call). Restore
        // normal EditText focusability.
        binding.otpView.isFocusable = true
        binding.otpView.isFocusableInTouchMode = true
        binding.otpView.isCursorVisible = true

        // Any edit after an error resets the red borders + message, and keeps
        // the ViewModel in sync so the input survives recreation.
        binding.otpView.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                viewModel.updateOtp(s?.toString().orEmpty())
                if (otpHasError) setOtpErrorBorder(false)
            }
        })

        // Tap: re-focus + show the keyboard again (covers focus stolen by
        // scrolling/other views between taps).
        binding.otpView.setOnClickListener {
            focusOtpInput()
        }
    }

    /**
     * Seeds the boxes with the surviving input. The ViewModel value wins on a
     * configuration change; savedInstanceState covers process death (where the
     * ViewModel is cleared). An empty restore keeps the original auto-focus.
     */
    private fun restoreOtpText(savedInstanceState: Bundle?) {
        val restored = viewModel.otpText.value
            ?: savedInstanceState?.getString(STATE_OTP)
        if (!restored.isNullOrEmpty()) {
            binding.otpView.setText(restored)
        }

        // Auto-focus + number keyboard as soon as the screen opens.
        binding.otpView.requestFocus()
        binding.otpView.post { focusOtpInput() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_OTP, currentOtp())
        outState.putBoolean(STATE_PASSWORD_STAGE, passwordStage)
    }

    /** The 6-digit code straight from the library view. */
    private fun currentOtp(): String = _binding?.otpView?.text?.toString().orEmpty()

    /** Clears the boxes (used after a successful resend). */
    private fun clearOtp() {
        binding.otpView.setText("")
        viewModel.updateOtp("")
    }

    /** Focus the pin view and explicitly request the number keyboard. */
    private fun focusOtpInput() {
        binding.otpView.requestFocus()
        binding.otpView.postDelayed({
            // Edge-to-edge: the insets controller is the reliable way to
            // toggle the IME; fall back to the classic IMM call.
            val controller = ViewCompat.getWindowInsetsController(requireView())
            if (controller != null) {
                controller.show(WindowInsetsCompat.Type.ime())
            } else {
                val imm = requireContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(binding.otpView, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }, 120L)
    }

    /** Restores the password field to hidden (used after leaving the password stage). */
    private fun resetPasswordVisibility() {
        if (_binding == null) return
        currentPasswordVisible = false
        binding.etCurrentPassword.inputType =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        binding.btnToggleCurrentPassword.setImageResource(R.drawable.ic_visibility_off)
    }

    /** Focus the current-password field and show the keyboard. */
    private fun focusPasswordInput() {
        if (_binding == null) return
        binding.etCurrentPassword.requestFocus()
        binding.etCurrentPassword.postDelayed({
            val controller = ViewCompat.getWindowInsetsController(requireView())
            if (controller != null) {
                controller.show(WindowInsetsCompat.Type.ime())
            } else {
                val imm = requireContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(binding.etCurrentPassword, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }, 120L)
    }

    /** Red borders on all boxes while an error is active; null restores normal colors. */
    private fun setOtpErrorBorder(invalid: Boolean) {
        otpHasError = invalid
        binding.otpView.setLineColor(
            if (invalid) {
                ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.red))
            } else {
                ContextCompat.getColorStateList(requireContext(), R.color.otp_border_color)
                    ?: ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.input_border))
            }
        )
    }

    private fun setupClickListeners() {
        // Both the in-page back button and the system back gesture/button go
        // through the same confirmation so an accidental exit is prevented.
        binding.btnBack.setOnClickListener { handleBack() }

        backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBack()
            }
        }
        // Tied to viewLifecycleOwner so it is removed automatically in
        // onDestroyView (no leak, no double-handling on recreation).
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback!!)

        binding.btnVerify.setOnClickListener {
            performVerify()
        }

        binding.btnResend.setOnClickListener {
            performResend()
        }

        binding.btnSendCode.setOnClickListener {
            submitPasswordAndSendCode()
        }

        binding.btnToggleCurrentPassword.setOnClickListener {
            currentPasswordVisible = !currentPasswordVisible
            binding.etCurrentPassword.inputType = if (currentPasswordVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            binding.btnToggleCurrentPassword.setImageResource(
                if (currentPasswordVisible) R.drawable.ic_visibility else R.drawable.ic_visibility_off
            )
            binding.etCurrentPassword.setSelection(binding.etCurrentPassword.text.length)
        }
    }

    /** Back: OTP condition returns to the Password condition (2FA settings);
     *  everywhere else the existing exit confirmation applies. */
    private fun handleBack() {
        if (isTwoFactorAction() && !passwordStage) {
            OtpStateStore.clear(requireContext())
            com.komputerkit.moview.ui.profile.TwoFactorFlowStore.clear()
            clearOtp()
            setOtpErrorBorder(false)
            binding.etCurrentPassword.setText("")
            resetPasswordVisibility()
            passwordStage = true
            applyStageViews()
            applyPurposeCopy()
            return
        }
        confirmExit()
    }

    /** Password condition: validates the current password on the server and,
     *  on success, switches to the OTP condition with a fresh code. */
    private fun submitPasswordAndSendCode() {
        if (isSendingCode) return
        val password = binding.etCurrentPassword.text?.toString().orEmpty()
        if (password.isEmpty()) {
            showSnackbar("Password saat ini wajib diisi", SnackbarType.ERROR)
            focusPasswordInput()
            return
        }
        val enable = purpose == OtpPurpose.TWO_FACTOR_ENABLE
        isSendingCode = true
        binding.btnSendCode.isEnabled = false
        binding.btnSendCode.text = "Mengirim..."

        viewLifecycleOwner.lifecycleScope.launch {
            val result = if (enable) {
                authRepository.requestTwoFactorEnableOtp(password)
            } else {
                authRepository.requestTwoFactorDisableOtp(password)
            }
            if (!isAdded || _binding == null) return@launch
            isSendingCode = false
            binding.btnSendCode.isEnabled = true
            binding.btnSendCode.text = "Kirim Kode"
            result
                .onSuccess {
                    com.komputerkit.moview.ui.profile.TwoFactorFlowStore.set(password, enable)
                    OtpStateStore.save(requireContext(), email, purpose)
                    binding.etCurrentPassword.setText("")
                    resetPasswordVisibility()
                    passwordStage = false
                    applyStageViews()
                    applyPurposeCopy()
                    clearOtp()
                    startResendCooldownFromStore()
                }
                .onFailure { error ->
                    val message = ErrorMessage.fromApi(error, "Gagal mengirim kode OTP. Coba lagi.")
                        ?: "Gagal mengirim kode OTP. Coba lagi."
                    showSnackbar(message, SnackbarType.ERROR)
                }
        }
    }

    /** Asks before discarding the in-flight verification. */
    private fun confirmExit() {
        if (_binding == null) return
        val message = when (purpose) {
            OtpPurpose.REGISTER ->
                "Proses verifikasi akan dihentikan. Kamu bisa mendaftar lagi kapan saja untuk mendapatkan kode baru."
            OtpPurpose.LOGIN_2FA ->
                "Proses verifikasi akan dihentikan. Kamu bisa login lagi kapan saja untuk mendapatkan kode baru."
            else ->
                "Proses verifikasi akan dihentikan. Kamu bisa memulai ulang dari Pengaturan profil kapan saja."
        }
        AppBottomSheet.confirm(
            context = requireContext(),
            title = "Batalkan verifikasi?",
            message = message,
            confirmText = "Ya, batalkan",
            cancelText = "Lanjutkan verifikasi",
            destructive = true
        ) { cancelVerification() }
    }

    /** Leaves the OTP screen after a confirmed cancel. */
    private fun cancelVerification() {
        exited = true
        OtpStateStore.clear(requireContext())
        if (purpose == OtpPurpose.TWO_FACTOR_ENABLE || purpose == OtpPurpose.TWO_FACTOR_DISABLE) {
            com.komputerkit.moview.ui.profile.TwoFactorFlowStore.clear()
        }
        viewModel.updateOtp("")
        // Delete-account / 2FA settings verification simply goes back to Edit
        // Profile — only Sign-Up and 2FA login belong on Login.
        if (purpose != OtpPurpose.REGISTER && purpose != OtpPurpose.LOGIN_2FA) {
            findNavController().navigateUp()
            return
        }
        // From Sign-Up the natural "back" is the Sign-Up form; after a
        // relaunch straight into OTP there is nothing beneath us but Home,
        // so land on Login instead of a logged-out Home.
        val previous = findNavController().previousBackStackEntry?.destination?.id
        if (previous == R.id.signUpFragment) {
            findNavController().navigateUp()
        } else {
            goToLogin()
        }
    }

    /** Pops the whole stack and opens Login as the only entry. */
    private fun goToLogin() {
        try {
            val navOptions = NavOptions.Builder()
                .setPopUpTo(navControllerStartId(), true)
                .setLaunchSingleTop(true)
                .setEnterAnim(R.anim.slide_in_left)
                .setExitAnim(R.anim.slide_out_right)
                .setPopEnterAnim(R.anim.slide_in_left)
                .setPopExitAnim(R.anim.slide_out_right)
                .build()
            findNavController().navigate(R.id.loginFragment, null, navOptions)
        } catch (e: Exception) {
            // Destination unreachable — best-effort exit, never crash.
            findNavController().navigateUp()
        }
    }

    private fun navControllerStartId(): Int = findNavController().graph.startDestinationId

    private fun performVerify() {
        if (isVerifying) return
        val code = currentOtp()

        if (code.isEmpty()) {
            showSnackbar("Kode OTP wajib diisi", SnackbarType.ERROR)
            setOtpErrorBorder(true)
            return
        }

        if (!code.all { it.isDigit() } || code.length != 6) {
            showSnackbar("Kode OTP harus 6 digit angka", SnackbarType.ERROR)
            setOtpErrorBorder(true)
            return
        }

        setOtpErrorBorder(false)
        isVerifying = true
        showLoading(true)
        // Inert while the request is in flight (both action buttons).
        binding.btnResend.isEnabled = false

        // viewLifecycleOwner: the coroutine is cancelled the moment the view
        // goes away, so callbacks can never touch a dead binding.
        when (purpose) {
            OtpPurpose.REGISTER -> verifyRegisterCode(code)
            OtpPurpose.DELETE_ACCOUNT -> verifyActionCode(code)
            OtpPurpose.LOGIN_2FA -> verifyLogin2faCode(code)
            OtpPurpose.TWO_FACTOR_ENABLE -> verifyTwoFactorActionCode(code, enable = true)
            OtpPurpose.TWO_FACTOR_DISABLE -> verifyTwoFactorActionCode(code, enable = false)
        }
    }

    /** Register flow: a successful code creates the account + starts the session. */
    private fun verifyRegisterCode(code: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            authRepository.verifyOtp(email, code)
                .onSuccess { loginData ->
                    if (!isAdded || _binding == null) return@onSuccess
                    isVerifying = false
                    exited = true
                    OtpStateStore.clear(requireContext())
                    viewModel.updateOtp("")
                    saveLoginState(
                        loginData.email,
                        loginData.username,
                        loginData.token,
                        loginData.userId
                    )
                    showLoading(false)
                    showSnackbar("Welcome to Moview, ${loginData.username}!", SnackbarType.SUCCESS)
                    // Leave ONLY after the keyboard is really gone: navigating
                    // with the IME still up leaves the shared activity window at
                    // the keyboard-reduced height, so Home's bottom navigation
                    // stayed pushed up until the app was restarted.
                    afterKeyboardHidden {
                        applyImmersiveStatusBar(false)
                        // Clear the whole auth stack (Login / Sign-Up / OTP) so
                        // Home is the only entry left — the XML action only pops
                        // up to Login, which is not on the stack when OTP was
                        // resumed after a relaunch.
                        val navOptions = NavOptions.Builder()
                            .setPopUpTo(navControllerStartId(), false)
                            .setLaunchSingleTop(true)
                            .setEnterAnim(R.anim.fade_through_in)
                            .setExitAnim(R.anim.fade_through_out)
                            .setPopEnterAnim(R.anim.fade_through_in)
                            .setPopExitAnim(R.anim.fade_through_out)
                            .build()
                        findNavController().navigate(R.id.navigation_home, null, navOptions)
                    }
                }
                .onFailure { error ->
                    if (!isAdded || _binding == null) return@onFailure
                    isVerifying = false
                    showLoading(false)
                    // Restore the resend button to its true cooldown state.
                    startResendCooldownFromStore()
                    // Backend OTP messages (wrong code / expired / throttle) are
                    // already Indonesian; network/5xx are surfaced globally.
                    // Message goes to Snackbar — the boxes just keep red borders.
                    val message = ErrorMessage.fromApi(error, "Kode OTP salah. Coba lagi.")
                        ?: "Kode OTP salah. Coba lagi."
                    showSnackbar(message, SnackbarType.ERROR)
                    setOtpErrorBorder(true)
                }
        }
    }

    /**
     * delete_account: the code is verified and the account removed atomically.
     * On success the local session is wiped and the app lands on Login with an
     * empty auth stack — it must never come back to this screen.
     */
    private fun verifyActionCode(code: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            val result = authRepository.deleteAccount(email, code = code)
            if (!isAdded || _binding == null) return@launch
            isVerifying = false
            showLoading(false)
            result
                .onSuccess {
                    exited = true
                    OtpStateStore.clear(requireContext())
                    viewModel.updateOtp("")
                    finishAccountDeletion()
                }
                .onFailure { error ->
                    startResendCooldownFromStore()
                    val message = ErrorMessage.fromApi(error, "Kode OTP salah. Coba lagi.")
                        ?: "Kode OTP salah. Coba lagi."
                    showSnackbar(message, SnackbarType.ERROR)
                    // A dead code (expired / too many attempts / wrong purpose)
                    // can never succeed on retry: drop the local pending state
                    // so the next app start does not bounce back here.
                    if (isDeadOtpError(error)) {
                        exited = true
                        OtpStateStore.clear(requireContext())
                    }
                    setOtpErrorBorder(true)
                }
        }
    }

    /** 2FA login: a valid code exchanges the temp token for a real session. */
    private fun verifyLogin2faCode(code: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            authRepository.verifyTwoFactorLogin(twoFactorToken, code)
                .onSuccess { loginData ->
                    if (!isAdded || _binding == null) return@onSuccess
                    isVerifying = false
                    exited = true
                    OtpStateStore.clear(requireContext())
                    viewModel.updateOtp("")
                    saveLoginState(
                        loginData.email,
                        loginData.username,
                        loginData.token,
                        loginData.userId
                    )
                    showLoading(false)
                    showSnackbar("Selamat datang, ${loginData.username}!", SnackbarType.SUCCESS)
                    afterKeyboardHidden {
                        applyImmersiveStatusBar(false)
                        val navOptions = NavOptions.Builder()
                            .setPopUpTo(navControllerStartId(), false)
                            .setLaunchSingleTop(true)
                            .setEnterAnim(R.anim.fade_through_in)
                            .setExitAnim(R.anim.fade_through_out)
                            .setPopEnterAnim(R.anim.fade_through_in)
                            .setPopExitAnim(R.anim.fade_through_out)
                            .build()
                        findNavController().navigate(R.id.navigation_home, null, navOptions)
                    }
                }
                .onFailure { error ->
                    if (!isAdded || _binding == null) return@onFailure
                    isVerifying = false
                    showLoading(false)
                    startResendCooldownFromStore()
                    val message = ErrorMessage.fromApi(error, "Kode OTP salah. Coba lagi.")
                        ?: "Kode OTP salah. Coba lagi."
                    showSnackbar(message, SnackbarType.ERROR)
                    setOtpErrorBorder(true)
                }
        }
    }

    /** Enable / disable 2FA: confirms the OTP and returns to Settings with the
     *  new switch value. Disable re-sends the in-memory current password. */
    private fun verifyTwoFactorActionCode(code: String, enable: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch {
            val result = if (enable) {
                authRepository.confirmTwoFactorEnable(code)
            } else {
                val pw = com.komputerkit.moview.ui.profile.TwoFactorFlowStore.password
                if (pw.isNullOrEmpty()) {
                    Result.failure(Exception("Password tidak tersedia. Mulai ulang dari Pengaturan profil."))
                } else {
                    authRepository.confirmTwoFactorDisable(pw, code)
                }
            }

            if (!isAdded || _binding == null) return@launch
            isVerifying = false
            result
                .onSuccess {
                    exited = true
                    OtpStateStore.clear(requireContext())
                    com.komputerkit.moview.ui.profile.TwoFactorFlowStore.clear()
                    viewModel.updateOtp("")
                    showLoading(false)
                    showSnackbar(
                        if (enable) "Autentikasi dua faktor berhasil diaktifkan"
                        else "Autentikasi dua faktor dinonaktifkan",
                        SnackbarType.SUCCESS
                    )
                    findNavController().previousBackStackEntry
                        ?.savedStateHandle
                        ?.set("two_factor_enabled", enable)
                    findNavController().navigateUp()
                }
                .onFailure { error ->
                    showLoading(false)
                    startResendCooldownFromStore()
                    val message = ErrorMessage.fromApi(error, "Kode OTP salah. Coba lagi.")
                        ?: "Kode OTP salah. Coba lagi."
                    showSnackbar(message, SnackbarType.ERROR)
                    setOtpErrorBorder(true)
                }
        }
    }

    /** True for server answers that mean "this code is unusable from now on". */
    private fun isDeadOtpError(error: Throwable?): Boolean = when (ErrorMessage.codeOf(error)) {
        401, 403 -> true
        else -> {
            val raw = ErrorMessage.serverMessageRaw(error).orEmpty().lowercase()
            raw.contains("kedaluwarsa") ||
                raw.contains("terlalu banyak percobaan") ||
                raw.contains("tidak ditemukan") ||
                raw.contains("tidak berlaku")
        }
    }

    /** Local session teardown after the server removed the account. */
    private fun finishAccountDeletion() {
        exited = true
        OtpStateStore.clear(requireContext())
        com.komputerkit.moview.ui.profile.ChangePasswordOtpStore.clear(requireContext())
        val prefs = requireContext().getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        showSnackbar("Akun berhasil dihapus", SnackbarType.SUCCESS)
        // Same rule as the register hand-off: never navigate while the IME is up.
        afterKeyboardHidden {
            applyImmersiveStatusBar(false)
            goToLogin()
        }
    }

    private fun performResend() {
        if (isResending) return

        isResending = true
        binding.btnResend.isEnabled = false
        // Inert while the request is in flight (both action buttons).
        binding.btnVerify.isEnabled = false

        viewLifecycleOwner.lifecycleScope.launch {
            val result = when (purpose) {
                OtpPurpose.DELETE_ACCOUNT -> authRepository.requestDeleteAccountOtp(email)
                OtpPurpose.REGISTER -> authRepository.resendOtp(email)
                OtpPurpose.LOGIN_2FA -> authRepository.resendTwoFactorLogin(twoFactorToken)
                OtpPurpose.TWO_FACTOR_ENABLE -> {
                    val pw = com.komputerkit.moview.ui.profile.TwoFactorFlowStore.password
                    if (pw.isNullOrEmpty()) {
                        Result.failure(Exception("Password tidak tersedia. Mulai ulang dari Pengaturan profil."))
                    } else {
                        authRepository.requestTwoFactorEnableOtp(pw)
                    }
                }
                OtpPurpose.TWO_FACTOR_DISABLE -> {
                    val pw = com.komputerkit.moview.ui.profile.TwoFactorFlowStore.password
                    if (pw.isNullOrEmpty()) {
                        Result.failure(Exception("Password tidak tersedia. Mulai ulang dari Pengaturan profil."))
                    } else {
                        authRepository.requestTwoFactorDisableOtp(pw)
                    }
                }
            }

            if (!isAdded || _binding == null) return@launch
            isResending = false
            result
                .onSuccess {
                    OtpStateStore.markResendSent(requireContext())
                    showSnackbar("Kode OTP baru sudah dikirim ke emailmu", SnackbarType.SUCCESS)
                    clearOtp()
                    startResendCooldownFromStore()
                    binding.btnVerify.isEnabled = true                }
                .onFailure { error ->
                    ErrorMessage.fromApi(error, "Gagal mengirim ulang kode. Coba lagi.")?.let { message ->
                        showSnackbar(message, SnackbarType.ERROR)
                    }
                    // Restore both buttons to their true cooldown/usable state.
                    startResendCooldownFromStore()
                    binding.btnVerify.isEnabled = true
                }
        }
    }

    /**
     * "Kirim ulang (45 dtk)" countdown derived from the persisted absolute
     * timestamp — correct after backgrounding/relaunch. Enables at 0.
     */
    private fun startResendCooldownFromStore() {
        if (_binding == null) return
        val resendAvailableAt = OtpStateStore.peek(requireContext())?.resendAvailableAt ?: 0L
        val remaining = resendAvailableAt - System.currentTimeMillis()
        if (remaining <= 0L) {
            resendTimer?.cancel()
            binding.btnResend.text = "Kirim ulang kode"
            updateResendEnabled()
        } else {
            startResendCooldown(remaining)
        }
    }

    /** Resend stays disabled during the cooldown and while a request runs. */
    private fun updateResendEnabled() {
        if (_binding == null) return
        val resendAvailableAt = OtpStateStore.peek(requireContext())?.resendAvailableAt ?: 0L
        val cooled = resendAvailableAt - System.currentTimeMillis() <= 0L
        binding.btnResend.isEnabled = cooled && !isResending
    }

    /** Raw countdown; [millis] is the remaining time until resend unlocks. */
    private fun startResendCooldown(millis: Long) {
        if (_binding == null) return
        resendTimer?.cancel()
        binding.btnResend.isEnabled = false

        resendTimer = object : CountDownTimer(millis, 1000) {
            override fun onTick(remaining: Long) {
                if (_binding == null) return
                val seconds = (remaining / 1000).toInt() + if (remaining % 1000 > 0) 1 else 0
                binding.btnResend.text = "Kirim ulang ($seconds dtk)"
            }

            override fun onFinish() {
                if (_binding == null) return
                binding.btnResend.text = "Kirim ulang kode"
                updateResendEnabled()
            }
        }.start()
    }

    private fun saveLoginState(email: String, username: String, token: String, userId: Int) {
        val sharedPrefs = requireContext().getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
        com.komputerkit.moview.util.AppCache.clear()
        // Keep the in-memory bearer token in sync for authenticated API calls.
        AuthSession.set(token)
        sharedPrefs.edit().apply {
            putBoolean("isLoggedIn", true)
            putString("userEmail", email)
            putString("username", username)
            putString("authToken", token)
            putInt("userId", userId)
            // A new account created via OTP always belongs to email/password.
            putString("accountProvider", "email")
            apply()
        }
    }

    private fun showLoading(isLoading: Boolean) {
        if (_binding == null) return
        if (isLoading) {
            binding.btnVerify.text = ""
            binding.progressBar.visibility = View.VISIBLE
            binding.tvVerifyStatus.visibility = View.VISIBLE
            binding.btnVerify.isEnabled = false
        } else {
            binding.btnVerify.text = "Verifikasi"
            binding.progressBar.visibility = View.GONE
            binding.tvVerifyStatus.visibility = View.GONE
            binding.btnVerify.isEnabled = true
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        resendTimer?.cancel()
        resendTimer = null
        // backCallback is removed automatically via its viewLifecycleOwner.
        backCallback = null
        _binding = null
    }

    companion object {
        private const val STATE_OTP = "state_otp"
        private const val STATE_PASSWORD_STAGE = "state_password_stage"
    }
}
