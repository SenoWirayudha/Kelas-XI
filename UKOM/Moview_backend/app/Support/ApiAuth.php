<?php

namespace App\Support;

use App\Models\User;
use Illuminate\Http\Request;

/**
 * Resolves the signed-in app user from the opaque bearer token issued at
 * login (users.remember_token). The public API routes are not behind Sanctum,
 * so ownership checks read the token here instead of trusting a URL/body id.
 */
class ApiAuth
{
    public static function token(Request $request): ?string
    {
        $token = (string) $request->bearerToken();

        if ($token === '') {
            $header = trim((string) $request->header('Authorization', ''));
            $token = trim(str_ireplace('Bearer', '', $header));
        }

        return $token === '' ? null : $token;
    }

    public static function user(Request $request): ?User
    {
        $token = self::token($request);

        if ($token === null) {
            return null;
        }

        return User::query()
            ->where('remember_token', $token)
            ->where('status', 'active')
            ->first();
    }

    /**
     * True when the request carries the token of the user in $userId.
     * Staff/manager accounts never pass a user-side ownership check.
     */
    public static function owns(Request $request, int $userId): bool
    {
        $user = self::user($request);

        return $user !== null
            && (int) $user->id === $userId
            && $user->role === User::ROLE_USER;
    }
}
