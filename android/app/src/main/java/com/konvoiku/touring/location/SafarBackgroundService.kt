package com.konvoiku.touring.location

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.konvoiku.touring.MainActivity
import com.konvoiku.touring.R
import com.konvoiku.touring.data.FirestoreConvoyRepository
import com.konvoiku.touring.util.GeoUtils
import com.konvoiku.touring.util.LatLngGeo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.roundToInt

object BackgroundKeepAliveBridge {
    @Volatile var isTrackingActive: Boolean = false
    @Volatile var roomId: String = ""
    @Volatile var roomTitle: String = ""
    @Volatile var isSyncedRoom: Boolean = false
    @Volatile var uid: String = ""
    @Volatile var fullName: String = ""
    @Volatile var email: String = ""
    @Volatile var batterySaverMode: Boolean = false
    @Volatile var isAppInForeground: Boolean = true
    @Volatile var lastTelemetryPushMs: Long = 0L
    @Volatile var lastSentLat: Double = Double.NaN
    @Volatile var lastSentLng: Double = Double.NaN
    @Volatile var lastRouteProgress: Float = 0.05f
    @Volatile var lastPresencePushMs: Long = 0L
    @Volatile var isRunning: Boolean = false
    @Volatile var onServiceKeepAliveTick: (() -> Unit)? = null
    @Volatile var onServiceStateChanged: ((Boolean) -> Unit)? = null
}

object BatteryOptimizationHelper {
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        if (isIgnoringBatteryOptimizations(context)) return
        val pkgUri = Uri.parse("package:${context.packageName}")
        val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            context.startActivity(appDetailsIntent)
            true
        }.getOrDefault(false)
        if (!opened) {
            runCatching {
                val settingsIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(settingsIntent)
            }
        }
    }
}

class SafarBackgroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var keepAliveJob: Job? = null
    private val syncRepo = FirestoreConvoyRepository()

    companion object {
        private const val CHANNEL_ID = "safar_bg_keepalive_v1"
        private const val NOTIFICATION_ID = 92001
        private const val EXTRA_ROOM_ID = "extra_room_id"
        private const val EXTRA_ROOM_TITLE = "extra_room_title"
        private const val ALERT_ACTION_OPEN_MAP = "OPEN_MAP"
        private const val EXTRA_ALERT_ACTION = "safar_alert_action"

        fun hasLocationPermission(context: Context): Boolean {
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

        fun start(context: Context, roomId: String, roomTitle: String) {
            if (roomId.isBlank()) return
            if (!hasLocationPermission(context)) return
            val intent = Intent(context, SafarBackgroundService::class.java).apply {
                putExtra(EXTRA_ROOM_ID, roomId)
                putExtra(EXTRA_ROOM_TITLE, roomTitle)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            BackgroundKeepAliveBridge.isTrackingActive = false
            BackgroundKeepAliveBridge.roomId = ""
            BackgroundKeepAliveBridge.roomTitle = ""
            BackgroundKeepAliveBridge.isSyncedRoom = false
            BackgroundKeepAliveBridge.isRunning = false
            BackgroundKeepAliveBridge.onServiceStateChanged?.invoke(false)
            runCatching {
                context.stopService(Intent(context, SafarBackgroundService::class.java))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!hasLocationPermission(applicationContext)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val incomingRoomId = intent?.getStringExtra(EXTRA_ROOM_ID).orEmpty().ifBlank {
            BackgroundKeepAliveBridge.roomId
        }
        val incomingRoomTitle = intent?.getStringExtra(EXTRA_ROOM_TITLE).orEmpty().ifBlank {
            BackgroundKeepAliveBridge.roomTitle.ifBlank { "Rombongan Safar" }
        }
        if (incomingRoomId.isNotBlank()) {
            BackgroundKeepAliveBridge.roomId = incomingRoomId
            BackgroundKeepAliveBridge.roomTitle = incomingRoomTitle
            BackgroundKeepAliveBridge.isTrackingActive = true
        }

        ensureNotificationChannel()
        val notification = buildNotification(
            roomId = BackgroundKeepAliveBridge.roomId,
            roomTitle = BackgroundKeepAliveBridge.roomTitle
        )
        val startedFg = runCatching {
            val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
            true
        }.getOrDefault(false)

        if (!startedFg) {
            stopSelf()
            return START_NOT_STICKY
        }

        BackgroundKeepAliveBridge.isRunning = true
        BackgroundKeepAliveBridge.onServiceStateChanged?.invoke(true)
        startKeepAliveLoop()
        return START_STICKY
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pelacakan GPS Rombongan Aktif",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Menjaga room rombongan & lokasi GPS tetap aktif saat aplikasi berada di latar belakang."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(roomId: String, roomTitle: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ALERT_ACTION, ALERT_ACTION_OPEN_MAP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val safeTitle = roomTitle.ifBlank { "Rombongan Safar" }
        val codeSuffix = if (roomId.isNotBlank()) " ($roomId)" else ""
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Safar Tracking Aktif · $safeTitle$codeSuffix")
            .setContentText("Sinkronisasi lokasi GPS & kehadiran rombongan terus berjalan di latar belakang.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun isNetworkOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun startKeepAliveLoop() {
        if (keepAliveJob?.isActive == true) return
        keepAliveJob = serviceScope.launch {
            FirestoreConvoyRepository.init(applicationContext)
            val fusedClient = LocationServices.getFusedLocationProviderClient(applicationContext)
            while (isActive && BackgroundKeepAliveBridge.isTrackingActive) {
                val saver = BackgroundKeepAliveBridge.batterySaverMode
                val loopDelayMs = if (saver) 45_000L else 25_000L
                val minSyncGapMs = if (saver) 40_000L else 24_000L
                val maxHeartbeatGapMs = 55_000L
                val minMovedMeters = if (saver) 25.0 else 12.0

                // Fallback sync only when app is backgrounded & network is available
                if (!BackgroundKeepAliveBridge.isAppInForeground && isNetworkOnline()) {
                    val now = System.currentTimeMillis()
                    val roomId = BackgroundKeepAliveBridge.roomId
                    val uid = BackgroundKeepAliveBridge.uid.ifBlank { syncRepo.currentUid().orEmpty() }
                    if (BackgroundKeepAliveBridge.isSyncedRoom && roomId.isNotBlank() && uid.isNotBlank()) {
                        if (BackgroundKeepAliveBridge.fullName.isNotBlank() &&
                            now - BackgroundKeepAliveBridge.lastPresencePushMs >= 90_000L
                        ) {
                            BackgroundKeepAliveBridge.lastPresencePushMs = now
                            runCatching {
                                syncRepo.publishUserPresence(
                                    uid = uid,
                                    fullName = BackgroundKeepAliveBridge.fullName,
                                    email = BackgroundKeepAliveBridge.email,
                                    isTraveling = true,
                                    activeRoomId = roomId,
                                    speedKmh = 0
                                )
                            }
                        }

                        if (now - BackgroundKeepAliveBridge.lastTelemetryPushMs >= minSyncGapMs &&
                            hasLocationPermission(applicationContext)
                        ) {
                            val cts = CancellationTokenSource()
                            val loc = runCatching {
                                fusedClient.getCurrentLocation(
                                    Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                                    cts.token
                                ).await()
                            }.getOrNull() ?: runCatching {
                                fusedClient.lastLocation.await()
                            }.getOrNull()

                            if (loc != null) {
                                val acc = if (loc.hasAccuracy()) loc.accuracy.roundToInt() else 25
                                val movedEnough = if (BackgroundKeepAliveBridge.lastSentLat.isFinite() &&
                                    BackgroundKeepAliveBridge.lastSentLng.isFinite()
                                ) {
                                    GeoUtils.haversineMeters(
                                        LatLngGeo(BackgroundKeepAliveBridge.lastSentLat, BackgroundKeepAliveBridge.lastSentLng),
                                        LatLngGeo(loc.latitude, loc.longitude)
                                    ) >= minMovedMeters
                                } else true
                                val heartbeatDue = now - BackgroundKeepAliveBridge.lastTelemetryPushMs >= maxHeartbeatGapMs

                                if ((acc <= 90 && movedEnough) || heartbeatDue) {
                                    val useLastGoodCoord = acc > 120 &&
                                        BackgroundKeepAliveBridge.lastSentLat.isFinite() &&
                                        BackgroundKeepAliveBridge.lastSentLng.isFinite()
                                    val sendLat = if (useLastGoodCoord) BackgroundKeepAliveBridge.lastSentLat else loc.latitude
                                    val sendLng = if (useLastGoodCoord) BackgroundKeepAliveBridge.lastSentLng else loc.longitude
                                    val speedKmh = if (useLastGoodCoord) 0 else if (loc.hasSpeed() && loc.speed >= 0f) {
                                        (loc.speed * 3.6f).roundToInt()
                                    } else 0
                                    val heading = if (useLastGoodCoord) 0 else if (loc.hasBearing() && loc.bearing >= 0f) {
                                        loc.bearing.roundToInt() % 360
                                    } else 0
                                    val batteryPct = runCatching {
                                        val bm = applicationContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                                        bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                                            ?.takeIf { it in 0..100 }
                                    }.getOrNull()
                                    val pushRes = runCatching {
                                        syncRepo.publishTelemetryAwait(
                                            roomId = roomId,
                                            uid = uid,
                                            latitude = sendLat,
                                            longitude = sendLng,
                                            speedKmh = speedKmh,
                                            heading = heading,
                                            accuracyMeters = acc,
                                            routeProgress = BackgroundKeepAliveBridge.lastRouteProgress,
                                            batteryPercent = batteryPct,
                                            batterySaver = BackgroundKeepAliveBridge.batterySaverMode
                                        )
                                    }.getOrNull()
                                    if (pushRes?.isSuccess == true) {
                                        BackgroundKeepAliveBridge.lastTelemetryPushMs = now
                                        BackgroundKeepAliveBridge.lastSentLat = sendLat
                                        BackgroundKeepAliveBridge.lastSentLng = sendLng
                                    }
                                }
                            }
                        }
                    }
                }
                delay(loopDelayMs)
            }
        }
    }

    override fun onDestroy() {
        keepAliveJob?.cancel()
        keepAliveJob = null
        BackgroundKeepAliveBridge.isRunning = false
        BackgroundKeepAliveBridge.onServiceStateChanged?.invoke(false)
        serviceScope.cancel()
        super.onDestroy()
    }
}
