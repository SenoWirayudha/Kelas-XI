<?php

namespace App\Support;

/**
 * Age classification shown across the web and the mobile API.
 *
 * Priority: the LSF (Indonesian) classification wins when present, otherwise
 * the existing international age rating is used. When neither is filled the
 * film has no badge at all.
 */
final class AgeRating
{
    /** LSF classification values allowed on movies.lsf_rating. */
    public const LSF_OPTIONS = ['SU', '13+', '17+', '21+'];

    /** International ratings that mean "not classified" and never render. */
    private const UNRATED = ['nr', 'not rated'];

    public static function display(?string $lsfRating, ?string $ageRating): ?string
    {
        $lsf = trim((string) $lsfRating);
        if ($lsf !== '') {
            return $lsf;
        }

        $age = trim((string) $ageRating);
        if ($age === '' || in_array(strtolower($age), self::UNRATED, true)) {
            return null;
        }

        return $age;
    }

    /**
     * The ID check at the door only applies to Indonesian LSF 21+, never to
     * an international rating that happens to look similar.
     */
    public static function isLsf21Plus(?string $lsfRating): bool
    {
        return trim((string) $lsfRating) === '21+';
    }
}
