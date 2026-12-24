<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Services\LoginHistoryService;
use App\Services\TwoFactorOtpService;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\Facades\Validator;

/**
 * Two-factor authentication settings for signed-in email/password accounts.
 *
 * Activation and deactivation are both password-gated and OTP-confirmed:
 *   1. request OTP with the current password
 *   2. confirm with the 6-digit code (deactivation re-checks the password)
 *
 * All codes reuse the `two_factor` OTP purpose and are bound to an action so
 * one cannot be replayed for another.
 */
class TwoFactorController extends Controller
{
    private const RESEND_COOLDOWN_SECONDS = 60;
    private const MAX_SENDS_PER_HOUR = 5;

    private TwoFactorOtpService $otp;

    public function __construct(TwoFactorOtpService $otp)
    {
        $this->otp = $otp;
    }

    /** POST /api/v1/two-factor/enable/request-otp */
    public function requestEnableOtp(Request $request)
    {
        $user = $this->authenticatedUser($request);
        if (! $user) {
            return $this->unauthorized();
        }

        if ($this->isGoogleAccount($user)) {
            return $this->googleNotSupported();
        }

        $validator = Validator::make($request->all(), [
            'password' => 'required|string',
        ], [
            'password.required' => 'Password saat ini wajib diisi.',
        ]);

        if ($validator->fails()) {
            return $this->validationError($validator);
        }

        if (! Hash::check((string) $request->input('password'), (string) $user->password)) {
            return response()->json([
                'success' => false,
                'message' => 'Password saat ini salah.',
            ], 422);
        }

        if ((bool) ($user->two_factor_enabled ?? false)) {
            return response()->json([
                'success' => false,
                'message' => 'Autentikasi dua faktor sudah aktif.',
            ], 422);
        }

        $email = strtolower(trim((string) $user->email));
        $limited = $this->checkSendLimits($email);
        if ($limited !== null) {
            return $limited;
        }

        $sent = $this->otp->issue(
            $email,
            $user,
            TwoFactorOtpService::ACTION_ENABLE,
            [],
            LoginHistoryService::clientIp($request)
        );

        if (! $sent) {
            RateLimiter::clear('two-factor-action:' . $email);

            return response()->json([
                'success' => false,
                'message' => 'Kode OTP gagal dikirim ke emailmu. Coba lagi beberapa saat lagi.',
            ], 502);
        }

        return response()->json([
            'success' => true,
            'message' => 'Kode OTP sudah dikirim ke emailmu.',
        ]);
    }

    /** POST /api/v1/two-factor/enable */
    public function enable(Request $request)
    {
        $user = $this->authenticatedUser($request);
        if (! $user) {
            return $this->unauthorized();
        }

        if ($this->isGoogleAccount($user)) {
            return $this->googleNotSupported();
        }

        $validator = Validator::make($request->all(), [
            'code' => 'required|string|regex:/^\d{6}$/',
        ], [
            'code.required' => 'Kode OTP wajib diisi.',
            'code.regex' => 'Kode OTP harus 6 digit angka.',
        ]);

        if ($validator->fails()) {
            return $this->validationError($validator);
        }

        $email = strtolower(trim((string) $user->email));
        $record = $this->otp->pendingFor(
            $email,
            TwoFactorOtpService::ACTION_ENABLE,
            (int) $user->id
        );

        if (! $record) {
            return response()->json([
                'success' => false,
                'message' => 'Kode OTP tidak ditemukan. Minta kode baru.',
            ], 422);
        }

        $error = $this->otp->consume($record, (string) $request->input('code'));
        if ($error !== null) {
            return response()->json([
                'success' => false,
                'message' => $error,
            ], 422);
        }

        DB::table('users')->where('id', $user->id)->update([
            'two_factor_enabled' => true,
            'updated_at' => now(),
        ]);

        return response()->json([
            'success' => true,
            'message' => 'Autentikasi dua faktor berhasil diaktifkan.',
            'data' => [
                'two_factor_enabled' => true,
            ],
        ]);
    }

    /** POST /api/v1/two-factor/disable/request-otp */
    public function requestDisableOtp(Request $request)
    {
        $user = $this->authenticatedUser($request);
        if (! $user) {
            return $this->unauthorized();
        }

        if ($this->isGoogleAccount($user)) {
            return $this->googleNotSupported();
        }

        $validator = Validator::make($request->all(), [
            'password' => 'required|string',
        ], [
            'password.required' => 'Password saat ini wajib diisi.',
        ]);

        if ($validator->fails()) {
            return $this->validationError($validator);
        }

        if (! Hash::check((string) $request->input('password'), (string) $user->password)) {
            return response()->json([
                'success' => false,
                'message' => 'Password saat ini salah.',
            ], 422);
        }

        if (! (bool) ($user->two_factor_enabled ?? false)) {
            return response()->json([
                'success' => false,
                'message' => 'Autentikasi dua faktor belum aktif.',
            ], 422);
        }

        $email = strtolower(trim((string) $user->email));
        $limited = $this->checkSendLimits($email);
        if ($limited !== null) {
            return $limited;
        }

        $sent = $this->otp->issue(
            $email,
            $user,
            TwoFactorOtpService::ACTION_DISABLE,
            [],
            LoginHistoryService::clientIp($request)
        );

        if (! $sent) {
            RateLimiter::clear('two-factor-action:' . $email);

            return response()->json([
                'success' => false,
                'message' => 'Kode OTP gagal dikirim ke emailmu. Coba lagi beberapa saat lagi.',
            ], 502);
        }

        return response()->json([
            'success' => true,
            'message' => 'Kode OTP sudah dikirim ke emailmu.',
        ]);
    }

    /** POST /api/v1/two-factor/disable */
    public function disable(Request $request)
    {
        $user = $this->authenticatedUser($request);
        if (! $user) {
            return $this->unauthorized();
        }

        if ($this->isGoogleAccount($user)) {
            return $this->googleNotSupported();
        }

        $validator = Validator::make($request->all(), [
            'password' => 'required|string',
            'code' => 'required|string|regex:/^\d{6}$/',
        ], [
            'password.required' => 'Password saat ini wajib diisi.',
            'code.required' => 'Kode OTP wajib diisi.',
            'code.regex' => 'Kode OTP harus 6 digit angka.',
        ]);

        if ($validator->fails()) {
            return $this->validationError($validator);
        }

        if (! Hash::check((string) $request->input('password'), (string) $user->password)) {
            return response()->json([
                'success' => false,
                'message' => 'Password saat ini salah.',
            ], 422);
        }

        $email = strtolower(trim((string) $user->email));
        $record = $this->otp->pendingFor(
            $email,
            TwoFactorOtpService::ACTION_DISABLE,
            (int) $user->id
        );

        if (! $record) {
            return response()->json([
                'success' => false,
                'message' => 'Kode OTP tidak ditemukan. Minta kode baru.',
            ], 422);
        }

        $error = $this->otp->consume($record, (string) $request->input('code'));
        if ($error !== null) {
            return response()->json([
                'success' => false,
                'message' => $error,
            ], 422);
        }

        DB::table('users')->where('id', $user->id)->update([
            'two_factor_enabled' => false,
            'updated_at' => now(),
        ]);

        return response()->json([
            'success' => true,
            'message' => 'Autentikasi dua faktor dinonaktifkan.',
            'data' => [
                'two_factor_enabled' => false,
            ],
        ]);
    }

    // -----------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------

    /** Resolves the signed-in user from the Bearer remember_token. */
    private function authenticatedUser(Request $request): ?object
    {
        $header = (string) $request->header('Authorization', '');
        if ($header === '') {
            return null;
        }

        $token = trim(preg_replace('/^Bearer\s+/i', '', $header) ?? '');
        if ($token === '') {
            return null;
        }

        return DB::table('users')
            ->where('remember_token', $token)
            ->where('status', 'active')
            ->first();
    }

    private function isGoogleAccount(object $user): bool
    {
        return ($user->auth_provider ?? 'manual') === 'google';
    }

    /**
     * Applies the shared 60-second resend cooldown and 5-per-hour cap for a
     * 2FA OTP send. Returns a JsonResponse when throttled, null otherwise.
     */
    private function checkSendLimits(string $email): ?\Illuminate\Http\JsonResponse
    {
        $cooldownKey = 'two-factor-action:' . $email;
        if (RateLimiter::tooManyAttempts($cooldownKey, 1)) {
            $seconds = max(1, RateLimiter::availableIn($cooldownKey));

            return response()->json([
                'success' => false,
                'message' => "Tunggu {$seconds} detik sebelum meminta kode baru.",
            ], 429);
        }

        $hourKey = 'otp-hour:two_factor:' . sha1($email);
        if (RateLimiter::tooManyAttempts($hourKey, self::MAX_SENDS_PER_HOUR)) {
            $minutes = max(1, (int) ceil(RateLimiter::availableIn($hourKey) / 60));

            return response()->json([
                'success' => false,
                'message' => "Terlalu banyak permintaan kode untuk email ini. Coba lagi dalam {$minutes} menit.",
            ], 429);
        }

        RateLimiter::hit($cooldownKey, self::RESEND_COOLDOWN_SECONDS);
        RateLimiter::hit($hourKey, 3600);

        return null;
    }

    private function validationError($validator): \Illuminate\Http\JsonResponse
    {
        return response()->json([
            'success' => false,
            'message' => $validator->errors()->first(),
            'errors' => $validator->errors(),
        ], 422);
    }

    private function unauthorized(): \Illuminate\Http\JsonResponse
    {
        return response()->json([
            'success' => false,
            'message' => 'Unauthorized',
        ], 401);
    }

    private function googleNotSupported(): \Illuminate\Http\JsonResponse
    {
        return response()->json([
            'success' => false,
            'message' => 'Akun Google tidak menggunakan password.',
        ], 422);
    }
}
