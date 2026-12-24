package com.komputerkit.moview.ui.profile

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.os.CountDownTimer
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.transition.AutoTransition
import androidx.transition.TransitionManager
import com.bumptech.glide.Glide
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.komputerkit.moview.ui.common.AppBottomSheet
import com.komputerkit.moview.util.HtmlText
import com.komputerkit.moview.util.RichTextEditor
import com.komputerkit.moview.util.loadProfilePhoto
import com.komputerkit.moview.R
import com.komputerkit.moview.data.repository.AuthRepository
import com.komputerkit.moview.databinding.FragmentEditProfileBinding
import com.komputerkit.moview.util.showSnackbar
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.util.SocialLink
import com.komputerkit.moview.util.ErrorMessage
import com.komputerkit.moview.util.AuthSession
import com.komputerkit.moview.util.PasswordChecklist
import com.komputerkit.moview.util.PasswordPolicy
import com.komputerkit.moview.util.TmdbImageUrl
import com.yalantis.ucrop.UCrop
import kotlinx.coroutines.launch
import kotlin.math.abs

class EditProfileFragment : Fragment() {

    private var _binding: FragmentEditProfileBinding? = null
    private val binding get() = _binding!!
    
    private val viewModel: EditProfileViewModel by viewModels()
    private lateinit var favoriteSlotAdapter: FavoriteSlotAdapter
    
    private var hasFavorites = false
    private var isBackdropEnabled = false
    private var currentBackdropUrl: String? = null
    /** URL currently in ivBackdrop, so state emissions (e.g. typing a bio)
     *  don't restart the crossfade for an unchanged backdrop. */
    private var renderedBackdropUrl: String? = null
    private var skipPhotoReload = false // Flag to prevent reload after upload
    private var isSavingProfile = false
    
    // Photo picker launcher - opens cropper
    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            startCropActivity(it)
        }
    }
    
    // Crop result launcher
    private val cropImageLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val resultUri = result.data?.let { UCrop.getOutput(it) }
            resultUri?.let { croppedUri ->
                // Set flag to prevent reload
                skipPhotoReload = true
                
                // Upload cropped photo
                viewModel.uploadProfilePhoto(croppedUri)
                
                // Update UI immediately with cropped image
                binding.ivProfile.loadProfilePhoto(croppedUri.toString())
                
                // Save URI to SharedPreferences immediately for consistency
                val prefs = requireContext().getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
                prefs.edit().putString("tempProfilePhotoUri", croppedUri.toString()).apply()
            }
        }
    }

    private val authRepository = AuthRepository()
    private val changePasswordViewModel: ChangePasswordViewModel by viewModels()
    private var changePwSendingOtp = false
    private var changePwSubmitting = false
    private var changePwResendTimer: CountDownTimer? = null
    private var newPasswordVisible = false
    private var passwordChecklist: PasswordChecklist? = null
    private var confirmPasswordVisible = false
    private var deleteOtpBusy = false
    private var twoFactorEnabled = false
    private var twoFactorBusy = false
    private var suppressTwoFactorSwitch = false

    // Re-login launcher for "Hapus Akun" (Google accounts): the fresh
    // google_id returned here is the server-side proof of ownership.
    private val googleDeleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == android.app.Activity.RESULT_OK) {
                try {
                    val account = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                        .getResult(ApiException::class.java)
                    val gEmail = account.email
                    val gId = account.id
                    if (gEmail.isNullOrBlank() || gId.isNullOrBlank()) {
                        showSnackbar("Data akun Google tidak ditemukan. Coba lagi.", SnackbarType.ERROR)
                    } else {
                        performBackendDelete(gEmail, gId)
                    }
                } catch (e: ApiException) {
                    showSnackbar("Login Google gagal. Coba lagi.", SnackbarType.ERROR)
                }
            } else {
                showSnackbar("Login Google dibatalkan", SnackbarType.INFO)
            }
        }

    /** Bio HTML currently rendered into the editor (guards re-binding). */
    private var appliedBioHtml: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentEditProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Restore the Informasi Akun dropdown across config changes.
        accountInfoExpanded = savedInstanceState?.getBoolean(KEY_ACCOUNT_INFO_EXPANDED) ?: false
        
        loadProfileData()
        setupRecyclerView()
        setupObservers()
        setupClickListeners()
        setupBackdropToggle()
        setupNavigationResultListener()
        setupUsernameCounter()
        setupBottomBarScrollPadding()
        setupSettingsTab()
    }

    /**
     * Reserve the fixed bottom bar's height as scroll padding (with
     * clipToPadding=false in XML) so the last section — the backdrop toggle —
     * can scroll fully clear of the Save Changes bar. Kept in sync when the
     * keyboard resizes the window.
     */
    private fun setupBottomBarScrollPadding() {
        val applyPadding = {
            if (_binding != null) {
                binding.scrollContent.setPadding(
                    binding.scrollContent.paddingLeft,
                    0,
                    binding.scrollContent.paddingRight,
                    binding.layoutBottomBar.height
                )
            }
        }
        binding.layoutBottomBar.post(applyPadding)
        binding.layoutBottomBar.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (top != oldTop || bottom != oldBottom) applyPadding()
        }
    }

    private fun setupUsernameCounter() {
        binding.tvUsernameCounter.text = "${binding.etUsername.text.length}/20"
        binding.etUsername.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val len = s?.length ?: 0
                binding.tvUsernameCounter.text = "$len/20"
                binding.tvUsernameCounter.setTextColor(
                    if (len == 20)
                        ContextCompat.getColor(requireContext(), R.color.red)
                    else
                        requireContext().getColor(R.color.text_secondary)
                )
            }
        })
    }
    
    private fun setupRecyclerView() {
        favoriteSlotAdapter = FavoriteSlotAdapter(
            onAddClick = { index ->
                // Navigate to Search Screen in SELECT_MOVIE_MODE
                val action = EditProfileFragmentDirections.actionEditProfileToSearch(
                    selectMovieMode = true,
                    slotIndex = index
                )
                findNavController().navigate(action)
            },
            onRemoveClick = { index ->
                viewModel.removeFavoriteMovie(index)
            }
        )

        binding.rvFavorites.apply {
            // 4 equal-width slots in a single non-scrollable row.
            layoutManager = GridLayoutManager(requireContext(), 4)
            adapter = favoriteSlotAdapter
            isNestedScrollingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addItemDecoration(SlotSpacingDecoration((6 * resources.displayMetrics.density).toInt()))
        }

        attachDragToReorder()
        applySlotHeightsFromWidth()
    }

    /**
     * Derives each slot's height from its measured cell width (2:3) once the
     * RecyclerView has a real width. A 0dp+ratio item collapses to 0 height
     * under GridLayoutManager's unspecified vertical measure pass, so the
     * height must be pinned here after layout instead.
     */
    private fun applySlotHeightsFromWidth() {
        val spacing = (6 * resources.displayMetrics.density).toInt()
        val compute = {
            if (_binding != null) {
                val rvWidth = binding.rvFavorites.width
                if (rvWidth > 0) {
                    val cellWidth = rvWidth / 4
                    val itemWidth = cellWidth - spacing // minus left+right decoration
                    val height = (itemWidth * 3f / 2f).toInt()
                    if (height > 0 && favoriteSlotAdapter.itemHeight != height) {
                        favoriteSlotAdapter.itemHeight = height
                        favoriteSlotAdapter.notifyDataSetChanged()
                    }
                }
            }
        }
        binding.rvFavorites.post(compute)
        // Re-derive if the available width changes (e.g. rotation).
        binding.rvFavorites.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (left != oldLeft || right != oldRight) compute()
        }
    }

    /** Long-press + drag to reorder the filled slots; empty "+" slots never move. */
    private fun attachDragToReorder() {
        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0
        ) {
            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                // Only slots holding a movie can be dragged.
                val position = viewHolder.bindingAdapterPosition
                val isMovie = favoriteSlotAdapter.itemAt(position)?.movie != null
                return if (isMovie) {
                    makeMovementFlags(ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0)
                } else {
                    0
                }
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val moved = favoriteSlotAdapter.onItemMove(
                    viewHolder.bindingAdapterPosition,
                    target.bindingAdapterPosition
                )
                // Update the rank badges live while dragging.
                if (moved) favoriteSlotAdapter.refreshRanks(recyclerView)
                return moved
            }

            // Swipe is disabled (0 dirs); required abstract no-op.
            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(viewHolder, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                    // Short haptic + slight lift/enlarge for the dragged slot.
                    viewHolder.itemView.performHapticFeedback(
                        android.view.HapticFeedbackConstants.LONG_PRESS
                    )
                    viewHolder.itemView.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start()
                    viewHolder.itemView.elevation = 8f * resources.displayMetrics.density
                }
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                viewHolder.itemView.elevation = 0f
                // Commit the new order (persisted when Save Changes is pressed).
                viewModel.setFavoriteOrder(favoriteSlotAdapter.currentItems())
            }

            override fun isItemViewSwipeEnabled(): Boolean = false
        }
        ItemTouchHelper(callback).attachToRecyclerView(binding.rvFavorites)
    }

    /** Even horizontal gap between the 4 slots (and at the outer edges). */
    private class SlotSpacingDecoration(private val spacing: Int) : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(
            outRect: android.graphics.Rect,
            view: View,
            parent: RecyclerView,
            state: RecyclerView.State
        ) {
            outRect.left = spacing / 2
            outRect.right = spacing / 2
        }
    }
    
    private fun setupObservers() {
        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                // Update UI
                binding.etUsername.setText(state.username)
                // Bio is stored as the same styled HTML as a review: decode it so the
                // editor shows the formatting, and only re-set when it really changed
                // (otherwise every emission would reset the cursor).
                if (state.bio != appliedBioHtml) {
                    appliedBioHtml = state.bio
                    binding.etBio.setText(HtmlText.decode(state.bio))
                }
                binding.etLocation.setText(state.location)
                binding.etSocialLink.setText(state.socialLink)
                
                // Update profile photo from state (only if not skipping reload)
                if (!skipPhotoReload && !state.profilePhotoUrl.isNullOrBlank()) {
                    binding.ivProfile.loadProfilePhoto(state.profilePhotoUrl)
                }
                
                // Update backdrop enabled state
                isBackdropEnabled = state.backdropEnabled
                binding.switchBackdrop.isChecked = state.backdropEnabled
                
                // Single rule (same helper as the save preview): the custom
                // backdrop applies only while the film it belongs to is still
                // favorite #1; otherwise favorite #1's default, which follows
                // drag reordering.
                currentBackdropUrl = ProfileBackdropResolver.resolve(
                    state.customBackdropUrl,
                    state.customBackdropFilmId,
                    state.favoriteSlots
                )
                
                // Update favorites
                favoriteSlotAdapter.submitList(state.favoriteSlots)

                bindAccountInfo(state)
                
                // Check if has favorites for backdrop toggle
                hasFavorites = state.favoriteSlots.any { it.movie != null }
                
                updateToggleState()
                updateBackdrop()
            }
        }
    }
    
    /**
     * Read-only account info at the top of the Setting tab. Missing values
     * (null/blank) render as "-" so the rows never crash or show an empty gap.
     */
    private fun bindAccountInfo(state: EditProfileUiState) {
        binding.tvAccountEmail.text = state.email?.takeIf { it.isNotBlank() } ?: "-"
        binding.tvAccountUsername.text =
            state.username.takeIf { it.isNotBlank() }?.let { "@$it" } ?: "-"
        binding.tvAccountLoginMethod.text = when (state.authProvider?.lowercase()) {
            "google" -> "Google"
            "manual" -> "Email & Password"
            else -> state.authProvider?.takeIf { it.isNotBlank() } ?: "-"
        }
        binding.tvAccountJoined.text = formatJoinedAt(state.joinedAt) ?: "-"
    }

    /** "2026-11-15 10:20:30" / ISO → "November 2026"; null when unparsable. */
    private fun formatJoinedAt(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null

        val formatter = java.time.format.DateTimeFormatter
            .ofPattern("MMMM yyyy", java.util.Locale("id", "ID"))

        // Each parse yields its own type, so format inside the runCatching.
        return runCatching { java.time.OffsetDateTime.parse(value).format(formatter) }.getOrNull()
            ?: runCatching {
                java.time.LocalDateTime.parse(value.replace(' ', 'T')).format(formatter)
            }.getOrNull()
            ?: runCatching {
                java.time.LocalDate.parse(value.take(10)).atStartOfDay().format(formatter)
            }.getOrNull()
    }

    private fun setupNavigationResultListener() {
        // Listen for selected movie from Search Screen
        findNavController().currentBackStackEntry?.savedStateHandle?.let { savedStateHandle ->
            savedStateHandle.getLiveData<Int>("selected_movie_id").observe(viewLifecycleOwner) { movieId ->
                savedStateHandle.getLiveData<Int>("slot_index").observe(viewLifecycleOwner) { slotIndex ->
                    if (movieId != null && slotIndex != null) {
                        // Get full movie from ViewModel and add to favorites
                        viewModel.addFavoriteMovieById(slotIndex, movieId)
                        // Clear saved state
                        savedStateHandle.remove<Int>("selected_movie_id")
                        savedStateHandle.remove<Int>("slot_index")
                    }
                }
            }
            
            // Result of the 2FA enable/disable OTP screen.
            savedStateHandle.getLiveData<Boolean>("two_factor_enabled").observe(viewLifecycleOwner) { enabled ->
                if (enabled != null) {
                    updateTwoFactorSwitch(enabled)
                    savedStateHandle.remove<Boolean>("two_factor_enabled")
                }
            }

            // Listen for selected backdrop from Poster & Backdrop screen
            savedStateHandle.getLiveData<String>("selected_backdrop_path").observe(viewLifecycleOwner) { backdropPath ->
                if (!backdropPath.isNullOrBlank()) {
                    // Update backdrop in database
                    viewModel.updateBackdrop(backdropPath)
                    
                    // Clear saved state
                    savedStateHandle.remove<String>("selected_backdrop_path")
                    
                    // Show success message
                    showSnackbar("Backdrop updated successfully", SnackbarType.SUCCESS)
                }
            }
        }
    }

    private fun loadProfileData() {
        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                // Only load if fragment is still attached
                if (!isAdded) return@collect
                
                // Two-factor switch always mirrors the server state.
                if (!twoFactorBusy) updateTwoFactorSwitch(state.twoFactorEnabled)

                // Skip photo reload if we just uploaded a new photo
                if (skipPhotoReload) return@collect

                // Always use the photo of the account currently loaded by the
                // ViewModel (API), never a leftover local/pref value from a
                // previous login. Null/blank shows the default avatar.
                binding.ivProfile.loadProfilePhoto(state.profilePhotoUrl)
            }
        }
    }

    private fun loadFavorites() {
        // Handled by ViewModel and StateFlow
    }
    
    private fun updateToggleState() {
        if (hasFavorites) {
            binding.layoutBackdropToggle.visibility = View.VISIBLE
            binding.switchBackdrop.isEnabled = true
            binding.tvBackdropLabel.alpha = 1.0f
        } else {
            binding.layoutBackdropToggle.visibility = View.VISIBLE
            binding.switchBackdrop.isEnabled = false
            binding.switchBackdrop.isChecked = false
            binding.tvBackdropLabel.alpha = 0.5f
        }
        updateToggleColors()
    }

    private fun setupBackdropToggle() {
        // Make only "film favorit pertama" clickable in the label
        val fullText = "Aktifkan backdrop, gunakan backdrop dari film favorit pertama"
        val clickableText = "film favorit pertama"
        val startIndex = fullText.indexOf(clickableText)
        val endIndex = startIndex + clickableText.length
        
        val spannableString = SpannableString(fullText)
        
        val clickableSpan = object : ClickableSpan() {
            override fun onClick(widget: View) {
                // Only allow navigation if hasFavorites is true
                if (hasFavorites) {
                    navigateToBackdropSelection()
                }
            }
            
            override fun updateDrawState(ds: android.text.TextPaint) {
                super.updateDrawState(ds)
                ds.isUnderlineText = false
            }
        }
        
        spannableString.setSpan(
            clickableSpan,
            startIndex,
            endIndex,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        
        spannableString.setSpan(
            ForegroundColorSpan(ContextCompat.getColor(requireContext(), R.color.accent_blue)),
            startIndex,
            endIndex,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        
        spannableString.setSpan(
            StyleSpan(Typeface.BOLD),
            startIndex,
            endIndex,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        
        binding.tvBackdropLabel.text = spannableString
        binding.tvBackdropLabel.movementMethod = LinkMovementMethod.getInstance()
        
        // Toggle behavior - only enabled when hasFavorites is true
        binding.switchBackdrop.setOnCheckedChangeListener { _, isChecked ->
            if (hasFavorites) {
                isBackdropEnabled = isChecked
                viewModel.updateBackdropEnabled(isChecked)
                updateBackdrop()
                updateToggleColors()
            }
        }
    }

    private fun updateToggleColors() {
        // Derive visual state from isBackdropEnabled and hasFavorites
        val context = requireContext()
        
        when {
            !hasFavorites -> {
                // DISABLED state: muted gray track, muted thumb, reduced opacity
                binding.switchBackdrop.thumbTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.text_secondary)
                )
                binding.switchBackdrop.trackTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.dark_card)
                )
                binding.switchBackdrop.alpha = 0.5f
            }
            isBackdropEnabled -> {
                // ON state: blue track, white thumb
                binding.switchBackdrop.thumbTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.white)
                )
                binding.switchBackdrop.trackTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.accent_blue)
                )
                binding.switchBackdrop.alpha = 1.0f
            }
            else -> {
                // OFF state: neutral gray track, darker neutral thumb
                binding.switchBackdrop.thumbTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.text_secondary)
                )
                binding.switchBackdrop.trackTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.dark_card)
                )
                binding.switchBackdrop.alpha = 1.0f
            }
        }
    }

    private fun updateBackdrop() {
        if (isBackdropEnabled && !currentBackdropUrl.isNullOrEmpty()) {
            // Toggle ON: Show backdrop (clear/sharp)
            binding.ivBackdrop.visibility = View.VISIBLE
            // Only (re)load when the derived URL actually changed — every state
            // emission runs this, so an unconditional load would crossfade the
            // same image again while the user types in the bio field.
            if (renderedBackdropUrl != currentBackdropUrl) {
                renderedBackdropUrl = currentBackdropUrl
                Glide.with(requireContext())
                    .load(com.komputerkit.moview.util.ServerConfig.fixUrl(currentBackdropUrl!!))
                    .transition(
                        com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
                            .withCrossFade(200)
                    )
                    .into(binding.ivBackdrop)
            }
        } else {
            // Toggle OFF / no favorites: Hide backdrop completely
            binding.ivBackdrop.visibility = View.GONE
            if (currentBackdropUrl.isNullOrEmpty()) {
                renderedBackdropUrl = null
            }
        }
    }

    private fun setupClickListeners() {
        setupBioEditor()
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnSave.setOnClickListener {
            saveChanges()
        }
        
        // Photo picker - click on profile image, avatar card or camera badge
        binding.ivProfile.setOnClickListener {
            showPhotoOptionsDialog()
        }
        binding.cardAvatar.setOnClickListener {
            showPhotoOptionsDialog()
        }
        binding.btnChangePhoto.setOnClickListener {
            showPhotoOptionsDialog()
        }
        
        // Set to default - click on text below profile photo
        binding.tvSetDefault.setOnClickListener {
            setDefaultProfilePhoto()
        }
    }
    
    private fun showPhotoOptionsDialog() {
        AppBottomSheet.actions(
            context = requireContext(),
            title = "Profile Photo",
            actions = listOf(
                AppBottomSheet.Action(
                    label = "Select from gallery",
                    iconRes = R.drawable.ic_edit
                ) { pickImageLauncher.launch("image/*") },
                AppBottomSheet.Action(
                    label = "Set to default",
                    iconRes = R.drawable.ic_default_profile
                ) { setDefaultProfilePhoto() }
            )
        )
    }
    
    private fun setDefaultProfilePhoto() {
        // Call ViewModel to delete profile photo via API
        viewModel.setDefaultProfilePhoto()
        
        // Update UI immediately with default photo
        binding.ivProfile.setImageResource(R.drawable.ic_default_profile)
        
        // Show confirmation
        showSnackbar("Profile photo reset to default", SnackbarType.SUCCESS)
    }
    
    private fun startCropActivity(sourceUri: android.net.Uri) {
        val destinationUri = android.net.Uri.fromFile(
            java.io.File(requireContext().cacheDir, "cropped_profile_${System.currentTimeMillis()}.jpg")
        )
        
        val options = UCrop.Options().apply {
            setCompressionQuality(90)
            setCircleDimmedLayer(true) // Circular crop overlay
            setShowCropFrame(false)
            setShowCropGrid(false)
            setStatusBarColor(ContextCompat.getColor(requireContext(), R.color.dark_background))
            setToolbarColor(ContextCompat.getColor(requireContext(), R.color.dark_background))
            setToolbarWidgetColor(ContextCompat.getColor(requireContext(), R.color.white))
            setActiveControlsWidgetColor(ContextCompat.getColor(requireContext(), R.color.accent_blue))
            setToolbarTitle("Crop Profile Photo")
        }
        
        val uCrop = UCrop.of(sourceUri, destinationUri)
            .withAspectRatio(1f, 1f) // Square crop for profile photo
            .withMaxResultSize(1080, 1080)
            .withOptions(options)
        
        cropImageLauncher.launch(uCrop.getIntent(requireContext()))
    }

    private fun navigateToBackdropSelection() {
        // Get first favorite movie ID
        val firstFavoriteMovie = viewModel.uiState.value.favoriteSlots.firstOrNull { it.movie != null }?.movie
        
        if (firstFavoriteMovie != null) {
            // Navigate to Poster & Backdrop screen with actual movie ID
            val action = EditProfileFragmentDirections.actionEditProfileToPosterBackdrop(
                movieId = firstFavoriteMovie.id,
                openBackdropsTab = true, // Opens in Backdrop mode
                contextType = "profile"
            )
            findNavController().navigate(action)
        } else {
            // No favorite movies yet
            showSnackbar("Tambahkan film favorit dulu", SnackbarType.ERROR)
        }
    }

    private fun saveChanges() {
        if (isSavingProfile) return

        val username = binding.etUsername.text.toString()
        // Stored as HTML exactly like a review; the limit counts typed characters only.
        val bio = RichTextEditor.toHtml(binding.etBio.text)
        val bioPlainLength = RichTextEditor.plainLength(bio)
        val location = binding.etLocation.text.toString()
        val socialLinkInput = binding.etSocialLink.text.toString()
        
        // Validate — errors surface via Snackbar (no inline error icons)
        if (username.isEmpty()) {
            showSnackbar("Username wajib diisi", SnackbarType.ERROR)
            return
        }
        if (username.length > 20) {
            showSnackbar("Username maksimal 20 karakter", SnackbarType.ERROR)
            return
        }
        if (bioPlainLength > BIO_MAX_LENGTH) {
            showSnackbar("Bio maksimal $BIO_MAX_LENGTH karakter", SnackbarType.ERROR)
            return
        }

        val socialLink = SocialLink.validateAndNormalize(socialLinkInput)
        val socialLinkError = socialLink.error
        if (socialLinkError != null) {
            showSnackbar(socialLinkError, SnackbarType.ERROR)
            return
        }

        // Wait if photo is still uploading
        if (viewModel.uiState.value.isLoading) {
            showSnackbar("Tunggu, foto masih diunggah...", SnackbarType.INFO)
            return
        }
        
        // The adapter is the authoritative post-drag order. clearView already
        // commits it on drop; committing again here covers a Save tapped in the
        // same frame as the drop so a stale order can never be sent.
        if (::favoriteSlotAdapter.isInitialized) {
            viewModel.setFavoriteOrder(favoriteSlotAdapter.currentItems())
        }

        // Update ViewModel
        viewModel.updateUsername(username)
        viewModel.updateBio(bio)
        viewModel.updateLocation(location)
        viewModel.updateSocialLink(socialLink.url ?: "")

        isSavingProfile = true
        setSaveLoading(true)
        
        // Save to API
        lifecycleScope.launch {
            try {
                val success = viewModel.saveProfile()
                if (success) {
                    if (isAdded) {
                        // Get the latest profile photo URL from ViewModel state (more reliable)
                        val profilePhotoUrl = viewModel.uiState.value.profilePhotoUrl
                        
                        android.util.Log.d("EditProfileFragment", "Sending profile_photo_url: $profilePhotoUrl")
                        
                        // Set result to notify ProfileFragment to reload
                        findNavController().previousBackStackEntry?.savedStateHandle?.set("profile_updated", true)
                        findNavController().previousBackStackEntry?.savedStateHandle?.set("profile_photo_url", profilePhotoUrl)
                        
                        // Show success message
                        showSnackbar("Profile updated successfully", SnackbarType.SUCCESS)
                        
                        findNavController().navigateUp()
                    }
                } else {
                    // Show error toast - safely access context
                    context?.let { ctx ->
                        showSnackbar("Gagal menyimpan profil. Coba lagi.", SnackbarType.ERROR)
                    }
                }
            } finally {
                isSavingProfile = false
                if (_binding != null) {
                    setSaveLoading(false)
                }
            }
        }
    }

    private fun setSaveLoading(loading: Boolean) {
        binding.progressSave.visibility = if (loading) View.VISIBLE else View.GONE
        binding.btnSave.isEnabled = !loading
        binding.btnSave.text = if (loading) "" else "Save Changes"
    }
    
    /** Tab header (Profil / Setting) + the Setting rows. Visibility is toggled
     *  only, so unsaved profile edits survive a tab switch. */
    /** Same toolbar/behaviour as the review editor, applied to the bio field. */
    private fun setupBioEditor() {
        binding.toolbarBio.btnBold.setOnClickListener {
            if (!RichTextEditor.applyStyle(binding.etBio, Typeface.BOLD)) {
                showSnackbar("Pilih teks dulu untuk diberi format", SnackbarType.ERROR)
            }
        }
        binding.toolbarBio.btnItalic.setOnClickListener {
            if (!RichTextEditor.applyStyle(binding.etBio, Typeface.ITALIC)) {
                showSnackbar("Pilih teks dulu untuk diberi format", SnackbarType.ERROR)
            }
        }
        binding.toolbarBio.btnUnderline.setOnClickListener {
            if (!RichTextEditor.applyUnderline(binding.etBio)) {
                showSnackbar("Pilih teks dulu untuk diberi format", SnackbarType.ERROR)
            }
        }
        binding.toolbarBio.btnLink.setOnClickListener {
            showBioLinkDialog()
        }

        // Keep the bio box AND its toolbar above the keyboard: when the field gains
        // focus the scroll view brings the combined area into view.
        binding.etBio.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                binding.toolbarBio.root.postDelayed({
                    if (_binding == null) return@postDelayed
                    val rect = android.graphics.Rect(
                        0,
                        -binding.etBio.height - 8,
                        binding.toolbarBio.root.width,
                        binding.toolbarBio.root.height
                    )
                    binding.toolbarBio.root.requestRectangleOnScreen(rect, true)
                }, 250L)
            }
        }
    }

    /** Link dialog identical to the review editor's. */
    private fun showBioLinkDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_add_link, null)
        val etUrl = dialogView.findViewById<android.widget.EditText>(R.id.et_url)
        val etTitle = dialogView.findViewById<android.widget.EditText>(R.id.et_link_title)

        val editText = binding.etBio
        val start = editText.selectionStart
        val end = editText.selectionEnd
        if (start != end && start >= 0) {
            etTitle.setText(editText.text.substring(start, end))
        }

        AppBottomSheet.custom(
            context = requireContext(),
            title = "Tambah Link",
            content = dialogView,
            primaryText = "Sisipkan"
        ) {
            val url = etUrl.text.toString().trim()
            if (url.isEmpty()) {
                showSnackbar("URL wajib diisi", SnackbarType.ERROR)
                false
            } else {
                RichTextEditor.insertLink(editText, url, etTitle.text.toString().trim())
                true
            }
        }
    }

    private fun setupSettingsTab() {
        binding.tabProfil.setOnClickListener { switchTab(showSettings = false) }
        binding.tabSetting.setOnClickListener { switchTab(showSettings = true) }

        setupTabSwipe()

        setupAccountInfoSection()

        // Google accounts have no password — the section is not shown at all.
        if (accountProvider() == "google") {
            binding.cardChangePassword.visibility = View.GONE
            binding.cardTwoFactor.visibility = View.GONE
        } else {
            setupChangePasswordSection()
            setupTwoFactorSection()
        }

        binding.cardLoginHistory.setOnClickListener {
            findNavController().navigate(
                EditProfileFragmentDirections.actionEditProfileToLoginHistory()
            )
        }
        binding.cardLogout.setOnClickListener {
            performLogout()
        }
        binding.cardDeleteAccount.setOnClickListener {
            confirmDeleteAccount()
        }
        binding.cardAbout.setOnClickListener {
            showAboutDialog()
        }
    }

    private var showSettingsTab = false

    /** Informasi Akun dropdown state (reset when the screen is recreated). */
    private var accountInfoExpanded = false

    /** Shared swipe-between-tabs component (Profil | Setting). */
    private var swipePager: com.komputerkit.moview.ui.common.SwipeTabPager? = null

    /**
     * Swipe between the Profil and Setting panes with the shared [SwipeTabPager]
     * component: the content follows the finger and snaps on release, the incoming
     * pane rides in from the far edge, and the line under the tabs moves with the
     * finger. Vertical drags and the horizontal favourites strip keep their gestures.
     */
    private fun setupTabSwipe() {
        swipePager = com.komputerkit.moview.ui.common.SwipeTabPager(
            context = requireContext(),
            tabCount = { 2 },
            currentIndex = { if (showSettingsTab) 1 else 0 },
            pagesForTab = { index ->
                if (index == 1) {
                    listOf(binding.scrollSettings)
                } else {
                    listOf(binding.scrollContent, binding.layoutBottomBar)
                }
            },
            selectTab = { index -> switchTab(showSettings = index == 1) },
            // The pill line under the tabs is this screen's own indicator.
            indicatorProgress = { progress ->
                setTabIndicatorProgress(progress)
            },
            isBlocked = { ev -> isOverHorizontalList(ev) },
            onSettled = {
                binding.scrollContent.translationX = 0f
                binding.scrollSettings.translationX = 0f
                binding.layoutBottomBar.translationX = 0f
            }
        ).apply {
            attachTo(binding.scrollContent, binding.scrollSettings)
        }
    }

    /**
     * Moves the single indicator line under the tabs. [progress] is 0 (Profil) .. 1 (Setting),
     * so the line stays continuous while the finger drags instead of cross-fading two lines.
     */
    private fun setTabIndicatorProgress(progress: Float) {
        val half = binding.layoutTabs.width / 2f
        binding.tabIndicator.translationX = half * progress.coerceIn(0f, 1f)
    }

    /** True when the touch starts on the horizontal favourites strip. */
    private fun isOverHorizontalList(ev: MotionEvent): Boolean {
        val rv = binding.rvFavorites
        if (rv.visibility != View.VISIBLE) return false
        val rect = android.graphics.Rect()
        rv.getGlobalVisibleRect(rect)
        return rect.contains(ev.rawX.toInt(), ev.rawY.toInt())
    }

    private fun switchTab(showSettings: Boolean) {
        showSettingsTab = showSettings
        binding.scrollContent.visibility = if (showSettings) View.GONE else View.VISIBLE
        binding.scrollSettings.visibility = if (showSettings) View.VISIBLE else View.GONE
        // Save Changes only exists on the Profil tab.
        binding.layoutBottomBar.visibility = if (showSettings) View.GONE else View.VISIBLE

        binding.tvTabProfil.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (showSettings) R.color.text_secondary else R.color.accent_blue
            )
        )
        binding.tvTabSetting.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (showSettings) R.color.accent_blue else R.color.text_secondary
            )
        )
        // Tab tapped (not swiped): glide the indicator to its new half.
        val target = (binding.layoutTabs.width / 2f) * if (showSettings) 1f else 0f
        binding.tabIndicator.animate()
            .translationX(target)
            .setDuration(180)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()
    }

    /** How this session was created: "email" (default for old sessions) or "google". */
    private fun accountProvider(): String = requireContext()
        .getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
        .getString("accountProvider", "email") ?: "email"

    private fun sessionEmail(): String? = requireContext()
        .getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
        .getString("userEmail", null)

    // ---------------------------------------------------------------------
    // Inline "Ganti Password" (email accounts only)
    // ---------------------------------------------------------------------

    // ---------------------------------------------------------------------
    // Autentikasi Dua Faktor (email accounts only)
    // ---------------------------------------------------------------------

    private fun setupTwoFactorSection() {
        binding.switchTwoFactor.setOnCheckedChangeListener { _, isChecked ->
            if (suppressTwoFactorSwitch) return@setOnCheckedChangeListener
            if (twoFactorBusy) {
                updateTwoFactorSwitch(twoFactorEnabled)
                return@setOnCheckedChangeListener
            }
            // Revert immediately; the switch only flips after OTP verification.
            updateTwoFactorSwitch(twoFactorEnabled)
            openTwoFactorOtp(targetEnable = isChecked)
        }
    }

    private fun updateTwoFactorSwitch(enabled: Boolean) {
        if (_binding == null) return
        twoFactorEnabled = enabled
        suppressTwoFactorSwitch = true
        binding.switchTwoFactor.isChecked = enabled
        suppressTwoFactorSwitch = false
        binding.tvTwoFactorStatus.text = if (enabled) {
            "Aktif — kode OTP dikirim ke email saat login"
        } else {
            "Nonaktif — butuh kode OTP saat login jika diaktifkan"
        }
    }

    /** Opens the existing OTP screen, starting in its password condition. */
    private fun openTwoFactorOtp(targetEnable: Boolean) {
        val email = sessionEmail()
        if (email.isNullOrBlank()) {
            showSnackbar("Email akun tidak ditemukan. Silakan login ulang.", SnackbarType.ERROR)
            return
        }
        // Fresh flow: no pending code yet. The OTP screen asks for the current
        // password first, then sends the code and switches to its OTP condition.
        com.komputerkit.moview.ui.auth.OtpStateStore.clear(requireContext())
        TwoFactorFlowStore.clear()
        val purpose = if (targetEnable) {
            com.komputerkit.moview.ui.auth.OtpPurpose.TWO_FACTOR_ENABLE
        } else {
            com.komputerkit.moview.ui.auth.OtpPurpose.TWO_FACTOR_DISABLE
        }
        findNavController().navigate(
            R.id.action_editProfile_to_verifyOtp,
            Bundle().apply {
                putString("email", email)
                putString("purpose", purpose.wire)
            }
        )
    }


    /** Collapsed by default; tap the header to reveal the read-only rows. */
    private fun setupAccountInfoSection() {
        applyAccountInfoExpanded(accountInfoExpanded, animate = false)
        binding.layoutAccountInfoHeader.setOnClickListener {
            accountInfoExpanded = !accountInfoExpanded
            applyAccountInfoExpanded(accountInfoExpanded, animate = true)
        }
    }

    /** Same expand/collapse transition + arrow rotation as Ganti Password. */
    private fun applyAccountInfoExpanded(expanded: Boolean, animate: Boolean) {
        if (_binding == null) return
        if (animate) {
            TransitionManager.beginDelayedTransition(
                binding.cardAccountInfo,
                AutoTransition().apply { duration = 200L }
            )
        }
        binding.layoutAccountInfoContent.visibility = if (expanded) View.VISIBLE else View.GONE
        binding.ivAccountInfoArrow.animate()
            .rotation(if (expanded) 90f else 0f)
            .setDuration(200L)
            .start()
    }

    private fun setupChangePasswordSection() {
        binding.layoutChangePasswordHeader.setOnClickListener { toggleChangePasswordSection() }
        binding.btnSendChangeOtp.setOnClickListener { sendChangePasswordOtp() }
        binding.btnChangePassword.setOnClickListener { submitChangePassword() }

        binding.btnToggleNewPassword.setOnClickListener {
            newPasswordVisible = !newPasswordVisible
            setPasswordVisible(
                binding.etChangeNewPassword,
                binding.btnToggleNewPassword,
                newPasswordVisible
            )
        }
        binding.btnToggleConfirmPassword.setOnClickListener {
            confirmPasswordVisible = !confirmPasswordVisible
            setPasswordVisible(
                binding.etChangeConfirmPassword,
                binding.btnToggleConfirmPassword,
                confirmPasswordVisible
            )
        }

        observeText(binding.etChangeNewPassword) { changePasswordViewModel.newPassword = it }
        observeText(binding.etChangeConfirmPassword) { changePasswordViewModel.confirmPassword = it }
        observeText(binding.etChangeOtp) {
            changePasswordViewModel.otpCode = it
            updateChangePasswordButtons()
        }

        // Live password checklist + submit gating (same rules as Register).
        passwordChecklist = PasswordChecklist(binding.layoutPasswordRules.root)
        binding.etChangeNewPassword.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                passwordChecklist?.update(s?.toString().orEmpty())
                updateChangePasswordButtons()
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
        binding.etChangeConfirmPassword.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                updateChangePasswordButtons()
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
        passwordChecklist?.update(binding.etChangeNewPassword.text?.toString().orEmpty())

        restoreChangePasswordState()
    }

    /** Re-seeds inputs from the ViewModel (config change) and re-opens the
     *  section with a correct countdown if an OTP is still pending (process
     *  death). Password/OTP are never restored from disk. */
    private fun restoreChangePasswordState() {
        val vm = changePasswordViewModel
        if (vm.newPassword.isNotEmpty()) binding.etChangeNewPassword.setText(vm.newPassword)
        if (vm.confirmPassword.isNotEmpty()) binding.etChangeConfirmPassword.setText(vm.confirmPassword)
        if (vm.otpCode.isNotEmpty()) binding.etChangeOtp.setText(vm.otpCode)

        val otpState = ChangePasswordOtpStore.getValid(requireContext())
        val expanded = vm.expanded || otpState != null
        vm.expanded = expanded
        applyChangePasswordExpanded(expanded, animate = false)

        if (otpState != null) startChangePwCountdownFromStore()
        updateChangePasswordButtons()
    }

    private fun toggleChangePasswordSection() {
        val expand = !changePasswordViewModel.expanded
        changePasswordViewModel.expanded = expand
        if (expand) {
            applyChangePasswordExpanded(true, animate = true)
            binding.scrollSettings.post { scrollChangePasswordIntoView() }
        } else {
            clearChangePasswordInputs()
            applyChangePasswordExpanded(false, animate = true)
        }
    }

    private fun applyChangePasswordExpanded(expanded: Boolean, animate: Boolean) {
        if (_binding == null) return
        if (animate) {
            TransitionManager.beginDelayedTransition(
                binding.cardChangePassword,
                AutoTransition().apply { duration = 200L }
            )
        }
        binding.layoutChangePasswordForm.visibility = if (expanded) View.VISIBLE else View.GONE
        binding.ivChangePasswordArrow.animate()
            .rotation(if (expanded) 90f else 0f)
            .setDuration(200L)
            .start()
        updateChangePasswordButtons()
    }

    /** Scrolls the expanded card fully into view (keyboard focus scrolling is
     *  handled by the NestedScrollView / window resize). */
    private fun scrollChangePasswordIntoView() {
        if (_binding == null) return
        val scroll = binding.scrollSettings
        val extra = (24 * resources.displayMetrics.density).toInt()
        val target = binding.cardChangePassword.bottom - scroll.height + extra
        scroll.smoothScrollTo(0, target.coerceAtLeast(0))
    }

    private fun clearChangePasswordInputs() {
        changePwResendTimer?.cancel()
        changePwResendTimer = null
        ChangePasswordOtpStore.clear(requireContext())

        binding.etChangeNewPassword.setText("")
        binding.etChangeConfirmPassword.setText("")
        binding.etChangeOtp.setText("")
        changePasswordViewModel.newPassword = ""
        changePasswordViewModel.confirmPassword = ""
        changePasswordViewModel.otpCode = ""

        newPasswordVisible = false
        confirmPasswordVisible = false
        setPasswordVisible(binding.etChangeNewPassword, binding.btnToggleNewPassword, false)
        setPasswordVisible(binding.etChangeConfirmPassword, binding.btnToggleConfirmPassword, false)

        updateChangePasswordButtons()
    }

    /** Validates only the password pair (same rules as Register) before sending
     *  the OTP. The password itself is never sent at this step. */
    private fun validateNewPassword(): Boolean {
        val password = binding.etChangeNewPassword.text?.toString().orEmpty()
        val confirm = binding.etChangeConfirmPassword.text?.toString().orEmpty()
        return when {
            password.isEmpty() -> {
                showSnackbar("Password baru wajib diisi", SnackbarType.ERROR)
                false
            }
            !PasswordPolicy.isValid(password) -> {
                showSnackbar(PasswordPolicy.MESSAGE, SnackbarType.ERROR)
                false
            }
            password != confirm -> {
                showSnackbar("Password tidak sama", SnackbarType.ERROR)
                false
            }
            else -> true
        }
    }

    private fun sendChangePasswordOtp() {
        if (changePwSendingOtp) return
        if (!validateNewPassword()) return

        val email = sessionEmail()
        if (email.isNullOrBlank()) {
            showSnackbar("Email akun tidak ditemukan. Silakan login ulang.", SnackbarType.ERROR)
            return
        }

        changePwSendingOtp = true
        updateChangePasswordButtons()
        viewLifecycleOwner.lifecycleScope.launch {
            val result = authRepository.requestChangePasswordOtp(email)
            if (!isAdded || _binding == null) return@launch
            changePwSendingOtp = false
            result
                .onSuccess {
                    // New code => fresh expiry + resend timestamps.
                    ChangePasswordOtpStore.save(requireContext())
                    showSnackbar("Kode OTP sudah dikirim ke emailmu", SnackbarType.SUCCESS)
                    startChangePwCountdownFromStore()
                    updateChangePasswordButtons()
                    binding.etChangeOtp.requestFocus()
                }
                .onFailure { error ->
                    updateChangePasswordButtons()
                    val message = ErrorMessage.fromApi(error, "Gagal mengirim kode OTP. Coba lagi.")
                        ?: "Gagal mengirim kode OTP. Coba lagi."
                    showSnackbar(message, SnackbarType.ERROR)
                }
        }
    }

    private fun submitChangePassword() {
        if (changePwSubmitting) return
        if (!validateNewPassword()) return

        val code = binding.etChangeOtp.text?.toString().orEmpty()
        if (code.length != 6 || !code.all { it.isDigit() }) {
            showSnackbar("Kode OTP harus 6 digit angka", SnackbarType.ERROR)
            return
        }

        val email = sessionEmail()
        if (email.isNullOrBlank()) {
            showSnackbar("Email akun tidak ditemukan. Silakan login ulang.", SnackbarType.ERROR)
            return
        }
        val password = binding.etChangeNewPassword.text?.toString().orEmpty()

        changePwSubmitting = true
        updateChangePasswordButtons()
        viewLifecycleOwner.lifecycleScope.launch {
            // Password + code travel in ONE request; the server verifies the
            // purpose-bound OTP before replacing the password.
            val result = authRepository.changePassword(email, code, password)
            if (!isAdded || _binding == null) return@launch
            changePwSubmitting = false
            result
                .onSuccess {
                    changePasswordViewModel.expanded = false
                    clearChangePasswordInputs()
                    applyChangePasswordExpanded(false, animate = true)
                    showSnackbar("Password berhasil diubah", SnackbarType.SUCCESS)
                }
                .onFailure { error ->
                    updateChangePasswordButtons()
                    val message = ErrorMessage.fromApi(error, "Kode OTP salah. Coba lagi.")
                        ?: "Kode OTP salah. Coba lagi."
                    showSnackbar(message, SnackbarType.ERROR)
                }
        }
    }

    /** "Kirim ulang (n dtk)" countdown derived from the persisted absolute
     *  timestamp, so it stays correct after backgrounding/relaunch. */
    private fun startChangePwCountdownFromStore() {
        if (_binding == null) return
        changePwResendTimer?.cancel()
        val state = ChangePasswordOtpStore.peek(requireContext()) ?: return
        val remaining = state.resendAvailableAt - System.currentTimeMillis()
        if (remaining <= 0L) {
            updateChangePasswordButtons()
            return
        }
        binding.btnSendChangeOtp.isEnabled = false
        changePwResendTimer = object : CountDownTimer(remaining, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                if (_binding == null) return
                binding.btnSendChangeOtp.isEnabled = false
                binding.btnSendChangeOtp.text =
                    "Kirim ulang (${secondsCeil(millisUntilFinished)} dtk)"
            }

            override fun onFinish() {
                if (_binding == null) return
                updateChangePasswordButtons()
            }
        }.start()
    }

    private fun updateChangePasswordButtons() {
        if (_binding == null) return
        val state = ChangePasswordOtpStore.getValid(requireContext())
        val resendRemaining = (state?.resendAvailableAt ?: 0L) - System.currentTimeMillis()
        val otpSent = state != null

        binding.btnSendChangeOtp.isEnabled =
            !changePwSendingOtp && (!otpSent || resendRemaining <= 0L)
        binding.btnSendChangeOtp.text = when {
            changePwSendingOtp -> "Mengirim..."
            !otpSent -> "Kirim OTP"
            resendRemaining > 0L -> "Kirim ulang (${secondsCeil(resendRemaining)} dtk)"
            else -> "Kirim ulang"
        }

        val otpLength = binding.etChangeOtp.text?.toString().orEmpty().length
        val passwordReady = changePasswordReady()
        binding.btnChangePassword.isEnabled = otpSent && otpLength == 6 && passwordReady && !changePwSubmitting
        binding.btnChangePassword.text =
            if (changePwSubmitting) "Menyimpan..." else "Ganti Password"

        binding.etChangeNewPassword.isEnabled = !changePwSubmitting
        binding.etChangeConfirmPassword.isEnabled = !changePwSubmitting
        binding.etChangeOtp.isEnabled = otpSent && !changePwSubmitting
    }

    private fun secondsCeil(millis: Long): Int =
        (millis / 1000).toInt() + if (millis % 1000 > 0) 1 else 0

    /** Password meets every rule and matches the confirmation field. */
    private fun changePasswordReady(): Boolean {
        if (_binding == null) return false
        val password = binding.etChangeNewPassword.text?.toString().orEmpty()
        val confirm = binding.etChangeConfirmPassword.text?.toString().orEmpty()
        return PasswordPolicy.isValid(password) && password == confirm
    }

    private fun setPasswordVisible(
        edit: android.widget.EditText,
        button: android.widget.ImageButton,
        visible: Boolean
    ) {
        edit.inputType = if (visible) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        button.setImageResource(
            if (visible) R.drawable.ic_visibility else R.drawable.ic_visibility_off
        )
        edit.setSelection(edit.text.length)
    }

    private fun observeText(edit: android.widget.EditText, onChanged: (String) -> Unit) {
        edit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                onChanged(s?.toString().orEmpty())
            }
        })
    }

    private fun confirmDeleteAccount() {
        if (deleteOtpBusy) return
        AppBottomSheet.confirm(
            context = requireContext(),
            title = "Hapus akun?",
            message = "Tindakan ini permanen. Semua data profil, favorit, dan riwayatmu akan dihapus dan tidak bisa dikembalikan.",
            confirmText = "Hapus Akun",
            cancelText = "Batal",
            destructive = true
        ) { startDeleteAccount() }
    }

    private fun startDeleteAccount() {
        if (accountProvider() == "google") {
            // Google accounts prove ownership by signing in again — the fresh
            // google_id is sent to the server instead of an OTP code.
            val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestEmail()
                .requestProfile()
                .requestId()
                .build()
            val client: GoogleSignInClient = GoogleSignIn.getClient(requireActivity(), gso)
            client.signOut().addOnCompleteListener {
                if (_binding != null) googleDeleteLauncher.launch(client.signInIntent)
            }
            return
        }

        val email = sessionEmail()
        if (email.isNullOrBlank()) {
            showSnackbar("Email akun tidak ditemukan. Silakan login ulang.", SnackbarType.ERROR)
            return
        }

        deleteOtpBusy = true
        binding.cardDeleteAccount.alpha = 0.5f
        viewLifecycleOwner.lifecycleScope.launch {
            val result = authRepository.requestDeleteAccountOtp(email)
            if (!isAdded || _binding == null) return@launch
            deleteOtpBusy = false
            binding.cardDeleteAccount.alpha = 1f
            result
                .onSuccess {
                    findNavController().navigate(
                        R.id.action_editProfile_to_verifyOtp,
                        Bundle().apply {
                            putString("email", email)
                            putString(
                                "purpose",
                                com.komputerkit.moview.ui.auth.OtpPurpose.DELETE_ACCOUNT.wire
                            )
                        }
                    )
                }
                .onFailure { error ->
                    val message = ErrorMessage.fromApi(error, "Gagal mengirim kode OTP. Coba lagi.")
                        ?: "Gagal mengirim kode OTP. Coba lagi."
                    showSnackbar(message, SnackbarType.ERROR)
                }
        }
    }

    /** Delete-account final call after a successful Google re-login. */
    private fun performBackendDelete(email: String, googleId: String) {
        deleteOtpBusy = true
        binding.cardDeleteAccount.alpha = 0.5f
        viewLifecycleOwner.lifecycleScope.launch {
            val result = authRepository.deleteAccount(email, googleId = googleId)
            if (!isAdded || _binding == null) return@launch
            deleteOtpBusy = false
            binding.cardDeleteAccount.alpha = 1f
            result
                .onSuccess { finishAccountDeletion() }
                .onFailure { error ->
                    val message = ErrorMessage.fromApi(error, "Gagal menghapus akun. Coba lagi.")
                        ?: "Gagal menghapus akun. Coba lagi."
                    showSnackbar(message, SnackbarType.ERROR)
                }
        }
    }

    /** Local session teardown after the server removed the account. */
    private fun finishAccountDeletion() {
        val sharedPrefs = requireContext().getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().clear().apply()
        com.komputerkit.moview.ui.auth.OtpStateStore.clear(requireContext())
        ChangePasswordOtpStore.clear(requireContext())
        TwoFactorFlowStore.clear()

        showSnackbar("Akun berhasil dihapus", SnackbarType.SUCCESS)
        val navController = findNavController()
        val navOptions = androidx.navigation.NavOptions.Builder()
            .setPopUpTo(navController.graph.startDestinationId, true)
            .setEnterAnim(com.komputerkit.moview.R.anim.slide_in_left)
            .setExitAnim(com.komputerkit.moview.R.anim.slide_out_right)
            .setPopEnterAnim(com.komputerkit.moview.R.anim.slide_in_left)
            .setPopExitAnim(com.komputerkit.moview.R.anim.slide_out_right)
            .build()
        navController.navigate(R.id.loginFragment, null, navOptions)
    }

    private fun showAboutDialog() {
        val version = try {
            requireContext().packageManager
                .getPackageInfo(requireContext().packageName, 0).versionName ?: "-"
        } catch (e: Exception) {
            "-"
        }
        val context = requireContext()
        val density = resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, (8 * density).toInt(), 0, (4 * density).toInt())
        }
        val logo = ImageView(context).apply {
            setImageResource(R.drawable.ic_tmdb_logo)
            adjustViewBounds = true
            contentDescription = "TMDB"
            layoutParams = LinearLayout.LayoutParams(
                (137 * density).toInt(),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val message = TextView(context).apply {
            text = "Moview\nVersi $version\n\nThis product uses the TMDB API but is not endorsed or certified by TMDB."
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 13f
            setLineSpacing(0f, 1.15f)
            setPadding(0, (14 * density).toInt(), 0, 0)
        }
        container.addView(logo)
        container.addView(message)
        AppBottomSheet.custom(
            context = context,
            title = "Tentang Moview",
            content = container,
            primaryText = "Tutup",
            cancelText = null
        ) { true }
    }

    private fun performLogout() {
        // Only proceed if fragment is still attached
        if (!isAdded) return
        
        // Clear login state and every cached account value, so the next
        // login can never inherit the previous user's avatar or profile data.
        val sharedPrefs = requireContext().getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
        sharedPrefs.edit().apply {
            putBoolean("isLoggedIn", false)
            remove("userEmail")
            remove("username")
            remove("authToken")
            remove("userId")
            remove("profilePhotoUrl")
            remove("tempProfilePhotoUri")
            apply()
        }
        AuthSession.clear()
        // Drop Glide's memory + disk cache as well: the previous account's
        // photos must not be shown from cache after switching accounts.
        Glide.get(requireContext()).clearMemory()
        Thread {
            runCatching { Glide.get(requireContext()).clearDiskCache() }
        }.start()
        // Clear any in-flight OTP verification state.
        com.komputerkit.moview.ui.auth.OtpStateStore.clear(requireContext())
        ChangePasswordOtpStore.clear(requireContext())
        TwoFactorFlowStore.clear()
        com.komputerkit.moview.util.AppCache.clear()
        
        // Navigate to login and clear the ENTIRE back stack so the hardware
        // back button exits the app instead of returning to the logged-out session.
        val navController = findNavController()
        val navOptions = androidx.navigation.NavOptions.Builder()
            .setPopUpTo(navController.graph.startDestinationId, true)
            .setEnterAnim(com.komputerkit.moview.R.anim.slide_in_left)
            .setExitAnim(com.komputerkit.moview.R.anim.slide_out_right)
            .setPopEnterAnim(com.komputerkit.moview.R.anim.slide_in_left)
            .setPopExitAnim(com.komputerkit.moview.R.anim.slide_out_right)
            .build()
        navController.navigate(R.id.loginFragment, null, navOptions)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ACCOUNT_INFO_EXPANDED, accountInfoExpanded)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        swipePager?.detach()
        swipePager = null
        changePwResendTimer?.cancel()
        changePwResendTimer = null
        _binding = null
    }

    private companion object {
        // Swipe behaviour lives in PagerSwipeGesture (same feel as the ticket-history pager).
        const val KEY_ACCOUNT_INFO_EXPANDED = "account_info_expanded"

        /** Bio limit, counted on the typed text (markup excluded). */
        const val BIO_MAX_LENGTH = 500
    }
}
