<?php

namespace App\Support;

/**
 * Resolves a movie_media / default poster-backdrop path to a browser URL.
 *
 * Local uploads are stored as relative paths (e.g. movies/1/poster/abc.jpg).
 * TMDB imports store full remote image URLs (https://image.tmdb.org/...).
 * Both forms are valid in the existing media structure.
 */
final class MediaPath
{
    public static function isRemote(?string $path): bool
    {
        return is_string($path) && (bool) preg_match('#^https?://#i', trim($path));
    }

    public static function url(?string $path): ?string
    {
        if ($path === null) {
            return null;
        }

        $path = trim($path);
        if ($path === '') {
            return null;
        }

        if (self::isRemote($path)) {
            return $path;
        }

        return asset('storage/' . ltrim($path, '/'));
    }
}
