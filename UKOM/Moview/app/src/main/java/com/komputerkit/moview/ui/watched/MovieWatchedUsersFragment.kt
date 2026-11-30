package com.komputerkit.moview.ui.watched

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
import com.komputerkit.moview.databinding.FragmentMovieWatchedUsersBinding

class MovieWatchedUsersFragment : Fragment() {

    private var _binding: FragmentMovieWatchedUsersBinding? = null
    private val binding get() = _binding!!

    private val args: MovieWatchedUsersFragmentArgs by navArgs()
    private val viewModel: MovieWatchedUsersViewModel by viewModels()

    private lateinit var adapter: MovieWatchedUsersAdapter
    private var swipePager: com.komputerkit.moview.ui.common.SwipeTabPager? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMovieWatchedUsersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupToolbar()
        setupRecycler()
        setupObservers()
        setupTabs()
        setupTabSwipe()
    }

    private fun setupToolbar() {
        binding.tvTitle.text = args.movieTitle
        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
    }

    private fun setupTabs() {
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText("Everyone"))
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText("Liked"))
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText("Friends"))

        // First entry: the tab this screen was opened with. Coming back from a detail
        // screen, rotation or process death: the tab the ViewModel remembers.
        if (viewModel.tabPosition !in 0..2) {
            viewModel.tabPosition = initialTabIndex()
        }
        val restoredTab = viewModel.tabPosition

        // Selected before the listener exists, so nothing writes index 0 over it and
        // the indicator is already on the right tab on the first frame.
        binding.tabLayout.getTabAt(restoredTab)?.select()
        currentTab = restoredTab

        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                currentTab = tab.position
                viewModel.tabPosition = tab.position
                loadTab(tab.position)
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) = Unit
            override fun onTabReselected(tab: TabLayout.Tab?) = Unit
        })

        // Same work a tap does, for the restored tab (the listener missed it).
        loadTab(restoredTab)
    }

    private fun initialTabIndex(): Int = when (args.initialTab.lowercase()) {
        "liked" -> 1
        "friends" -> 2
        else -> 0
    }

    private fun loadTab(position: Int) {
        val filter = when (position) {
            1 -> WatchedUsersFilter.LIKED
            2 -> WatchedUsersFilter.FRIENDS
            else -> WatchedUsersFilter.EVERYONE
        }
        viewModel.loadUsers(args.movieId, filter, args.entrySource)
    }

    private fun setupRecycler() {        adapter = MovieWatchedUsersAdapter { item ->
            if (item.hasReview && (item.reviewId ?: 0) > 0) {
                val action = MovieWatchedUsersFragmentDirections
                    .actionMovieWatchedUsersToReviewDetail(item.reviewId ?: 0, false)
                findNavController().navigate(action)
            } else {
                val action = MovieWatchedUsersFragmentDirections.actionMovieWatchedUsersToProfile(item.userId)
                findNavController().navigate(action)
            }
        }

        binding.rvUsers.layoutManager = LinearLayoutManager(requireContext())
        binding.rvUsers.adapter = adapter
    }

    /**
     * Swipe left/right across the three tabs, with the same pager feel as the ticket-history
     * screen. Tapping a tab still works; both paths end in [selectTab].
     */
    private fun setupTabSwipe() {
        swipePager = com.komputerkit.moview.ui.common.SwipeTabPager(
            context = requireContext(),
            tabLayout = binding.tabLayout,
            tabCount = { binding.tabLayout.tabCount },
            currentIndex = { binding.tabLayout.selectedTabPosition },
            pagesForTab = { listOf(binding.rvUsers, binding.tvEmpty) },
            selectTab = { position -> selectTab(position) },
            isBlocked = { event ->
                com.komputerkit.moview.ui.common.SwipeTabPager
                    .isOverHorizontalScroller(binding.root, event)
            },
            // Same list for the 3 tabs: keep the page hidden until the new tab's users
            // are bound, so the previous tab's rows are never flashed.
            isContentReady = { viewModel.isLoading.value != true }
        ).apply {
            attach(binding.rvUsers)
            attachTo(binding.root)
        }
    }

    private var currentTab = 0

    private fun selectTab(position: Int) {
        val clamped = position.coerceIn(0, TAB_COUNT - 1)
        binding.tabLayout.getTabAt(clamped)?.select()
    }

    private fun setupObservers() {        viewModel.users.observe(viewLifecycleOwner) { users ->
            adapter.submitList(users)
            binding.tvEmpty.isVisible = users.isEmpty() && viewModel.isLoading.value != true
            swipePager?.notifyPageContentReady()
        }

        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            binding.progressBar.isVisible = isLoading
            binding.rvUsers.isVisible = !isLoading
            if (isLoading) {
                binding.tvEmpty.isVisible = false
            } else {
                swipePager?.notifyPageContentReady()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        swipePager?.detach()
        swipePager = null
        _binding = null
    }

    private companion object {
        const val TAB_COUNT = 3
    }
}
