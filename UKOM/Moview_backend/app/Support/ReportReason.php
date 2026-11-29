<?php

namespace App\Support;

/**
 * Human labels for the report reason picked in the app's report sheet.
 *
 * One source for every admin surface (notification dropdown, flagged content
 * page and the per-type moderation pages), so the same reason always reads the
 * same way.
 */
class ReportReason
{
    /** reason code => label (wording matches the app's report sheet). */
    public const LABELS = [
        'spam' => 'Spam',
        'harassment' => 'Ujaran kebencian / pelecehan',
        'adult' => 'Konten dewasa / tidak pantas',
        'spoiler' => 'Spoiler tanpa peringatan',
        'misinformation' => 'Informasi palsu / menyesatkan',
        'other' => 'Lainnya',
    ];

    /** Readable label for a stored reason code; null when no reason is stored. */
    public static function label(?string $code): ?string
    {
        $code = trim((string) $code);
        if ($code === '') {
            return null;
        }

        return self::LABELS[$code] ?? ucfirst($code);
    }

    /** Trimmed optional detail text; null when blank. */
    public static function detail(?string $detail): ?string
    {
        $detail = trim((string) $detail);
        return $detail === '' ? null : $detail;
    }
}
