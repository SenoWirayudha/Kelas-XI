package com.komputerkit.moview.util

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.komputerkit.moview.BuildConfig

/**
 * Renders the Cloudflare Turnstile widget in a small WebView.
 *
 * The widget page is served by our own backend (`/turnstile-embed`) so the
 * hostname matches the one registered in Cloudflare. The page calls
 * `TurnstileBridge.onToken(token)` through this class; the token is then sent
 * with the login / register / forgot-password request.
 *
 * The view stays hidden until the page reports that a site key exists, so a
 * backend without TURNSTILE_SITE_KEY simply hides the widget.
 */
class TurnstileWebView(
    private val webView: WebView,
    private val onTokenChanged: (String) -> Unit,
    private val onReadyChanged: (Boolean) -> Unit = {},
    private val onError: (String) -> Unit = {}
) {
    private companion object {
        /** Logcat filter: adb logcat -s TURNSTILE_WEB */
        const val DEBUG_TAG = "TURNSTILE_WEB"

        /** Must match window.TurnstileBridge in the widget HTML exactly. */
        const val BRIDGE_NAME = "TurnstileBridge"
        const val READY_TIMEOUT_MS = 15_000L

        /**
         * Turnstile widget HTML loaded from inside the app with
         * loadDataWithBaseURL(), so no backend page is requested. The site key
         * placeholder is replaced with BuildConfig.TURNSTILE_SITE_KEY.
         */
        const val WIDGET_HTML = """<!DOCTYPE html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<style>
html, body { margin: 0; padding: 0; width: 100%; height: 100%; background: transparent; overflow: hidden; }
body { display: flex; align-items: center; justify-content: center; min-height: 70px; color-scheme: dark; }
#turnstile-widget { display: flex; align-items: center; justify-content: center; width: 100%; height: 70px; }
#turnstile-widget iframe { display: block; border: 0; }
</style>
</head>
<body>
<div id="turnstile-widget"></div>
<script>
(function () {
    var siteKey = "__SITE_KEY__";
    var bridge = window.TurnstileBridge;
    // Stop the widget's automatic retry loop: one failed render reports once.
    var errorReported = false;

    function send(token) {
        if (bridge && typeof bridge.onToken === 'function') {
            bridge.onToken(token || '');
        }
    }

    function fail(reason) {
        var code = String(reason || 'widget');
        if (!errorReported) {
            errorReported = true;
            if (bridge && typeof bridge.onError === 'function') {
                bridge.onError(code);
            }
        }
        send('');
    }

    if (bridge && typeof bridge.onReady === 'function') {
        bridge.onReady(!!siteKey);
    }

    window.onTurnstileLoad = function () {
        if (!siteKey || !window.turnstile) {
            fail('api');
            return;
        }

        window.turnstile.render('#turnstile-widget', {
            sitekey: siteKey,
            theme: 'dark',
            retry: 'never',
            'refresh-expired': 'manual',
            callback: function (token) { send(token); },
            'expired-callback': function () { send(''); },
            'error-callback': function (code) { fail(code || 'widget'); }
        });
    };
})();
</script>
<script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=onTurnstileLoad" async defer></script>
</body>
</html>"""
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var readyReported = false

    private var watchdog: Runnable? = null

    @Volatile
    var token: String = ""
        private set

    /** True when the backend page reported a configured site key. */
    @Volatile
    var hasSiteKey: Boolean = true
        private set

    init {
        @SuppressLint("SetJavaScriptEnabled")
        with(webView.settings) {
            javaScriptEnabled = true
            // Cloudflare Turnstile requirements: DOM storage + cookies must be
            // available, otherwise the widget never issues a token.
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            // The challenge runs in a challenges.cloudflare.com iframe.
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.isFocusable = false
        webView.isFocusableInTouchMode = false
        webView.visibility = View.GONE

        // Every JS console message from the widget page (Turnstile renders its
        // own diagnostics here) is forwarded to Logcat.
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                Log.d(
                    DEBUG_TAG,
                    "console ${message.messageLevel()}: ${message.message()} " +
                        "(${message.sourceId()}:${message.lineNumber()})"
                )
                return true
            }
        }

        Log.d(DEBUG_TAG, "addJavascriptInterface name=$BRIDGE_NAME")
        webView.addJavascriptInterface(Bridge(), BRIDGE_NAME)

        // Turnstile behaves differently across WebView versions; log it once.
        try {
            val pkg = WebView.getCurrentWebViewPackage()
            Log.d(
                DEBUG_TAG,
                "WebView package=${pkg?.packageName} version=${pkg?.versionName}"
            )
        } catch (e: Exception) {
            Log.e(DEBUG_TAG, "WebView package lookup failed: ${e.message}")
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                Log.d(DEBUG_TAG, "onPageStarted url=$url")
            }

            override fun onPageFinished(view: WebView, url: String?) {
                Log.d(DEBUG_TAG, "onPageFinished url=$url title=${view.title}")
            }

            /** The widget page and Cloudflare may navigate; nothing else should. */
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri: Uri = request.url
                if (uri.scheme == "about") return false

                val host = uri.host.orEmpty()
                val baseHost = Uri.parse(ServerConfig.BASE_ORIGIN).host.orEmpty()

                return !(host == baseHost || host.endsWith("cloudflare.com"))
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                if (!request.isForMainFrame) return

                Log.e(
                    DEBUG_TAG,
                    "onReceivedError code=${error.errorCode} desc=${error.description} url=${request.url}"
                )
                onError(error.errorCode.toString())
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: android.webkit.WebResourceResponse
            ) {
                if (!request.isForMainFrame) return

                Log.e(
                    DEBUG_TAG,
                    "onReceivedHttpError status=${errorResponse.statusCode} url=${request.url}"
                )
                onError(errorResponse.statusCode.toString())
            }
        }

        if (BuildConfig.TURNSTILE_SITE_KEY.isBlank()) {
            // No site key compiled in: hide the widget and let the screens submit
            // (the backend decides whether CAPTCHA is enforced).
            Log.d(DEBUG_TAG, "TURNSTILE_SITE_KEY kosong - widget disembunyikan")
            readyReported = true
            hasSiteKey = false
            webView.visibility = View.GONE
            onReadyChanged(false)
        } else {
            load()
        }
    }

    /** Site key from BuildConfig, escaped for the JS string literal. */
    private fun widgetHtml(): String {
        val key = BuildConfig.TURNSTILE_SITE_KEY
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")

        return WIDGET_HTML.replace("__SITE_KEY__", key)
    }

    private fun load() {
        readyReported = false
        watchdog?.let { mainHandler.removeCallbacks(it) }

        if (BuildConfig.TURNSTILE_SITE_KEY.isBlank()) {
            Log.d(DEBUG_TAG, "load skipped: TURNSTILE_SITE_KEY kosong")
            readyReported = true
            hasSiteKey = false
            webView.visibility = View.GONE
            onReadyChanged(false)
            return
        }

        val baseUrl = ServerConfig.BASE_ORIGIN
        val html = widgetHtml()
        Log.d(
            DEBUG_TAG,
            "loadDataWithBaseURL base=$baseUrl siteKey=${BuildConfig.TURNSTILE_SITE_KEY} htmlLength=${html.length}"
        )
        webView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)

        // If the widget never reports readiness the button would stay disabled
        // with no explanation — surface it instead of failing silently.
        val timeout = Runnable {
            if (!readyReported) {
                Log.e(DEBUG_TAG, "widget never became ready (15s) base=$baseUrl")
                onError("timeout")
            }
        }
        watchdog = timeout
        mainHandler.postDelayed(timeout, READY_TIMEOUT_MS)
    }

    /** Clears the stored token and reloads the widget (expired / rejected). */
    fun reset() {
        reload()
    }

    /** Retries loading the widget page (used by the "Muat ulang" action). */
    fun reload() {
        token = ""
        onTokenChanged("")
        load()
    }

    fun destroy() {
        watchdog?.let { mainHandler.removeCallbacks(it) }
        watchdog = null
        webView.removeJavascriptInterface(BRIDGE_NAME)
        webView.destroy()
    }

    inner class Bridge {
        @JavascriptInterface
        fun onReady(siteKeyPresent: Boolean) {
            mainHandler.post {
                Log.d(DEBUG_TAG, "bridge.onReady siteKeyPresent=$siteKeyPresent")
                readyReported = true
                hasSiteKey = siteKeyPresent
                webView.visibility = if (siteKeyPresent) View.VISIBLE else View.GONE
                onReadyChanged(siteKeyPresent)
            }
        }

        @JavascriptInterface
        fun onToken(value: String?) {
            val newToken = value.orEmpty()
            mainHandler.post {
                Log.d(DEBUG_TAG, "bridge.onToken length=${newToken.length}")
                token = newToken
                onTokenChanged(newToken)
            }
        }

        @JavascriptInterface
        fun onError(reason: String?) {
            val code = reason.orEmpty().ifBlank { "unknown" }
            Log.e(DEBUG_TAG, "bridge.onError code=$code")
            mainHandler.post { onError(code) }
        }
    }
}
