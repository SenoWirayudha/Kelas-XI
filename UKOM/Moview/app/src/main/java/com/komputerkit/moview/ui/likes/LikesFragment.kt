package com.komputerkit.moview.ui.likes

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.tabs.TabLayout
import com.komputerkit.moview.databinding.FragmentLikesBinding
import com.komputerkit.moview.ui.common.DurationFilter
import com.komputerkit.moview.ui.common.FilterSheetDialog
import com.komputerkit.moview.ui.common.FilterSheetOptions
import com.komputerkit.moview.ui.common.FilterSheetResult
import com.komputerkit.moview.ui.films.FilmGridAdapter
import com.komputerkit.moview.ui.common.LoadingFooterAdapter
import com.komputerkit.moview.ui.common.PagedList
import com.komputerkit.moview.ui.common.RatingSource
import com.komputerkit.moview.ui.lists.MovieListsAdapter
import com.komputerkit.moview.ui.review.ReviewAdapter
import com.komputerkit.moview.util.ScrollStateHelper

class LikesFragment : Fragment() {

    private var _binding: FragmentLikesBinding? = null
    private val binding get() = _binding!!
    private val args: LikesFragmentArgs by navArgs()
    
    private val viewModel: LikesViewModel by viewModels()
    private lateinit var filmGridAdapter: FilmGridAdapter
    private lateinit var reviewsAdapter: ReviewAdapter
    private lateinit var listsAdapter: MovieListsAdapter
    private var listFooter: LoadingFooterAdapter? = null
    private var reviewsFooter: LoadingFooterAdapter? = null
    private var listsFooter: LoadingFooterAdapter? = null
    private var targetUserId = 0
    private var swipePager: com.komputerkit.moview.ui.common.SwipeTabPager? = null

    /** Single source of truth: the ViewModel (restored tab + per-tab scroll). */
    private var currentTab: Int
        get() = viewModel.tabPosition.coerceIn(TAB_FILMS, TAB_LISTS)
        set(value) {
            viewModel.tabPosition = value
        }

    /** Tabs whose saved scroll has already been applied to this view. */
    private val restoredScrollTabs = mutableSetOf<Int>()
    private var genreOptions: List<String> = emptyList()
    private var countryOptions: List<String> = emptyList()
    private var languageOptions: List<String> = emptyList()
    private var themeOptions: List<String> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLikesBinding.inflate(inflater, container, false)
        restoredScrollTabs.clear()
        return binding.root
    }
    
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        // Get userId from args or use current user
        val prefs = requireContext().getSharedPreferences("MoviewPrefs", Context.MODE_PRIVATE)
        val currentUserId = prefs.getInt("userId", 0)
        targetUserId = if (args.userId > 0) args.userId else currentUserId
        
        viewModel.loadLikes(targetUserId)
        
        setupRecyclerView()
        setupTabs()
        setupObservers()
        setupClickListeners()
        setupSwipeBetweenTabs()
    }

    /**
     * Swipe the content (or tap the tabs) to move between Films / Reviews / Lists.
     * Shared component: same gesture as Edit Profile's tab swipe, with a continuous
     * indicator. Tab data/logic is untouched — a commit only taps the tab.
     */
    private fun setupSwipeBetweenTabs() {
        swipePager = com.komputerkit.moview.ui.common.SwipeTabPager(
            context = requireContext(),
            tabLayout = binding.tabLayout,
            tabCount = { binding.tabLayout.tabCount },
            currentIndex = { binding.tabLayout.selectedTabPosition },
            pagesForTab = { index ->
                when (index) {
                    TAB_REVIEWS -> listOf(binding.rvLikedReviews)
                    TAB_LISTS -> listOf(binding.rvLikedLists)
                    else -> listOf(binding.rvLikes)
                }
            },
            selectTab = { position -> binding.tabLayout.getTabAt(position)?.select() },
            isBlocked = { event ->
                com.komputerkit.moview.ui.common.SwipeTabPager
                    .isOverHorizontalScroller(binding.root, event)
            },
            // Each tab has its own list + loader, so the neighbour can be prefetched while
            // the finger is still dragging (the loaders are cached by key).
            onPageNeeded = { tab ->
                when (tab) {
                    TAB_REVIEWS -> viewModel.loadLikedReviews(targetUserId)
                    TAB_LISTS -> viewModel.loadLikedLists(targetUserId)
                }
            }
        ).apply {
            attach(binding.rvLikes, binding.rvLikedReviews, binding.rvLikedLists)
            // Empty state / padding around the list must swipe too.
            attachTo(binding.root)
        }
    }
    
    // No reload on resume: the ViewModel keeps the loaded pages, so coming back
    // from a film detail must not refetch page 1 (which reset the list + scroll).
    
    private fun setupRecyclerView() {
        filmGridAdapter = FilmGridAdapter(
            onMovieClick = { movie ->
                // If has review, go to review detail, otherwise go to movie detail
                if (movie.hasReview && movie.reviewId > 0) {
                    val action = LikesFragmentDirections.actionLikesToReviewDetail(movie.reviewId)
                    findNavController().navigate(action)
                } else {
                    val action = LikesFragmentDirections.actionLikesToMovieDetail(movie.id)
                    findNavController().navigate(action)
                }
            },
            onLongPressGoToFilm = { movie ->
                val action = LikesFragmentDirections.actionLikesToMovieDetail(movie.id)
                findNavController().navigate(action)
            },
            onReviewClick = { movie ->
                val action = LikesFragmentDirections.actionLikesToReviewDetail(movie.reviewId)
                findNavController().navigate(action)
            },
            onLogFilm = { movie ->
                val action = LikesFragmentDirections.actionLikesToLogFilm(movie.id)
                findNavController().navigate(action)
            },
            onChangePoster = { movie ->
                val action = LikesFragmentDirections.actionLikesToPosterBackdrop(movie.id, false)
                findNavController().navigate(action)
            }
        )
        
        binding.rvLikes.layoutManager = GridLayoutManager(requireContext(), 4)
        listFooter = PagedList.setup(
            binding.rvLikes,
            filmGridAdapter,
            prefetchThreshold = 8
        ) {
            viewModel.loadMore(targetUserId)
        }

        // Liked reviews: the My Reviews row, with the upload date hidden and the
        // review's author (avatar + @username) shown above the content.
        reviewsAdapter = ReviewAdapter(
            onReviewClick = { review ->
                val action = LikesFragmentDirections.actionLikesToReviewDetail(review.id)
                findNavController().navigate(action)
            },
            onAuthorClick = { review ->
                if (review.userId > 0) {
                    val action = LikesFragmentDirections.actionLikesToProfile(review.userId)
                    findNavController().navigate(action)
                }
            }
        ).apply {
            showDate = false
            showAuthor = true
            // Someone else's review: spoilers stay behind the overlay.
            isOwnProfile = false
        }
        binding.rvLikedReviews.layoutManager = LinearLayoutManager(requireContext())
        reviewsFooter = PagedList.setup(
            binding.rvLikedReviews,
            reviewsAdapter,
            prefetchThreshold = 6
        ) {
            viewModel.loadMoreLikedReviews(targetUserId)
        }

        // Liked lists: the same row the film's Lists screen uses.
        listsAdapter = MovieListsAdapter(
            onClick = { list ->
                val action = LikesFragmentDirections.actionLikesToListDetail(list.id, false)
                findNavController().navigate(action)
            },
            onOwnerClick = { list ->
                val action = LikesFragmentDirections.actionLikesToProfile(list.userId)
                findNavController().navigate(action)
            }
        )
        binding.rvLikedLists.layoutManager = LinearLayoutManager(requireContext())
        listsFooter = PagedList.setup(
            binding.rvLikedLists,
            listsAdapter,
            prefetchThreshold = 6
        ) {
            viewModel.loadMoreLikedLists(targetUserId)
        }
    }

    /** Films (the original grid) / Reviews / Lists, styled like the other tabs. */
    private fun setupTabs() {
        TAB_TITLES.forEach { title ->
            binding.tabLayout.addTab(binding.tabLayout.newTab().setText(title))
        }

        // Restore the remembered tab BEFORE the listener exists: the indicator is
        // already correct on the first frame and index 0 never overwrites it.
        binding.tabLayout.getTabAt(currentTab)?.select()

        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                currentTab = tab.position
                showTab(tab.position)
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) = Unit

            override fun onTabReselected(tab: TabLayout.Tab?) = Unit
        })

        // Run the restored tab's own work (no listener was attached for it yet).
        showTab(currentTab)
    }

    /** Same work a tab tap does: load that tab's source and refresh the content. */
    private fun showTab(position: Int) {
        when (position) {
            TAB_REVIEWS -> viewModel.loadLikedReviews(targetUserId)
            TAB_LISTS -> viewModel.loadLikedLists(targetUserId)
        }
        // The filter sheet only applies to the film grid.
        binding.btnFilter.isVisible = position == TAB_FILMS
        updateTabUi()
    }

    /** Shows the active tab's list (or its empty state) and the matching loader. */
    private fun updateTabUi() {
        val films = viewModel.likes.value.orEmpty()
        val reviews = viewModel.likedReviews.value.orEmpty()
        val lists = viewModel.likedLists.value.orEmpty()

        binding.rvLikes.isVisible = currentTab == TAB_FILMS
        binding.rvLikedReviews.isVisible = currentTab == TAB_REVIEWS
        binding.rvLikedLists.isVisible = currentTab == TAB_LISTS

        val loading = when (currentTab) {
            TAB_REVIEWS -> viewModel.isLoadingReviews.value == true
            TAB_LISTS -> viewModel.isLoadingLists.value == true
            else -> viewModel.isLoading.value == true
        }
        val count = when (currentTab) {
            TAB_REVIEWS -> reviews.size
            TAB_LISTS -> lists.size
            else -> films.size
        }

        binding.progressBar.isVisible = loading && count == 0

        val empty = !loading && count == 0
        binding.emptyState.isVisible = empty
        if (empty) {
            val title = when (currentTab) {
                TAB_REVIEWS -> "Belum ada review yang kamu sukai."
                TAB_LISTS -> "Belum ada list yang kamu sukai."
                else -> "No liked films yet"
            }
            val subtitle = when (currentTab) {
                TAB_REVIEWS -> "Review yang kamu sukai akan muncul di sini"
                TAB_LISTS -> "List yang kamu sukai akan muncul di sini"
                else -> "Start liking films to see them here"
            }
            binding.tvEmptyTitle.text = title
            binding.tvEmptySubtitle.text = subtitle
        }
    }
    
    private fun setupObservers() {
        viewModel.isLoadingMore.observe(viewLifecycleOwner) { loading ->
            listFooter?.setVisible(loading)
        }
        viewModel.likes.observe(viewLifecycleOwner) { films ->
            filmGridAdapter.submitList(films)
            updateTabUi()
            restoreScrollOnce(binding.rvLikes, TAB_FILMS)
            // Large-DPI screens: pull the next page while the viewport is not full.
            PagedList.autoLoadIfNotFilled(binding.rvLikes) { viewModel.loadMore(targetUserId) }
        }
        
        viewModel.isLoading.observe(viewLifecycleOwner) { _ ->
            updateTabUi()
        }

        // Liked reviews tab
        viewModel.isLoadingMoreReviews.observe(viewLifecycleOwner) { loading ->
            reviewsFooter?.setVisible(loading)
        }
        viewModel.likedReviews.observe(viewLifecycleOwner) { reviews ->
            reviewsAdapter.submitList(reviews)
            updateTabUi()
            restoreScrollOnce(binding.rvLikedReviews, TAB_REVIEWS)
            PagedList.autoLoadIfNotFilled(binding.rvLikedReviews) {
                viewModel.loadMoreLikedReviews(targetUserId)
            }
        }
        viewModel.isLoadingReviews.observe(viewLifecycleOwner) { _ -> updateTabUi() }

        // Liked lists tab
        viewModel.isLoadingMoreLists.observe(viewLifecycleOwner) { loading ->
            listsFooter?.setVisible(loading)
        }
        viewModel.likedLists.observe(viewLifecycleOwner) { lists ->
            listsAdapter.submitList(lists)
            updateTabUi()
            restoreScrollOnce(binding.rvLikedLists, TAB_LISTS)
            PagedList.autoLoadIfNotFilled(binding.rvLikedLists) {
                viewModel.loadMoreLikedLists(targetUserId)
            }
        }
        viewModel.isLoadingLists.observe(viewLifecycleOwner) { _ -> updateTabUi() }

        viewModel.genres.observe(viewLifecycleOwner) { genreOptions = it }
        viewModel.countries.observe(viewLifecycleOwner) { countryOptions = it }
        viewModel.languages.observe(viewLifecycleOwner) { languageOptions = it }
        viewModel.themes.observe(viewLifecycleOwner) { themeOptions = it }
    }
    
    private fun setupClickListeners() {
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnFilter.setOnClickListener {
            showFilterSheet(FilterSheetDialog.Category.DATE)
        }
    }

    private fun showFilterSheet(initialCategory: FilterSheetDialog.Category) {
        FilterSheetDialog(
            context = requireContext(),
            options = FilterSheetOptions(
                genres = genreOptions,
                themes = themeOptions,
                languages = languageOptions,
                countries = countryOptions,
                productionHouses = viewModel.availableProductionHouses(),
                years = viewModel.availableYears(),
                // Hide an option when this page's payload has no data for it.
                sortOptions = if (viewModel.supportsPopularitySort()) {
                    listOf(FilterSheetDialog.SORT_POPULARITY_ALL_TIME)
                } else {
                    emptyList()
                },
                durationOptions = if (viewModel.supportsDurationFilter()) {
                    FilterSheetDialog.DURATION_OPTIONS
                } else {
                    emptyList()
                },
                dateOptions = listOf("Date Liked")
            ),
            initial = FilterSheetResult(
                genre = viewModel.currentGenre(),
                theme = viewModel.currentTheme(),
                language = viewModel.currentLanguage(),
                country = viewModel.currentCountry(),
                releaseYearChoice = viewModel.currentReleaseYearChoice(),
                ratingChoice = viewModel.currentRatingChoice(),
                year = viewModel.currentYear(),
                dateChoice = viewModel.currentDateChoice(),
                sortChoice = viewModel.currentSortChoice(),
                durationChoice = viewModel.currentDurationChoice()
            ),
            initialCategory = initialCategory,
            enabledCategories = setOf(
                FilterSheetDialog.Category.GENRE,
                FilterSheetDialog.Category.THEME,
                FilterSheetDialog.Category.LANGUAGE,
                FilterSheetDialog.Category.COUNTRY,
                FilterSheetDialog.Category.PRODUCTION_HOUSE,
                FilterSheetDialog.Category.RELEASE_YEAR,
                FilterSheetDialog.Category.RATING,
                FilterSheetDialog.Category.YEAR,
                FilterSheetDialog.Category.DATE,
                FilterSheetDialog.Category.SORT,
                FilterSheetDialog.Category.DURATION
            ),
            onApply = { result ->
                viewModel.setGenre(result.genre)
                viewModel.setTheme(result.theme)
                viewModel.setCountry(result.country)
                viewModel.setLanguage(result.language)
                viewModel.setProductionHouse(result.productionHouse)
                viewModel.setDurationFilter(
                    when (result.durationChoice) {
                        FilterSheetDialog.DURATION_FEATURE -> DurationFilter.FEATURE_LENGTH
                        FilterSheetDialog.DURATION_SHORT -> DurationFilter.SHORT_FILM
                        else -> null
                    }
                )

                when (result.sortChoice) {
                    FilterSheetDialog.SORT_POPULARITY_ALL_TIME -> viewModel.sortByPopularity()
                    null -> Unit
                }

                when (result.dateChoice) {
                    "Date Liked" -> viewModel.sortByDateLiked()
                    null -> Unit
                }

                when (result.releaseYearChoice) {
                    "Newest First" -> viewModel.sortByReleaseYear(descending = true)
                    "Earliest First" -> viewModel.sortByReleaseYear(descending = false)
                    null -> Unit
                }

                when (result.ratingChoice) {
                    "Highest Rated: Average" -> viewModel.sortByHighestRated(RatingSource.AVERAGE)
                    "Highest Rated: Your" -> viewModel.sortByHighestRated(RatingSource.YOUR)
                    "Lowest Rated: Average" -> viewModel.sortByLowestRated(RatingSource.AVERAGE)
                    "Lowest Rated: Your" -> viewModel.sortByLowestRated(RatingSource.YOUR)
                    null -> Unit
                }

                result.year?.let {
                    viewModel.setYear(it)
                } ?: run {
                    viewModel.setYear(null)
                }
            }
        ).show()
    }

    override fun onStop() {
        super.onStop()
        storeScroll(binding.rvLikes, TAB_FILMS)
        storeScroll(binding.rvLikedReviews, TAB_REVIEWS)
        storeScroll(binding.rvLikedLists, TAB_LISTS)
    }

    /** Remembers this tab's first visible row so the restore lands in the same place. */
    private fun storeScroll(recycler: androidx.recyclerview.widget.RecyclerView, tab: Int) {
        // A tab that was never laid out has no children; keep its previous value.
        if (recycler.childCount == 0) return
        val state = ScrollStateHelper.save(recycler)
        viewModel.storeScroll(tab, state.first, state.second)
    }

    /** Applies the saved offset once per view, so scrolling later is not overridden. */
    private fun restoreScrollOnce(recycler: androidx.recyclerview.widget.RecyclerView, tab: Int) {
        if (!restoredScrollTabs.add(tab)) return
        val state = viewModel.savedScroll(tab) ?: return
        recycler.post { ScrollStateHelper.restore(recycler, state) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        swipePager?.detach()
        swipePager = null
        _binding = null
    }

    companion object {
        private const val TAB_FILMS = 0
        private const val TAB_REVIEWS = 1
        private const val TAB_LISTS = 2

        private val TAB_TITLES = listOf("Films", "Reviews", "Lists")
    }
}
