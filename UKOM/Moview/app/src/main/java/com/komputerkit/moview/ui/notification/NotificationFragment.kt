package com.komputerkit.moview.ui.notification

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.komputerkit.moview.data.model.Notification
import com.komputerkit.moview.data.model.NotificationType
import com.komputerkit.moview.databinding.FragmentNotificationNewBinding
import com.komputerkit.moview.util.postponeEnterUntilLaidOut
import com.komputerkit.moview.util.runAfterEnterTransition
import com.komputerkit.moview.util.ScrollStateHelper

class NotificationFragment : Fragment() {

    private var _binding: FragmentNotificationNewBinding? = null
    private val binding get() = _binding!!
    
    private val viewModel: NotificationViewModel by viewModels()
    private lateinit var notificationAdapter: NotificationAdapter
    private var savedScrollState: Pair<Int, Int>? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNotificationNewBinding.inflate(inflater, container, false)
        return binding.root
    }
    
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        setupRecyclerView()
        setupObservers()
        setupClickListeners()
        
        postponeEnterUntilLaidOut()

        // Load notifications only after the tab slide finished (avoids rebinding
        // the list in the middle of the animation).
        runAfterEnterTransition { viewModel.loadNotifications() }
    }
    
    override fun onResume() {
        super.onResume()
        // Refresh notifications when fragment resumes (e.g., after switching accounts);
        // guarded — tampil tanpa spinner bila data sudah pernah dimuat
        viewModel.refreshIfStale()
    }
    
    private fun setupRecyclerView() {
        notificationAdapter = NotificationAdapter(
            onNotificationClick = { notification ->
                handleNotificationClick(notification)
            },
            onAvatarClick = { notification ->
                // Moderation notices come from an admin account, not from someone
                // the user follows: opening that profile is meaningless.
                if (notification.type != NotificationType.COMMENT_LIST_REMOVED) {
                    navigateToUserProfile(notification.actorId)
                }
            }
        )
        binding.rvNotifications.apply {
            adapter = notificationAdapter
            layoutManager = LinearLayoutManager(requireContext())
            setHasFixedSize(true)
        }
    }
    
    private fun setupObservers() {
        viewModel.notifications.observe(viewLifecycleOwner) { notifications ->
            notificationAdapter.submitList(notifications)
            binding.emptyState.visibility = if (notifications.isEmpty()) View.VISIBLE else View.GONE
            binding.rvNotifications.visibility = if (notifications.isEmpty()) View.GONE else View.VISIBLE
            ScrollStateHelper.restore(binding.rvNotifications, savedScrollState)
            savedScrollState = null
        }
        
        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            binding.progressBar.visibility = if (isLoading) View.VISIBLE else View.GONE
            binding.swipeRefresh.isRefreshing = isLoading
        }
        
        viewModel.unreadCount.observe(viewLifecycleOwner) { count ->
            updateNotificationBadge(count)
        }
    }
    
    private fun setupClickListeners() {
        binding.btnMarkAllRead.setOnClickListener {
            viewModel.markAllAsRead()
        }
        
        binding.swipeRefresh.setOnRefreshListener {
            viewModel.refresh()
        }
    }
    
    private fun handleNotificationClick(notification: Notification) {
        // Mark notification as read
        if (!notification.isRead) {
            viewModel.markAsRead(notification.id)
        }
        
        // Navigate based on notification type
        when (notification.type) {
            NotificationType.FOLLOW -> {
                // Navigate to profile
                val action = NotificationFragmentDirections.actionNotificationToProfile(notification.actorId)
                findNavController().navigate(action)
            }
            NotificationType.LIKE_REVIEW -> {
                // Navigate to review detail
                if (notification.reviewId != null) {
                    val action = NotificationFragmentDirections.actionNotificationToReviewDetail(
                        reviewId = notification.reviewId,
                        isLog = false,
                        openComments = false
                    )
                    findNavController().navigate(action)
                }
            }
            NotificationType.COMMENT_REVIEW, NotificationType.REPLY_COMMENT -> {
                // Navigate to review detail with comments section opened
                if (notification.reviewId != null) {
                    val action = NotificationFragmentDirections.actionNotificationToReviewDetail(
                        reviewId = notification.reviewId,
                        isLog = false,
                        openComments = true
                    )
                    findNavController().navigate(action)
                }
            }
            NotificationType.LIKE_LIST -> {
                // Navigate to the liked list's detail page.
                notification.listId?.let { listId ->
                    findNavController().navigate(
                        NotificationFragmentDirections.actionNotificationToListDetail(listId, false)
                    )
                }
            }
            NotificationType.COMMENT_LIST, NotificationType.REPLY_LIST_COMMENT -> {
                // Same pattern as review comments: open the list and its comments
                // sheet straight away.
                notification.listId?.let { listId ->
                    findNavController().navigate(
                        NotificationFragmentDirections.actionNotificationToListDetail(listId, true)
                    )
                }
            }
            NotificationType.COMMENT_LIST_REMOVED -> {
                // Moderation notice: the comment is gone, so just open the list
                // (only possible while the list still exists — the backend sends
                // list_id, and a deleted list simply has nowhere to navigate).
                notification.listId?.let { listId ->
                    findNavController().navigate(
                        NotificationFragmentDirections.actionNotificationToListDetail(listId, false)
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        savedScrollState = ScrollStateHelper.save(binding.rvNotifications)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
    
    private fun updateNotificationBadge(count: Int) {
        (activity as? com.komputerkit.moview.MainActivity)?.updateNotificationBadge(count)
    }
    
    private fun navigateToUserProfile(userId: Int) {
        val action = NotificationFragmentDirections.actionNotificationToProfile(userId)
        findNavController().navigate(action)
    }
}
