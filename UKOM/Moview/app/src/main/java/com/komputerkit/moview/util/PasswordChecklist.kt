package com.komputerkit.moview.util

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.komputerkit.moview.R

/**
 * Binds the shared password checklist (layout/view_password_checklist.xml):
 * each row turns green as its rule is met.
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

    fun update(password: String) {
        rows.forEach { (row, rule) ->
            val met = rule(password)
            val color = if (met) metColor else pendingColor
            row.setTextColor(color)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
                row,
                android.content.res.ColorStateList.valueOf(color)
            )
        }
    }
}
