<?php

namespace App\Support;

/**
 * Shared moderation copy for flagged content.
 *
 * The bell dropdown and the "View all flagged content" page must say the same
 * thing, so both build their buttons from here. The noun follows the content
 * type (Komentar / Review / List), and "Approve" is phrased as what it really
 * does: the report is dismissed and the content stays visible.
 */
class ModerationAction
{
    /** Normalise the content-type keys used by the flagged feeds. */
    public static function normalise(?string $type): string
    {
        return match ($type) {
            'review_comment', 'comment' => 'review_comment',
            'list_comment' => 'list_comment',
            'review' => 'review',
            'list', 'film_list' => 'list',
            default => 'content',
        };
    }

    /** What the row is about, in the singular. */
    public static function noun(?string $type): string
    {
        return match (self::normalise($type)) {
            'review_comment', 'list_comment' => 'Komentar',
            'review' => 'Review',
            'list' => 'List',
            default => 'Konten',
        };
    }

    /** "Hapus Komentar" / "Hapus Review" / "Hapus List". */
    public static function removeLabel(?string $type): string
    {
        return 'Hapus ' . self::noun($type);
    }

    /** 'Komentar disembunyikan dari aplikasi'. */
    public static function removeTooltip(?string $type): string
    {
        return self::noun($type) . ' disembunyikan dari aplikasi';
    }

    /** 'Hapus komentar ini?'. */
    public static function removeConfirm(?string $type): string
    {
        return 'Hapus ' . mb_strtolower(self::noun($type)) . ' ini?';
    }

    public static function removeConfirmDetail(?string $type): string
    {
        return self::noun($type) . ' akan disembunyikan dari aplikasi dan tidak tampil lagi bagi pengguna.';
    }

    /** Toast after a successful removal: 'Komentar dihapus'. */
    public static function removeToast(?string $type): string
    {
        return self::noun($type) . ' dihapus';
    }

    /** "Abaikan Laporan" — the report is closed, the content stays up. */
    public static function dismissLabel(): string
    {
        return 'Abaikan Laporan';
    }

    /** 'Komentar tetap tampil, laporan ditutup'. */
    public static function dismissTooltip(?string $type): string
    {
        return self::noun($type) . ' tetap tampil, laporan ditutup';
    }

    public static function dismissConfirm(): string
    {
        return 'Abaikan laporan ini?';
    }

    public static function dismissConfirmDetail(?string $type): string
    {
        return self::noun($type) . ' tetap tampil di aplikasi dan laporan ditutup.';
    }

    /** Toast after a successful dismissal: 'Laporan diabaikan, komentar tetap tampil'. */
    public static function dismissToast(?string $type): string
    {
        return 'Laporan diabaikan, ' . mb_strtolower(self::noun($type)) . ' tetap tampil';
    }
}
