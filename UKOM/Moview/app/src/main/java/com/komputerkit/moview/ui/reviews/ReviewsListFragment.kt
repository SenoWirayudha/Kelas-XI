package com.komputerkit.moview.ui.reviews

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.tabs.TabLayout
import com.komputerkit.moview.databinding.FragmentReviewsListBinding
import com.komputerkit.moview.ui.common.FilterSheetDialog
import com.komputerkit.moview.ui.common.FilterSheetOptions
import com.komputerkit.moview.ui.common.FilterSheetResult
import com.komputerkit.moview.ui.common.LoadingFooterAdapter
import com.komputerkit.moview.ui.common.PagedList
import com.komputerkit.moview.util.ScrollStateHelper

class ReviewsListFragment : Fragment() {

    private var _binding: FragmentReviewsListBinding? = null
    private val binding get() = _binding!!
    
    private val viewModel: ReviewsListViewModel by viewModels()
    private val args: ReviewsListFragmentArgs by navArgs()
    
    private lateinit var reviewsAdapter: ReviewsAdapter
    private var listFooter: LoadingFooterAdapter? = null
    private var savedScrollState: Pair<Int, Int>? = null
    private var swipePager: com.komputerkit.moview.ui.common.SwipeTabPager? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentReviewsListBinding.inflate(inflater, container, false)
        return binding.root
    }
    
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        setupToolbar()
        setupRecyclerView()
        setupTabs()
        setupFilter()
        setupObservers()
        setupSwipeBetweenTabs()
        
        // Load reviews for the movie
        viewModel.loadReviews(args.movieId)
    }
    
    /**
     * Swipe the review list (or tap the tabs) across Popular / Friends / You / Liked.
     * Shared component (same gesture as Edit Profile); the tab switch still runs the
     * screen's own listener, so filters and data logic are unchanged.
     */
    private fun setupSwipeBetweenTabs() {
        swipePager = com.komputerkit.moview.ui.common.SwipeTabPager(
            context = requireContext(),
            tabLayout = binding.tabLayout,
            tabCount = { binding.tabLayout.tabCount },
            currentIndex = { binding.tabLayout.selectedTabPosition },
            pagesForTab = { listOf(binding.rvReviews) },
            selectTab = { position -> binding.tabLayout.getTabAt(position)?.select() },
            isBlocked = { event ->
                com.komputerkit.moview.ui.common.SwipeTabPager
                    .isOverHorizontalScroller(binding.root, event)
            },
            // One list is shared by all tabs: the new tab's rows are not bound yet when
            // the swipe commits, so the page stays hidden until they are.
            isContentReady = { viewModel.isLoading.value != true }
        ).apply {
            attach(binding.rvReviews)
            // Empty state / area around the list must swipe too.
            attachTo(binding.root)
        }
    }

    private fun setupToolbar() {
        binding.tvTitle.text = "Reviews of ${args.movieTitle}"
        
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }
    }
    
    private fun setupRecyclerView() {
        reviewsAdapter = ReviewsAdapter(
            onReviewClick = { review ->
                val action = ReviewsListFragmentDirections
                    .actionReviewsListToReviewDetail(review.id, false)
                findNavController().navigate(action)
            },
            onUserClick = { userId ->
                val action = ReviewsListFragmentDirections
                    .actionReviewsListToProfile(userId)
                findNavController().navigate(action)
            }
        )
        
        binding.rvReviews.layoutManager = LinearLayoutManager(requireContext())
        listFooter = PagedList.setup(
            binding.rvReviews,
            reviewsAdapter,
            prefetchThreshold = 6
        ) {
            viewModel.loadMore(args.movieId)
        }
    }
    
    /**
     * Reuses the app-wide filter sheet with just the two review categories:
     * Sort (time / rating / likes) and Rating filter.
     */
    private fun setupFilter() {
        binding.btnFilter.setOnClickListener { showFilterSheet() }
        binding.tvEmptyAction.setOnClickListener {
            viewModel.resetFilters(args.movieId)
            binding.tabLayout.getTabAt(TAB_POPULAR)?.select()
            binding.rvReviews.scrollToPosition(0)
        }
    }

    /**
     * Popular / Friends / You / Liked. Only the data source changes: the active
     * sort and rating filter carry over when the user switches tabs.
     */
    private fun setupTabs() {
        TAB_TITLES.forEach { title ->
            binding.tabLayout.addTab(binding.tabLayout.newTab().setText(title))
        }
        // Restore the active tab (e.g. after rotation) before listening for changes.
        binding.tabLayout.getTabAt(tabForSource(viewModel.filterState.source))?.select()
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                viewModel.selectSource(args.movieId, sourceForTab(tab.position))
                binding.rvReviews.scrollToPosition(0)
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) = Unit

            override fun onTabReselected(tab: TabLayout.Tab?) = Unit
        })
    }

    private fun sourceForTab(position: Int): String = when (position) {
        TAB_FRIENDS -> ReviewFilterState.SOURCE_FRIENDS
        TAB_YOU -> ReviewFilterState.SOURCE_YOU
        TAB_LIKED -> ReviewFilterState.SOURCE_LIKED
        else -> ReviewFilterState.SOURCE_POPULAR
    }

    private fun tabForSource(source: String): Int = when (source) {
        ReviewFilterState.SOURCE_FRIENDS -> TAB_FRIENDS
        ReviewFilterState.SOURCE_YOU -> TAB_YOU
        ReviewFilterState.SOURCE_LIKED -> TAB_LIKED
        else -> TAB_POPULAR
    }

    private fun showFilterSheet() {
        val state = viewModel.filterState
        FilterSheetDialog(
            context = requireContext(),
            options = FilterSheetOptions(
                sortOptions = SORT_OPTIONS,
                ratingModeOptions = FilterSheetDialog.RATING_MODE_OPTIONS
            ),
            initial = FilterSheetResult(
                sortChoice = sortLabelFor(state.sort),
                ratingMode = ratingModeLabelFor(state.ratingMode),
                ratingExact = state.ratingExact,
                ratingRangeMin = state.ratingMin,
                ratingRangeMax = state.ratingMax
            ),
            initialCategory = FilterSheetDialog.Category.SORT,
            enabledCategories = setOf(
                FilterSheetDialog.Category.SORT,
                FilterSheetDialog.Category.RATING
            ),
            onApply = { result ->
                val mode = ratingModeFor(result.ratingMode)
                viewModel.applyFilters(
                    args.movieId,
                    ReviewFilterState(
                        sort = sortValueFor(result.sortChoice),
                        ratingMode = mode,
                        ratingExact =
                            if (mode == ReviewFilterState.RATING_RATED) result.ratingExact else null,
                        ratingMin =
                            if (mode == ReviewFilterState.RATING_RANGE) result.ratingRangeMin else null,
                        ratingMax =
                            if (mode == ReviewFilterState.RATING_RANGE) result.ratingRangeMax else null,
                        // Keep the active tab: sort/filter apply on top of it.
                        source = state.source
                    )
                )
                binding.rvReviews.scrollToPosition(0)
            }
        ).show()
    }

    private fun updateEmptyState() {
        val reviews = viewModel.reviews.value.orEmpty()
        val state = viewModel.filterState
        val filtered = !state.isDefault
        val empty = reviews.isEmpty() && viewModel.isLoading.value != true
        binding.tvEmpty.visibility = if (empty) View.VISIBLE else View.GONE
        binding.tvEmpty.text = when {
            !empty -> ""
            filtered -> "No reviews match your filters"
            state.source == ReviewFilterState.SOURCE_FRIENDS -> "Belum ada review dari teman"
            state.source == ReviewFilterState.SOURCE_YOU -> "Kamu belum menulis review"
            state.source == ReviewFilterState.SOURCE_LIKED -> "Belum ada review yang kamu like"
            else -> "No reviews yet"
        }
        binding.tvEmptyAction.visibility =
            if (empty && filtered) View.VISIBLE else View.GONE
    }

    private fun setupObservers() {
        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            binding.progressBar.visibility = if (loading) View.VISIBLE else View.GONE
            updateEmptyState()
            if (!loading) swipePager?.notifyPageContentReady()
        }
        viewModel.isLoadingMore.observe(viewLifecycleOwner) { loading ->
            listFooter?.setVisible(loading)
        }
        viewModel.reviews.observe(viewLifecycleOwner) { reviews ->
            reviewsAdapter.submitList(reviews)
            updateEmptyState()
            swipePager?.notifyPageContentReady()
            ScrollStateHelper.restore(binding.rvReviews, savedScrollState)
            savedScrollState = null
        }
        viewModel.userHasWatched.observe(viewLifecycleOwner) { hasWatched ->
            reviewsAdapter.userHasWatched = hasWatched
            reviewsAdapter.notifyDataSetChanged()
        }
    }

    /** Sheet label for the stored API sort value. */
    private fun sortLabelFor(value: String): String = when (value) {
        ReviewFilterState.SORT_EARLIEST -> SORT_EARLIEST_LABEL
        ReviewFilterState.SORT_RATING_DESC -> SORT_RATING_DESC_LABEL
        ReviewFilterState.SORT_RATING_ASC -> SORT_RATING_ASC_LABEL
        ReviewFilterState.SORT_LIKES_DESC -> SORT_LIKES_LABEL
        else -> SORT_LIKES_LABEL
    }

    /** API sort value for the sheet label (null = cleared, i.e. the default). */
    private fun sortValueFor(label: String?): String = when (label) {
        SORT_EARLIEST_LABEL -> ReviewFilterState.SORT_EARLIEST
        SORT_RATING_DESC_LABEL -> ReviewFilterState.SORT_RATING_DESC
        SORT_RATING_ASC_LABEL -> ReviewFilterState.SORT_RATING_ASC
        SORT_LIKES_LABEL -> ReviewFilterState.SORT_LIKES_DESC
        else -> ReviewFilterState.SORT_LIKES_DESC
    }

    /** Stored mode -> sheet chip label (Any / Rated / Rated in range). */
    private fun ratingModeLabelFor(mode: String): String = when (mode) {
        ReviewFilterState.RATING_RATED -> FilterSheetDialog.RATING_MODE_RATED
        ReviewFilterState.RATING_RANGE -> FilterSheetDialog.RATING_MODE_RANGE
        else -> FilterSheetDialog.RATING_MODE_ANY
    }

    /** Sheet chip label -> stored mode. */
    private fun ratingModeFor(label: String?): String = when (label) {
        FilterSheetDialog.RATING_MODE_RATED -> ReviewFilterState.RATING_RATED
        FilterSheetDialog.RATING_MODE_RANGE -> ReviewFilterState.RATING_RANGE
        else -> ReviewFilterState.RATING_ANY
    }

    override fun onStop() {
        super.onStop()
        savedScrollState = ScrollStateHelper.save(binding.rvReviews)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        swipePager?.detach()
        swipePager = null
        _binding = null
    }

    private companion object {
        const val SORT_NEWEST_LABEL = "Newest First"
        const val SORT_EARLIEST_LABEL = "Earliest First"
        const val SORT_RATING_DESC_LABEL = "Highest Rating First"
        const val SORT_RATING_ASC_LABEL = "Lowest Rating First"
        const val SORT_LIKES_LABEL = "Most Liked"

        val SORT_OPTIONS = listOf(
            SORT_NEWEST_LABEL,
            SORT_EARLIEST_LABEL,
            SORT_RATING_DESC_LABEL,
            SORT_RATING_ASC_LABEL,
            SORT_LIKES_LABEL
        )

        const val TAB_POPULAR = 0
        const val TAB_FRIENDS = 1
        const val TAB_YOU = 2
        const val TAB_LIKED = 3

        val TAB_TITLES = listOf("Popular", "Friends", "You", "Liked")
    }
}
