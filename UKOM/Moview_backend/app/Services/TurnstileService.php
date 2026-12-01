<?php

namespace App\Services;

use Illuminate\Http\Request;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\Log;

/**
 * Cloudflare Turnstile verification (server side).
 *
 * The secret key never leaves the backend; clients only carry the short-lived
 * token produced by the widget. Enforcement is strict: a missing secret, a
 * missing token, an invalid token, or a failed/timeout verification all reject
 * the request (fail closed).
 */
class TurnstileService
{
    /** Form field accepted from web forms (the Android app sends the same name). */
    public const FIELD = 'turnstile_token';

    public const MESSAGE_REQUIRED = 'Verifikasi keamanan wajib diselesaikan sebelum melanjutkan.';
    public const MESSAGE_FAILED = 'Verifikasi keamanan (CAPTCHA) tidak valid. Silakan coba lagi.';

    public function enabled(): bool
    {
        return trim((string) config('services.turnstile.secret_key')) !== '';
    }

    public function siteKey(): ?string
    {
        $key = trim((string) config('services.turnstile.site_key'));

        return $key === '' ? null : $key;
    }

    /** Token from a request: our own field, or Cloudflare's implicit form input. */
    public function tokenFrom(Request $request): ?string
    {
        $token = $request->input(self::FIELD, $request->input('cf-turnstile-response'));

        return is_string($token) ? trim($token) : null;
    }

    /**
     * True only when the token is present and Cloudflare confirms it. There is
     * no bypass: an unconfigured secret, a network error or a timeout rejects.
     */
    public function verify(?string $token, ?string $ip = null): bool
    {
        $secret = trim((string) config('services.turnstile.secret_key'));

        if ($secret === '') {
            Log::error('Turnstile verify: TURNSTILE_SECRET_KEY is empty (fail closed)');

            return false;
        }

        $token = trim((string) $token);
        if ($token === '') {
            Log::warning('Turnstile verify: token missing', ['ip' => $ip]);

            return false;
        }

        try {
            $response = Http::asForm()
                ->connectTimeout(10)
                ->timeout(15)
                ->acceptJson()
                ->post((string) config('services.turnstile.verify_url'), array_filter([
                    'secret' => $secret,
                    'response' => $token,
                    'remoteip' => $ip,
                ], fn ($value) => $value !== null && $value !== ''));

            if (! $response->successful()) {
                Log::warning('Turnstile verify: unexpected HTTP status', [
                    'status' => $response->status(),
                ]);

                return false;
            }

            $success = $response->json('success') === true;

            if (! $success) {
                // error-codes: invalid-input-response (expired/used token),
                // invalid-input-secret (wrong key), bad hostname, duplicate, ...
                Log::warning('Turnstile verify: rejected', [
                    'error_codes' => $response->json('error-codes', []),
                    'hostname' => $response->json('hostname'),
                ]);
            }

            return $success;
        } catch (\Throwable $e) {
            Log::warning('Turnstile verify failed', ['message' => $e->getMessage()]);

            return false;
        }
    }

    /**
     * Null when the request passes, otherwise the Indonesian error message.
     * Lets controllers reject before touching credentials. Always 422-worthy.
     */
    public function failureMessage(Request $request): ?string
    {
        if (trim((string) $this->tokenFrom($request)) === '') {
            return self::MESSAGE_REQUIRED;
        }

        return $this->verifyRequest($request) ? null : self::MESSAGE_FAILED;
    }

    /** Verify the token carried by a request. */
    public function verifyRequest(Request $request): bool
    {
        return $this->verify($this->tokenFrom($request), $request->ip());
    }
}
