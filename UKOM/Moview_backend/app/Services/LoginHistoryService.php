<?php

namespace App\Services;

use App\Models\LoginHistory;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Log;

/**
 * Records successful logins and emails the user when a login comes from a
 * device + IP combination that has never been seen on the account before.
 *
 * Everything here is best-effort: a logging/mail failure must never break
 * the login itself, so every entry point swallows Throwable and only logs it.
 */
class LoginHistoryService
{
    public const METHOD_EMAIL = 'email';
    public const METHOD_GOOGLE = 'google';

    /**
     * The real client IP. The backend runs behind ngrok, so the proxy address
     * Laravel sees is not the user's: the first hop of X-Forwarded-For is the
     * client. Falls back to Laravel's own IP when the header is missing/garbled.
     */
    public static function clientIp(Request $request): string
    {
        $forwarded = (string) $request->header('X-Forwarded-For', '');

        if ($forwarded !== '') {
            foreach (explode(',', $forwarded) as $candidate) {
                $candidate = trim($candidate);
                if ($candidate !== '' && filter_var($candidate, FILTER_VALIDATE_IP)) {
                    return $candidate;
                }
            }
        }

        return (string) ($request->ip() ?? '');
    }

    /**
     * Human readable device label derived from the User-Agent:
     *  - Android app : "Android • Pixel 7"
     *  - desktop web : "Chrome • Windows" / "Safari • macOS"
     */
    public static function deviceLabel(?string $userAgent): string
    {
        $ua = trim((string) $userAgent);

        // Native app: "Moview-Android/1.0 (Android 14; Pixel 7)".
        if (preg_match('/Moview-Android\/[\d.]+\s*\(Android\s*([^;)]*);\s*([^)]+)\)/i', $ua, $m)) {
            $model = trim($m[2]);

            return 'Android • ' . ($model !== '' ? $model : 'Perangkat');
        }

        if (stripos($ua, 'Android') !== false) {
            // Generic Android UA/browser: "... (Linux; Android 14; Pixel 7 Build/UP1A)".
            if (preg_match('/Android\s+([\d.]+)(?:;\s*([^;)]+))?/i', $ua, $m)) {
                $model = isset($m[2])
                    ? trim((string) preg_replace('/\s*Build\/.*$/i', '', trim($m[2])))
                    : '';

                return 'Android • ' . ($model !== '' ? $model : 'Perangkat');
            }

            return 'Android';
        }

        if (preg_match('/iPhone/i', $ua)) {
            return 'iPhone • iOS';
        }

        if (preg_match('/iPad/i', $ua)) {
            return 'iPad • iOS';
        }

        $os = match (true) {
            (bool) preg_match('/Windows/i', $ua) => 'Windows',
            (bool) preg_match('/Macintosh|Mac OS X/i', $ua) => 'macOS',
            (bool) preg_match('/CrOS/i', $ua) => 'ChromeOS',
            (bool) preg_match('/Linux/i', $ua) => 'Linux',
            default => null,
        };

        $browser = match (true) {
            (bool) preg_match('/Edg\//i', $ua) => 'Edge',
            (bool) preg_match('/OPR\/|Opera/i', $ua) => 'Opera',
            (bool) preg_match('/Chrome\//i', $ua) => 'Chrome',
            (bool) preg_match('/Firefox\//i', $ua) => 'Firefox',
            (bool) preg_match('/Safari\//i', $ua) => 'Safari',
            default => null,
        };

        if ($browser !== null && $os !== null) {
            return $browser . ' • ' . $os;
        }

        if ($browser !== null) {
            return $browser;
        }

        if ($os !== null) {
            return $os;
        }

        // Older app builds / HTTP clients that send no device information.
        if ($ua === '' || preg_match('/okhttp|curl|Dalvik/i', $ua)) {
            return 'Aplikasi Moview';
        }

        return 'Perangkat tidak dikenal';
    }

    /**
     * Stores one login row and, when this is a new device+IP for an account
     * that already has history, emails the owner. Never throws.
     */
    public static function record(Request $request, int $userId, string $loginMethod): void
    {
        try {
            $ip = self::clientIp($request);
            $userAgent = mb_substr((string) ($request->userAgent() ?? ''), 0, 500);
            $deviceLabel = self::deviceLabel($userAgent);

            $hadHistory = DB::table('login_history')
                ->where('user_id', $userId)
                ->exists();

            $knownDevice = $hadHistory && DB::table('login_history')
                ->where('user_id', $userId)
                ->where('device_label', $deviceLabel)
                ->where('ip_address', $ip)
                ->exists();

            LoginHistory::create([
                'user_id' => $userId,
                'ip_address' => $ip !== '' ? $ip : null,
                'user_agent' => $userAgent !== '' ? $userAgent : null,
                'device_label' => $deviceLabel,
                'login_method' => $loginMethod,
            ]);

            // First-ever login never sends mail; a known device+IP neither.
            if ($hadHistory && ! $knownDevice) {
                self::notifyNewLogin($userId, $deviceLabel, $ip, $loginMethod);
            }
        } catch (\Throwable $e) {
            Log::warning('Login history not recorded', [
                'user_id' => $userId,
                'error' => $e->getMessage(),
            ]);
        }
    }

    /** "Ada login baru" email. Failure is logged, never rethrown. */
    private static function notifyNewLogin(int $userId, string $deviceLabel, string $ip, string $loginMethod): void
    {
        try {
            $user = DB::table('users')->where('id', $userId)->first();

            if (! $user || empty($user->email)) {
                return;
            }

            $username = $user->username ?: 'there';
            $methodLabel = $loginMethod === self::METHOD_GOOGLE ? 'Google' : 'Email & password';
            $timeLabel = now()->locale('id')->isoFormat('D MMMM Y, HH:mm') . ' WIB';
            $ipAddress = $ip !== '' ? $ip : '-';

            app(BrevoMailer::class)->send(
                $user->email,
                'Login Baru ke Akun Moview-mu',
                view('emails.login-notice', compact(
                    'username',
                    'deviceLabel',
                    'ipAddress',
                    'timeLabel',
                    'methodLabel'
                ))->render(),
                ['type' => 'login_notice', 'user_id' => $userId]
            );
        } catch (\Throwable $e) {
            Log::warning('New-login notification not sent', [
                'user_id' => $userId,
                'error' => $e->getMessage(),
            ]);
        }
    }
}
