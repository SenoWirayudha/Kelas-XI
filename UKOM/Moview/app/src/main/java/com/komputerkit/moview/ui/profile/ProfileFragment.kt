package com.komputerkit.moview.ui.profile

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.FragmentProfileNewBinding
import com.komputerkit.moview.ui.lists.MyListsAdapter
import com.komputerkit.moview.util.SkeletonLoader
import com.komputerkit.moview.util.postponeEnterUntilLaidOut
import com.komputerkit.moview.util.runAfterEnterTransition
import com.komputerkit.moview.util.showSnackbar
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.util.SocialLink
import com.komputerkit.moview.ui.ticket.TicketHistoryActivity
import com.komputerkit.moview.util.TmdbImageUrl
import com.komputerkit.moview.util.loadProfilePhoto

class ProfileFragment : Fragment() {

    private var _binding: FragmentProfileNewBinding? = null
    private val binding get() = _binding!!
    
    private val args: ProfileFragmentArgs by navArgs()
    private val viewModel: ProfileViewModel by viewModels()
    
    private lateinit var favoriteMovieAdapter: FavoriteMovieAdapter
    private lateinit var recentActivityAdapter: RecentActivityAdapter
    private lateinit var pinnedListsAdapter: MyListsAdapter
    
    private var isOwnProfile = true
    private var targetUserId = 0
    private var isFollowing = false
    private var skeletonDismissed = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProfileNewBinding.inflate(inflater, container, false)
        return binding.root
    }
    
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        // Determine if viewing own profile or another user's
        val prefs = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
        val currentUserId = prefs.getInt("userId", 0)
        targetUserId = args.userId
        
        // If userId is 0 or same as current user, show own profile
        isOwnProfile = targetUserId == 0 || targetUserId == currentUserId
        
        if (isOwnProfile) {
            targetUserId = currentUserId
        }
        
        setupUI()
        setupRecyclerViews()
        setupObservers()
        setupClickListeners()
        setupScrollListener()
        setupNavigationResultListener()

        // Placeholder only for the first load; a recreated view (back-navigation)
        // already has the data in the ViewModel. While loading, the real content is
        // GONE (not just covered) so no stale UI can show through the pulse.
        if (skeletonDismissed) {
            binding.skeletonContainer.visibility = View.GONE
        } else {
            SkeletonLoader.show(binding.skeletonContainer, binding.swipeRefresh)
        }

        postponeEnterUntilLaidOut()

        // Defer the first load until the tab slide is done (list rebind would
        // otherwise happen mid-animation).
        runAfterEnterTransition {
            viewModel.loadProfileData(targetUserId)

            // Check follow status if viewing another user's profile
            if (!isOwnProfile) {
                val prefs = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
                val currentUserId = prefs.getInt("userId", 0)
                Log.d("ProfileFragment", "Checking follow status: currentUser=$currentUserId, target=$targetUserId")
                viewModel.checkFollowStatus(currentUserId, targetUserId)
            }
        }
        
        // Restore scroll position saved before navigating away
        binding.scrollView.post {
            binding.scrollView.scrollTo(0, viewModel.savedScrollY)
        }
    }
    
    override fun onResume() {
        super.onResume()
        Log.d("ProfileFragment", "onResume() - Reloading profile data")
        
        // Re-calculate isOwnProfile and targetUserId in case user switched accounts
        val prefs = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
        val currentUserId = prefs.getInt("userId", 0)
        val requestedUserId = args.userId
        
        // If userId is 0 or same as current user, show own profile
        isOwnProfile = requestedUserId == 0 || requestedUserId == currentUserId
        targetUserId = if (isOwnProfile) currentUserId else requestedUserId
        
        Log.d("ProfileFragment", "onResume() - currentUserId: $currentUserId, requestedUserId: $requestedUserId, targetUserId: $targetUserId, isOwnProfile: $isOwnProfile")
        
        // Reload profile data with correct userId. `force` bypasses the "already loaded"
        // guard so recent activity and the review/diary counters reflect an entry that was
        // just edited (e.g. a log turned into a review).
        viewModel.loadProfileData(targetUserId, force = true)
        
        // Reload follow status if viewing another user's profile
        if (!isOwnProfile) {
            viewModel.checkFollowStatus(currentUserId, targetUserId)
        }
    }
    
    private fun setupUI() {
        // Show/hide buttons based on whether viewing own profile and navigation source
        if (isOwnProfile) {
            // Own profile
            if (args.userId == 0) {
                // Opened from bottom nav (args.userId defaults to 0) - hide back, show settings
                binding.btnBack.visibility = View.GONE
                binding.btnSettings.visibility = View.VISIBLE
                binding.btnTicket.visibility = View.VISIBLE
            } else {
                // Navigated from followers/following/etc (args.userId explicitly set) - show back, hide settings
                binding.btnBack.visibility = View.VISIBLE
                binding.btnSettings.visibility = View.GONE
                binding.btnTicket.visibility = View.GONE
            }
            binding.btnFollow.visibility = View.GONE
        } else {
            // Other user's profile - show back and follow, hide settings
            binding.btnBack.visibility = View.VISIBLE
            binding.btnFollow.visibility = View.VISIBLE
            binding.btnSettings.visibility = View.GONE
            binding.btnTicket.visibility = View.GONE
        }
        
        // Initialize follow button state
        if (!isOwnProfile) {
            updateFollowButton()
        }
    }
    
    private fun hideSkeleton() {
        if (skeletonDismissed) return
        skeletonDismissed = true
        _binding?.let { SkeletonLoader.hide(it.skeletonContainer, it.swipeRefresh) }
    }

    private fun setupNavigationResultListener() {
        // Listen for profile update notification from EditProfileFragment
        findNavController().currentBackStackEntry?.savedStateHandle?.let { savedStateHandle ->
            savedStateHandle.getLiveData<Boolean>("profile_updated").observe(viewLifecycleOwner) { updated ->
                if (updated == true) {
                    // Reload profile data from API (use targetUserId which is set in onViewCreated/onResume)
                    viewModel.loadProfileData(targetUserId, force = true)
                    
                    // Get the profile photo URL directly from savedStateHandle
                    val photoUrl = savedStateHandle.get<String>("profile_photo_url")
                    Log.d("ProfileFragment", "Received profile_photo_url: $photoUrl")
                    
                    // Load the new photo using same strategy as poster/backdrop
                    binding.ivProfilePhoto.loadProfilePhoto(photoUrl)
                    
                    // Clear the flags
                    savedStateHandle.remove<Boolean>("profile_updated")
                    savedStateHandle.remove<String>("profile_photo_url")
                }
            }
        }
    }
    
    private fun reloadProfilePhotoFromPrefs() {
        if (!isAdded || _binding == null) return
        
        val prefs = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
        val profilePhotoUrl = prefs.getString("profilePhotoUrl", null)
        
        Log.d("ProfileFragment", "reloadProfilePhotoFromPrefs: URL = $profilePhotoUrl")
        
        // Use same loading strategy as poster/backdrop for reliability
        binding.ivProfilePhoto.loadProfilePhoto(profilePhotoUrl)
    }
    
    private fun setupRecyclerViews() {
        // Favorites - Grid with 4 columns
        favoriteMovieAdapter = FavoriteMovieAdapter(
            onMovieClick = { movie ->
                val action = ProfileFragmentDirections.actionProfileToMovieDetail(movie.id)
                findNavController().navigate(action)
            },
            onReviewClick = { reviewId ->
                val action = ProfileFragmentDirections.actionProfileToReviewDetail(
                    reviewId = reviewId,
                    isLog = false
                )
                findNavController().navigate(action)
            },
            onLogFilm = { movie ->
                val action = ProfileFragmentDirections.actionProfileToLogFilm(movie.id)
                findNavController().navigate(action)
            },
            onChangePoster = { movie, favoriteId ->
                val action = ProfileFragmentDirections.actionProfileToPosterBackdrop(
                    movieId = movie.id,
                    openBackdropsTab = false,
                    contextType = "favorites",
                    favoriteId = favoriteId ?: 0
                )
                findNavController().navigate(action)
            }
        )
        binding.rvFavorites.apply {
            adapter = favoriteMovieAdapter
            layoutManager = GridLayoutManager(requireContext(), 4)
            isNestedScrollingEnabled = false
        }
        
        // Recent Activity - Grid with 4 columns
        recentActivityAdapter = RecentActivityAdapter(
            onMovieClick = { entry ->
                val action = ProfileFragmentDirections.actionProfileToMovieDetail(entry.movie.id)
                findNavController().navigate(action)
            },
            onLongPressGoToFilm = { entry ->
                val action = ProfileFragmentDirections.actionProfileToMovieDetail(entry.movie.id)
                findNavController().navigate(action)
            },
            onReviewClick = { reviewId, diaryId ->
                val action = ProfileFragmentDirections.actionProfileToReviewDetail(
                    reviewId = reviewId,
                    isLog = false,
                    diaryId = diaryId
                )
                findNavController().navigate(action)
            },
            onLogClick = { diaryId ->
                val action = ProfileFragmentDirections.actionProfileToReviewDetail(
                    reviewId = diaryId,
                    isLog = true,
                    diaryId = diaryId
                )
                findNavController().navigate(action)
            },
            onLogFilm = { entry ->
                val action = ProfileFragmentDirections.actionProfileToLogFilm(entry.movie.id)
                findNavController().navigate(action)
            },
            onChangePoster = { entry ->
                val contextType = if (entry.hasReview) "reviews" else "logged"
                val action = ProfileFragmentDirections.actionProfileToPosterBackdrop(
                    entry.movie.id, false, contextType, 0, entry.id
                )
                findNavController().navigate(action)
            }
        )
        binding.rvRecentActivity.apply {
            adapter = recentActivityAdapter
            layoutManager = GridLayoutManager(requireContext(), 4)
            isNestedScrollingEnabled = false
        }

        // Pinned Lists: reuse the existing My List row (title + poster strip).
        pinnedListsAdapter = MyListsAdapter(
            onClick = { list ->
                findNavController().navigate(
                    R.id.action_profile_to_listDetail,
                    Bundle().apply { putInt("listId", list.id) }
                )
            },
            onLongClick = { }
        )
        binding.rvPinnedLists.apply {
            adapter = pinnedListsAdapter
            layoutManager = LinearLayoutManager(requireContext())
            isNestedScrollingEnabled = false
        }
    }
    
    private fun setupObservers() {
        // Pull-to-refresh spinner follows the ViewModel's loading state.
        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            binding.swipeRefresh.isRefreshing = loading
        }

        // Skeleton follows the single derived first-load flag: it only disappears
        // after header, stats, favorites, pinned lists and activity are all in.
        viewModel.initialLoading.observe(viewLifecycleOwner) { loading ->
            if (!loading) hideSkeleton()
        }

        viewModel.userName.observe(viewLifecycleOwner) { name ->
            Log.d("ProfileFragment", "Username observed: $name")
            binding.tvUserName.text = name
            binding.tvToolbarName.text = name  // Set toolbar name
        }

        viewModel.isOfficial.observe(viewLifecycleOwner) { official ->
            binding.ivOfficialBadge.visibility =
                if (official) View.VISIBLE else View.GONE
        }
        
        viewModel.pinnedLists.observe(viewLifecycleOwner) { lists ->
            pinnedListsAdapter.submitList(lists)
            binding.layoutPinnedLists.visibility =
                if (lists.isEmpty()) View.GONE else View.VISIBLE
        }

        viewModel.bio.observe(viewLifecycleOwner) { bio ->
            // Same renderer as the review text: bold / italic / underline / tappable
            // links, while legacy plain-text bios keep showing verbatim.
            val visible =
                com.komputerkit.moview.util.HtmlText.renderBioInto(binding.tvBio, bio)
            binding.tvBio.visibility = if (visible) View.VISIBLE else View.GONE
        }

        viewModel.location.observe(viewLifecycleOwner) { location ->
            binding.tvLocation.text = location
            // Hide location row (icon + text) if empty
            binding.layoutLocation.visibility = if (location.isNullOrBlank()) View.GONE else View.VISIBLE
            updateLocationSocialSpacing()
        }
        
        viewModel.socialLink.observe(viewLifecycleOwner) { link ->
            val info = SocialLink.parse(link)
            if (info == null) {
                binding.layoutSocial.visibility = View.GONE
                binding.layoutSocial.setOnClickListener(null)
            } else {
                binding.layoutSocial.visibility = View.VISIBLE
                binding.ivSocialIcon.setImageResource(info.iconRes)
                binding.tvSocialLink.text = info.label
                binding.layoutSocial.setOnClickListener { openSocialLink(info.url) }
            }
            updateLocationSocialSpacing()
        }
        
        viewModel.favoriteMovies.observe(viewLifecycleOwner) { movies ->
            favoriteMovieAdapter.submitList(movies)
        }
        
        viewModel.recentActivity.observe(viewLifecycleOwner) { activities ->
            recentActivityAdapter.submitList(activities)
        }
        
        viewModel.stats.observe(viewLifecycleOwner) { stats ->
            updateStats(stats)
        }
        
        // Profile photo dari API - use same loading strategy as poster/backdrop
        viewModel.profilePhotoUrl.observe(viewLifecycleOwner) { photoUrl ->
            Log.d("ProfileFragment", "Profile photo URL changed: $photoUrl")
            binding.ivProfilePhoto.loadProfilePhoto(photoUrl)
        }
        
        // Header background dari API dengan layout adjustment
        viewModel.backdropUrl.observe(viewLifecycleOwner) { backdropUrl ->
            val backdropContainer = binding.root.findViewById<View>(R.id.backdrop_container)
            val profilePhotoContainer = binding.root.findViewById<View>(R.id.profile_photo_container)
            
            if (!backdropUrl.isNullOrBlank()) {
                // Ada backdrop - tampilkan backdrop container
                if (backdropContainer != null) {
                    backdropContainer.visibility = View.VISIBLE
                    val params = backdropContainer.layoutParams
                    params.height = (200 * resources.displayMetrics.density).toInt()
                    backdropContainer.layoutParams = params
                }
                
                // Load backdrop image
                Glide.with(this)
                    .load(com.komputerkit.moview.util.ServerConfig.fixUrl(backdropUrl))
                    .into(binding.ivHeaderBg)
                
                // Profile photo overlap dengan backdrop
                if (profilePhotoContainer != null) {
                    val photoParams = profilePhotoContainer.layoutParams as ViewGroup.MarginLayoutParams
                    photoParams.topMargin = (-48 * resources.displayMetrics.density).toInt()
                    profilePhotoContainer.layoutParams = photoParams
                }
            } else {
                // Tidak ada backdrop - hide backdrop container, layout seperti Letterboxd
                if (backdropContainer != null) {
                    backdropContainer.visibility = View.GONE
                }
                
                // Profile photo tanpa overlap, margin top normal
                if (profilePhotoContainer != null) {
                    val photoParams = profilePhotoContainer.layoutParams as ViewGroup.MarginLayoutParams
                    photoParams.topMargin = (24 * resources.displayMetrics.density).toInt()
                    profilePhotoContainer.layoutParams = photoParams
                }
            }
        }
        
        // Observe follow status
        viewModel.isFollowing.observe(viewLifecycleOwner) { following ->
            Log.d("ProfileFragment", "Follow status changed: $following")
            isFollowing = following
            updateFollowButton()
        }
        
        // Observe follow action result
        viewModel.followActionResult.observe(viewLifecycleOwner) { result ->
            result?.let {
                when (it) {
                    is FollowActionResult.Success -> {
                        val message = if (it.isFollowing) "Following" else "Unfollowed"
                        showSnackbar(message, SnackbarType.SUCCESS)
                    }
                    is FollowActionResult.Error -> {
                        showSnackbar(it.message, SnackbarType.ERROR)
                    }
                }
                // Clear the result after processing
                viewModel.clearFollowActionResult()
            }
        }
    }
    
    private fun updateStats(stats: UserStats) {
        // Stats numbers
        binding.tvFilmsCount.text = formatNumber(stats.films)
        binding.tvDiaryCount.text = formatNumber(stats.diary)
        binding.tvReviewsCount.text = formatNumber(stats.reviews)
        binding.tvWatchlistCount.text = formatNumber(stats.watchlist)
        binding.tvListsCount.text = formatNumber(stats.lists)
        binding.tvLikesCount.text = formatNumber(stats.likes)
        binding.tvFollowersCount.text = formatNumber(stats.followers)
        binding.tvFollowingCount.text = formatNumber(stats.following)
        
        // Ratings distribution (10 buckets 0.5-5.0, vertical chart)
        binding.ratingChart.setBarColor(requireContext().getColor(R.color.star_rating))
        binding.ratingChart.setDistribution(stats.ratingDistribution)
        
        binding.tvTotalRatings.text = "TOTAL RATINGS: ${stats.totalRatings}"
    }
    
    private fun formatNumber(num: Int): String {
        return when {
            num >= 1000 -> String.format("%.1fk", num / 1000.0).replace(".0k", "k")
            else -> num.toString()
        }
    }
    
    private fun setupClickListeners() {
        binding.swipeRefresh.setOnRefreshListener {
            // Force a fresh read: recent activity and the review/diary counters change when
            // an entry is edited elsewhere (e.g. a log entry turned into a review).
            viewModel.loadProfileData(targetUserId, force = true)
        }

        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }
        
        binding.btnFollow.setOnClickListener {
            toggleFollow()
        }
        
        binding.btnSettings.setOnClickListener {
            // Explicit NavOptions: reuse the app's standard slide transition. Relying only on
            // the <action> attributes made the jump happen without any animation.
            val navOptions = androidx.navigation.NavOptions.Builder()
                .setEnterAnim(R.anim.slide_in_right)
                .setExitAnim(R.anim.slide_out_left)
                .setPopEnterAnim(R.anim.slide_in_left)
                .setPopExitAnim(R.anim.slide_out_right)
                .build()
            findNavController().navigate(
                R.id.action_profile_to_editProfile,
                null,
                navOptions
            )
        }

        binding.btnTicket.setOnClickListener {
            startActivity(Intent(requireContext(), TicketHistoryActivity::class.java))
        }
        
        // "More" button for recent activity → navigate to diary
        binding.btnMoreActivity.setOnClickListener {
            val action = ProfileFragmentDirections.actionProfileToDiary(targetUserId)
            findNavController().navigate(action)
        }
        
        binding.layoutFilms.setOnClickListener {
            val action = ProfileFragmentDirections.actionProfileToFilms(targetUserId)
            findNavController().navigate(action)
        }
        
        binding.layoutDiary.setOnClickListener {
            val action = ProfileFragmentDirections.actionProfileToDiary(targetUserId)
            findNavController().navigate(action)
        }
        
        binding.layoutReviews.setOnClickListener {
            val action = ProfileFragmentDirections.actionProfileToReview(targetUserId)
            findNavController().navigate(action)
        }
        
        binding.layoutWatchlist.setOnClickListener {
            val action = ProfileFragmentDirections.actionProfileToWatchlist(targetUserId)
            findNavController().navigate(action)
        }

        binding.layoutLists.setOnClickListener {
            val action = ProfileFragmentDirections.actionProfileToMyLists()
            findNavController().navigate(action)
        }
        
        binding.layoutLikes.setOnClickListener {
            val action = ProfileFragmentDirections.actionProfileToLikes(targetUserId)
            findNavController().navigate(action)
        }
        
        binding.layoutFollowers.setOnClickListener {
            val action = ProfileFragmentDirections.actionProfileToFollowers(targetUserId)
            findNavController().navigate(action)
        }
        
        binding.layoutFollowing.setOnClickListener {
            val action = ProfileFragmentDirections.actionProfileToFollowing(targetUserId)
            findNavController().navigate(action)
        }
    }
    
    private fun setupScrollListener() {
        binding.scrollView.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            // Threshold untuk menampilkan nama di toolbar (200dp dari header background)
            val threshold = 200 * resources.displayMetrics.density
            
            if (scrollY > threshold) {
                // Show name in toolbar with fade in
                binding.tvToolbarName.animate()
                    .alpha(1f)
                    .setDuration(200)
                    .start()
            } else {
                // Hide name in toolbar with fade out
                binding.tvToolbarName.animate()
                    .alpha(0f)
                    .setDuration(200)
                    .start()
            }
        }
    }
    
    private fun toggleFollow() {
        val prefs = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
        val currentUserId = prefs.getInt("userId", 0)
        
        if (currentUserId == 0 || targetUserId == 0) {
            showSnackbar("Unable to follow user", SnackbarType.ERROR)
            return
        }
        
        viewModel.toggleFollow(currentUserId, targetUserId)
    }
    
    private fun updateFollowButton() {
        Log.d("ProfileFragment", "Updating follow button. isFollowing = $isFollowing")
        if (isFollowing) {
            // Following state: green solid background, no border
            binding.btnFollow.text = "FOLLOWING"
            binding.btnFollow.setBackgroundColor(resources.getColor(R.color.success_green, null))
            binding.btnFollow.strokeWidth = 0
            binding.btnFollow.setTextColor(resources.getColor(R.color.white, null))
            Log.d("ProfileFragment", "Button set to FOLLOWING (green)")
        } else {
            // Follow state: transparent background with white border
            binding.btnFollow.text = "FOLLOW"
            binding.btnFollow.setBackgroundColor(resources.getColor(android.R.color.transparent, null))
            binding.btnFollow.strokeWidth = (1 * resources.displayMetrics.density).toInt()
            binding.btnFollow.strokeColor = resources.getColorStateList(R.color.white, null)
            binding.btnFollow.setTextColor(resources.getColor(R.color.white, null))
            Log.d("ProfileFragment", "Button set to FOLLOW (transparent border)")
        }
    }

    private fun updateLocationSocialSpacing() {
        val margin = if (binding.layoutLocation.visibility == View.VISIBLE) {
            (12 * resources.displayMetrics.density).toInt()
        } else 0
        val params = binding.layoutSocial.layoutParams as ViewGroup.MarginLayoutParams
        if (params.marginStart != margin) {
            params.marginStart = margin
            binding.layoutSocial.layoutParams = params
        }
    }

    private fun openSocialLink(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        try {
            startActivity(intent)
        } catch (e: Exception) {
            showSnackbar("Tidak ada aplikasi untuk membuka link ini", SnackbarType.ERROR)
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.savedScrollY = binding.scrollView.scrollY
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
