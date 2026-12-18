package com.komputerkit.moview.ui.notification

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.komputerkit.moview.R
import com.komputerkit.moview.data.model.Notification
import com.komputerkit.moview.data.model.NotificationSection
import com.komputerkit.moview.data.model.NotificationType
import com.komputerkit.moview.databinding.ItemNotificationBinding
import com.komputerkit.moview.util.loadProfilePhoto

class NotificationAdapter(
    private val onNotificationClick: (Notification) -> Unit,
    private val onAvatarClick: (Notification) -> Unit = {}
) : ListAdapter<Notification, NotificationAdapter.NotificationViewHolder>(DIFF) {
    

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NotificationViewHolder {
        val binding = ItemNotificationBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return NotificationViewHolder(binding)
    }
    
    override fun onBindViewHolder(holder: NotificationViewHolder, position: Int) {
        holder.bind(getItem(position), position)
    }
    
    inner class NotificationViewHolder(
        private val binding: ItemNotificationBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            // Shared half-star component, same green used by review rows.
            binding.starRating.apply {
                displayMode = false
                starSizeDp = 12f
                starGapDp = 0f
                setColors(
                    ContextCompat.getColor(context, R.color.star_rating),
                    ContextCompat.getColor(context, R.color.star_rating_empty)
                )
            }
        }
        
        fun bind(notification: Notification, position: Int) {
            // Show section header if first item or section changed
            if (position == 0 || getItem(position - 1).section != notification.section) {
                binding.sectionHeader.visibility = View.VISIBLE
                binding.sectionHeader.text = when (notification.section) {
                    NotificationSection.TODAY -> "Today"
                    NotificationSection.YESTERDAY -> "Yesterday"
                    NotificationSection.LAST_WEEK -> "Last Week"
                }
            } else {
                binding.sectionHeader.visibility = View.GONE
            }
            
            // User avatar
            binding.ivUserAvatar.loadProfilePhoto(notification.userAvatar)
            
            // Message and time (list titles are bolded, matching the habit in
            // the rest of the app's notification copy).
            binding.tvMessage.text = formatMessage(notification)
            binding.tvTime.text = notification.time

            // Review rating — the shared star view keeps half stars (4.5 → 4½)
            // instead of the old text stars that were truncated to an Int.
            val rating = notification.rating
            if (notification.type == NotificationType.LIKE_REVIEW && rating != null && rating > 0f) {
                binding.starRating.visibility = View.VISIBLE
                binding.starRating.rating = rating
            } else {
                binding.starRating.visibility = View.GONE
            }
            
            // Movie poster (if applicable)
            if (notification.moviePoster != null) {
                binding.ivMoviePoster.visibility = View.VISIBLE
                val posterUrl = com.komputerkit.moview.util.ServerConfig.fixUrl(notification.moviePoster)
                Glide.with(binding.root.context)
                    .load(posterUrl)
                    .into(binding.ivMoviePoster)
            } else {
                binding.ivMoviePoster.visibility = View.GONE
            }
            
            // Comment preview box (for review and list comment/reply notifications)
            if ((notification.type == NotificationType.COMMENT_REVIEW || 
                 notification.type == NotificationType.REPLY_COMMENT ||
                 notification.type == NotificationType.COMMENT_LIST ||
                 notification.type == NotificationType.REPLY_LIST_COMMENT) && 
                !notification.commentContent.isNullOrEmpty()) {
                binding.commentPreviewBox.visibility = View.VISIBLE
                binding.tvCommentContent.text = notification.commentContent
            } else {
                binding.commentPreviewBox.visibility = View.GONE
            }
            
            // Unread indicator
            binding.unreadIndicator.visibility = if (!notification.isRead) View.VISIBLE else View.GONE
            
            // Avatar click → navigate to user profile
            binding.ivUserAvatar.setOnClickListener {
                onAvatarClick(notification)
            }
            
            // Click handler
            binding.root.setOnClickListener {
                onNotificationClick(notification)
            }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Notification>() {
            override fun areItemsTheSame(oldItem: Notification, newItem: Notification) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: Notification, newItem: Notification) =
                oldItem == newItem
        }
    }

    /** Bolds the list title inside the stored message, leaving the rest normal. */
    private fun formatMessage(notification: Notification): CharSequence {
        val title = notification.listTitle
        if (title.isNullOrBlank()) return notification.message

        val start = notification.message.indexOf(title)
        if (start < 0) return notification.message

        return android.text.SpannableString(notification.message).apply {
            setSpan(
                android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                start,
                start + title.length,
                android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }
}
