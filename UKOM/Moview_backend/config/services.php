<?php

return [

    /*
    |--------------------------------------------------------------------------
    | Third Party Services
    |--------------------------------------------------------------------------
    |
    | This file is for storing the credentials for third party services such
    | as Mailgun, Postmark, AWS and more. This file provides the de facto
    | location for this type of information, allowing packages to have
    | a conventional file to locate the various service credentials.
    |
    */

    'postmark' => [
        'key' => env('POSTMARK_API_KEY'),
    ],

    'brevo' => [
        'key' => env('BREVO_API_KEY'),
        'from_email' => env('BREVO_FROM_EMAIL'),
        'from_name' => env('BREVO_FROM_NAME', 'Moview'),
    ],

    'forgot_password' => [
        // Base URL used in reset emails. Must be reachable from wherever the
        // email is opened (phone browser via `adb reverse tcp:8000` → 127.0.0.1).
        'reset_base_url' => env('RESET_PASSWORD_BASE_URL', config('app.url')),
    ],

    // Static hero images on the auth pages — credits are looked up from these ids.
    'auth_hero' => [
        // Login keeps its bundled backdrop; only the credit title comes from this id.
        'login_movie_id' => env('LOGIN_HERO_MOVIE_ID'),
        // The other screens use a specific movie_media backdrop row by its id.
        'register_backdrop_id' => env('REGISTER_HERO_BACKDROP_ID'),
        'forgot_backdrop_id' => env('FORGOT_HERO_BACKDROP_ID'),
        'otp_backdrop_id' => env('OTP_HERO_BACKDROP_ID'),
    ],

    'ses' => [
        'key' => env('AWS_ACCESS_KEY_ID'),
        'secret' => env('AWS_SECRET_ACCESS_KEY'),
        'region' => env('AWS_DEFAULT_REGION', 'us-east-1'),
    ],

    'slack' => [
        'notifications' => [
            'bot_user_oauth_token' => env('SLACK_BOT_USER_OAUTH_TOKEN'),
            'channel' => env('SLACK_BOT_USER_DEFAULT_CHANNEL'),
        ],
    ],

    'midtrans' => [
        'server_key' => env('MIDTRANS_SERVER_KEY'),
        'client_key' => env('MIDTRANS_CLIENT_KEY'),
        'is_production' => env('MIDTRANS_IS_PRODUCTION', false),
    ],

    // Cloudflare Turnstile (CAPTCHA). Secret stays server-side only; the site
    // key is the public value rendered into the widget.
    'turnstile' => [
        'site_key' => env('TURNSTILE_SITE_KEY'),
        'secret_key' => env('TURNSTILE_SECRET_KEY'),
        'verify_url' => env('TURNSTILE_VERIFY_URL', 'https://challenges.cloudflare.com/turnstile/v0/siteverify'),
    ],

    'booking' => [
        'service_fee' => env('BOOKING_SERVICE_FEE', 4000),
        'pending_timeout_minutes' => env('BOOKING_PENDING_TIMEOUT_MINUTES', 7),
    ],

    // TMDB (The Movie Database) — API key is server-side only.
    'tmdb' => [
        'api_key' => env('TMDB_API_KEY'),
        'base_url' => env('TMDB_BASE_URL', 'https://api.themoviedb.org/3'),
        'language' => env('TMDB_LANGUAGE', 'en-US'),
    ],

];
