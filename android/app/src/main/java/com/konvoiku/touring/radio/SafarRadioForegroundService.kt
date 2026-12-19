package com.konvoiku.touring.radio

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.konvoiku.touring.MainActivity
import com.konvoiku.touring.R

object RadioForegroundBridge {
    @Volatile var isRadioActive: Boolean = false
    @Volatile var isTransmitter: Boolean = false
    @Volatile var roomId: String = ""
    @Volatile var statusText: String = "Menghubungkan siaran suara..."
    @Volatile var onStopRequested: (() -> Unit)? = null
}

/**
 * Dedicated Foreground Service keeping Muthawif live radio connected and audible
 * even when the Android screen is locked or app is backgrounded.
 */
class SafarRadioForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        private const val CHANNEL_ID = "safar_radio_active_v1"
        private const val NOTIFICATION_ID = 92002
        private const val ACTION_START_OR_UPDATE = "com.konvoiku.touring.action.RADIO_START_OR_UPDATE"
        private const val ACTION_STOP_RADIO = "com.konvoiku.touring.action.RADIO_STOP"
        private const val EXTRA_ROOM_ID = "extra_radio_room_id"
        private const val EXTRA_IS_TX = "extra_radio_is_tx"
        private const val EXTRA_STATUS = "extra_radio_status"
        private const val WAKE_LOCK_TIMEOUT_MS = 2 * 60 * 60 * 1000L // 2h safety cap

        fun startOrUpdate(
            context: Context,
            roomId: String,
            isTransmitter: Boolean,
            statusText: String
        ) {
            RadioForegroundBridge.isRadioActive = true
            RadioForegroundBridge.roomId = roomId
            RadioForegroundBridge.isTransmitter = isTransmitter
            RadioForegroundBridge.statusText = statusText
            val intent = Intent(context, SafarRadioForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_ROOM_ID, roomId)
                putExtra(EXTRA_IS_TX, isTransmitter)
                putExtra(EXTRA_STATUS, statusText)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            RadioForegroundBridge.isRadioActive = false
            runCatching {
                context.stopService(Intent(context, SafarRadioForegroundService::class.java))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_RADIO) {
            RadioForegroundBridge.isRadioActive = false
            RadioForegroundBridge.onStopRequested?.invoke()
            stopSelf()
            return START_NOT_STICKY
        }

        val roomId = intent?.getStringExtra(EXTRA_ROOM_ID).orEmpty().ifBlank {
            RadioForegroundBridge.roomId
        }
        val isTx = intent?.getBooleanExtra(EXTRA_IS_TX, RadioForegroundBridge.isTransmitter)
            ?: RadioForegroundBridge.isTransmitter
        val status = intent?.getStringExtra(EXTRA_STATUS).orEmpty().ifBlank {
            RadioForegroundBridge.statusText
        }

        RadioForegroundBridge.roomId = roomId
        RadioForegroundBridge.isTransmitter = isTx
        RadioForegroundBridge.statusText = status

        ensureNotificationChannel()
        val notification = buildNotification(roomId, status)

        val fgType = resolveForegroundServiceType(isTx)
        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
            true
        }.getOrDefault(false)

        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }

        acquireWakeLock()
        return START_STICKY
    }

    private fun resolveForegroundServiceType(isTx: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && isTx) {
            val micGranted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (micGranted) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
        }
        return type
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Radio Muthawif Aktif",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Menjaga siaran suara radio Muthawif tetap aktif meski layar terkunci."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(roomId: String, statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, SafarRadioForegroundService::class.java).apply {
            action = ACTION_STOP_RADIO
        }
        val stopPending = PendingIntent.getService(
            this,
            NOTIFICATION_ID + 1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val roomSuffix = if (roomId.isNotBlank()) " · Room $roomId" else ""
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Radio Muthawif Aktif")
            .setContentText("$statusText$roomSuffix")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(0, "Matikan", stopPending)
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = runCatching {
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SafarTracking:RadioWakeLock").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }.getOrNull()
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }
}
