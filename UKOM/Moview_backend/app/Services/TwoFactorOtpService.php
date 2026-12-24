<?php

namespace App\Services;

use App\Models\EmailOtp;
use Illuminate\Support\Facades\Log;

/**
 * Issues and consumes the purpose-bound OTPs used by two-factor authentication
 * (login challenge, activation and deactivation).
 *
 * Every record carries payload.purpose = two_factor plus an `action` so a code
 * requested for enabling 2FA can never be replayed to disable it or to log in.
 */
class TwoFactorOtpService
{
    public const ACTION_LOGIN = 'login';
    public const ACTION_ENABLE = 'enable';
    public const ACTION_DISABLE = 'disable';

    /**
     * Creates (or replaces) the pending two_factor OTP for an email and emails
     * the plaintext 6-digit code. Returns false when the mail was not accepted.
     */
    public function issue(
        string $email,
        object $user,
        string $action,
        array $extraPayload = [],
        ?string $ipAddress = null
    ): bool {
        EmailOtp::purgePurpose($email, EmailOtp::PURPOSE_TWO_FACTOR);

        $code = str_pad((string) random_int(0, 999999), 6, '0', STR_PAD_LEFT);

        $record = EmailOtp::create([
            'email' => $email,
            'code' => EmailOtp::hash($code),
            'expires_at' => now()->addMinutes(EmailOtp::TTL_MINUTES),
            'attempts' => 0,
            'payload' => array_merge([
                'purpose' => EmailOtp::PURPOSE_TWO_FACTOR,
                'action' => $action,
                'user_id' => (int) ($user->id ?? 0),
            ], $extraPayload),
            'created_at' => now(),
        ]);

        $username = $user->username ?: 'there';
        $ttl = EmailOtp::TTL_MINUTES;
        $ipAddress = $ipAddress ?: LoginHistoryService::clientIp(request());

        [$subject, $heading, $intro, $footer] = $this->copyFor($action);

        $sent = app(BrevoMailer::class)->send(
            $email,
            $subject,
            view('emails.otp-action', compact(
                'username',
                'code',
                'ttl',
                'heading',
                'intro',
                'footer',
                'ipAddress'
            ))->render()
        );

        if (! $sent) {
            if (app()->environment('local')) {
                Log::warning('OTP dev fallback (email not sent)', [
                    'email' => $email,
                    'purpose' => EmailOtp::PURPOSE_TWO_FACTOR,
                    'action' => $action,
                    'code' => $code,
                ]);

                return true;
            }

            $record->delete();

            return false;
        }

        return true;
    }

    /**
     * Pending two_factor OTP for an email, action and (optionally) user id.
     * Returns null when the pending record belongs to a different action.
     */
    public function pendingFor(string $email, string $action, int $userId = 0): ?EmailOtp
    {
        $record = EmailOtp::pending($email, EmailOtp::PURPOSE_TWO_FACTOR);

        if (! $record) {
            return null;
        }

        $payloadAction = (string) ($record->payload['action'] ?? '');
        $payloadUser = (int) ($record->payload['user_id'] ?? 0);

        if ($payloadAction !== $action) {
            return null;
        }

        if ($userId !== 0 && $payloadUser !== 0 && $payloadUser !== $userId) {
            return null;
        }

        return $record;
    }

    /** Pending login challenge record matching a plaintext temporary token. */
    public function pendingByTempToken(string $plainToken): ?EmailOtp
    {
        $hash = hash('sha256', $plainToken);

        return EmailOtp::query()
            ->where('created_at', '>=', now()->subMinutes(EmailOtp::TTL_MINUTES + 1))
            ->get()
            ->first(function (EmailOtp $record) use ($hash) {
                if (EmailOtp::purposeOf($record) !== EmailOtp::PURPOSE_TWO_FACTOR) {
                    return false;
                }

                if (($record->payload['action'] ?? '') !== self::ACTION_LOGIN) {
                    return false;
                }

                $stored = (string) ($record->payload['temp_token'] ?? '');

                return $stored !== '' && hash_equals($stored, $hash);
            });
    }

    /** Payload user id helper. */
    public function userIdOf(EmailOtp $record): int
    {
        return (int) ($record->payload['user_id'] ?? 0);
    }

    /**
     * Validates expiry / attempts / code and consumes the record on success.
     * Returns an error message on failure, or null when the code is accepted.
     */
    public function consume(EmailOtp $record, string $code): ?string
    {
        if ($record->isExpired()) {
            $record->delete();

            return 'Kode OTP sudah kedaluwarsa. Minta kode baru lewat tombol Kirim ulang.';
        }

        if ($record->isMaxedOut()) {
            $record->delete();

            return 'Terlalu banyak percobaan. Minta kode baru lewat tombol Kirim ulang.';
        }

        if (! hash_equals($record->code, EmailOtp::hash($code))) {
            $record->attempts++;
            $remaining = EmailOtp::MAX_ATTEMPTS - $record->attempts;

            if ($remaining <= 0) {
                $record->delete();

                return 'Kode OTP salah. Terlalu banyak percobaan — minta kode baru lewat tombol Kirim ulang.';
            }

            $record->save();

            return "Kode OTP salah. Sisa percobaan: {$remaining}.";
        }

        // Single-use: consume before touching the account.
        $record->delete();

        return null;
    }

    /** @return array{0:string,1:string,2:string,3:string} */
    private function copyFor(string $action): array
    {
        return match ($action) {
            self::ACTION_ENABLE => [
                'Kode Aktivasi Autentikasi Dua Faktor — Moview',
                'Aktifkan Autentikasi Dua Faktor',
                'gunakan kode di bawah ini untuk mengaktifkan autentikasi dua faktor di akun Moview-mu.',
                'Kalau kamu tidak meminta ini, abaikan email ini — autentikasi dua faktor tetap nonaktif.',
            ],
            self::ACTION_DISABLE => [
                'Kode Nonaktifkan Autentikasi Dua Faktor — Moview',
                'Nonaktifkan Autentikasi Dua Faktor',
                'gunakan kode di bawah ini untuk menonaktifkan autentikasi dua faktor di akun Moview-mu.',
                'Kalau kamu tidak meminta ini, segera ganti password akunmu.',
            ],
            default => [
                'Kode Verifikasi Dua Faktor — Moview',
                'Verifikasi Dua Faktor',
                'gunakan kode di bawah ini untuk melanjutkan login ke akun Moview-mu.',
                'Kalau kamu tidak merasa mencoba login, segera ganti password akunmu.',
            ],
        };
    }
}
