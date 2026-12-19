<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Http\Middleware\AdminAuth;
use App\Models\User;
use App\Services\LoginHistoryService;
use App\Services\TurnstileService;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\RateLimiter;

class AuthController extends Controller
{
    public function showLoginForm()
    {
        if (session()->has('admin_logged_in')) {
            $route = $this->dashboardRoute();

            if ($route) {
                return redirect()->route($route);
            }

            session()->flush();
        }

        return view('admin.auth.login');
    }

    public function login(Request $request)
    {
        // CAPTCHA first: no credential is checked for an unverified client.
        if ($message = app(TurnstileService::class)->failureMessage($request)) {
            return back()->withErrors(['turnstile' => $message])->withInput($request->only('email'));
        }

        $request->validate([
            'email' => 'required|email',
            'password' => 'required',
        ]);

        // Brute-force guard: 5 failed tries lock this IP and this account for 15 minutes.
        $ipKey = 'web-login-ip:' . $request->ip();
        $accountKey = 'web-login-account:' . sha1(mb_strtolower((string) $request->input('email')));
        $lockKey = RateLimiter::tooManyAttempts($ipKey, 5) ? $ipKey
            : (RateLimiter::tooManyAttempts($accountKey, 5) ? $accountKey : null);

        if ($lockKey !== null) {
            $minutes = max(1, (int) ceil(RateLimiter::availableIn($lockKey) / 60));

            return back()->withErrors([
                'email' => "Terlalu banyak percobaan masuk. Coba lagi dalam {$minutes} menit.",
            ])->withInput($request->only('email'));
        }

        $user = User::where('email', $request->email)->first();

        $canLogin = $user
            && in_array($user->role, User::WEB_ROLES, true)
            && $user->status === 'active'
            && Hash::check($request->password, $user->password);

        if (!$canLogin) {
            // 15-minute decay = 5 failures in a row lock the account/IP.
            RateLimiter::hit($ipKey, 900);
            RateLimiter::hit($accountKey, 900);

            return back()->withErrors([
                'email' => 'Email atau password salah, atau akun tidak aktif.',
            ])->withInput($request->only('email'));
        }

        RateLimiter::clear($ipKey);
        RateLimiter::clear($accountKey);

        if ($user->isCinemaUser() && !$user->cinema_id) {
            return back()->withErrors([
                'email' => 'Akun Anda belum terhubung ke bioskop. Hubungi admin.',
            ])->withInput($request->only('email'));
        }

        AdminAuth::putSession($request, $user);

        $route = $this->dashboardRoute();

        if (! $route) {
            session()->flush();

            return redirect()->route('admin.login');
        }

        // Riwayat Login: web email+password logins are recorded too (never throws).
        LoginHistoryService::record($request, (int) $user->id, LoginHistoryService::METHOD_EMAIL);

        // Replace the login entry in browser history instead of pushing a new one.
        return response()
            ->view('auth.redirect', ['url' => route($route)])
            ->header('Cache-Control', 'no-store, no-cache, must-revalidate, max-age=0');
    }

    public function logout()
    {
        session()->flush();

        return redirect()->route('home');
    }

    private function dashboardRoute(): ?string
    {
        return match (session('admin_role')) {
            User::ROLE_ADMIN => 'admin.dashboard',
            User::ROLE_MANAGER => 'manager.dashboard',
            User::ROLE_STAFF => 'staff.dashboard',
            User::ROLE_USER => 'discover',
            default => null,
        };
    }
}
