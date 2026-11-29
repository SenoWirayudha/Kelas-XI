package com.komputerkit.moview.util

import android.graphics.Color
import android.os.Build
import android.text.Html
import android.text.method.LinkMovementMethod
import android.util.LruCache
import android.widget.TextView

/**
 * Small LRU cache for decoded review HTML.
 *
 * `Html.fromHtml` is one of the most expensive calls in the review rows and it
 * used to run on every bind (and again on every spoiler tap). Decoding once per
 * distinct source string makes scrolling back through a long review list cheap.
 */
object HtmlText {

    private val cache = LruCache<String, CharSequence>(300)

    /** Decode HTML (or plain text) to a Spanned, memoised by the raw string. */
    fun decode(raw: String): CharSequence {
        cache.get(raw)?.let { return it }
        val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT)
        } else {
            @Suppress("DEPRECATION")
            Html.fromHtml(raw)
        }
        cache.put(raw, decoded)
        return decoded
    }

    /**
     * Some payloads are double-encoded ("&amp;#128512;"): decode twice and keep
     * the result as plain text. Memoised by the raw string as well.
     */
    fun decodeToString(raw: String): CharSequence {
        cache.get(raw)?.let { return it }
        var decoded = raw
        repeat(2) {
            val next = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                Html.fromHtml(decoded, Html.FROM_HTML_MODE_COMPACT).toString()
            } else {
                @Suppress("DEPRECATION")
                Html.fromHtml(decoded).toString()
            }
            if (next == decoded) {
                cache.put(raw, decoded)
                return decoded
            }
            decoded = next
        }
        cache.put(raw, decoded)
        return decoded
    }

    /**
     * Renders a profile bio with exactly the decoder the review rows use, so bold
     * / italic / underline / links look and behave the same. Legacy plain-text
     * bios are shown verbatim (a literal "<3" is never eaten).
     *
     * @return true when something is visible (caller hides the view otherwise).
     */
    fun renderBioInto(
        textView: TextView,
        raw: String?,
        clickableLinks: Boolean = true
    ): Boolean {
        val value = raw.orEmpty()
        // Older saves stored the bio entity-escaped (&lt;b&gt;...): unescape once so
        // those rows render formatted too instead of showing literal tags.
        val markup = when {
            RichTextEditor.looksLikeMarkup(value) -> value
            value.contains("&lt;") -> {
                val unescaped = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    Html.fromHtml(value, Html.FROM_HTML_MODE_COMPACT).toString()
                } else {
                    @Suppress("DEPRECATION")
                    Html.fromHtml(value).toString()
                }
                if (RichTextEditor.looksLikeMarkup(unescaped)) unescaped else null
            }
            else -> null
        }

        if (markup == null) {
            val plain = value.trim()
            textView.text = plain
            textView.movementMethod = null
            return plain.isNotEmpty()
        }

        val spanned = decode(markup)
        textView.text = spanned
        if (clickableLinks) {
            textView.movementMethod = LinkMovementMethod.getInstance()
            // No blue highlight flash when a link is tapped (reviews do the same).
            textView.highlightColor = Color.TRANSPARENT
        }
        return spanned.toString().trim().isNotEmpty()
    }

    /** Exposed for tests/diagnostics: number of cached entries. */
    fun size(): Int = cache.size()
}
