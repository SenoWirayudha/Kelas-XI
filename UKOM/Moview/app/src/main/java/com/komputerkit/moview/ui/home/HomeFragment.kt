package com.komputerkit.moview.ui.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SnapHelper
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.tabs.TabLayout
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.FragmentHomeNewBinding
import com.komputerkit.moview.util.SkeletonLoader
import com.komputerkit.moview.util.postponeEnterUntilLaidOut
import com.komputerkit.moview.util.runAfterEnterTransition
import com.komputerkit.moview.util.showSnackbar
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.ui.cinema.MovieScheduleActivity

class HomeFragment : Fragment(), SwipeRefreshLayout.OnRefreshListener {

    private var _binding: FragmentHomeNewBinding? = null
    private val binding get() = _binding!!
    
    private val viewModel: HomeViewModel by viewModels()
    
    private lateinit var movieCardAdapter: MovieCardAdapter
    private lateinit var friendActivityAdapter: FriendActivityNewAdapter
    private lateinit var nowShowingAdapter: TheatricalMovieAdapter
    private lateinit var upcomingAdapter: TheatricalMovieAdapter
    private lateinit var comingSoonAdapter: TheatricalMovieAdapter
    private lateinit var eventAdapter: com.komputerkit.moview.ui.event.EventCardAdapter
    private lateinit var popularWithFriendsAdapter: MovieCardAdapter
    private lateinit var filmInterestAdapter: MovieCardAdapter
    // Home > Review has two sections; section titles and rows share one list.
    // Rows reuse the Profile > Liked > Reviews card (ReviewAdapter + item_review).
    private lateinit var popularSectionHeaderAdapter: com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter
    private lateinit var popularSectionAdapter: com.komputerkit.moview.ui.review.ReviewAdapter
    private lateinit var friendsSectionHeaderAdapter: com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter
    private lateinit var friendsSectionAdapter: com.komputerkit.moview.ui.review.ReviewAdapter
    private lateinit var reviewsConcatAdapter: androidx.recyclerview.widget.ConcatAdapter
    // Home > List: same list row as Profile > Liked > Lists (MovieListsAdapter).
    private lateinit var popularListHeaderAdapter: com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter
    private lateinit var popularListAdapter: com.komputerkit.moview.ui.lists.MovieListsAdapter
    private lateinit var friendsListHeaderAdapter: com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter
    private lateinit var friendsListAdapter: com.komputerkit.moview.ui.lists.MovieListsAdapter
    private lateinit var friendsLikedListHeaderAdapter: com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter
    private lateinit var friendsLikedListAdapter: com.komputerkit.moview.ui.lists.MovieListsAdapter
    private lateinit var listsConcatAdapter: androidx.recyclerview.widget.ConcatAdapter
    private var snapHelper: SnapHelper? = null
    private var skeletonDismissed = false
    // Guards the tab listener while applySelectedHomeTab() sets the indicator.
    private var applyingSelectedTab = false
    // Scroll restore runs once per created view (the positions live in the ViewModel).
    private var reviewScrollRestored = false
    private var listScrollRestored = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeNewBinding.inflate(inflater, container, false)
        // A fresh view: allow the saved scroll positions to be applied again.
        reviewScrollRestored = false
        listScrollRestored = false
        return binding.root
    }

    override fun onResume() {
        super.onResume()
        clearResidualKeyboardState()
        viewModel.onTabResumed()
    }

    /**
     * Home owns no text input, so it must never be resized by the IME.
     *
     * Residual state that has to be cleared explicitly:
     *  - a fragment view still holding focus from the previous screen
     *    (the keyboard would reopen and resize this window),
     *  - ADJUST_RESIZE inherited from the activity (manifest) / from the OTP
     *    screen, which leaves the window keyboard-sized until recreation —
     *    this is what pushed the bottom navigation up,
     *  - a "fit system windows = false" flag set by an edge-to-edge screen.
     */
    private fun clearResidualKeyboardState() {
        if (_binding == null || !isAdded) return
        val root = binding.root

        root.clearFocus()
        (activity ?: return).window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        )
        if (!com.komputerkit.moview.util.WindowInsetsHelper.isEdgeToEdge) {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(
                requireActivity().window,
                true
            )
        }

        // Re-evaluate insets for the new window state and log the values so a
        // remaining offset can be diagnosed from logcat (tag NAVBAR_DEBUG).
        androidx.core.view.ViewCompat.requestApplyInsets(root)
        logNavbarInsets(root)
    }

    /** Temporary diagnostics for the "navbar pushed up" bug. Tag: NAVBAR_DEBUG. */
    private fun logNavbarInsets(root: View) {
        // On API 35+ the centralized inset listener already owns this view.
        if (!com.komputerkit.moview.util.WindowInsetsHelper.isEdgeToEdge) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
                val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
                val bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                )
                val imeVisible = insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())
                android.util.Log.d(
                    "NAVBAR_DEBUG",
                    "ime=${ime.bottom}px visible=$imeVisible " +
                        "systemBars(top=${bars.top},bottom=${bars.bottom})px " +
                        "rootBottom=${v.bottom} focused=${v.findFocus()?.javaClass?.simpleName}"
                )
                insets
            }
        }
        // One extra pass after layout so the numbers reflect the settled state.
        root.post {
            androidx.core.view.ViewCompat.requestApplyInsets(root)
            val nav = activity?.findViewById<View>(R.id.bottom_navigation)
            android.util.Log.d(
                "NAVBAR_DEBUG",
                "post: root(h=${root.height},bottom=${root.bottom}) " +
                    "navbar(y=${nav?.y},top=${nav?.top},bottom=${nav?.bottom},translationY=${nav?.translationY})"
            )
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        // Get user ID from SharedPreferences
        val prefs = requireContext().getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
        val userId = prefs.getInt("userId", 0)
        android.util.Log.d("HomeFragment", "Retrieved userId from SharedPreferences: $userId")
        
        // Same fragment powers two tabs: social-only Home and the Bioskop tab.
        val mode = arguments?.getString("mode") ?: "social"
        val isCinemaTab = mode == "cinema"
        binding.groupSocial.visibility = if (isCinemaTab) View.GONE else View.VISIBLE
        binding.groupCinema.visibility = if (isCinemaTab) View.VISIBLE else View.GONE
        // The tab bar only belongs to the Social/Review Home; the Bioskop tab has none.
        binding.homeTabLayout.visibility = if (isCinemaTab) View.GONE else View.VISIBLE
        binding.tvHeaderLabel.visibility = if (isCinemaTab) View.VISIBLE else View.GONE

        postponeEnterUntilLaidOut()

        // The bottom nav belongs to the activity, not to this layout: make sure
        // the window is back in its plain (non edge-to-edge) state and that the
        // IME cannot push it up, e.g. right after the OTP screen handed over
        // while the keyboard was still open.
        clearResidualKeyboardState()

        setupRecyclerViews()
        setupSwipeRefresh()
        setupTabs()
        observeViewModel()
        setupClickListeners()

        // Placeholder until the first payload lands; on back-navigation the data is
        // already cached so the skeleton is never shown again. While loading, the
        // real content is GONE (not just covered) so no stale UI can show through.
        val hasCachedData = !viewModel.popularMovies.value.isNullOrEmpty()
        if (skeletonDismissed || hasCachedData) {
            skeletonDismissed = true
            binding.skeletonContainer.visibility = View.GONE
            // Returning from a sub-screen / recreation: paint the restored tab AND
            // its content from the same source, before the first frame. Without
            // this the indicator showed the saved tab while the containers kept
            // their XML defaults (Social visible).
            applySelectedHomeTab()
        } else {
            SkeletonLoader.show(
                binding.skeletonContainer,
                binding.nestedScrollView,
                binding.layoutReviews,
                binding.layoutLists
            )
        }

        // Defer the first network load until the tab slide has finished so the
        // list rebind does not land in the middle of the animation.
        runAfterEnterTransition { viewModel.setUserId(userId) }

        // Restore scroll position saved before navigating away
        binding.nestedScrollView.post {
            binding.nestedScrollView.scrollTo(0, viewModel.savedScrollY)
        }

        // Reload when returning from artwork change
        findNavController().currentBackStackEntry?.savedStateHandle
            ?.getLiveData("artwork_saved", false)
            ?.observe(viewLifecycleOwner) { saved ->
                if (saved) {
                    findNavController().currentBackStackEntry?.savedStateHandle?.set("artwork_saved", false)
                    viewModel.refreshData()
                }
            }
    }

    private fun setupRecyclerViews() {
        // Setup Popular Movies RecyclerView (Horizontal)
        movieCardAdapter = MovieCardAdapter(
            onMovieClick = { movie ->
                navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onLogFilm = { movie ->
                navigateTo(R.id.logFilmFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onChangePoster = { movie ->
                navigateTo(R.id.posterBackdropFragment, Bundle().apply { putInt("movieId", movie.id) })
            }
        )
        binding.rvPopularMovies.apply {
            adapter = movieCardAdapter
            layoutManager = LinearLayoutManager(
                requireContext(),
                LinearLayoutManager.HORIZONTAL,
                false
            )
            // Tinggi mengikuti isi (wrap_content). Pengukuran setelah data masuk
            // dijaga oleh rvPopularMovies.post { requestLayout() } di observeViewModel.
            isNestedScrollingEnabled = false
            overScrollMode = RecyclerView.OVER_SCROLL_NEVER
        }

        // "Popular with Friends" and "Film Interest" reuse the popular poster row.
        popularWithFriendsAdapter = MovieCardAdapter(
            onMovieClick = { movie ->
                navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onLogFilm = { movie ->
                navigateTo(R.id.logFilmFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onChangePoster = { movie ->
                navigateTo(R.id.posterBackdropFragment, Bundle().apply { putInt("movieId", movie.id) })
            }
        )
        binding.rvPopularWithFriends.apply {
            adapter = popularWithFriendsAdapter
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            isNestedScrollingEnabled = false
            overScrollMode = RecyclerView.OVER_SCROLL_NEVER
        }

        filmInterestAdapter = MovieCardAdapter(
            onMovieClick = { movie ->
                navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onLogFilm = { movie ->
                navigateTo(R.id.logFilmFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onChangePoster = { movie ->
                navigateTo(R.id.posterBackdropFragment, Bundle().apply { putInt("movieId", movie.id) })
            }
        )
        binding.rvFilmInterest.apply {
            adapter = filmInterestAdapter
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            isNestedScrollingEnabled = false
            overScrollMode = RecyclerView.OVER_SCROLL_NEVER
        }

        // Setup Friend Activities RecyclerView (Horizontal)
        friendActivityAdapter = FriendActivityNewAdapter(
            onActivityClick = { activity ->
                android.util.Log.d("HomeFragment", "")
                android.util.Log.d("HomeFragment", "========================================")
                android.util.Log.d("HomeFragment", "=== CALLBACK INVOKED IN HOME FRAGMENT ===")
                android.util.Log.d("HomeFragment", "========================================")
                
                try {
                    android.util.Log.d("HomeFragment", "Activity received: ID=${activity.id}, Type=${activity.activityType}")
                    android.util.Log.d("HomeFragment", "hasReview=${activity.hasReview}, reviewId=${activity.reviewId}, diaryId=${activity.diaryId}")
                    android.util.Log.d("HomeFragment", "User: ${activity.user.username}, Movie: ${activity.movie.title}")
                    
                    // Navigate to Review Detail for both diary and review
                    val reviewId = if (activity.hasReview) activity.reviewId else activity.diaryId
                    val isLog = !activity.hasReview
                    
                    android.util.Log.d("HomeFragment", "Calculated: reviewId=$reviewId, isLog=$isLog")
                    
                    if (reviewId > 0) {
                        android.util.Log.d("HomeFragment", "ReviewId is valid, creating navigation action...")
                        navigateTo(
                            R.id.reviewDetailFragment,
                            Bundle().apply {
                                putInt("reviewId", reviewId)
                                putBoolean("isLog", isLog)
                            }
                        )
                        android.util.Log.d("HomeFragment", "Navigation command executed!")
                    } else {
                        android.util.Log.e("HomeFragment", "ERROR: Invalid reviewId: $reviewId")
                        showSnackbar("Cannot open this activity (invalid ID)", SnackbarType.ERROR)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("HomeFragment", "!!! EXCEPTION IN CALLBACK !!!", e)
                    e.printStackTrace()
                    showSnackbar("Error: ${e.message}", SnackbarType.ERROR)
                }
                
                android.util.Log.d("HomeFragment", "========================================")
            },
            onProfileClick = { activity ->
                try {
                    navigateTo(R.id.navigation_profile, Bundle().apply { putInt("userId", activity.user.id) })
                } catch (e: Exception) {
                    android.util.Log.e("HomeFragment", "Profile navigation error", e)
                }
            },
            onLongPressGoToFilm = { activity ->
                try {
                    navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", activity.movie.id) })
                } catch (e: Exception) {
                    android.util.Log.e("HomeFragment", "Movie detail navigation error", e)
                }
            },
            onLogFilm = { activity ->
                try {
                    navigateTo(R.id.logFilmFragment, Bundle().apply { putInt("movieId", activity.movie.id) })
                } catch (e: Exception) {
                    android.util.Log.e("HomeFragment", "Log film navigation error", e)
                }
            },
            onChangePoster = { activity ->
                try {
                    navigateTo(R.id.posterBackdropFragment, Bundle().apply { putInt("movieId", activity.movie.id) })
                } catch (e: Exception) {
                    android.util.Log.e("HomeFragment", "Change poster navigation error", e)
                }
            }
        )
        binding.rvFriendActivities.apply {
            adapter = friendActivityAdapter
            layoutManager = LinearLayoutManager(
                requireContext(),
                LinearLayoutManager.HORIZONTAL,
                false
            )
        }

        // Setup Now Showing RecyclerView (Horizontal)
        nowShowingAdapter = TheatricalMovieAdapter(
            onMovieClick = { movie ->
                navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onBuyTicketClick = { movie -> openMovieSchedule(movie) },
            onLongPressGoToFilm = { movie ->
                navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onLogFilm = { movie ->
                navigateTo(R.id.logFilmFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onChangePoster = { movie ->
                navigateTo(R.id.posterBackdropFragment, Bundle().apply { putInt("movieId", movie.id) })
            }
        )
        eventAdapter = com.komputerkit.moview.ui.event.EventCardAdapter { event ->
            navigateTo(R.id.eventDetailFragment, Bundle().apply { putInt("eventId", event.id) })
        }
        binding.rvEvents.apply {
            adapter = eventAdapter
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            // Vertical page scroll owns the vertical gesture; the row only snaps horizontally.
            isNestedScrollingEnabled = false
            overScrollMode = RecyclerView.OVER_SCROLL_NEVER
            if (snapHelper == null) {
                snapHelper = LinearSnapHelper().also { it.attachToRecyclerView(this) }
            }
        }

        binding.rvNowShowing.apply {
            adapter = nowShowingAdapter
            layoutManager = LinearLayoutManager(
                requireContext(), LinearLayoutManager.HORIZONTAL, false
            )
        }

        // Setup Upcoming RecyclerView (Horizontal)
        upcomingAdapter = TheatricalMovieAdapter(
            onMovieClick = { movie ->
                navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            showDateBadge = true,
            onLongPressGoToFilm = { movie ->
                navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onLogFilm = { movie ->
                navigateTo(R.id.logFilmFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onChangePoster = { movie ->
                navigateTo(R.id.posterBackdropFragment, Bundle().apply { putInt("movieId", movie.id) })
            }
        )
        binding.rvUpcoming.apply {
            adapter = upcomingAdapter
            layoutManager = LinearLayoutManager(
                requireContext(), LinearLayoutManager.HORIZONTAL, false
            )
        }

        // Setup Coming Soon RecyclerView (Horizontal)
        comingSoonAdapter = TheatricalMovieAdapter(
            onMovieClick = { movie ->
                navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            showDateBadge = true,
            onLongPressGoToFilm = { movie ->
                navigateTo(R.id.movieDetailFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onLogFilm = { movie ->
                navigateTo(R.id.logFilmFragment, Bundle().apply { putInt("movieId", movie.id) })
            },
            onChangePoster = { movie ->
                navigateTo(R.id.posterBackdropFragment, Bundle().apply { putInt("movieId", movie.id) })
            }
        )
        binding.rvComingSoon.apply {
            adapter = comingSoonAdapter
            layoutManager = LinearLayoutManager(
                requireContext(), LinearLayoutManager.HORIZONTAL, false
            )
        }

        // Home > Review: "Popular this week" + "New from friends", one flat list.
        // Rows are exactly the Profile > Liked > Reviews row (same component).
        popularSectionHeaderAdapter = com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter()
        popularSectionAdapter = createLikedStyleReviewAdapter()
        friendsSectionHeaderAdapter = com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter()
        friendsSectionAdapter = createLikedStyleReviewAdapter()

        popularSectionHeaderAdapter.submitList(listOf("Popular this week"))
        friendsSectionHeaderAdapter.submitList(listOf("New from friends"))

        reviewsConcatAdapter = androidx.recyclerview.widget.ConcatAdapter()
        binding.rvReviews.apply {
            adapter = reviewsConcatAdapter
            layoutManager = LinearLayoutManager(requireContext())
            setHasFixedSize(false)
        }

        // Home > List: three sections, same flat-list pattern as Home > Review.
        popularListHeaderAdapter = com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter()
        friendsListHeaderAdapter = com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter()
        friendsLikedListHeaderAdapter = com.komputerkit.moview.ui.home.adapter.SectionHeaderAdapter()
        popularListHeaderAdapter.submitList(listOf("Popular this week"))
        friendsListHeaderAdapter.submitList(listOf("New from friends"))
        friendsLikedListHeaderAdapter.submitList(listOf("Popular with friends"))

        popularListAdapter = createListRowAdapter()
        friendsListAdapter = createListRowAdapter()
        friendsLikedListAdapter = createListRowAdapter()

        listsConcatAdapter = androidx.recyclerview.widget.ConcatAdapter()
        binding.rvLists.apply {
            adapter = listsConcatAdapter
            layoutManager = LinearLayoutManager(requireContext())
            setHasFixedSize(false)
        }

    }

    /**
     * List row used by the Home > List sections: the same component as
     * Profile > Liked > Lists (MovieListsAdapter + item_film_list), opening the
     * existing list detail screen. Tapping the owner opens their profile.
     */
    private fun createListRowAdapter(): com.komputerkit.moview.ui.lists.MovieListsAdapter =
        com.komputerkit.moview.ui.lists.MovieListsAdapter(
            onClick = { list ->
                navigateTo(
                    R.id.listDetailFragment,
                    Bundle().apply {
                        putInt("listId", list.id)
                        putBoolean("openComments", false)
                    }
                )
            },
            onOwnerClick = { list ->
                if (list.userId > 0) {
                    navigateTo(
                        R.id.navigation_profile,
                        Bundle().apply { putInt("userId", list.userId) }
                    )
                }
            }
        )

    /**
     * Review row used by both Home > Review sections. Same component and config as
     * Profile > Liked > tab Reviews: poster on the left (long-press keeps the app's
     * existing poster actions bottom sheet), author avatar + @username, then title,
     * year, green stars, hearth icon and the 2-line review preview.
     */
    private fun createLikedStyleReviewAdapter(): com.komputerkit.moview.ui.review.ReviewAdapter =
        com.komputerkit.moview.ui.review.ReviewAdapter(
            onReviewClick = { review ->
                navigateTo(
                    R.id.reviewDetailFragment,
                    Bundle().apply {
                        putInt("reviewId", review.id)
                        putBoolean("isLog", false)
                    }
                )
            },
            onAuthorClick = { review ->
                if (review.userId > 0) {
                    navigateTo(
                        R.id.navigation_profile,
                        Bundle().apply { putInt("userId", review.userId) }
                    )
                }
            },
            // Hold-poster menu: these carry the FILM id (review.movie.id), never the
            // review id, so each action opens the right film screen.
            onLogFilm = { review ->
                navigateTo(
                    R.id.logFilmFragment,
                    Bundle().apply { putInt("movieId", review.movie.id) }
                )
            },
            onChangePoster = { review ->
                navigateTo(
                    R.id.posterBackdropFragment,
                    Bundle().apply { putInt("movieId", review.movie.id) }
                )
            }
        ).apply {
            showDate = false
            showAuthor = true
            // Someone else's review: spoilers stay behind the overlay.
            isOwnProfile = false
        }

    private fun observeViewModel() {
        viewModel.popularMovies.observe(viewLifecycleOwner) { movies ->
            android.util.Log.d("HomeFragment", "Popular movies received: ${movies.size} items")
            hideSkeleton()
            movieCardAdapter.submitList(movies)
            binding.rvPopularMovies.visibility = if (movies.isEmpty()) View.GONE else View.VISIBLE
            binding.rvPopularMovies.post {
                binding.rvPopularMovies.requestLayout()
            }
        }

        viewModel.popularWithFriends.observe(viewLifecycleOwner) { movies ->
            popularWithFriendsAdapter.submitList(movies)
            // Needs at least 3 films (and at least one followed friend) to be worth a row.
            binding.layoutPopularWithFriends.visibility =
                if (movies.size >= 3) View.VISIBLE else View.GONE
        }

        viewModel.filmInterest.observe(viewLifecycleOwner) { movies ->
            filmInterestAdapter.submitList(movies)
            binding.layoutFilmInterest.visibility = if (movies.isEmpty()) View.GONE else View.VISIBLE
        }

        viewModel.friendActivities.observe(viewLifecycleOwner) { activities ->            android.util.Log.d("HomeFragment", "Friend activities received: ${activities.size} items")
            if (activities.isEmpty()) {
                android.util.Log.d("HomeFragment", "No friend activities to display")
                binding.rvFriendActivities.visibility = View.GONE
            } else {
                android.util.Log.d("HomeFragment", "Displaying ${activities.size} friend activities")
                binding.rvFriendActivities.visibility = View.VISIBLE
                friendActivityAdapter.submitList(activities)
            }
        }
        
        viewModel.events.observe(viewLifecycleOwner) { events ->
            // Hide the whole section (title included) when there is no festival
            // event, instead of leaving an empty "Event Festival" heading.
            eventAdapter.submitList(events)
            binding.layoutEvents.visibility = if (events.isEmpty()) View.GONE else View.VISIBLE
        }

        viewModel.nowShowingMovies.observe(viewLifecycleOwner) { movies ->
            hideSkeleton()
            nowShowingAdapter.submitList(movies)
        }

        viewModel.upcomingMovies.observe(viewLifecycleOwner) { movies ->
            upcomingAdapter.submitList(movies)
        }

        viewModel.comingSoonMovies.observe(viewLifecycleOwner) { movies ->
            comingSoonAdapter.submitList(movies)
            binding.layoutComingSoon.visibility = if (movies.isEmpty()) View.GONE else View.VISIBLE
        }

        viewModel.popularReviews.observe(viewLifecycleOwner) { reviews ->
            popularSectionAdapter.submitList(reviews)
            renderReviewSections()
        }

        viewModel.friendsReviews.observe(viewLifecycleOwner) { reviews ->
            friendsSectionAdapter.submitList(reviews)
            renderReviewSections()
        }

        viewModel.reviewsLoaded.observe(viewLifecycleOwner) { renderReviewSections() }

        viewModel.popularLists.observe(viewLifecycleOwner) { lists ->
            popularListAdapter.submitList(lists)
            renderListSections()
        }

        viewModel.listsFromFriends.observe(viewLifecycleOwner) { lists ->
            friendsListAdapter.submitList(lists)
            renderListSections()
        }

        viewModel.listsPopularWithFriends.observe(viewLifecycleOwner) { lists ->
            friendsLikedListAdapter.submitList(lists)
            renderListSections()
        }

        viewModel.listsLoaded.observe(viewLifecycleOwner) { renderListSections() }

        viewModel.error.observe(viewLifecycleOwner) { error ->
            error?.let {
                android.util.Log.e("HomeFragment", "Error loading data: $it")
                hideSkeleton()
                showSnackbar(it, SnackbarType.ERROR)
            }
        }
        
        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            // The skeleton is the first-load indicator; the pull-to-refresh spinner
            // is only for later refreshes.
            binding.swipeRefresh.isRefreshing = isLoading == true && skeletonDismissed
            // First load finished (success or failure): never leave the skeleton up.
            if (isLoading == false) hideSkeleton()
        }
    }
    
    private fun hideSkeleton() {
        if (skeletonDismissed) return
        skeletonDismissed = true
        val b = _binding ?: return
        SkeletonLoader.hide(b.skeletonContainer)
        applySelectedHomeTab()
    }

    /**
     * Single source of truth for the Home tab: [HomeViewModel.homeTabPosition].
     * Both the TabLayout indicator and the content containers are driven from that
     * value, so they can never disagree after a restore.
     *
     * Home has three tabs that each keep their own container alive:
     * 0 = Social (scroll view), 1 = Review, 2 = List.
     */
    private fun applySelectedHomeTab() {
        val b = _binding ?: return
        val position = viewModel.homeTabPosition.coerceIn(0, 2)

        // Indicator: select without re-entering the listener's content switch.
        applyingSelectedTab = true
        if (b.homeTabLayout.selectedTabPosition != position) {
            b.homeTabLayout.getTabAt(position)?.select()
        }
        applyingSelectedTab = false

        // Content: exactly one container per position, no animation.
        b.nestedScrollView.visibility = if (position == 0) View.VISIBLE else View.GONE
        b.layoutReviews.visibility = if (position == 1) View.VISIBLE else View.GONE
        b.layoutLists.visibility = if (position == 2) View.VISIBLE else View.GONE

        when (position) {
            1 -> {
                viewModel.ensurePopularReviews()
                restoreReviewScrollIfNeeded()
            }
            2 -> {
                viewModel.ensureHomeLists()
                restoreListScrollIfNeeded()
            }
        }
    }

    /** Applies the saved Review tab scroll offset once the rows are there. */
    private fun restoreReviewScrollIfNeeded() {
        if (reviewScrollRestored || _binding == null) return
        val hasRows = !viewModel.popularReviews.value.isNullOrEmpty() ||
            !viewModel.friendsReviews.value.isNullOrEmpty()
        if (!hasRows) return

        reviewScrollRestored = true
        binding.rvReviews.post {
            (binding.rvReviews.layoutManager as? LinearLayoutManager)
                ?.scrollToPositionWithOffset(viewModel.reviewScrollPosition, viewModel.reviewScrollOffset)
        }
    }

    /** Applies the saved List tab scroll offset once the rows are there. */
    private fun restoreListScrollIfNeeded() {
        if (listScrollRestored || _binding == null) return
        val hasRows = !viewModel.popularLists.value.isNullOrEmpty() ||
            !viewModel.listsFromFriends.value.isNullOrEmpty() ||
            !viewModel.listsPopularWithFriends.value.isNullOrEmpty()
        if (!hasRows) return

        listScrollRestored = true
        binding.rvLists.post {
            (binding.rvLists.layoutManager as? LinearLayoutManager)
                ?.scrollToPositionWithOffset(viewModel.listScrollPosition, viewModel.listScrollOffset)
        }
    }

    private fun setupSwipeRefresh() {
        binding.swipeRefresh.setOnRefreshListener(this)
    }

    private fun setupTabs() {
        binding.homeTabLayout.addTab(binding.homeTabLayout.newTab().setText("Social"))
        binding.homeTabLayout.addTab(binding.homeTabLayout.newTab().setText("Review"))
        binding.homeTabLayout.addTab(binding.homeTabLayout.newTab().setText("List"))

        // Only records the selection: applySelectedHomeTab() owns both the
        // indicator and the content, and it runs from the restored tab value.
        binding.homeTabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                viewModel.homeTabPosition = tab.position
                if (applyingSelectedTab) return
                // While the skeleton is up the content stays GONE; hideSkeleton()
                // reveals the correct container for the selected tab.
                if (!skeletonDismissed) return
                applySelectedHomeTab()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    /**
     * Shows/hides each Home > Review section as a whole: an empty section takes
     * its title with it, so only sections with rows are listed.
     */
    private fun renderReviewSections() {
        if (_binding == null) return

        val popular = viewModel.popularReviews.value.orEmpty()
        val friends = viewModel.friendsReviews.value.orEmpty()

        applyReviewSection(popularSectionHeaderAdapter, popular.isNotEmpty())
        applyReviewSection(popularSectionAdapter, popular.isNotEmpty())
        applyReviewSection(friendsSectionHeaderAdapter, friends.isNotEmpty())
        applyReviewSection(friendsSectionAdapter, friends.isNotEmpty())

        updateReviewsEmpty()
        restoreReviewScrollIfNeeded()
    }

    private fun applyReviewSection(adapter: RecyclerView.Adapter<*>, show: Boolean) {
        val attached = reviewsConcatAdapter.adapters.contains(adapter)
        when {
            show && !attached -> reviewsConcatAdapter.addAdapter(adapter)
            !show && attached -> reviewsConcatAdapter.removeAdapter(adapter)
        }
    }

    private fun updateReviewsEmpty() {
        val empty = viewModel.reviewsLoaded.value == true &&
            viewModel.popularReviews.value.isNullOrEmpty() &&
            viewModel.friendsReviews.value.isNullOrEmpty()
        binding.tvReviewsEmpty.visibility = if (empty) View.VISIBLE else View.GONE
    }

    /**
     * Shows/hides each Home > List section as a whole (an empty section takes its
     * title with it). All three empty -> the short empty state is shown.
     */
    private fun renderListSections() {
        if (_binding == null) return

        val popular = viewModel.popularLists.value.orEmpty()
        val friends = viewModel.listsFromFriends.value.orEmpty()
        val friendsLiked = viewModel.listsPopularWithFriends.value.orEmpty()

        applyListSection(popularListHeaderAdapter, popular.isNotEmpty())
        applyListSection(popularListAdapter, popular.isNotEmpty())
        applyListSection(friendsListHeaderAdapter, friends.isNotEmpty())
        applyListSection(friendsListAdapter, friends.isNotEmpty())
        applyListSection(friendsLikedListHeaderAdapter, friendsLiked.isNotEmpty())
        applyListSection(friendsLikedListAdapter, friendsLiked.isNotEmpty())

        val loaded = viewModel.listsLoaded.value == true
        binding.tvListsEmpty.visibility =
            if (loaded && popular.isEmpty() && friends.isEmpty() && friendsLiked.isEmpty()) {
                View.VISIBLE
            } else View.GONE

        restoreListScrollIfNeeded()
    }

    private fun applyListSection(adapter: RecyclerView.Adapter<*>, show: Boolean) {
        val attached = listsConcatAdapter.adapters.contains(adapter)
        when {
            show && !attached -> listsConcatAdapter.addAdapter(adapter)
            !show && attached -> listsConcatAdapter.removeAdapter(adapter)
        }
    }
    
    private fun setupClickListeners() {
        binding.btnSeeAll.setOnClickListener {
            android.util.Log.d("HomeFragment", "See All Popular clicked")
            navigateTo(R.id.popularMoviesFragment)
        }
        
        binding.btnSeeAllFriends.setOnClickListener {
            android.util.Log.d("HomeFragment", "See All Friends clicked")
            navigateTo(R.id.friendActivitiesFragment)
        }
        binding.btnSeeAllNowShowing.setOnClickListener {
            navigateTo(R.id.nowShowingFragment)
        }

        binding.btnSeeAllUpcoming.setOnClickListener {
            navigateTo(R.id.upcomingFragment)
        }

        binding.btnSeeAllComingSoon.setOnClickListener {
            navigateTo(R.id.comingSoonFragment)
        }
    }

    /** Works from both the Home and Bioskop tabs (same fragment, different destinations). */
    private fun navigateTo(destinationId: Int, args: Bundle? = null) {
        try {
            // Reuse the app's standard slide transition for every jump from this tab.
            val options = androidx.navigation.NavOptions.Builder()
                .setEnterAnim(R.anim.slide_in_right)
                .setExitAnim(R.anim.slide_out_left)
                .setPopEnterAnim(R.anim.slide_in_left)
                .setPopExitAnim(R.anim.slide_out_right)
                .build()
            findNavController().navigate(destinationId, args, options)
        } catch (e: Exception) {
            android.util.Log.e("HomeFragment", "Navigation error to $destinationId", e)
        }
    }

    override fun onRefresh() {
        android.util.Log.d("HomeFragment", "Refreshing home data")
        viewModel.refreshData()
        viewModel.loadEvents()
    }

    private fun openMovieSchedule(movie: com.komputerkit.moview.data.model.TheatricalMovie) {
        val intent = Intent(requireContext(), MovieScheduleActivity::class.java).apply {
            putExtra(MovieScheduleActivity.EXTRA_MOVIE_ID, movie.id)
            putExtra(MovieScheduleActivity.EXTRA_MOVIE_TITLE, com.komputerkit.moview.util.CinemaTitle.format(movie.title, movie.programName))
            putExtra(MovieScheduleActivity.EXTRA_POSTER_URL, movie.posterUrl ?: "")
            putExtra(MovieScheduleActivity.EXTRA_BACKDROP_URL, "")
            putExtra(MovieScheduleActivity.EXTRA_RATING, 0.0)
            putExtra(MovieScheduleActivity.EXTRA_AGE_RATING, movie.ageRating ?: "")
            putExtra(MovieScheduleActivity.EXTRA_LSF_RATING, movie.lsfRating ?: "")
            putExtra(MovieScheduleActivity.EXTRA_GENRE, movie.genre ?: "")
            putExtra(MovieScheduleActivity.EXTRA_DURATION, "")
            putExtra(MovieScheduleActivity.EXTRA_DIRECTOR, "")
            putExtra(MovieScheduleActivity.EXTRA_IS_PREORDER, movie.isPreorder)
        }
        startActivity(intent)
    }

    private fun openTixIdApp() {
        val url = "https://app.tix.id/cities"
        val tixPackage = "id.tix.app"
        try {
            requireContext().packageManager.getPackageInfo(tixPackage, 0)
            // TIX ID is installed — open it directly
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage(tixPackage)
            }
            startActivity(intent)
        } catch (e: PackageManager.NameNotFoundException) {
            // Not installed — fall back to browser
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    override fun onStop() {
        super.onStop()
        // Save scroll position so it can be restored when returning from a sub-screen
        viewModel.savedScrollY = binding.nestedScrollView.scrollY

        // Same for the two list tabs (first visible row + pixel offset).
        saveListScroll(binding.rvReviews, isReviewTab = true)
        saveListScroll(binding.rvLists, isReviewTab = false)
    }

    private fun saveListScroll(recycler: RecyclerView, isReviewTab: Boolean) {
        val layoutManager = recycler.layoutManager as? LinearLayoutManager ?: return
        val position = layoutManager.findFirstVisibleItemPosition()
        if (position == RecyclerView.NO_POSITION) return

        val offset = (layoutManager.findViewByPosition(position)?.top ?: 0) - recycler.paddingTop
        if (isReviewTab) {
            viewModel.reviewScrollPosition = position
            viewModel.reviewScrollOffset = offset
        } else {
            viewModel.listScrollPosition = position
            viewModel.listScrollOffset = offset
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
