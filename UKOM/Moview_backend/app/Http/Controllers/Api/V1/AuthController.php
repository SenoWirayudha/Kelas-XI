<?php

namespace App\Http\Controllers\Api\V1;

use App\Http\Controllers\Controller;
use App\Models\EmailOtp;
use App\Rules\StrongPassword;
use App\Services\BrevoMailer;
use App\Services\LoginHistoryService;
use App\Services\TurnstileService;
use App\Services\TwoFactorOtpService;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Log;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\Facades\Validator;

class AuthController extends Controller
{
    /**
     * Login user
     * 
     * @param Request $request
     * @return \Illuminate\Http\JsonResponse
     */
    public function login(Request $request)
    {
        // CAPTCHA is checked before any credential lookup.
        if ($message = app(TurnstileService::class)->failureMessage($request)) {
            return response()->json([
                'success' => false,
                'message' => $message,
            ], 422);
        }

        // Validate input. `identifier` is email OR username; `email` is still
        // accepted for older app builds.
        $validator = Validator::make($request->all(), [
            'identifier' => 'required_without:email|string|max:255',
            'email' => 'nullable|string|max:255',
            'password' => 'required|string|min:6'
        ]);

        if ($validator->fails()) {
            return response()->json([
                'success' => false,
                'message' => 'Validation failed',
                'errors' => $validator->errors()
            ], 422);
        }

        $identifier = trim((string) $request->input('identifier', $request->input('email', '')));
        // Allow the "@username" shorthand.
        $identifier = ltrim($identifier, '@');

        // Brute-force guard: 5 failures lock the IP and the account for 15 minutes.
        $ipKey = 'api-login-ip:' . LoginHistoryService::clientIp($request);
        $accountKey = 'api-login-account:' . sha1(mb_strtolower($identifier));
        $lockedKey = RateLimiter::tooManyAttempts($ipKey, 5) ? $ipKey
            : (RateLimiter::tooManyAttempts($accountKey, 5) ? $accountKey : null);

        if ($lockedKey !== null) {
            $minutes = max(1, (int) ceil(RateLimiter::availableIn($lockedKey) / 60));

            return response()->json([
                'success' => false,
                'message' => "Terlalu banyak percobaan masuk. Coba lagi dalam {$minutes} menit.",
            ], 429);
        }

        try {
            // Single generic failure so the client cannot tell whether the
            // account exists or the password was wrong.
            $invalidCredentials = response()->json([
                'success' => false,
                'message' => 'Email/username atau password salah'
            ], 401);

            if ($identifier === '') {
                return $invalidCredentials;
            }

            RateLimiter::hit($ipKey, 900);
            RateLimiter::hit($accountKey, 900);

            // Resolve email or username in a case-insensitive way. Emails are
            // stored lowercase; usernames may be mixed case.
            if (str_contains($identifier, '@')) {
                $user = DB::table('users')
                    ->whereRaw('LOWER(email) = ?', [mb_strtolower($identifier)])
                    ->first();
            } else {
                $user = DB::table('users')
                    ->whereRaw('LOWER(username) = ?', [mb_strtolower($identifier)])
                    ->first();
            }

            if (!$user) {
                return $invalidCredentials;
            }

            // Block back-office accounts from Android app login
            if ($webOnlyMessage = $this->webOnlyRoleMessage($user->role ?? null)) {
                return response()->json([
                    'success' => false,
                    'message' => $webOnlyMessage
                ], 403);
            }

            // Check if user is active
            if ($user->status !== 'active') {
                return response()->json([
                    'success' => false,
                    'message' => 'Your account has been ' . $user->status
                ], 403);
            }

            // Verify password
            if (!Hash::check($request->password, $user->password)) {
                RateLimiter::hit($ipKey, 900);
                RateLimiter::hit($accountKey, 900);

                return $invalidCredentials;
            }

            RateLimiter::clear($ipKey);
            RateLimiter::clear($accountKey);

            // Two-factor auth: email/password accounts with 2FA enabled get an
            // OTP challenge instead of a session token.
            if ((bool) ($user->two_factor_enabled ?? false)
                && ($user->auth_provider ?? 'manual') !== 'google') {
                return $this->startTwoFactorChallenge($request, $user);
            }

            // Generate simple token (in production, use Laravel Sanctum or JWT)
            $token = base64_encode($user->id . '|' . time() . '|' . uniqid());

            // Update remember_token
            DB::table('users')
                ->where('id', $user->id)
                ->update([
                    'remember_token' => $token,
                    'updated_at' => now()
                ]);

            // Riwayat Login: one row per successful login (never throws).
            LoginHistoryService::record($request, (int) $user->id, LoginHistoryService::METHOD_EMAIL);

            // Return success response
            return response()->json([
                'success' => true,
                'message' => 'Login successful',
                'data' => [
                    'user' => [
                        'id' => $user->id,
                        'username' => $user->username,
                        'email' => $user->email,
                        'role' => $user->role,
                        'joined_at' => $user->joined_at,
                        'auth_provider' => $user->auth_provider ?? 'manual'
                    ],
                    'token' => $token
                ]
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Login failed: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Register new user — step 1: send a 6-digit OTP to the email.
     *
     * The account is NOT created yet; the registration data (username +
     * hashed password) is staged in email_otps until the OTP is verified
     * via verifyOtp(). Google Sign-In does not go through this flow.
     *
     * @param Request $request
     * @return \Illuminate\Http\JsonResponse
     */
    public function register(Request $request)
    {
        // CAPTCHA protects the OTP mailer from automated abuse.
        if ($message = app(TurnstileService::class)->failureMessage($request)) {
            return response()->json([
                'success' => false,
                'message' => $message,
            ], 422);
        }

        // Validate input
        $validator = Validator::make($request->all(), [
            'username' => 'required|string|min:3|max:255',
            'email' => 'required|email|max:255',
            'password' => ['required', 'string', new StrongPassword()],
        ]);

        if ($validator->fails()) {
            return response()->json([
                'success' => false,
                'message' => $validator->errors()->first(),
                'errors' => $validator->errors()
            ], 422);
        }

        try {
            $email = strtolower(trim($request->input('email')));

            // Check if email already exists
            $existingUser = DB::table('users')
                ->where('email', $email)
                ->first();

            if ($existingUser) {
                return response()->json([
                    'success' => false,
                    'message' => 'Email already registered'
                ], 409);
            }

            // Check if username already exists
            $existingUsername = DB::table('users')
                ->where('username', $request->username)
                ->first();

            if ($existingUsername) {
                return response()->json([
                    'success' => false,
                    'message' => 'Username already taken'
                ], 409);
            }

            // Hourly send cap (initial request + resends share the same bucket).
            $hourKey = 'otp-hour:register:' . sha1($email);
            if (RateLimiter::tooManyAttempts($hourKey, 5)) {
                $minutes = max(1, (int) ceil(RateLimiter::availableIn($hourKey) / 60));

                return response()->json([
                    'success' => false,
                    'message' => "Terlalu banyak permintaan kode untuk email ini. Coba lagi dalam {$minutes} menit.",
                ], 429);
            }
            RateLimiter::hit($hourKey, 3600);

            $sent = $this->issueOtp($email, [
                'purpose' => EmailOtp::PURPOSE_REGISTER,
                'username' => $request->username,
                // Stored hashed — plaintext never leaves this request.
                'password' => Hash::make($request->password),
            ], null, LoginHistoryService::clientIp($request));

            if (! $sent) {
                return response()->json([
                    'success' => false,
                    'message' => 'Kode OTP gagal dikirim ke emailmu. Coba lagi beberapa saat lagi.',
                ], 502);
            }

            return response()->json([
                'success' => true,
                'message' => 'Kode OTP sudah dikirim ke emailmu. Masukkan kode untuk menyelesaikan pendaftaran.',
                'data' => [
                    'email' => $email,
                ]
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Registration failed: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * POST /api/v1/register/verify-otp — step 2: verify the 6-digit code.
     * On success the staged account is created and the session token returned
     * (same response shape as login). Max 3 wrong attempts, then the code is
     * invalidated and a new one must be requested.
     *
     * No Turnstile token is required here: the OTP screen no longer shows the
     * CAPTCHA widget. Attempt cap, expiry and the hourly resend cap still apply.
     */
    public function verifyOtp(Request $request)
    {
        $validator = Validator::make($request->all(), [
            'email' => 'required|email',
            'code' => 'required|string|regex:/^\d{6}$/',
        ], [
            'code.required' => 'Kode OTP wajib diisi.',
            'code.regex' => 'Kode OTP harus 6 digit angka.',
        ]);

        if ($validator->fails()) {
            return response()->json([
                'success' => false,
                'message' => $validator->errors()->first(),
                'errors' => $validator->errors()
            ], 422);
        }

        $email = strtolower(trim($request->input('email')));

        $record = EmailOtp::pending($email, EmailOtp::PURPOSE_REGISTER);

        if (!$record) {
            return response()->json([
                'success' => false,
                'message' => 'Kode OTP tidak ditemukan. Daftar ulang untuk mendapatkan kode baru.',
            ], 422);
        }

        if ($record->isExpired()) {
            $record->delete();
            return response()->json([
                'success' => false,
                'message' => 'Kode OTP sudah kedaluwarsa. Mint kode baru lewat tombol Kirim ulang.',
            ], 422);
        }

        if ($record->isMaxedOut()) {
            $record->delete();
            return response()->json([
                'success' => false,
                'message' => 'Terlalu banyak percobaan. Mint kode baru lewat tombol Kirim ulang.',
            ], 422);
        }

        if (!hash_equals($record->code, EmailOtp::hash($request->input('code')))) {
            $record->attempts++;
            $remaining = EmailOtp::MAX_ATTEMPTS - $record->attempts;

            if ($remaining <= 0) {
                $record->delete();
                return response()->json([
                    'success' => false,
                    'message' => 'Kode OTP salah. Terlalu banyak percobaan — mint kode baru lewat tombol Kirim ulang.',
                ], 422);
            }

            $record->save();

            return response()->json([
                'success' => false,
                'message' => "Kode OTP salah. Sisa percobaan: {$remaining}.",
            ], 422);
        }

        try {
            $payload = $record->payload;
            $username = (string) ($payload['username'] ?? '');
            $passwordHash = (string) ($payload['password'] ?? '');

            if ($username === '' || $passwordHash === '') {
                return response()->json([
                    'success' => false,
                    'message' => 'Pendaftaran tidak lengkap. Daftar ulang.',
                ], 422);
            }

            // Email may have been registered in the meantime (race with a
            // completed account or Google Sign-In).
            if (DB::table('users')->where('email', $email)->exists()) {
                $record->delete();
                return response()->json([
                    'success' => false,
                    'message' => 'Email already registered'
                ], 409);
            }

            $token = base64_encode($email . '|' . time() . '|' . uniqid());

            $userId = DB::table('users')->insertGetId([
                'username' => $username,
                'email' => $email,
                'password' => $passwordHash,
                'role' => 'user',
                'status' => 'active',
                'remember_token' => $token,
                'joined_at' => now(),
                'created_at' => now(),
                'updated_at' => now()
            ]);

            DB::table('user_profiles')->insert([
                'user_id' => $userId,
                'display_name' => $username,
                'profile_photo' => null,
                'backdrop_path' => null,
                'bio' => null,
                'location' => null,
                'created_at' => now(),
                'updated_at' => now()
            ]);

            // Verified — consume the OTP (single-use).
            $record->delete();

            $user = DB::table('users')->where('id', $userId)->first();

            return response()->json([
                'success' => true,
                'message' => 'Registrasi berhasil. Selamat datang di Moview!',
                'data' => [
                    'user' => [
                        'id' => $user->id,
                        'username' => $user->username,
                        'email' => $user->email,
                        'role' => $user->role,
                        'joined_at' => $user->joined_at,
                        'auth_provider' => $user->auth_provider ?? 'manual'
                    ],
                    'token' => $token
                ]
            ], 201);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Verification failed: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * POST /api/v1/register/resend-otp — request a fresh OTP for a pending
     * registration. 60-second cooldown per email; resets the attempt counter.
     */
    public function resendOtp(Request $request)
    {
        // No Turnstile gate: the CAPTCHA widget was removed from the OTP screen
        // (the same screen that owns this resend button). The 60-second
        // cooldown and the hourly send cap below still protect the mailer.
        $validator = Validator::make($request->all(), [
            'email' => 'required|email',
        ]);

        if ($validator->fails()) {
            return response()->json([
                'success' => false,
                'message' => 'Validation failed',
                'errors' => $validator->errors()
            ], 422);
        }

        $email = strtolower(trim($request->input('email')));

        $key = 'otp-resend:' . $email;
        if (RateLimiter::tooManyAttempts($key, 1)) {
            $seconds = RateLimiter::availableIn($key);

            return response()->json([
                'success' => false,
                'message' => "Tunggu {$seconds} detik sebelum meminta kode baru.",
            ], 429);
        }

        // Hourly send cap shared with the initial registration request.
        $hourKey = 'otp-hour:register:' . sha1($email);
        if (RateLimiter::tooManyAttempts($hourKey, 5)) {
            $minutes = max(1, (int) ceil(RateLimiter::availableIn($hourKey) / 60));

            return response()->json([
                'success' => false,
                'message' => "Terlalu banyak permintaan kode untuk email ini. Coba lagi dalam {$minutes} menit.",
            ], 429);
        }

        $record = EmailOtp::pending($email, EmailOtp::PURPOSE_REGISTER);

        if (!$record) {
            return response()->json([
                'success' => false,
                'message' => 'Tidak ada pendaftaran aktif untuk email ini. Daftar ulang.',
            ], 422);
        }

        RateLimiter::hit($key, 60);
        RateLimiter::hit($hourKey, 3600);

        try {
            $sent = $this->issueOtp($email, $record->payload, $record, LoginHistoryService::clientIp($request));

            if (! $sent) {
                RateLimiter::clear($key);

                return response()->json([
                    'success' => false,
                    'message' => 'Kode OTP gagal dikirim ke emailmu. Coba lagi beberapa saat lagi.',
                ], 502);
            }

            return response()->json([
                'success' => true,
                'message' => 'Kode OTP baru sudah dikirim ke emailmu.',
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Gagal mengirim ulang kode: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Creates (or replaces) the pending OTP row for an email and emails the
     * 6-digit code. The stored code is sha256-hashed; attempts reset to 0.
     *
     * @return bool false when the mail provider did not accept the message
     *              (the stored row is removed again in that case).
     */
    private function issueOtp(string $email, array $payload, ?EmailOtp $existing = null, ?string $ipAddress = null): bool
    {
        // Replace only this purpose's code: a pending delete-account (or
        // change-password) code for the same email must survive.
        EmailOtp::purgePurpose(
            $email,
            (string) ($payload['purpose'] ?? EmailOtp::PURPOSE_REGISTER)
        );

        $code = str_pad((string) random_int(0, 999999), 6, '0', STR_PAD_LEFT);

        $record = EmailOtp::create([
            'email' => $email,
            'code' => EmailOtp::hash($code),
            'expires_at' => now()->addMinutes(EmailOtp::TTL_MINUTES),
            'attempts' => 0,
            'payload' => $payload,
            'created_at' => now(),
        ]);

        $username = (string) ($payload['username'] ?? '');
        $ttl = EmailOtp::TTL_MINUTES;
        $ipAddress = $ipAddress ?: LoginHistoryService::clientIp(request());

        $sent = app(BrevoMailer::class)->send(
            $email,
            'Kode Verifikasi — Moview',
            view('emails.otp-register', compact('username', 'code', 'ttl', 'ipAddress'))->render()
        );

        if (! $sent) {
            // Local dev without Brevo: keep the row and log the code so the
            // sign-up flow stays testable (never in production).
            if (app()->environment('local')) {
                Log::warning('OTP dev fallback (email not sent)', [
                    'email' => $email,
                    'purpose' => EmailOtp::PURPOSE_REGISTER,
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
     * Logout user
     * 
     * @param Request $request
     * @return \Illuminate\Http\JsonResponse
     */
    public function logout(Request $request)
    {
        try {
            $token = $request->header('Authorization');
            
            if ($token) {
                // Remove 'Bearer ' prefix if present
                $token = str_replace('Bearer ', '', $token);
                
                // Clear token
                DB::table('users')
                    ->where('remember_token', $token)
                    ->update([
                        'remember_token' => null,
                        'updated_at' => now()
                    ]);
            }

            return response()->json([
                'success' => true,
                'message' => 'Logout successful'
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Logout failed: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Get current user info
     * 
     * @param Request $request
     * @return \Illuminate\Http\JsonResponse
     */
    public function me(Request $request)
    {
        try {
            $token = $request->header('Authorization');
            
            if (!$token) {
                return response()->json([
                    'success' => false,
                    'message' => 'Unauthorized'
                ], 401);
            }

            // Remove 'Bearer ' prefix if present
            $token = str_replace('Bearer ', '', $token);
            
            $user = DB::table('users')
                ->where('remember_token', $token)
                ->where('status', 'active')
                ->first();

            if (!$user) {
                return response()->json([
                    'success' => false,
                    'message' => 'Unauthorized'
                ], 401);
            }

            if ($webOnlyMessage = $this->webOnlyRoleMessage($user->role ?? null)) {
                return response()->json([
                    'success' => false,
                    'message' => $webOnlyMessage
                ], 403);
            }

            return response()->json([
                'success' => true,
                'data' => [
                    'id' => $user->id,
                    'username' => $user->username,
                    'email' => $user->email,
                    'role' => $user->role,
                    'joined_at' => $user->joined_at
                ]
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Failed to get user info: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Google Sign-In
     * 
     * @param Request $request
     * @return \Illuminate\Http\JsonResponse
     */
    public function googleLogin(Request $request)
    {
        $validator = Validator::make($request->all(), [
            'email' => 'required|email',
            'display_name' => 'required|string|max:255',
            'google_id' => 'required|string',
        ]);

        if ($validator->fails()) {
            return response()->json([
                'success' => false,
                'message' => 'Validation failed',
                'errors' => $validator->errors()
            ], 422);
        }

        try {
            $user = DB::table('users')
                ->where('email', $request->email)
                ->first();

            $token = base64_encode($request->email . '|' . time() . '|' . uniqid());

            if ($user) {
                // Existing user – check status
                if ($user->status !== 'active') {
                    return response()->json([
                        'success' => false,
                        'message' => 'Your account has been ' . $user->status
                    ], 403);
                }

                if ($webOnlyMessage = $this->webOnlyRoleMessage($user->role ?? null)) {
                    return response()->json([
                        'success' => false,
                        'message' => $webOnlyMessage
                    ], 403);
                }

                DB::table('users')
                    ->where('id', $user->id)
                    ->update([
                        'remember_token' => $token,
                        // Backfill the id but keep the original auth_provider:
                        // an existing account may have a real manual password.
                        'google_id' => $user->google_id ?? $request->google_id,
                        'updated_at' => now()
                    ]);
            } else {
                // New user – create account
                $username = preg_replace('/[^a-zA-Z0-9_]/', '', $request->display_name);
                if (empty($username)) {
                    $username = 'user';
                }

                // Ensure unique username
                $baseUsername = substr($username, 0, 15);
                $finalUsername = $baseUsername;
                $counter = 1;
                while (DB::table('users')->where('username', $finalUsername)->exists()) {
                    $finalUsername = $baseUsername . $counter;
                    $counter++;
                }

                $userId = DB::table('users')->insertGetId([
                    'username' => $finalUsername,
                    'email' => $request->email,
                    'password' => Hash::make(uniqid() . time()),
                    'google_id' => $request->google_id,
                    'auth_provider' => 'google',
                    'role' => 'user',
                    'status' => 'active',
                    'remember_token' => $token,
                    'joined_at' => now(),
                    'created_at' => now(),
                    'updated_at' => now()
                ]);

                DB::table('user_profiles')->insert([
                    'user_id' => $userId,
                    'display_name' => $request->display_name,
                    'profile_photo' => null,
                    'backdrop_path' => null,
                    'bio' => null,
                    'location' => null,
                    'created_at' => now(),
                    'updated_at' => now()
                ]);

                $user = DB::table('users')->where('id', $userId)->first();
            }

            // Riwayat Login: one row per successful Google login (never throws).
            LoginHistoryService::record($request, (int) $user->id, LoginHistoryService::METHOD_GOOGLE);

            return response()->json([
                'success' => true,
                'message' => 'Login successful',
                'data' => [
                    'user' => [
                        'id' => $user->id,
                        'username' => $user->username,
                        'email' => $user->email,
                        'role' => $user->role,
                        'joined_at' => $user->joined_at,
                        'auth_provider' => $user->auth_provider ?? 'manual'
                    ],
                    'token' => $token
                ]
            ]);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Google login failed: ' . $e->getMessage()
            ], 500);
        }
    }

    /**
     * Starts a 2FA login challenge: emails a purpose-bound OTP and returns a
     * short-lived temporary token bound to that OTP record. No session token
     * is issued and no login history row is written until the code verifies.
     */
    private function startTwoFactorChallenge(Request $request, object $user)
    {
        $email = strtolower(trim((string) $user->email));

        $hourKey = 'otp-hour:two_factor:' . sha1($email);
        if (RateLimiter::tooManyAttempts($hourKey, 5)) {
            $minutes = max(1, (int) ceil(RateLimiter::availableIn($hourKey) / 60));

            return response()->json([
                'success' => false,
                'message' => "Terlalu banyak permintaan kode untuk email ini. Coba lagi dalam {$minutes} menit.",
            ], 429);
        }
        RateLimiter::hit($hourKey, 3600);

        $tempToken = bin2hex(random_bytes(32));

        $sent = app(TwoFactorOtpService::class)->issue(
            $email,
            $user,
            TwoFactorOtpService::ACTION_LOGIN,
            ['temp_token' => hash('sha256', $tempToken)],
            LoginHistoryService::clientIp($request)
        );

        if (! $sent) {
            RateLimiter::clear($hourKey);

            return response()->json([
                'success' => false,
                'message' => 'Kode OTP gagal dikirim ke emailmu. Coba lagi beberapa saat lagi.',
            ], 502);
        }

        return response()->json([
            'success' => true,
            'message' => 'Kode OTP sudah dikirim ke emailmu.',
            'data' => [
                'requires_two_factor' => true,
                'two_factor_token' => $tempToken,
                'email' => $email,
                'expires_in' => EmailOtp::TTL_MINUTES * 60,
            ],
        ]);
    }

    /**
     * POST /api/v1/login/verify-2fa — finishes a 2FA login by verifying the
     * short-lived temporary token + 6-digit OTP. Only now is the real session
     * token issued and the login written to riwayat login.
     */
    public function verifyTwoFactorLogin(Request $request)
    {
        $validator = Validator::make($request->all(), [
            'two_factor_token' => 'required|string',
            'code' => 'required|string|regex:/^\d{6}$/',
        ], [
            'two_factor_token.required' => 'Sesi verifikasi tidak ditemukan. Silakan login kembali.',
            'code.required' => 'Kode OTP wajib diisi.',
            'code.regex' => 'Kode OTP harus 6 digit angka.',
        ]);

        if ($validator->fails()) {
            return response()->json([
                'success' => false,
                'message' => $validator->errors()->first(),
                'errors' => $validator->errors(),
            ], 422);
        }

        $service = app(TwoFactorOtpService::class);
        $record = $service->pendingByTempToken((string) $request->input('two_factor_token'));

        if (! $record) {
            return response()->json([
                'success' => false,
                'message' => 'Sesi verifikasi tidak ditemukan atau sudah kedaluwarsa. Silakan login kembali.',
            ], 422);
        }

        $error = $service->consume($record, (string) $request->input('code'));
        if ($error !== null) {
            return response()->json([
                'success' => false,
                'message' => $error,
            ], 422);
        }

        $userId = $service->userIdOf($record);
        $user = DB::table('users')->where('id', $userId)->first();

        if (! $user || $user->status !== 'active') {
            return response()->json([
                'success' => false,
                'message' => 'Akun kamu sedang tidak aktif.',
            ], 403);
        }

        if ($webOnlyMessage = $this->webOnlyRoleMessage($user->role ?? null)) {
            return response()->json([
                'success' => false,
                'message' => $webOnlyMessage,
            ], 403);
        }

        $token = bin2hex(random_bytes(32)) . '|' . time() . '|' . uniqid();

        DB::table('users')
            ->where('id', $user->id)
            ->update([
                'remember_token' => $token,
                'updated_at' => now(),
            ]);

        LoginHistoryService::record($request, (int) $user->id, LoginHistoryService::METHOD_EMAIL);

        return response()->json([
            'success' => true,
            'message' => 'Login successful',
            'data' => [
                'user' => [
                    'id' => $user->id,
                    'username' => $user->username,
                    'email' => $user->email,
                    'role' => $user->role,
                    'joined_at' => $user->joined_at,
                    'auth_provider' => $user->auth_provider ?? 'manual',
                ],
                'token' => $token,
            ],
        ]);
    }

    /**
     * POST /api/v1/login/resend-2fa — sends a fresh login-challenge OTP for
     * the same temporary token (60-second cooldown + hourly send cap).
     */
    public function resendTwoFactorLogin(Request $request)
    {
        $validator = Validator::make($request->all(), [
            'two_factor_token' => 'required|string',
        ], [
            'two_factor_token.required' => 'Sesi verifikasi tidak ditemukan. Silakan login kembali.',
        ]);

        if ($validator->fails()) {
            return response()->json([
                'success' => false,
                'message' => $validator->errors()->first(),
                'errors' => $validator->errors(),
            ], 422);
        }

        $plainToken = (string) $request->input('two_factor_token');
        $service = app(TwoFactorOtpService::class);
        $record = $service->pendingByTempToken($plainToken);

        if (! $record) {
            return response()->json([
                'success' => false,
                'message' => 'Sesi verifikasi tidak ditemukan atau sudah kedaluwarsa. Silakan login kembali.',
            ], 422);
        }

        $email = strtolower(trim((string) $record->email));
        $user = DB::table('users')->where('id', $service->userIdOf($record))->first();

        if (! $user || $user->status !== 'active') {
            return response()->json([
                'success' => false,
                'message' => 'Akun kamu sedang tidak aktif.',
            ], 403);
        }

        $cooldownKey = 'two-factor-login-resend:' . hash('sha256', $plainToken);
        if (RateLimiter::tooManyAttempts($cooldownKey, 1)) {
            $seconds = max(1, RateLimiter::availableIn($cooldownKey));

            return response()->json([
                'success' => false,
                'message' => "Tunggu {$seconds} detik sebelum meminta kode baru.",
            ], 429);
        }

        $hourKey = 'otp-hour:two_factor:' . sha1($email);
        if (RateLimiter::tooManyAttempts($hourKey, 5)) {
            $minutes = max(1, (int) ceil(RateLimiter::availableIn($hourKey) / 60));

            return response()->json([
                'success' => false,
                'message' => "Terlalu banyak permintaan kode untuk email ini. Coba lagi dalam {$minutes} menit.",
            ], 429);
        }

        RateLimiter::hit($cooldownKey, 60);
        RateLimiter::hit($hourKey, 3600);

        $sent = $service->issue(
            $email,
            $user,
            TwoFactorOtpService::ACTION_LOGIN,
            ['temp_token' => hash('sha256', $plainToken)],
            LoginHistoryService::clientIp($request)
        );

        if (! $sent) {
            RateLimiter::clear($cooldownKey);

            return response()->json([
                'success' => false,
                'message' => 'Kode OTP gagal dikirim ke emailmu. Coba lagi beberapa saat lagi.',
            ], 502);
        }

        return response()->json([
            'success' => true,
            'message' => 'Kode OTP baru sudah dikirim ke emailmu.',
        ]);
    }

    private function webOnlyRoleMessage(?string $role): ?string
    {
        return match ($role) {
            'admin' => 'Akun admin hanya dapat login melalui web admin.',
            'manager', 'staff' => 'Akun manager/staff hanya dapat login melalui web admin.',
            default => null,
        };
    }
}
