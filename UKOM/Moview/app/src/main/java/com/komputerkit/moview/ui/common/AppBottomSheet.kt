package com.komputerkit.moview.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.BottomSheetGenericBinding
import com.komputerkit.moview.databinding.ItemBottomSheetActionBinding

/**
 * One reusable bottom sheet for confirms, action menus and small forms.
 *
 * Same chrome as the comments sheet (rounded top, dark background, handle),
 * so every former AlertDialog / popup menu looks like the rest of the app.
 */
object AppBottomSheet {

    data class Action(
        val label: String,
        val iconRes: Int? = null,
        val tintRes: Int = R.color.text_secondary,
        val destructive: Boolean = false,
        val onSelect: () -> Unit
    )

    /** Confirmation sheet: title, short message, primary action + optional Cancel. */
    fun confirm(
        context: Context,
        title: String?,
        message: String?,
        confirmText: String,
        cancelText: String? = "Cancel",
        destructive: Boolean = false,
        onConfirm: () -> Unit
    ) = show(context) { binding, dialog ->
        binding.tvSheetTitle.isVisible = !title.isNullOrBlank()
        binding.tvSheetTitle.text = title.orEmpty()
        binding.tvSheetMessage.isVisible = !message.isNullOrBlank()
        binding.tvSheetMessage.text = message.orEmpty()

        binding.layoutButtons.isVisible = true
        binding.btnCancel.isVisible = cancelText != null
        binding.btnCancel.text = cancelText.orEmpty()
        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        if (cancelText == null) {
            (binding.btnPrimary.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.marginStart = 0
                binding.btnPrimary.layoutParams = lp
            }
        }

        binding.btnPrimary.text = confirmText
        if (destructive) {
            binding.btnPrimary.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.red)
            )
        }
        binding.btnPrimary.setOnClickListener {
            dialog.dismiss()
            onConfirm()
        }
    }

    /** Action menu sheet (replaces PopupMenu / setItems dialogs). */
    fun actions(context: Context, title: String?, actions: List<Action>) =
        show(context) { binding, dialog ->
            binding.tvSheetTitle.isVisible = !title.isNullOrBlank()
            binding.tvSheetTitle.text = title.orEmpty()
            binding.layoutActions.isVisible = actions.isNotEmpty()

            actions.forEach { action ->
                val row = ItemBottomSheetActionBinding.inflate(
                    LayoutInflater.from(context), binding.layoutActions, false
                )
                val color = ContextCompat.getColor(
                    context,
                    if (action.destructive) R.color.red else R.color.text_primary
                )
                row.tvActionLabel.text = action.label
                row.tvActionLabel.setTextColor(color)

                if (action.iconRes != null) {
                    row.ivActionIcon.isVisible = true
                    row.ivActionIcon.setImageResource(action.iconRes)
                    row.ivActionIcon.imageTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(
                            context,
                            if (action.destructive) R.color.red else action.tintRes
                        )
                    )
                    (row.tvActionLabel.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                        lp.marginStart = dp(context, 14f)
                        row.tvActionLabel.layoutParams = lp
                    }
                }

                row.root.setOnClickListener {
                    dialog.dismiss()
                    action.onSelect()
                }
                binding.layoutActions.addView(row.root)
            }
        }

    /**
     * Sheet with a custom form (e.g. link fields). [onSubmit] returns true when
     * the sheet may close; false keeps it open after validation feedback.
     *
     * [onPrimaryReady] receives the primary button as soon as the sheet is built,
     * so a form can start with it disabled until its inputs are valid (e.g. the
     * shared report sheet).
     */
    fun custom(
        context: Context,
        title: String?,
        content: View,
        primaryText: String,
        cancelText: String? = "Cancel",
        onPrimaryReady: ((com.google.android.material.button.MaterialButton) -> Unit)? = null,
        onSubmit: () -> Boolean
    ) = show(context) { binding, dialog ->
        binding.tvSheetTitle.isVisible = !title.isNullOrBlank()
        binding.tvSheetTitle.text = title.orEmpty()
        binding.layoutCustom.isVisible = true
        (content.parent as? android.view.ViewGroup)?.removeView(content)
        binding.layoutCustom.addView(content)

        binding.layoutButtons.isVisible = true
        binding.btnCancel.isVisible = cancelText != null
        binding.btnCancel.text = cancelText.orEmpty()
        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        if (cancelText == null) {
            (binding.btnPrimary.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.marginStart = 0
                binding.btnPrimary.layoutParams = lp
            }
        }

        binding.btnPrimary.text = primaryText
        onPrimaryReady?.invoke(binding.btnPrimary)
        binding.btnPrimary.setOnClickListener {
            if (onSubmit()) dialog.dismiss()
        }
    }

    private fun show(
        context: Context,
        block: (BottomSheetGenericBinding, BottomSheetDialog) -> Unit
    ) {
        val dialog = BottomSheetDialog(context, R.style.BottomSheetDialogTheme)
        val binding = BottomSheetGenericBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setDimAmount(0.4f)
        dialog.setOnShowListener { shown ->
            (shown as? BottomSheetDialog)
                ?.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
                ?.let { sheet ->
                    BottomSheetBehavior.from(sheet).apply {
                        state = BottomSheetBehavior.STATE_EXPANDED
                        skipCollapsed = true
                    }
                }
        }

        block(binding, dialog)
        dialog.show()
    }

    private fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
