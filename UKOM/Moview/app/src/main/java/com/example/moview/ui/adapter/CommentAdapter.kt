package com.komputerkit.moview.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.komputerkit.moview.R
import com.komputerkit.moview.data.model.Comment
import com.komputerkit.moview.databinding.ItemCommentBinding
import com.komputerkit.moview.ui.common.AppBottomSheet
import com.komputerkit.moview.util.loadProfilePhoto

class CommentAdapter(
    private val currentUserId: Int,
    private val onProfileClick: (Int) -> Unit,
    private val onReplyClick: (Comment) -> Unit,
    private val onDeleteClick: (Comment) -> Unit,
    private val onFlagClick: (Comment) -> Unit
) : ListAdapter<Comment, CommentAdapter.CommentViewHolder>(CommentDiffCallback()) {

    private var flattenedComments: List<Pair<Comment, Boolean>> = emptyList()

    override fun submitList(list: List<Comment>?) {
        // Flatten the nested comments list
        flattenedComments = list?.flatMap { comment ->
            val result = mutableListOf(Pair(comment, false)) // false = not a reply
            result.addAll(comment.replies.map { reply -> Pair(reply, true) }) // true = is a reply
            result
        } ?: emptyList()
        super.submitList(flattenedComments.map { it.first })
    }

    override fun getItemCount(): Int = flattenedComments.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CommentViewHolder {
        val binding = ItemCommentBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return CommentViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CommentViewHolder, position: Int) {
        val (comment, isReply) = flattenedComments[position]
        holder.bind(comment, isReply)
    }

    inner class CommentViewHolder(private val binding: ItemCommentBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(comment: Comment, isReply: Boolean) {
            binding.apply {
                // Show/hide reply indicator
                if (isReply) {
                    replyLine.visibility = android.view.View.VISIBLE
                    root.setPaddingRelative(
                        root.context.resources.getDimensionPixelSize(R.dimen.reply_indent),
                        root.paddingTop,
                        root.paddingEnd,
                        root.paddingBottom
                    )
                } else {
                    replyLine.visibility = android.view.View.GONE
                    root.setPaddingRelative(
                        root.context.resources.getDimensionPixelSize(R.dimen.comment_padding),
                        root.paddingTop,
                        root.paddingEnd,
                        root.paddingBottom
                    )
                }
                
                ivProfile.loadProfilePhoto(comment.userAvatar)

                tvUsername.text = comment.username
                tvTime.text = comment.timeAgo
                
                // Render HTML formatting (comments are stored as HTML)
                tvCommentText.text = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    android.text.Html.fromHtml(comment.commentText, android.text.Html.FROM_HTML_MODE_LEGACY)
                } else {
                    @Suppress("DEPRECATION")
                    android.text.Html.fromHtml(comment.commentText)
                }
                tvCommentText.movementMethod = android.text.method.LinkMovementMethod.getInstance()

                cardProfile.setOnClickListener {
                    onProfileClick(comment.userId)
                }

                // Hide reply button for deleted comments
                if (comment.status != "deleted") {
                    tvReplyButton.visibility = View.VISIBLE
                    tvReplyButton.setOnClickListener {
                        onReplyClick(comment)
                    }
                } else {
                    tvReplyButton.visibility = View.GONE
                    tvReplyButton.setOnClickListener(null)
                }
                
                // Show menu icon for all comments except deleted ones
                if (comment.status != "deleted") {
                    ivMenu.visibility = View.VISIBLE
                    ivMenu.setOnClickListener { view ->
                        showCommentActions(view, comment)
                    }
                } else {
                    ivMenu.visibility = View.GONE
                    ivMenu.setOnClickListener(null)
                }
            }
        }
        
        private fun showCommentActions(view: View, comment: Comment) {
            // Same action-sheet style as the rest of the app (was a PopupMenu).
            val actions = if (comment.userId == currentUserId) {
                listOf(
                    AppBottomSheet.Action(
                        label = "Delete comment",
                        iconRes = R.drawable.ic_close,
                        destructive = true
                    ) { onDeleteClick(comment) }
                )
            } else {
                listOf(
                    AppBottomSheet.Action(
                        label = "Report comment",
                        iconRes = R.drawable.ic_close
                    ) { onFlagClick(comment) }
                )
            }
            AppBottomSheet.actions(view.context, null, actions)
        }
    }

    class CommentDiffCallback : DiffUtil.ItemCallback<Comment>() {
        override fun areItemsTheSame(oldItem: Comment, newItem: Comment): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: Comment, newItem: Comment): Boolean {
            return oldItem == newItem
        }
    }
}
