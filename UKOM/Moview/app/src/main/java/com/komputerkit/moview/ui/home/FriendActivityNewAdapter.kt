package com.komputerkit.moview.ui.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.komputerkit.moview.R
import com.komputerkit.moview.data.model.FriendActivity
import com.komputerkit.moview.databinding.ItemFriendActivityNewBinding
import com.komputerkit.moview.util.MovieActionsHelper
import com.komputerkit.moview.util.loadThumbnail
import com.komputerkit.moview.util.loadAvatar

class FriendActivityNewAdapter(
    private val onActivityClick: (FriendActivity) -> Unit = {},
    private val onProfileClick: (FriendActivity) -> Unit = {},
    private val onLongPressGoToFilm: ((FriendActivity) -> Unit)? = null,
    private val onLogFilm: ((FriendActivity) -> Unit)? = null,
    private val onChangePoster: ((FriendActivity) -> Unit)? = null
) : ListAdapter<FriendActivity, FriendActivityNewAdapter.FriendActivityViewHolder>(DIFF) {
    
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FriendActivityViewHolder {
        val binding = ItemFriendActivityNewBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return FriendActivityViewHolder(binding)
    }
    
    override fun onBindViewHolder(holder: FriendActivityViewHolder, position: Int) {
        holder.bind(getItem(position))
    }
    
    inner class FriendActivityViewHolder(
        private val binding: ItemFriendActivityNewBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        
        fun bind(activity: FriendActivity) {
            // Movie poster with optimization
            binding.ivPoster.loadThumbnail(activity.movie.posterUrl, activity.movie.title)
            
            // User profile photo with optimization
            binding.ivUserPhoto.loadAvatar(activity.user.profilePhotoUrl)
            
            // User name
            binding.tvUserName.text = activity.user.username
            
            // Rating stars
            binding.starRating.apply {
                starSizeDp = 10f
                starGapDp = 0f
                displayMode = true
                setColors(
                    ContextCompat.getColor(binding.root.context, R.color.star_rating),
                    ContextCompat.getColor(binding.root.context, R.color.star_rating_empty)
                )
            }
            binding.starRating.rating = activity.rating
            binding.starRating.visibility = if (activity.rating > 0f) View.VISIBLE else View.GONE
            
            // Show review icon if activity has review
            binding.icHasReview.visibility = if (activity.hasReview) View.VISIBLE else View.GONE
            
            // Show rewatch icon if activity is rewatch
            binding.ivRewatch.visibility = if (activity.isRewatch) View.VISIBLE else View.GONE
            
            // Handle click on profile photo or username → go to user profile
            binding.ivUserPhoto.setOnClickListener { onProfileClick(activity) }
            binding.tvUserName.setOnClickListener { onProfileClick(activity) }

            // Handle click on poster
            binding.ivPoster.setOnClickListener {
                android.util.Log.d("FriendActivityAdapter", "========================================")
                android.util.Log.d("FriendActivityAdapter", "Poster clicked!")
                android.util.Log.d("FriendActivityAdapter", "Activity ID: ${activity.id}")
                android.util.Log.d("FriendActivityAdapter", "Activity Type: ${activity.activityType}")
                android.util.Log.d("FriendActivityAdapter", "Has Review: ${activity.hasReview}")
                android.util.Log.d("FriendActivityAdapter", "Review ID: ${activity.reviewId}")
                android.util.Log.d("FriendActivityAdapter", "Diary ID: ${activity.diaryId}")
                android.util.Log.d("FriendActivityAdapter", "User: ${activity.user.username}")
                android.util.Log.d("FriendActivityAdapter", "Movie: ${activity.movie.title}")
                
                android.util.Log.d("FriendActivityAdapter", "About to call onActivityClick callback...")
                try {
                    onActivityClick(activity)
                    android.util.Log.d("FriendActivityAdapter", "onActivityClick() returned successfully")
                } catch (e: Exception) {
                    android.util.Log.e("FriendActivityAdapter", "!!! ERROR calling onActivityClick !!!", e)
                    e.printStackTrace()
                }
                android.util.Log.d("FriendActivityAdapter", "========================================")
            }
            
            // Long press on poster to show movie actions
            binding.ivPoster.setOnLongClickListener { view ->
                MovieActionsHelper.showMovieActionsBottomSheet(
                    context = view.context,
                    movie = activity.movie,
                    isFromMovieDetail = false,
                    onGoToFilm = { movie -> onLongPressGoToFilm?.invoke(activity) },
                    onLogFilm = { onLogFilm?.invoke(activity) },
                    onChangePoster = { onChangePoster?.invoke(activity) }
                )
                true
            }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<FriendActivity>() {
            override fun areItemsTheSame(oldItem: FriendActivity, newItem: FriendActivity) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: FriendActivity, newItem: FriendActivity) =
                oldItem == newItem
        }
    }
}
