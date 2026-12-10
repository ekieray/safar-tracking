package com.konvoiku.touring.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.konvoiku.touring.util.GeoUtils
import com.konvoiku.touring.util.LatLngGeo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlin.math.roundToInt

data class LiveGpsSample(
    val latitude: Double,
    val longitude: Double,
    val speedKmh: Int,
    val headingDegrees: Int,
    val accuracyMeters: Int,
    val timestampMs: Long
)

class GpsLocationTracker(private val context: Context) {

    private val client: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchQuickLocationOnce(): LiveGpsSample? {
        if (!hasLocationPermission()) return null
        val cts = CancellationTokenSource()
        val loc = runCatching {
            client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await()
        }.getOrNull() ?: runCatching {
            client.lastLocation.await()
        }.getOrNull() ?: return null
        return toSample(loc, prev = null)
    }

    @SuppressLint("MissingPermission")
    fun locationUpdates(
        intervalMs: Long = 3000L,
        minDistanceMeters: Float = 5f,
        batterySaver: Boolean = false,
        stationaryMode: Boolean = false
    ): Flow<LiveGpsSample> = callbackFlow {
        if (!hasLocationPermission()) {
            close()
            return@callbackFlow
        }

        var prevSample: LiveGpsSample? = null
        val workerThread = HandlerThread("SafarGpsThread").apply { start() }

        val lowPower = batterySaver || stationaryMode
        val priority = if (lowPower) {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        } else {
            Priority.PRIORITY_HIGH_ACCURACY
        }
        val effectiveInterval = when {
            batterySaver -> maxOf(intervalMs, 15_000L)
            stationaryMode -> maxOf(intervalMs, 15_000L)
            else -> maxOf(intervalMs, 2_500L)
        }
        val effectiveMinUpdate = when {
            batterySaver -> 8_000L
            stationaryMode -> 8_000L
            else -> 1_500L
        }
        val effectiveDistance = when {
            batterySaver -> maxOf(minDistanceMeters, 18f)
            stationaryMode -> maxOf(minDistanceMeters, 12f)
            else -> maxOf(minDistanceMeters, 4f)
        }
        val request = LocationRequest.Builder(priority, effectiveInterval)
            .setMinUpdateIntervalMillis(effectiveMinUpdate)
            .setMinUpdateDistanceMeters(effectiveDistance)
            .setMaxUpdateDelayMillis(if (lowPower) 22_000L else 5_000L)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                val sample = toSample(loc, prevSample)
                prevSample = sample
                trySend(sample)
            }
        }

        client.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) {
                val initial = toSample(loc, prev = null)
                prevSample = initial
                trySend(initial)
            }
        }

        client.requestLocationUpdates(request, callback, workerThread.looper)
        awaitClose {
            client.removeLocationUpdates(callback)
            workerThread.quitSafely()
        }
    }

    private fun toSample(loc: Location, prev: LiveGpsSample?): LiveGpsSample {
        val now = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
        val speedKmh = if (loc.hasSpeed() && loc.speed >= 0f) {
            (loc.speed * 3.6f).roundToInt()
        } else if (prev != null && now > prev.timestampMs) {
            val dist = GeoUtils.haversineMeters(
                LatLngGeo(prev.latitude, prev.longitude),
                LatLngGeo(loc.latitude, loc.longitude)
            )
            val dtSec = (now - prev.timestampMs) / 1000.0
            if (dtSec >= 0.8 && dist in 1.5..1000.0) {
                ((dist / dtSec) * 3.6).roundToInt().coerceIn(0, 220)
            } else 0
        } else 0

        val heading = if (loc.hasBearing() && loc.bearing >= 0f) {
            loc.bearing.roundToInt() % 360
        } else if (prev != null) {
            val dist = GeoUtils.haversineMeters(
                LatLngGeo(prev.latitude, prev.longitude),
                LatLngGeo(loc.latitude, loc.longitude)
            )
            if (dist >= 2.5) {
                GeoUtils.computeBearingDegrees(
                    LatLngGeo(prev.latitude, prev.longitude),
                    LatLngGeo(loc.latitude, loc.longitude)
                )
            } else prev.headingDegrees
        } else 0

        return LiveGpsSample(
            latitude = loc.latitude,
            longitude = loc.longitude,
            speedKmh = speedKmh,
            headingDegrees = heading,
            accuracyMeters = if (loc.hasAccuracy()) loc.accuracy.roundToInt() else 20,
            timestampMs = now
        )
    }
}
