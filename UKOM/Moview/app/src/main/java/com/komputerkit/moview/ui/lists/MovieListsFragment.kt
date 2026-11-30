package com.komputerkit.moview.ui.lists

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.tabs.TabLayout
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.FragmentMovieListsBinding
import com.komputerkit.moview.ui.common.FilterSheetDialog
import com.komputerkit.moview.ui.common.FilterSheetOptions
import com.komputerkit.moview.ui.common.FilterSheetResult
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.util.postponeEnterUntilLaidOut
import com.komputerkit.moview.util.showSnackbar

/**
 * "Lists" screen from Movie Detail: lists containing this film.
 * Tabs: All = everyone (+ own private), Friends = people the viewer follows,
 * You = the viewer's own lists, Liked = other users' lists the viewer liked,
 * Official = lists owned by official accounts.
 * Mirrors the review list's tab + sort behaviour.
 */
class MovieListsFragment : Fragment() {

    private var _binding: FragmentMovieListsBinding? = null
    private val binding get() = _binding!!

    private val args: MovieListsFragmentArgs by navArgs()
    private val viewModel: FilmListViewModel by viewModels()

    private lateinit var adapter: MovieListsAdapter
    private var currentTab = 0
    private var swipePager: com.komputerkit.moview.ui.common.SwipeTabPager? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMovieListsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.btnFilter.setOnClickListener { showSortSheet() }

        adapter = MovieListsAdapter(
            onClick = { list ->
                findNavController().navigate(
                    R.id.action_movieLists_to_listDetail,
                    Bundle().apply { putInt("listId", list.id) }
                )
            },
            // Owner avatar / @username: same destination as the list header.
            onOwnerClick = { list ->
                findNavController().navigate(
                    R.id.action_movieLists_to_profile,
                    Bundle().apply { putInt("userId", list.userId) }
                )
            }
        )
        binding.rvLists.layoutManager = LinearLayoutManager(requireContext())
        binding.rvLists.adapter = adapter

        setupTabs()
        setupTabSwipe()
        setupObservers()

        // Defer the first load until the enter slide is done (same as the list screens).
        postponeEnterUntilLaidOut()
        viewModel.loadListsForMovie(args.movieId, viewModel.listsScope, viewModel.listsSort)
    }

    private fun setupTabs() {
        TAB_TITLES.forEach { title ->
            binding.tabLayout.addTab(binding.tabLayout.newTab().setText(title))
        }
        // Restore the active tab (e.g. after rotation) before listening for changes.
        currentTab = tabForScope(viewModel.listsScope)
        binding.tabLayout.getTabAt(currentTab)?.select()

        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                currentTab = tab.position
                // Keep the current sort: switching tabs only changes the source.
                viewModel.loadListsForMovie(
                    args.movieId,
                    scopeForTab(tab.position),
                    viewModel.listsSort
                )
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) = Unit
            override fun onTabReselected(tab: TabLayout.Tab?) = Unit
        })
    }

    private fun scopeForTab(position: Int): String = when (position) {
        TAB_FRIENDS -> FilmListViewModel.SCOPE_FRIENDS
        TAB_OWN -> FilmListViewModel.SCOPE_OWN
        TAB_LIKED -> FilmListViewModel.SCOPE_LIKED
        TAB_OFFICIAL -> FilmListViewModel.SCOPE_OFFICIAL
        else -> FilmListViewModel.SCOPE_ALL
    }

    private fun tabForScope(scope: String): Int = when (scope) {
        FilmListViewModel.SCOPE_FRIENDS -> TAB_FRIENDS
        FilmListViewModel.SCOPE_OWN -> TAB_OWN
        FilmListViewModel.SCOPE_LIKED -> TAB_LIKED
        FilmListViewModel.SCOPE_OFFICIAL -> TAB_OFFICIAL
        else -> TAB_ALL
    }

    /** Reuses the app-wide filter sheet, SORT category only. */
    private fun showSortSheet() {
        FilterSheetDialog(
            context = requireContext(),
            options = FilterSheetOptions(sortOptions = SORT_OPTIONS),
            initial = FilterSheetResult(sortChoice = sortLabelFor(viewModel.listsSort)),
            initialCategory = FilterSheetDialog.Category.SORT,
            enabledCategories = setOf(FilterSheetDialog.Category.SORT),
            onApply = { result ->
                viewModel.loadListsForMovie(
                    args.movieId,
                    scope = viewModel.listsScope,
                    sort = sortValueFor(result.sortChoice)
                )
                binding.rvLists.scrollToPosition(0)
            }
        ).show()
    }

    private fun sortLabelFor(value: String): String = when (value) {
        FilmListViewModel.SORT_EARLIEST -> SORT_EARLIEST_LABEL
        FilmListViewModel.SORT_POPULAR -> SORT_POPULAR_LABEL
        else -> SORT_LATEST_LABEL
    }

    /** Sheet label -> stored sort (null = cleared, i.e. the default). */
    private fun sortValueFor(label: String?): String = when (label) {
        SORT_EARLIEST_LABEL -> FilmListViewModel.SORT_EARLIEST
        SORT_POPULAR_LABEL -> FilmListViewModel.SORT_POPULAR
        else -> FilmListViewModel.SORT_LATEST
    }

    /**
     * Tap a tab or swipe the content. Shared component: the same gesture as Edit
     * Profile's tab swipe, with an indicator that travels with the finger.
     */
    private fun setupTabSwipe() {
        swipePager = com.komputerkit.moview.ui.common.SwipeTabPager(
            context = requireContext(),
            tabLayout = binding.tabLayout,
            tabCount = { binding.tabLayout.tabCount },
            currentIndex = { binding.tabLayout.selectedTabPosition },
            pagesForTab = { listOf(binding.rvLists, binding.tvEmpty) },
            selectTab = { position -> selectTab(position) },
            isBlocked = { event ->
                com.komputerkit.moview.ui.common.SwipeTabPager
                    .isOverHorizontalScroller(binding.root, event)
            },
            // The list is shared by the 5 tabs: wait for the new tab's rows instead of
            // sliding in the previous tab's content.
            isContentReady = { viewModel.isLoading.value != true }
        ).apply {
            attach(binding.rvLists)
            attachTo(binding.root)
        }
    }

    private fun selectTab(position: Int) {
        binding.tabLayout.getTabAt(position.coerceIn(0, TAB_COUNT - 1))?.select()
    }

    private fun setupObservers() {
        viewModel.movieLists.observe(viewLifecycleOwner) { lists ->
            adapter.submitList(lists)
            updateEmptyState()
            swipePager?.notifyPageContentReady()
        }

        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            binding.progressBar.isVisible = loading
            binding.rvLists.isVisible = !loading
            updateEmptyState()
            if (!loading) swipePager?.notifyPageContentReady()
        }

        viewModel.error.observe(viewLifecycleOwner) { message ->
            message?.let {
                showSnackbar(it, SnackbarType.ERROR)
                viewModel.clearError()
            }
        }
    }

    /** One empty text per tab; shown centered while the list area is empty. */
    private fun updateEmptyState() {
        val empty = viewModel.movieLists.value.orEmpty().isEmpty() &&
            viewModel.isLoading.value != true
        binding.tvEmpty.isVisible = empty
        binding.tvEmpty.text = when (viewModel.listsScope) {
            FilmListViewModel.SCOPE_FRIENDS -> "Belum ada list dari teman yang berisi film ini"
            FilmListViewModel.SCOPE_OWN -> "Kamu belum membuat list yang berisi film ini"
            FilmListViewModel.SCOPE_LIKED -> "Belum ada list yang kamu like"
            FilmListViewModel.SCOPE_OFFICIAL -> "Belum ada list official yang berisi film ini"
            else -> "Belum ada list yang berisi film ini"
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        swipePager?.detach()
        swipePager = null
        viewModel.clearMovieLists()
        _binding = null
    }

    private companion object {
        const val TAB_ALL = 0
        const val TAB_FRIENDS = 1
        const val TAB_OWN = 2
        const val TAB_LIKED = 3
        const val TAB_OFFICIAL = 4
        const val TAB_COUNT = 5

        val TAB_TITLES = listOf("All", "Friends", "You", "Liked", "Official")

        const val SORT_LATEST_LABEL = "Latest First"
        const val SORT_EARLIEST_LABEL = "Earliest First"
        const val SORT_POPULAR_LABEL = "Most Liked"

        val SORT_OPTIONS = listOf(
            SORT_LATEST_LABEL,
            SORT_EARLIEST_LABEL,
            SORT_POPULAR_LABEL
        )
    }
}
