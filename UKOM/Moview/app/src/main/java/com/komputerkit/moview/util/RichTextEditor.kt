package com.komputerkit.moview.util

import android.os.Build
import android.text.Html
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.text.style.UnderlineSpan
import android.widget.EditText

/**
 * Rich-text helpers shared by the review editor and the profile bio editor.
 *
 * Both use the exact same storage format: `Html.toHtml` on the styled text, which
 * keeps bold / italic / underline / links (the four toolbar actions) and nothing
 * else. Rendering goes through [HtmlText.decode].
 */
object RichTextEditor {

    /** Toggles bold/italic on the selection. Returns false when nothing is selected. */
    fun applyStyle(editText: EditText, style: Int): Boolean {
        val start = editText.selectionStart
        val end = editText.selectionEnd
        if (start == end || start < 0) return false

        val spannable = editText.text as? SpannableStringBuilder
            ?: SpannableStringBuilder(editText.text)

        val existing = spannable.getSpans(start, end, StyleSpan::class.java)
        val hasStyle = existing.any { it.style == style }

        if (hasStyle) {
            existing.filter { it.style == style }.forEach { spannable.removeSpan(it) }
        } else {
            spannable.setSpan(StyleSpan(style), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        editText.setText(spannable)
        editText.setSelection(start, end)
        return true
    }

    /** Toggles underline on the selection. Returns false when nothing is selected. */
    fun applyUnderline(editText: EditText): Boolean {
        val start = editText.selectionStart
        val end = editText.selectionEnd
        if (start == end || start < 0) return false

        val spannable = editText.text as? SpannableStringBuilder
            ?: SpannableStringBuilder(editText.text)

        val existing = spannable.getSpans(start, end, UnderlineSpan::class.java)
        if (existing.isNotEmpty()) {
            existing.forEach { spannable.removeSpan(it) }
        } else {
            spannable.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        editText.setText(spannable)
        editText.setSelection(start, end)
        return true
    }

    /**
     * Inserts (or replaces) a link. [title] goes in as the visible text, [url] as
     * the href, exactly like the review editor does.
     */
    fun insertLink(editText: EditText, url: String, title: String) {
        val start = editText.selectionStart.coerceAtLeast(0)
        val end = editText.selectionEnd.coerceAtLeast(start)
        val fullUrl = if (url.startsWith("http://") || url.startsWith("https://")) {
            url
        } else {
            "https://$url"
        }
        val label = title.ifBlank { fullUrl }

        val spannable = editText.text as? SpannableStringBuilder
            ?: SpannableStringBuilder(editText.text)

        if (start != end) {
            spannable.replace(start, end, label)
        } else {
            spannable.insert(start, label)
        }
        spannable.setSpan(
            URLSpan(fullUrl),
            start,
            start + label.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        editText.setText(spannable)
        editText.setSelection(start + label.length)
    }

    /** Styled text → the stored HTML format (same as the review editor). */
    fun toHtml(spannable: CharSequence?): String {
        if (spannable == null) return ""
        if (spannable !is Spanned) return spannable.toString()

        val html = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Html.toHtml(spannable, Html.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE)
        } else {
            @Suppress("DEPRECATION")
            Html.toHtml(spannable)
        }

        return html
            .replace("<p dir=\"ltr\">", "")
            .replace("</p>", "")
            .replace("\n", "")
            .trim()
    }

    /**
     * True when the stored bio actually uses the rich-text format. Legacy bios are
     * plain text and must be shown verbatim (so a literal "<3" is not eaten).
     */
    private val MARKUP_TAG = Regex(
        """</?(?:b|strong|i|em|u|a|br|p)(?=[\s/>])""",
        RegexOption.IGNORE_CASE
    )

    fun looksLikeMarkup(raw: String?): Boolean =
        !raw.isNullOrEmpty() && MARKUP_TAG.containsMatchIn(raw)

    /** Characters the user actually typed, markup excluded (for length limits). */
    fun plainLength(html: CharSequence?): Int = plainText(html).length

    /** Markup stripped text; used for limits and for empty checks. */
    fun plainText(html: CharSequence?): String {
        val raw = html?.toString().orEmpty()
        if (raw.isEmpty()) return ""
        val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT)
        } else {
            @Suppress("DEPRECATION")
            Html.fromHtml(raw)
        }
        return decoded.toString().trim()
    }
}
