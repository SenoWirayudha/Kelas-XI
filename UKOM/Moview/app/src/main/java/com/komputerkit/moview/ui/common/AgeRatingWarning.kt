package com.komputerkit.moview.ui.common

import android.content.Context
import com.komputerkit.moview.util.AgeRating

/**
 * 21+ ID check at the door. Same copy and bottom sheet as the festival
 * purchase flow, reused by the regular purchase flow.
 */
object AgeRatingWarning {

    fun showIfLsf21Plus(context: Context, lsfRating: String?, onConfirm: () -> Unit) {
        if (!AgeRating.isLsf21Plus(lsfRating)) {
            onConfirm()
            return
        }

        AppBottomSheet.confirm(
            context = context,
            title = "Film 21+",
            message = "Akan ada pengecekan KTP sebelum masuk teater. Pastikan kamu berusia " +
                "minimal 21 tahun dan membawa KTP/identitas asli.",
            confirmText = "Saya Mengerti",
            cancelText = "Batal"
        ) { onConfirm() }
    }
}
