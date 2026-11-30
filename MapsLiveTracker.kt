package com.jojo.security

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import java.util.Locale

data class LiveGeoSnapshot(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val provider: String,
    val timestampMillis: Long
) {
    fun toPromptContext(): String {
        val latStr = String.format(Locale.US, "%.6f", latitude)
        val lonStr = String.format(Locale.US, "%.6f", longitude)
        return """
            Koordinat Aktif: $latStr, $lonStr
            Akurasi: ±${String.format(Locale.US, "%.1f", accuracyMeters)} m
            Sumber: $provider
            Google Maps Link: https://maps.google.com/?q=$latStr,$lonStr
        """.trimIndent()
    }
}

class MapsLiveTracker(
    context: Context,
    private val onLocationChanged: (LiveGeoSnapshot) -> Unit,
    private val onStatusChange: (String) -> Unit = {}
) {
    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private var latestSnapshot: LiveGeoSnapshot? = null
    private var isTracking = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val snap = LiveGeoSnapshot(
                latitude = location.latitude,
                longitude = location.longitude,
                accuracyMeters = location.accuracy,
                provider = location.provider ?: "unknown",
                timestampMillis = System.currentTimeMillis()
            )
            latestSnapshot = snap
            onLocationChanged(snap)
        }

        override fun onProviderEnabled(provider: String) {
            onStatusChange("Provider $provider aktif")
        }

        override fun onProviderDisabled(provider: String) {
            onStatusChange("Provider $provider nonaktif")
        }

        @Deprecated("Deprecated in Android API")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    @SuppressLint("MissingPermission")
    fun startLiveTracking() {
        if (isTracking) return
        runCatching {
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )

            var registered = false
            for (provider in providers) {
                if (locationManager.allProviders.contains(provider)) {
                    if (provider == LocationManager.GPS_PROVIDER &&
                        !locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    ) {
                        continue
                    }
                    locationManager.requestLocationUpdates(provider, 2000L, 2f, listener)
                    registered = true

                    locationManager.getLastKnownLocation(provider)?.let { last ->
                        val snap = LiveGeoSnapshot(
                            latitude = last.latitude,
                            longitude = last.longitude,
                            accuracyMeters = last.accuracy,
                            provider = "$provider (cached)",
                            timestampMillis = last.time
                        )
                        latestSnapshot = snap
                        onLocationChanged(snap)
                    }
                }
            }

            if (registered) {
                isTracking = true
                onStatusChange("Maps Live Tracking AKTIF")
            } else {
                onStatusChange("Tidak ada provider lokasi aktif (nyalakan GPS/Lokasi)")
            }
        }.onFailure { err ->
            onStatusChange("Gagal memulai Maps tracking: ${err.message}")
        }
    }

    fun stopLiveTracking() {
        if (!isTracking) return
        runCatching { locationManager.removeUpdates(listener) }
        isTracking = false
        onStatusChange("Maps Live Tracking dihentikan")
    }
}
