package com.komputerkit.moview.ui.common

import android.text.Html
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.text.style.URLSpan
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.LiveData
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.komputerkit.moview.R
import com.komputerkit.moview.data.model.Comment
import com.komputerkit.moview.databinding.BottomSheetCommentsBinding
import com.komputerkit.moview.databinding.DialogAddCommentBinding
import com.komputerkit.moview.ui.adapter.CommentAdapter
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.util.applyInterButtons
import com.komputerkit.moview.util.showSnackbar

/**
 * The single comments bottom sheet used by the review screen and the film list
 * screens. Everything visual — sheet height, rows and replies, swipe refresh,
 * the "replying to @user" reference, the formatting toolbar and the icons — is
 * defined here, so every target looks and behaves the same.
 *
 * A screen only supplies a [CommentSource] (where comments come from and where
 * reads/writes go); review and list keep their own view models.
 */
class CommentsBottomSheet(
    private val fragment: Fragment,
    private val source: CommentSource,
    /** Called after the sheet is dismissed, e.g. to open the tapped profile. */
    private val onProfileClick: (userId: Int) -> Unit = {}
) {

    /** Everything the sheet needs from a comment-bearing screen. */
    interface CommentSource {
        val comments: LiveData<List<Comment>>
        val currentUserId: Int
        val replyingTo: LiveData<Comment?>

        fun refreshComments()
        fun setReplyTarget(comment: Comment)
        fun clearReplyTarget()

        /** Posts the HTML text; the source adds its own parent when replying. */
        fun addComment(commentHtml: String)
        fun deleteComment(commentId: Int)
        fun flagComment(commentId: Int)
    }

    private var dialog: BottomSheetDialog? = null
    private var binding: BottomSheetCommentsBinding? = null
    private lateinit var commentAdapter: CommentAdapter

    /** True while the sheet is on screen (used to avoid reopening it). */
    val isShowing: Boolean get() = dialog?.isShowing == true

    fun show() {
        // Always refresh data when showing the sheet.
        source.refreshComments()

        if (dialog == null) {
            val sheetDialog = BottomSheetDialog(fragment.requireContext(), R.style.BottomSheetDialogTheme)
            val sheetBinding = BottomSheetCommentsBinding.inflate(fragment.layoutInflater)
            sheetDialog.setContentView(sheetBinding.root)

            dialog = sheetDialog
            binding = sheetBinding

            bind(sheetDialog, sheetBinding)

            // Same fixed 75%-of-screen height on every screen.
            sheetDialog.setOnShowListener { shown ->
                val bottomSheet = (shown as BottomSheetDialog).findViewById<FrameLayout>(
                    com.google.android.material.R.id.design_bottom_sheet
                )
                bottomSheet?.let { sheetView ->
                    val behavior = BottomSheetBehavior.from(sheetView)
                    val maxHeight = (fragment.resources.displayMetrics.heightPixels * 0.75).toInt()
                    sheetView.layoutParams = sheetView.layoutParams.apply { height = maxHeight }
                    behavior.peekHeight = maxHeight
                    behavior.state = BottomSheetBehavior.STATE_EXPANDED
                    behavior.isHideable = true
                    behavior.skipCollapsed = true
                    behavior.isDraggable = true
                }
            }
        }

        dialog?.show()
    }

    fun dismiss() {
        dialog?.dismiss()
    }

    /** Call from the screen's onDestroyView so the next view builds a fresh sheet. */
    fun destroy() {
        dialog = null
        binding = null
    }

    private fun bind(sheetDialog: BottomSheetDialog, sheet: BottomSheetCommentsBinding) {
        commentAdapter = CommentAdapter(
            currentUserId = source.currentUserId,
            onProfileClick = { userId ->
                dismiss()
                onProfileClick(userId)
            },
            onReplyClick = { comment ->
                source.setReplyTarget(comment)
                showAddCommentSheet()
            },
            onDeleteClick = { comment -> showDeleteCommentDialog(comment) },
            onFlagClick = { comment -> showFlagCommentDialog(comment) }
        )

        sheet.rvComments.apply {
            layoutManager = LinearLayoutManager(fragment.requireContext())
            adapter = commentAdapter
        }

        source.comments.observe(fragment.viewLifecycleOwner) { comments ->
            commentAdapter.submitList(comments)
            // Count all comments including replies, like the review screen.
            val totalCount = comments.sumOf { 1 + it.replies.size }
            sheet.tvTitle.text = "Comments ($totalCount)"
            sheet.swipeRefresh.isRefreshing = false
        }

        sheet.swipeRefresh.setOnRefreshListener {
            source.refreshComments()
        }
        sheet.swipeRefresh.setColorSchemeResources(
            R.color.accent_blue,
            R.color.pink_like,
            R.color.star_yellow
        )

        sheet.btnClose.setOnClickListener { sheetDialog.dismiss() }

        sheet.fabAddComment.setOnClickListener {
            source.clearReplyTarget()
            showAddCommentSheet()
        }
    }

    private fun showAddCommentSheet() {
        val addCommentSheet = BottomSheetDialog(fragment.requireContext(), R.style.BottomSheetDialogTheme)
        val dialogBinding = DialogAddCommentBinding.inflate(fragment.layoutInflater)
        addCommentSheet.setContentView(dialogBinding.root)

        addCommentSheet.setOnShowListener { shown ->
            val bottomSheet = (shown as BottomSheetDialog).findViewById<FrameLayout>(
                com.google.android.material.R.id.design_bottom_sheet
            )
            bottomSheet?.let {
                val behavior = BottomSheetBehavior.from(it)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }

        // Show reply reference if replying to a comment.
        source.replyingTo.value?.let { replyComment ->
            dialogBinding.layoutReference.visibility = View.VISIBLE
            dialogBinding.tvReferenceText.text =
                "Replying to @${replyComment.username}: ${replyComment.commentText}"
        } ?: run {
            dialogBinding.layoutReference.visibility = View.GONE
        }

        dialogBinding.btnCloseReference.setOnClickListener {
            source.clearReplyTarget()
            dialogBinding.layoutReference.visibility = View.GONE
        }

        // Formatting toolbar buttons.
        dialogBinding.btnBold.setOnClickListener {
            applyStyleSpan(dialogBinding.etComment, android.graphics.Typeface.BOLD)
        }
        dialogBinding.btnItalic.setOnClickListener {
            applyStyleSpan(dialogBinding.etComment, android.graphics.Typeface.ITALIC)
        }
        dialogBinding.btnUnderline.setOnClickListener {
            applyUnderlineSpan(dialogBinding.etComment)
        }
        dialogBinding.btnLink.setOnClickListener {
            showInsertLinkDialog(dialogBinding.etComment)
        }

        // Character count.
        dialogBinding.etComment.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val length = s?.toString()?.length ?: 0
                dialogBinding.tvCharCount.text = "$length/500"
                dialogBinding.tvCharCount.setTextColor(
                    if (length > 450) {
                        fragment.requireContext().getColor(R.color.pink_like)
                    } else {
                        fragment.requireContext().getColor(R.color.text_secondary)
                    }
                )
            }
        })

        dialogBinding.btnCancel.setOnClickListener {
            source.clearReplyTarget()
            addCommentSheet.dismiss()
        }

        dialogBinding.btnPost.setOnClickListener {
            val commentText = spannableToHtml(dialogBinding.etComment.text)
            if (commentText.isNotEmpty()) {
                source.addComment(commentText)
                addCommentSheet.dismiss()
                fragment.showSnackbar("Comment posted", SnackbarType.SUCCESS)

                // Refresh again shortly after, so the reply shows up even if the
                // server had not committed when the source reloaded.
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    source.refreshComments()
                }, 500)
            }
        }

        addCommentSheet.setOnDismissListener {
            source.clearReplyTarget()
        }

        addCommentSheet.show()

        // Show keyboard automatically.
        dialogBinding.etComment.requestFocus()
        dialogBinding.etComment.postDelayed({
            val imm = fragment.requireContext()
                .getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.showSoftInput(dialogBinding.etComment, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }, 200)
    }

    private fun showDeleteCommentDialog(comment: Comment) {
        AlertDialog.Builder(fragment.requireContext())
            .setTitle("Delete Comment")
            .setMessage("Are you sure you want to delete this comment?")
            .setPositiveButton("Delete") { _, _ ->
                source.deleteComment(comment.id)
            }
            .setNegativeButton("Cancel", null)
            .show()
            .applyInterButtons()
    }

    private fun showFlagCommentDialog(comment: Comment) {
        AlertDialog.Builder(fragment.requireContext())
            .setTitle("Report Comment")
            .setMessage("Report this comment as inappropriate?")
            .setPositiveButton("Report") { _, _ ->
                source.flagComment(comment.id)
                fragment.showSnackbar("Comment reported", SnackbarType.SUCCESS)
            }
            .setNegativeButton("Cancel", null)
            .show()
            .applyInterButtons()
    }

    private fun spannableToHtml(spannable: CharSequence): String {
        if (spannable !is Spanned) {
            return spannable.toString()
        }

        val html = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            Html.toHtml(spannable, Html.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE)
        } else {
            @Suppress("DEPRECATION")
            Html.toHtml(spannable)
        }

        // Clean up extra HTML tags added by Android.
        return html
            .replace("<p dir=\"ltr\">", "")
            .replace("</p>", "")
            .replace("\n", "")
            .trim()
    }

    private fun applyStyleSpan(editText: EditText, style: Int) {
        val start = editText.selectionStart
        val end = editText.selectionEnd

        if (start == end) {
            fragment.showSnackbar("Please select text first", SnackbarType.ERROR)
            return
        }

        val spannable = editText.text as? SpannableStringBuilder ?: SpannableStringBuilder(editText.text)
        val existingSpans = spannable.getSpans(start, end, StyleSpan::class.java)
        val hasStyle = existingSpans.any { it.style == style }

        if (hasStyle) {
            existingSpans.filter { it.style == style }.forEach { spannable.removeSpan(it) }
        } else {
            spannable.setSpan(
                StyleSpan(style),
                start,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }

        editText.setText(spannable)
        editText.setSelection(start, end)
    }

    private fun applyUnderlineSpan(editText: EditText) {
        val start = editText.selectionStart
        val end = editText.selectionEnd

        if (start == end) {
            fragment.showSnackbar("Please select text first", SnackbarType.ERROR)
            return
        }

        val spannable = editText.text as? SpannableStringBuilder ?: SpannableStringBuilder(editText.text)
        val existingSpans = spannable.getSpans(start, end, UnderlineSpan::class.java)

        if (existingSpans.isNotEmpty()) {
            existingSpans.forEach { spannable.removeSpan(it) }
        } else {
            spannable.setSpan(
                UnderlineSpan(),
                start,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }

        editText.setText(spannable)
        editText.setSelection(start, end)
    }

    private fun showInsertLinkDialog(editText: EditText) {
        val dialogView = fragment.layoutInflater.inflate(R.layout.dialog_insert_link, null)
        val etLinkText = dialogView.findViewById<EditText>(R.id.et_link_text)
        val etLinkUrl = dialogView.findViewById<EditText>(R.id.et_link_url)

        val start = editText.selectionStart
        val end = editText.selectionEnd

        if (start != end) {
            etLinkText.setText(editText.text.substring(start, end))
        }

        AlertDialog.Builder(fragment.requireContext())
            .setTitle("Insert Link")
            .setView(dialogView)
            .setPositiveButton("Insert") { _, _ ->
                val url = etLinkUrl.text.toString().trim()
                var linkText = etLinkText.text.toString().trim()

                if (url.isEmpty()) {
                    fragment.showSnackbar("Please enter URL", SnackbarType.ERROR)
                    return@setPositiveButton
                }

                val fullUrl = if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    "https://$url"
                } else {
                    url
                }

                if (linkText.isEmpty()) {
                    linkText = fullUrl
                }

                val spannable = editText.text as? SpannableStringBuilder
                    ?: SpannableStringBuilder(editText.text)
                val currentStart = editText.selectionStart
                val currentEnd = editText.selectionEnd

                if (currentStart != currentEnd) {
                    spannable.replace(currentStart, currentEnd, linkText)
                    spannable.setSpan(
                        URLSpan(fullUrl),
                        currentStart,
                        currentStart + linkText.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    editText.setText(spannable)
                    editText.setSelection(currentStart + linkText.length)
                } else {
                    spannable.insert(currentStart, linkText)
                    spannable.setSpan(
                        URLSpan(fullUrl),
                        currentStart,
                        currentStart + linkText.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    editText.setText(spannable)
                    editText.setSelection(currentStart + linkText.length)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
            .applyInterButtons()
    }
}
