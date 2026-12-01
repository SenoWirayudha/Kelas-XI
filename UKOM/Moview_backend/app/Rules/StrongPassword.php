<?php

namespace App\Rules;

use Closure;
use Illuminate\Contracts\Validation\ValidationRule;

/**
 * One password policy for every password-creating endpoint (register, reset,
 * change-password, admin-created manager/staff accounts).
 *
 * Login is intentionally NOT validated with this rule: existing accounts with
 * an older, weaker password must still be able to sign in.
 */
class StrongPassword implements ValidationRule
{
    public const MIN = 8;
    public const MAX = 64;

    public const MESSAGE =
        'Password minimal 8 karakter dan harus mengandung huruf, angka, dan simbol.';

    public const MESSAGE_TOO_LONG =
        'Password maksimal 64 karakter.';

    public function validate(string $attribute, mixed $value, Closure $fail): void
    {
        if (! is_string($value)) {
            $fail(self::MESSAGE);

            return;
        }

        $length = mb_strlen($value);

        if ($length > self::MAX) {
            $fail(self::MESSAGE_TOO_LONG);

            return;
        }

        if (! self::passes($value)) {
            $fail(self::MESSAGE);
        }
    }

    /** length 8..64 characters, contains a letter, a digit and a symbol. */
    public static function passes(?string $password): bool
    {
        if (! is_string($password)) {
            return false;
        }

        $length = mb_strlen($password);

        return $length >= self::MIN
            && $length <= self::MAX
            && preg_match('/\p{L}/u', $password) === 1
            && preg_match('/\p{N}/u', $password) === 1
            && preg_match('/[^\p{L}\p{N}]/u', $password) === 1;
    }
}
