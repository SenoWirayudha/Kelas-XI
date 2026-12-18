package com.komputerkit.moview.util

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import com.google.android.material.chip.Chip
import com.komputerkit.moview.R

/**
 * Binds the shared password checklist (layout/view_password_checklist.xml):
 * each pill turns green as its rule is met.
 */
class PasswordChecklist(root: View) {

    private val context: Context = root.context
    private val rows: List<Pair<TextView, (String) -> Boolean>> = listOf(
        root.findViewById<TextView>(R.id.tv_rule_length) to { p: String -> PasswordPolicy.hasLength(p) },
        root.findViewById<TextView>(R.id.tv_rule_letter) to { p: String -> PasswordPolicy.hasLetter(p) },
        root.findViewById<TextView>(R.id.tv_rule_number) to { p: String -> PasswordPolicy.hasDigit(p) },
        root.findViewById<TextView>(R.id.tv_rule_symbol) to { p: String -> PasswordPolicy.hasSymbol(p) }
    )

    private val metColor = ContextCompat.getColor(context, R.color.success_green)
    private val pendingColor = ContextCompat.getColor(context, R.color.text_secondary)
    private val metBackground = ContextCompat.getColor(context, R.color.password_chip_met_bg)
    private val pendingBackground = ContextCompat.getColor(context, R.color.dark_surface)
    private val pendingStroke = ContextCompat.getColor(context, R.color.input_border)

    fun update(password: String) {
        rows.forEach { (row, rule) ->
            val met = rule(password)
            val color = if (met) metColor else pendingColor
            row.setTextColor(color)
            if (row is Chip) {
                row.chipIconTint = ColorStateList.valueOf(color)
                row.chipStrokeColor = ColorStateList.valueOf(if (met) metColor else pendingStroke)
                row.chipBackgroundColor =
                    ColorStateList.valueOf(if (met) metBackground else pendingBackground)
            } else {
                TextViewCompat.setCompoundDrawableTintList(row, ColorStateList.valueOf(color))
            }
        }
    }
}
