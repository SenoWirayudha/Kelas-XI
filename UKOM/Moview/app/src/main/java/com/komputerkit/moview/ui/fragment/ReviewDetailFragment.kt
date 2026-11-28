package com.komputerkit.moview.ui.fragment

import android.os.Bundle
import android.text.Html
import android.text.method.LinkMovementMethod
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.komputerkit.moview.R
import com.komputerkit.moview.util.showSnackbar
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.util.applyInterButtons
import com.komputerkit.moview.data.model.Comment
import com.komputerkit.moview.databinding.BottomSheetEntryActionsBinding
import com.komputerkit.moview.databinding.FragmentReviewDetailBinding
import com.komputerkit.moview.ui.adapter.LikedReviewAdapter
import com.komputerkit.moview.ui.common.CommentsBottomSheet
import com.komputerkit.moview.ui.viewmodel.ReviewDetailViewModel
import com.komputerkit.moview.util.loadBackdrop
import com.komputerkit.moview.util.loadPoster
import com.komputerkit.moview.util.loadProfilePhoto

class ReviewDetailFragment : Fragment() {
    private var _binding: FragmentReviewDetailBinding?= null
    private val binding get() = _binding!!
    
    private val viewModel: ReviewDetailViewModel by viewModels()
    private val args: ReviewDetailFragmentArgs by navArgs()

    private lateinit var likedReviewsAdapter: LikedReviewAdapter
    private var savedScrollY: Int = 0

    /** Shared comments sheet (same component the list screens use). */
    private lateinit var commentsSheet: CommentsBottomSheet

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentReviewDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        setupLikedReviewsRecyclerView()
        // Before the observers: the comment-count observer may open the sheet
        // immediately when a retained view model still holds a count.
        setupCommentsSheet()
        setupObservers()
        setupClickListeners()
        
        viewModel.loadReview(args.reviewId, args.isLog, args.diaryId)
        
        // Restore scroll position saved before navigating away
        binding.reviewScroll.post {
            binding.reviewScroll.scrollTo(0, savedScrollY)
        }
    }
    
    private fun setupLikedReviewsRecyclerView() {
        likedReviewsAdapter = LikedReviewAdapter(
            onReviewClick = { reviewId ->
                val action = ReviewDetailFragmentDirections.actionReviewDetailSelf(reviewId, false)
                findNavController().navigate(action)
            }
        )
        
        binding.rvLikedMovies.apply {
            adapter = likedReviewsAdapter
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
                requireContext(),
                androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL,
                false
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // Reload review data when returning from edit screen
        // This ensures log entries that were edited to add review text
        // will now show as review detail instead of log detail
        viewModel.loadReview(args.reviewId, args.isLog, args.diaryId)
    }

    private fun setupObservers() {
        viewModel.review.observe(viewLifecycleOwner) { review ->
            binding.apply {
                // Load backdrop – hide if film has none
                if (review.movie.backdropUrl.isNullOrBlank()) {
                    backdropContainer.visibility = View.GONE
                } else {
                    backdropContainer.visibility = View.VISIBLE
                    ivBackdrop.loadBackdrop(review.movie.backdropUrl)
                }

                // Load profile photo using extension with circular crop
                ivProfile.loadProfilePhoto(review.userAvatar)

                // Load poster using extension for fast loading
                ivPoster.loadPoster(review.movie.posterUrl, review.movie.title)

                tvUsername.text = review.userName
                
                // Always show 3-dot menu (different menu for own vs other's review)
                btnMoreOptions.visibility = View.VISIBLE
                
                // Check if own review for like button
                val prefs = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
                val currentUserId = prefs.getInt("userId", 0)
                val isOwnReview = review.userId == currentUserId
                
                // Disable like button for own review
                ivLikeIcon.isEnabled = !isOwnReview
                tvLikeCount.isEnabled = !isOwnReview
                ivLikeIcon.alpha = if (isOwnReview) 0.3f else 1.0f
                
                tvMovieTitle.text = review.movie.title
                
                // Display year and stars separately
                tvYear.text = review.movie.releaseYear.toString()
                
                // Display star rating (supports half-star)
                binding.starRating.apply {
                    starSizeDp = 15f
                    starGapDp = 0f
                    displayMode = true
                    setColors(
                        ContextCompat.getColor(binding.root.context, R.color.star_green),
                        ContextCompat.getColor(binding.root.context, R.color.star_green_empty)
                    )
                }
                binding.starRating.rating = review.rating
                binding.starRating.visibility = if (review.rating > 0f) View.VISIBLE else View.GONE
                
                // Show liked icon if movie was liked when review was written
                ivLikedIcon.visibility = if (review.isLiked) View.VISIBLE else View.GONE
                
                tvPostedTime.text = review.timeAgo
                
                // Display review text with HTML formatting and clickable links
                if (review.reviewText.isNotEmpty()) {
                    val htmlText = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                        Html.fromHtml(review.reviewText, Html.FROM_HTML_MODE_COMPACT)
                    } else {
                        @Suppress("DEPRECATION")
                        Html.fromHtml(review.reviewText)
                    }
                    tvReviewText.text = htmlText
                    tvReviewText.movementMethod = LinkMovementMethod.getInstance()
                } else {
                    tvReviewText.text = review.reviewText
                }
                
                // Show tag if available
                if (review.hasTag && review.tag.isNotEmpty()) {
                    tvTag.visibility = View.VISIBLE
                    tvTag.text = review.tag
                } else {
                    tvTag.visibility = View.GONE
                }
            }
        }

        viewModel.likeCount.observe(viewLifecycleOwner) { count ->
            binding.tvLikeCount.text = formatCount(count)
        }

        viewModel.isLiked.observe(viewLifecycleOwner) { isLiked ->
            if (isLiked) {
                binding.ivLikeIcon.setImageResource(R.drawable.ic_heart_filled)
                binding.ivLikeIcon.setColorFilter(requireContext().getColor(R.color.pink_like))
            } else {
                binding.ivLikeIcon.setImageResource(R.drawable.ic_heart_outline)
                binding.ivLikeIcon.setColorFilter(requireContext().getColor(R.color.text_secondary))
            }
        }

        viewModel.commentCount.observe(viewLifecycleOwner) { count ->
            binding.tvCommentCount.text = count.toString()
            
            // Auto-open comments if navigated from notification
            if (args.openComments && count > 0 && !commentsSheet.isShowing) {
                // Post with slight delay to ensure UI is ready
                view?.postDelayed({
                    showCommentsBottomSheet()
                }, 300)
            }
        }
        
        viewModel.isLog.observe(viewLifecycleOwner) { isLog ->
            binding.apply {
                if (isLog) {
                    // Hide review-specific elements for log entries
                    tvReviewText.visibility = View.GONE
                    cardSpoilerOverlay.visibility = View.GONE
                    layoutActions.visibility = View.GONE  // Like, Comment, Share buttons
                    tvMoreFrom.visibility = View.GONE
                    rvLikedMovies.visibility = View.GONE
                    
                    // Change label from "REVIEWED BY" to "LOGGED BY"
                    tvReviewerName.text = "LOGGED BY"
                } else {
                    // Visibility of tvReviewText controlled by isSpoilerHidden observer
                    layoutActions.visibility = View.VISIBLE
                    tvReviewerName.text = "REVIEWED BY"
                }
            }
        }

        viewModel.isSpoilerHidden.observe(viewLifecycleOwner) { isSpoilerHidden ->
            val isLog = viewModel.isLog.value ?: false
            if (!isLog) {
                if (isSpoilerHidden) {
                    binding.tvReviewText.visibility = View.GONE
                    binding.cardSpoilerOverlay.visibility = View.VISIBLE
                } else {
                    binding.tvReviewText.visibility = View.VISIBLE
                    binding.cardSpoilerOverlay.visibility = View.GONE
                }
            }
        }
        
        // Observe liked reviews data
        viewModel.likedReviews.observe(viewLifecycleOwner) { reviews ->
            binding.apply {
                if (reviews.isEmpty()) {
                    tvMoreFrom.visibility = View.GONE
                    rvLikedMovies.visibility = View.GONE
                } else {
                    tvMoreFrom.visibility = View.VISIBLE
                    rvLikedMovies.visibility = View.VISIBLE
                    likedReviewsAdapter.submitList(reviews)
                }
            }
        }
        
        // Observe liked by text ("YOU LIKED" or "Liked by...")
        viewModel.likedByText.observe(viewLifecycleOwner) { text ->
            binding.tvMoreFrom.text = text
        }
        
        // Observe has rewatch for activity badge
        viewModel.hasRewatch.observe(viewLifecycleOwner) { hasRewatch ->
            binding.tvActivityBadge.visibility = if (hasRewatch) View.VISIBLE else View.GONE
        }
        
        viewModel.deleteStatus.observe(viewLifecycleOwner) { success ->
            if (success) {
                val isReview = viewModel.review.value?.reviewId ?: 0 > 0
                val message = if (isReview) "Review deleted successfully" else "Log entry deleted successfully"
                showSnackbar(message, SnackbarType.SUCCESS)
                findNavController().navigateUp()
            } else {
                showSnackbar("Failed to delete", SnackbarType.ERROR)
            }
        }
        
        viewModel.flagStatus.observe(viewLifecycleOwner) { success ->
            if (success) {
                showSnackbar("Review reported successfully", SnackbarType.SUCCESS)
            } else {
                showSnackbar("Failed to report review", SnackbarType.ERROR)
            }
        }
    }

    private fun setupClickListeners() {
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnMoreOptions.setOnClickListener {
            showOptionsMenu(it)
        }

        binding.cardProfile.setOnClickListener {
            viewModel.review.value?.let { review ->
                val action = ReviewDetailFragmentDirections.actionReviewDetailToProfile(review.userId)
                findNavController().navigate(action)
            }
        }

        binding.tvUsername.setOnClickListener {
            viewModel.review.value?.let { review ->
                val action = ReviewDetailFragmentDirections.actionReviewDetailToProfile(review.userId)
                findNavController().navigate(action)
            }
        }

        binding.cardPoster.setOnClickListener {
            viewModel.review.value?.let { review ->
                val action = ReviewDetailFragmentDirections.actionReviewDetailToMovieDetail(review.movie.id)
                findNavController().navigate(action)
            }
        }

        binding.cardPoster.setOnLongClickListener { view ->
            viewModel.review.value?.let { review ->
                com.komputerkit.moview.util.MovieActionsHelper.showMovieActionsBottomSheet(
                    context = view.context,
                    movie = review.movie,
                    isFromMovieDetail = false,
                    onGoToFilm = {
                        val action = ReviewDetailFragmentDirections.actionReviewDetailToMovieDetail(review.movie.id)
                        findNavController().navigate(action)
                    },
                    onLogFilm = {
                        val action = ReviewDetailFragmentDirections.actionReviewDetailToEditReview(
                            movieId = review.movieId
                        )
                        findNavController().navigate(action)
                    },
                    onChangePoster = {
                        val prefs2 = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
                        val isOwn = review.userId == prefs2.getInt("userId", 0)
                        val ctxType = if (isOwn) (if (args.isLog) "logged" else "reviews") else "films"
                        // Prefer nav-arg diaryId; fall back to the diary_id resolved by the ViewModel
                        // (covers navigation from ReviewFragment / HomeFragment where args.diaryId = 0)
                        val resolvedDiaryId = if (args.diaryId > 0) args.diaryId
                                              else (viewModel.diaryId.value ?: 0)
                        val diariesId = if (isOwn && resolvedDiaryId > 0) resolvedDiaryId else 0
                        val action = ReviewDetailFragmentDirections.actionReviewDetailToPosterBackdrop(
                            review.movie.id, false, ctxType, 0, diariesId
                        )
                        findNavController().navigate(action)
                    }
                )
            }
            true
        }

        binding.tvMovieTitle.setOnClickListener {
            viewModel.review.value?.let { review ->
                val action = ReviewDetailFragmentDirections.actionReviewDetailToMovieDetail(review.movie.id)
                findNavController().navigate(action)
            }
        }

        // Like button - check if own review before allowing toggle
        binding.ivLikeIcon.setOnClickListener {
            viewModel.review.value?.let { review ->
                val prefs = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
                val currentUserId = prefs.getInt("userId", 0)
                
                if (review.userId != currentUserId) {
                    viewModel.toggleLike()
                } else {
                    showSnackbar("You can't like your own review", SnackbarType.ERROR)
                }
            }
        }
        
        binding.tvLikeCount.setOnClickListener {
            viewModel.review.value?.let { review ->
                val prefs = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
                val currentUserId = prefs.getInt("userId", 0)
                
                if (review.userId != currentUserId) {
                    viewModel.toggleLike()
                } else {
                    showSnackbar("You can't like your own review", SnackbarType.ERROR)
                }
            }
        }

        // Comment button - use both icon and count as clickable
        binding.ivCommentIcon.setOnClickListener {
            showCommentsBottomSheet()
        }
        
        binding.tvCommentCount.setOnClickListener {
            showCommentsBottomSheet()
        }

        // Tap spoiler overlay to reveal review text
        binding.cardSpoilerOverlay.setOnClickListener {
            binding.cardSpoilerOverlay.visibility = View.GONE
            binding.tvReviewText.visibility = View.VISIBLE
        }
        
        // Activity badge click - navigate to UserFilmActivity screen
        binding.tvActivityBadge.setOnClickListener {
            val userId = viewModel.reviewerUserId.value ?: 0
            val filmId = viewModel.reviewMovieId.value ?: 0
            
            if (userId > 0 && filmId > 0) {
                val action = ReviewDetailFragmentDirections.actionReviewDetailToUserFilmActivity(userId, filmId)
                findNavController().navigate(action)
            }
        }
    }

    /** Wires the shared comments sheet to this screen's review view model. */
    private fun setupCommentsSheet() {
        commentsSheet = CommentsBottomSheet(
            fragment = this,
            source = object : CommentsBottomSheet.CommentSource {
                override val comments get() = viewModel.comments
                override val currentUserId: Int
                    get() = requireContext()
                        .getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
                        .getInt("userId", 0)
                override val replyingTo get() = viewModel.replyingTo

                override fun refreshComments() = viewModel.refreshComments()
                override fun setReplyTarget(comment: Comment) = viewModel.setReplyTarget(comment)
                override fun clearReplyTarget() = viewModel.clearReplyTarget()
                override fun addComment(commentHtml: String) = viewModel.addComment(commentHtml)
                override fun deleteComment(commentId: Int) = viewModel.deleteComment(commentId)
                override fun flagComment(commentId: Int) = viewModel.flagComment(commentId)
            },
            onProfileClick = { userId ->
                val action = ReviewDetailFragmentDirections.actionReviewDetailToProfile(userId)
                findNavController().navigate(action)
            }
        )
    }

    /** Review comments use the same sheet as the film list screens. */
    private fun showCommentsBottomSheet() {
        commentsSheet.show()
    }

    private fun formatCount(count: Int): String {
        return when {
            count >= 1000 -> String.format("%.1fk", count / 1000.0)
            else -> count.toString()
        }
    }
    
    private fun showOptionsMenu(view: View) {
        val prefs = requireContext().getSharedPreferences("MoviewPrefs", android.content.Context.MODE_PRIVATE)
        val currentUserId = prefs.getInt("userId", 0)
        val review = viewModel.review.value ?: return
        val isOwnReview = currentUserId == review.userId

        if (!isOwnReview) {
            // Other people's entries keep the lightweight report popup.
            showReportMenu(view)
            return
        }

        val reviewId = review.reviewId
        val isReview = reviewId > 0

        val dialog = BottomSheetDialog(requireContext(), R.style.BottomSheetDialogTheme)
        val sheet = BottomSheetEntryActionsBinding.inflate(layoutInflater)
        dialog.setContentView(sheet.root)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setDimAmount(0.4f)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true

        // Header: same treatment as the film actions sheet.
        sheet.tvMovieTitle.text = review.movie.title
        sheet.tvMovieYear.text = review.movie.releaseYear
            ?.takeIf { it > 0 }?.toString().orEmpty()
        // Logs are titled by type; reviews keep the "Delete review" wording.
        sheet.tvDeleteLabel.text = if (isReview) "Delete review" else "Delete entry"
        // Pin is a list-only action; this sheet is shared with review entries.
        sheet.btnPin.visibility = View.GONE

        sheet.btnEdit.setOnClickListener {
            dialog.dismiss()
            navigateToEditReview()
        }

        sheet.btnShareInstagram.setOnClickListener {
            dialog.dismiss()
            val action = ReviewDetailFragmentDirections.actionReviewDetailToSharePoster(
                movieId = review.movieId,
                title = review.movie.title,
                rating = review.rating,
                username = review.userName,
                posterUrl = review.movie.posterUrl,
                profilePhotoUrl = review.userAvatar
            )
            findNavController().navigate(action)
        }

        sheet.btnDeleteEntry.setOnClickListener {
            dialog.dismiss()
            showDeleteConfirmation()
        }

        dialog.show()
    }
    
    private fun showReportMenu(view: View) {
        val popup = PopupMenu(requireContext(), view)
        popup.menuInflater.inflate(R.menu.menu_review_report, popup.menu)
        
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_report -> {
                    showReportConfirmation()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }
    
    private fun showReportConfirmation() {
        androidx.appcompat.app.AlertDialog.Builder(requireContext())
            .setTitle("Report Review")
            .setMessage("Are you sure you want to report this review? It will be flagged for admin review.")
            .setPositiveButton("Report") { _, _ ->
                viewModel.review.value?.let { review ->
                    viewModel.flagReview(review.reviewId)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
            .applyInterButtons()
    }
    
    private fun navigateToEditReview() {
        viewModel.review.value?.let { review ->
            val action = ReviewDetailFragmentDirections.actionReviewDetailToEditReview(
                movieId = review.movieId,
                isEditMode = true,
                reviewId = review.reviewId,
                existingReviewText = review.reviewText,
                existingRating = review.rating.toFloat(),
                watchedDate = review.watchedAt,
                // For a log entry (reviewId == 0) carry the diary row so saveLog can
                // update it in place instead of creating a new entry.
                diaryId = if (review.reviewId > 0) 0 else (viewModel.diaryId.value ?: 0)
            )
            findNavController().navigate(action)
        }
    }
    
    private fun showDeleteConfirmation() {
        val isReview = viewModel.review.value?.reviewId ?: 0 > 0
        val title = if (isReview) "Delete Review" else "Delete Log Entry"
        val message = if (isReview) "Are you sure you want to delete this review?" else "Are you sure you want to delete this log entry?"
        
        AlertDialog.Builder(requireContext())
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Delete") { _, _ ->
                deleteReview()
            }
            .setNegativeButton("Cancel", null)
            .show()
            .applyInterButtons()
    }
    
    private fun deleteReview() {
        viewModel.review.value?.let { review ->
            // Pass both reviewId and id (diaryId)
            // If reviewId > 0, delete review (and diary)
            // If reviewId == 0, delete diary only
            viewModel.deleteEntry(review.reviewId, review.id)
        }
    }

    override fun onStop() {
        super.onStop()
        savedScrollY = binding.reviewScroll.scrollY
    }

    override fun onDestroyView() {
        super.onDestroyView()
        if (::commentsSheet.isInitialized) commentsSheet.destroy()
        _binding = null
    }
}
