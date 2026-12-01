<?php

namespace App\Http\Middleware;

use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * Local development only.
 *
 * Requests addressed to 127.0.0.1 are redirected (301) to "localhost" while
 * keeping the same port, path and query string. Some third-party widgets
 * (e.g. Cloudflare Turnstile) only accept "localhost" as a hostname.
 */
class RedirectLocalhost
{
    public function handle(Request $request, Closure $next): Response
    {
        if (! app()->environment('local')) {
            return $next($request);
        }

        if ($request->getHost() !== '127.0.0.1') {
            return $next($request);
        }

        $url = $request->getScheme() . '://localhost';

        $port = (int) $request->getPort();
        if (! in_array($port, [80, 443], true)) {
            $url .= ':' . $port;
        }

        $url .= '/' . ltrim($request->getPathInfo(), '/');

        $query = $request->getQueryString();
        if ($query !== null && $query !== '') {
            $url .= '?' . $query;
        }

        return redirect()->away($url, 301);
    }
}
