package com.komputerkit.moview.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.ItemBottomSheetActionBinding
import com.komputerkit.moview.databinding.ViewReportReasonsBinding

/**
 * The single "report" bottom sheet used everywhere a user can report content
 * (review comments, list comments and the review itself).
 *
 * It reuses the app-wide sheet shell ([AppBottomSheet.custom]) and the existing
 * action row (`item_bottom_sheet_action.xml`), so it looks and behaves like the
 * other sheets. The caller only supplies the title and what to do with the
 * picked reason; the reason code is what gets sent to the backend.
 */
object ReportBottomSheet {

    /** One selectable reason. [value] is the code stored by the backend. */
    data class Reason(val label: String, val value: String)

    /** Shared reason list: same wording in every report entry point. */
    val reasons: List<Reason> = listOf(
        Reason("Spam", "spam"),
        Reason("Ujaran kebencian / pelecehan", "harassment"),
        Reason("Konten dewasa / tidak pantas", "adult"),
        Reason("Spoiler tanpa peringatan", "spoiler"),
        Reason("Informasi palsu / menyesatkan", "misinformation"),
        Reason("Lainnya", "other")
    )

    private const val OTHER_REASON = "other"

    /**
     * Shows the report sheet.
     *
     * @param title sheet title, e.g. "Report Comment".
     * @param onReport called with the picked reason code and the optional detail
     *   text (only offered for "Lainnya").
     */
    fun show(
        fragment: Fragment,
        title: String,
        onReport: (reason: String, detail: String?) -> Unit
    ) {
        val context = fragment.requireContext()
        val content = ViewReportReasonsBinding.inflate(LayoutInflater.from(context))
        var selected: Reason? = null

        // Rows are rebuilt from the shared row layout; the selected one shows a
        // check mark and the accent colour, matching the app's active states.
        fun render(primary: MaterialButton?) {
            content.layoutReasons.removeAllViews()
            reasons.forEach { reason ->
                val row = ItemBottomSheetActionBinding.inflate(
                    LayoutInflater.from(context), content.layoutReasons, false
                )
                val isSelected = selected?.value == reason.value
                row.tvActionLabel.text = reason.label
                row.tvActionLabel.setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (isSelected) R.color.accent_blue else R.color.text_primary
                    )
                )
                row.ivActionIcon.isVisible = isSelected
                row.ivActionIcon.setImageResource(R.drawable.ic_check)
                row.ivActionIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.accent_blue)
                )
                (row.tvActionLabel.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.marginStart = dp(context, 14f)
                    row.tvActionLabel.layoutParams = lp
                }
                row.root.setOnClickListener {
                    selected = reason
                    content.layoutDetail.isVisible = reason.value == OTHER_REASON
                    render(primary)
                }
                content.layoutReasons.addView(row.root)
            }
            // Send stays disabled until a reason is picked.
            primary?.isEnabled = selected != null
        }

        content.layoutDetail.isVisible = false

        AppBottomSheet.custom(
            context = context,
            title = title,
            content = content.root,
            primaryText = "Report",
            onPrimaryReady = { primary ->
                primary.isEnabled = false
                render(primary)
            }
        ) {
            val reason = selected
            if (reason == null) {
                false
            } else {
                val detail = content.etDetail.text?.toString()?.trim().orEmpty()
                onReport(reason.value, detail.ifBlank { null })
                true
            }
        }
    }

    private fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
