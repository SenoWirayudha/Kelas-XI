package com.komputerkit.moview.ui.lists

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.komputerkit.moview.R
import com.komputerkit.moview.data.model.FilmList
import com.komputerkit.moview.databinding.ItemListDetailHeaderBinding
import com.komputerkit.moview.util.loadBackdrop
import com.komputerkit.moview.util.loadProfilePhoto

/**
 * Single-item adapter for the Your List header (backdrop + author + title +
 * stats). Kept separate so the poster grid can recycle independently inside
 * one RecyclerView (no nested scroll).
 */
class ListDetailHeaderAdapter(
    private val onOwnerClick: () -> Unit,
    private val onCommentsClick: () -> Unit,
    private val onLikeClick: () -> Unit
) : RecyclerView.Adapter<ListDetailHeaderAdapter.Holder>() {

    private var list: FilmList? = null
    private var isOwner: Boolean = false
    private var commentCount: Int = 0
    private var ownerFallbackAvatar: String? = null
    /** Viewer's like state + total likes, owned by the view model. */
    private var isLiked: Boolean = false
    private var likeCount: Int = 0
    /** True when the active filter hides every film (the list itself is not empty). */
    private var filterEmpty: Boolean = false

    fun submit(list: FilmList, isOwner: Boolean, ownerFallbackAvatar: String?) {
        val wasEmpty = this.list == null
        this.list = list
        this.isOwner = isOwner
        this.ownerFallbackAvatar = ownerFallbackAvatar
        // notifyItemChanged on an empty adapter is a no-op, which left the
        // header (and its full-span row) missing on first render.
        when {
            wasEmpty -> notifyItemInserted(0)
            else -> notifyItemChanged(0)
        }
    }

    /** Shows the empty state inside the header, right below the list info. */
    fun setFilterEmpty(empty: Boolean) {
        if (filterEmpty == empty) return
        filterEmpty = empty
        if (list != null) notifyItemChanged(0)
    }

    fun setCommentCount(count: Int) {
        commentCount = count
        if (list != null) notifyItemChanged(0)
    }

    fun setLikes(liked: Boolean, count: Int) {
        if (isLiked == liked && likeCount == count) return
        isLiked = liked
        likeCount = count
        if (list != null) notifyItemChanged(0)
    }

    override fun getItemCount(): Int = if (list == null) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemListDetailHeaderBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val current = list ?: return
        holder.bind(current, isOwner, commentCount, ownerFallbackAvatar)
    }

    inner class Holder(private val binding: ItemListDetailHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(list: FilmList, isOwner: Boolean, commentCount: Int, fallbackAvatar: String?) {
            binding.tvTitle.text = list.title
            binding.tvDescription.text = list.description.orEmpty()
            binding.tvDescription.visibility =
                if (list.description.isNullOrBlank()) View.GONE else View.VISIBLE

            val ownerName = list.ownerUsername ?: if (isOwner) "you" else "user"
            binding.tvUsername.text = "@$ownerName"
            // Official accounts get the verified badge next to @username.
            binding.ivOwnerBadge.visibility =
                if (list.ownerIsOfficial) View.VISIBLE else View.GONE

            // Pinned status is visible in the header, not only in the menu.
            binding.ivPinned.visibility = if (list.isPinned) View.VISIBLE else View.GONE
            binding.ivAvatar.loadProfilePhoto(
                list.ownerAvatarUrl ?: if (isOwner) fallbackAvatar else null
            )

            // Likes: filled heart + accent when the viewer liked this list,
            // count comes from the like endpoints (same state as the server).
            // An owner never sees their own list as liked.
            val canLike = !isOwner
            val likedByViewer = isLiked && canLike
            binding.ivLike.setImageResource(
                if (likedByViewer) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline
            )
            binding.ivLike.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    binding.root.context,
                    if (likedByViewer) R.color.liked_color else R.color.text_secondary
                )
            )
            binding.tvLikeCount.text = likeCount.toString()
            binding.tvLikeCount.setTextColor(
                ContextCompat.getColor(
                    binding.root.context,
                    if (likedByViewer) R.color.liked_color else R.color.text_secondary
                )
            )
            binding.tvCommentCount.text = commentCount.toString()

            // Whole icon + count is the touch target (40dp tall), not just the
            // 18dp glyph: tapping either likes/unlikes the list. You cannot like
            // your own list: the count stays visible but the control is inert
            // (no ripple/press effect), and the backend rejects it too.
            binding.btnLike.isEnabled = canLike
            binding.btnLike.isClickable = canLike
            binding.btnLike.setOnClickListener(
                if (canLike) View.OnClickListener { onLikeClick() } else null
            )

            // Hero backdrop = backdrop of film #1, only when the owner enabled it.
            // Without one the whole area (image + scrim/fade + spacing) is
            // dropped instead of leaving an empty block, so the content starts
            // right below the top bar. Also used for "List by @username".
            val showBackdrop = list.useBackdrop && !list.backdropUrl.isNullOrBlank()
            binding.backdropContainer.visibility = if (showBackdrop) View.VISIBLE else View.GONE
            // Same empty state for "no films yet" and "filter matched nothing":
            // it sits inside the header, i.e. below the backdrop and list info.
            val listEmpty = list.items.isEmpty()
            binding.tvEmpty.visibility = if (listEmpty || filterEmpty) View.VISIBLE else View.GONE
            binding.tvEmpty.text = when {
                !listEmpty && filterEmpty -> "Tidak ada film yang cocok dengan filter."
                else -> "Belum ada film di list ini."
            }

            // The content RecyclerView pads 16dp for the grid/header text; the
            // hero cancels that padding on BOTH sides so the image is
            // full-bleed instead of being cropped at the screen edges.
            val side = binding.root.context.resources
                .getDimensionPixelSize(R.dimen.list_grid_side_padding)
            (binding.backdropContainer.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                if (lp.marginStart != -side || lp.marginEnd != -side) {
                    lp.marginStart = -side
                    lp.marginEnd = -side
                    binding.backdropContainer.layoutParams = lp
                }
            }

            if (showBackdrop) {
                binding.backdropScrim.visibility = View.VISIBLE
                binding.ivBackdrop.loadBackdrop(list.backdropUrl)
            } else {
                binding.ivBackdrop.setImageDrawable(null)
                binding.backdropScrim.visibility = View.GONE
            }

            // Same profile destination as tapping an author in a review.
            binding.ivAvatar.setOnClickListener { onOwnerClick() }
            binding.tvUsername.setOnClickListener { onOwnerClick() }
            binding.ivComment.setOnClickListener { onCommentsClick() }
            binding.tvCommentCount.setOnClickListener { onCommentsClick() }
        }
    }
}
