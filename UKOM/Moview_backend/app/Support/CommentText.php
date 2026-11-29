<?php

namespace App\Support;

/**
 * The Android app stores comments/reviews as limited HTML (`<b>`, `<i>`,
 * `<u>`, `<a>`, `<br>` — the rich formatting toolbar). The admin panel has to
 * show that text readably:
 *
 *   - tags must never be printed literally ("WOW<br>" is what a plain escaped
 *     echo produces),
 *   - real line breaks from `<br>` / `</p>` must stay line breaks,
 *   - the output must already be escaped, so a view can echo it with {!! !!}.
 */
class CommentText
{
    /** Plain text version: tags stripped, line breaks preserved, entities decoded. */
    public static function plain(?string $text): string
    {
        $text = (string) $text;
        if ($text === '') {
            return '';
        }

        // Line breaks first: <br> and block closings are real new lines.
        $text = preg_replace('/<br\s*\/?>/i', "\n", $text);
        $text = preg_replace('/<\/(p|div|li|blockquote)>/i', "\n", $text);

        // Drop every remaining tag, then decode entities (&amp; &quot; ...).
        $text = strip_tags($text);
        $text = html_entity_decode($text, ENT_QUOTES | ENT_HTML5, 'UTF-8');

        // Normalise new lines and collapse runs of blank lines.
        $text = str_replace(["\r\n", "\r"], "\n", $text);
        $text = preg_replace("/\n{3,}/", "\n\n", $text);

        return trim($text);
    }

    /**
     * Safe HTML for the admin views: escaped text with <br> for new lines.
     * Use with `{!! ... !!}` — the value is already escaped.
     */
    public static function html(?string $text): string
    {
        return nl2br(e(self::plain($text)), false);
    }
}
