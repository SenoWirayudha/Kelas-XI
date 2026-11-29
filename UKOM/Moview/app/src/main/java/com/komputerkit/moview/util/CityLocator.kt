package com.komputerkit.moview.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Finds the city the device is currently in.
 *
 * Location comes from the last known fix (fused providers are not a dependency of
 * this app), then Android's [Geocoder] turns it into address parts. The caller
 * matches the returned candidates against the cinema cities from the backend, so a
 * device that resolves to "Kota Yogyakarta" still matches the DB value "Yogyakarta".
 *
 * No permission → [Result.noPermission]; no fix or no address → empty candidates.
 */
object CityLocator {

    data class Result(
        val candidates: List<String> = emptyList(),
        val noPermission: Boolean = false
    )

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun detect(context: Context): Result {
        if (!hasPermission(context)) return Result(noPermission = true)

        val location = withContext(Dispatchers.IO) { lastKnownLocation(context) }
            ?: return Result()

        val address = withContext(Dispatchers.IO) { reverseGeocode(context, location) }
            ?: return Result()

        // Most specific first: locality ("Yogyakarta"), then sub-admin ("Kota Yogyakarta"),
        // sub-locality (district) and finally the province.
        val candidates = listOf(
            address.locality,
            address.subAdminArea,
            address.subLocality,
            address.adminArea
        )
            .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
            .distinct()

        return Result(candidates = candidates)
    }

    /** Newest fix from any provider the device has enabled. */
    @SuppressLint("MissingPermission") // callers check hasPermission() first
    private fun lastKnownLocation(context: Context): Location? {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null

        val providers = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }

        return providers
            .mapNotNull { provider ->
                runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
            }
            .maxByOrNull { it.time }
    }

    private suspend fun reverseGeocode(context: Context, location: Location): Address? {
        val geocoder = Geocoder(context, Locale("id", "ID"))

        if (Build.VERSION.SDK_INT >= 33) {
            return withTimeoutOrNull(8_000L) {
                suspendCancellableCoroutine { continuation ->
                    geocoder.getFromLocation(
                        location.latitude,
                        location.longitude,
                        1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (continuation.isActive) continuation.resume(addresses.firstOrNull())
                            }

                            override fun onError(errorMessage: String?) {
                                if (continuation.isActive) continuation.resume(null)
                            }
                        }
                    )
                }
            }
        }

        @Suppress("DEPRECATION")
        return runCatching { geocoder.getFromLocation(location.latitude, location.longitude, 1) }
            .getOrNull()
            ?.firstOrNull()
    }
}
