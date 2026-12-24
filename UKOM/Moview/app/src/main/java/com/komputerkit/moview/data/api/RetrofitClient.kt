package com.komputerkit.moview.data.api

import android.os.Build
import com.komputerkit.moview.util.AuthSession
import com.komputerkit.moview.util.ErrorBus
import com.komputerkit.moview.util.ErrorMessage
import com.komputerkit.moview.util.ServerConfig
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

object RetrofitClient {
    
    private val BASE_URL = ServerConfig.BASE_URL
    
    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }
    
    // Force Connection: close on every request so PHP dev server never
    // returns a stale keep-alive connection that causes EOFException
    private val connectionCloseInterceptor = Interceptor { chain ->
        val request = chain.request().newBuilder()
            .header("Connection", "close")
            .build()
        chain.proceed(request)
    }

    // Attach the session token so user-owned routes (tickets, payments) can
    // verify ownership server side.
    private val authInterceptor = Interceptor { chain ->
        val token = AuthSession.token
        val request = if (!token.isNullOrBlank()) {
            chain.request().newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            chain.request()
        }
        chain.proceed(request)
    }

    // Bypass ngrok free interstitial page (tanpa ini bisa 302 ke HTML warning)
    private val ngrokInterceptor = Interceptor { chain ->
        val request = chain.request().newBuilder()
            .header("ngrok-skip-browser-warning", "true")
            .build()
        chain.proceed(request)
    }

    // Identifies the app + phone model to the backend so "Riwayat Login" and
    // the new-login email can show "Android • Pixel 7" instead of "okhttp/4.x".
    // Header only — no change to any request/response body.
    private val deviceUserAgentInterceptor = Interceptor { chain ->
        val model = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
        val release = Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: ""
        val request = chain.request().newBuilder()
            .header("User-Agent", "Moview-Android/1.0 (Android $release; $model)")
            .build()
        chain.proceed(request)
    }

    // Most repositories swallow IOExceptions/5xx and return empty/null, so
    // list/detail screens would fail silently. Surface those globally via
    // ErrorBus (MainActivity shows one snackbar; 4xx stays per-screen).
    private val errorReportingInterceptor = Interceptor { chain ->
        try {
            val response = chain.proceed(chain.request())
            // Only fall back to the generic "server sibuk" when the backend did
            // NOT explain itself — an explicit 5xx message is shown per screen.
            if (response.code in 500..599 && !hasExplicitMessage(response)) {
                ErrorBus.post(ErrorMessage.SERVER_BUSY)
            }
            response
        } catch (e: IOException) {
            val cancelled = e.message?.contains("cancel", ignoreCase = true) == true
            if (!cancelled) {
                ErrorBus.post(
                    if (e is SocketTimeoutException) ErrorMessage.SERVER_BUSY
                    else ErrorMessage.NO_INTERNET
                )
            }
            throw e
        }
    }

    /** True when a 5xx body carries a usable `message` field. */
    private fun hasExplicitMessage(response: okhttp3.Response): Boolean = try {
        val body = response.peekBody(64 * 1024).string()
        body.isNotBlank() &&
            org.json.JSONObject(body).optString("message").takeIf { it.isNotBlank() } != null
    } catch (_: Exception) {
        false
    }
    
    // Any successful non-GET request may change server data (log/review, like,
    // follow, list, watchlist, profile, ticket). Bump the in-memory cache
    // version so main tabs refresh silently on their next resume.
    private val cacheInvalidationInterceptor = Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.method != "GET" && response.isSuccessful) {
            com.komputerkit.moview.util.AppCache.invalidate()
        }
        response
    }

    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(deviceUserAgentInterceptor)
        .addInterceptor(authInterceptor)
        .addInterceptor(cacheInvalidationInterceptor)
        .addInterceptor(errorReportingInterceptor)
        .addInterceptor(loggingInterceptor)
        .addInterceptor(connectionCloseInterceptor)
        .addInterceptor(ngrokInterceptor)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        // Disable connection pooling to prevent stale connection reuse
        .connectionPool(ConnectionPool(0, 1, TimeUnit.NANOSECONDS))
        .retryOnConnectionFailure(true)
        .build()
    
    private val retrofit = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
    
    val movieApiService: MovieApiService = retrofit.create(MovieApiService::class.java)
}
