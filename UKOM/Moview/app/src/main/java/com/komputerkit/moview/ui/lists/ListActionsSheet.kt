package com.komputerkit.moview.ui.lists

import android.view.View
import androidx.fragment.app.Fragment
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.komputerkit.moview.R
import com.komputerkit.moview.data.model.FilmList
import com.komputerkit.moview.databinding.BottomSheetEntryActionsBinding

/**
 * The single list menu used everywhere a user opens their own list:
 * Your List (detail page) and My List (long press). Edit / Pin-Unpin / Delete.
 */
object ListActionsSheet {

    fun show(
        fragment: Fragment,
        list: FilmList,
        onEdit: () -> Unit,
        onTogglePin: () -> Unit,
        onDelete: () -> Unit
    ) {
        val dialog = BottomSheetDialog(fragment.requireContext(), R.style.BottomSheetDialogTheme)
        val sheet = BottomSheetEntryActionsBinding.inflate(fragment.layoutInflater)
        dialog.setContentView(sheet.root)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setDimAmount(0.4f)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true

        sheet.tvMovieTitle.text = list.title
        sheet.tvMovieYear.text = "${list.itemsCount} Films"
        sheet.tvDeleteLabel.text = "Delete list"
        sheet.btnShareInstagram.visibility = View.GONE
        sheet.tvPinLabel.text = if (list.isPinned) "Unpin from profile" else "Pin to profile"

        sheet.btnEdit.setOnClickListener {
            dialog.dismiss()
            onEdit()
        }
        sheet.btnPin.setOnClickListener {
            dialog.dismiss()
            onTogglePin()
        }
        sheet.btnDeleteEntry.setOnClickListener {
            dialog.dismiss()
            onDelete()
        }

        dialog.show()
    }
}
