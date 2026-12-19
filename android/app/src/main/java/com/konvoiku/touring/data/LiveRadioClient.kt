package com.konvoiku.touring.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.konvoiku.touring.model.RadioUiState
import com.konvoiku.touring.radio.RadioForegroundBridge
import com.konvoiku.touring.radio.RadioProtocol
import com.konvoiku.touring.radio.SafarRadioForegroundService
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ephemeral real-time Radio Transmitter & Receiver client over WebSocket (/ws/radio).
 * - Prefers Opus 16 kHz mono @ 20 kbps (~9 MB/hour) on Android 10+ (API 29+) via MediaCodec,
 *   with automatic fallback to framed G.711 u-law 16 kHz for full Web <-> Android interop.
 * - Strict 700 ms buffer cap with clock-skew-safe stale-frame discard (> 750 ms).
 * - Aggressive 7 s ping-pong heartbeat with 5 s watchdog & instant 350 ms auto-reconnect.
 * - Runs inside `SafarRadioForegroundService` ("Radio Muthawif Aktif") when active.
 */
class LiveRadioClient(
    private val appContext: Context,
    private val onStateChanged: (RadioUiState) -> Unit
) {
    companion object {
        private const val SAMPLE_RATE = RadioProtocol.SAMPLE_RATE
        private const val CHANNELS = RadioProtocol.CHANNELS
        private const val OPUS_FRAME_BYTES = RadioProtocol.OPUS_FRAME_SAMPLES * 2 // 640 B (20 ms PCM16)
        private const val ULAW_CHUNK_BYTES = RadioProtocol.ULAW_CHUNK_SAMPLES * 2 // 1600 B (50 ms PCM16)
        private const val PCM_BYTES_PER_MS = (SAMPLE_RATE * 2) / 1000 // 32 bytes/ms
        private const val MAX_QUEUED_PCM_BYTES = (RadioProtocol.MAX_BUFFER_MS * PCM_BYTES_PER_MS).toInt() // 22,400 B (700 ms)
        private const val PREBUFFER_PCM_BYTES = (RadioProtocol.PREBUFFER_MS * PCM_BYTES_PER_MS).toInt() // 3,840 B (120 ms)
        private const val RECEIVER_IDLE_MS = 600L
        private const val SPEECH_RMS_THRESHOLD = 460.0
        private const val ULAW_BIAS = 0x84
        private const val ULAW_CLIP = 32635
        private const val MAX_WS_QUEUE_BYTES_OPUS = 4_096L
        private const val MAX_WS_QUEUE_BYTES_ULAW = 16_384L

        private val ULAW_DECODE_TABLE = ShortArray(256).apply {
            for (i in 0 until 256) {
                val u = i.inv() and 0xFF
                val sign = u and 0x80
                val exponent = (u shr 4) and 0x07
                val mantissa = u and 0x0F
                var sample = ((mantissa shl 3) + ULAW_BIAS) shl exponent
                sample -= ULAW_BIAS
                this[i] = (if (sign != 0) -sample else sample).toShort()
            }
        }
    }

    private data class QueuedPcmChunk(
        val pcm: ByteArray,
        val enqueuedAtMs: Long
    )

    private val stateLock = Any()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val audioWriteExecutor = Executors.newSingleThreadExecutor()

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .pingInterval(RadioProtocol.PING_INTERVAL_MS, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    private var isReleased = false

    private val deviceSupportsOpusEncode: Boolean by lazy { probeMediaCodecOpus(isEncoder = true) }
    private val deviceSupportsOpusDecode: Boolean by lazy { probeMediaCodecOpus(isEncoder = false) }
    @Volatile
    private var opusRuntimeEncoderFailed = false
    @Volatile
    private var opusRuntimeDecoderFailed = false
    @Volatile
    private var recommendedCodec: String = RadioProtocol.CODEC_OPUS16
    @Volatile
    private var activeTxCodec: String = RadioProtocol.CODEC_ULAW16
    private var txSeq: Int = 0
    private var txNeedsBurstFlag: Boolean = true

    private var roomId: String = ""
    private var webBaseUrl: String = ""
    private var clientId: String = ""
    private var userName: String = ""
    private var isTransmitter: Boolean = false

    private var currentState = RadioUiState()
    private var webSocket: WebSocket? = null
    private var reconnectFuture: ScheduledFuture<*>? = null
    private var pingFuture: ScheduledFuture<*>? = null
    private var pongTimeoutFuture: ScheduledFuture<*>? = null
    private var reconnectAttempts: Int = 0
    private var rxIdleFuture: ScheduledFuture<*>? = null

    private val isTxRunning = AtomicBoolean(false)
    private var txThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var opusEncoder: MediaCodec? = null
    private var opusEncoderPtsUs: Long = 0L

    private var audioTrack: AudioTrack? = null
    private var opusDecoder: MediaCodec? = null
    private var opusDecoderPtsUs: Long = 0L
    private val opusDecoderLock = Any()
    private val rxStaleDetector = RadioProtocol.StaleFrameDetector()
    @Volatile
    private var rxDuckGain: Float = 1.0f
    private val rxPendingQueue = ArrayDeque<QueuedPcmChunk>()
    private var rxPendingBytes = 0
    private var rxBurstActive = false
    private var rxLastChunkAtMs = 0L
    private var rxLpState = 0.0

    init {
        RadioForegroundBridge.onStopRequested = {
            if (!isReleased) {
                turnOffRadio()
            }
        }
    }

    private fun probeMediaCodecOpus(isEncoder: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            codecList.codecInfos.any { info ->
                info.isEncoder == isEncoder &&
                    info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, ignoreCase = true) }
            }
        }.getOrDefault(false)
    }

    private fun canEncodeOpus(): Boolean =
        deviceSupportsOpusEncode && !opusRuntimeEncoderFailed

    private fun canDecodeOpus(): Boolean =
        deviceSupportsOpusDecode && !opusRuntimeDecoderFailed

    private fun resolveDesiredTxCodec(): String =
        if (canEncodeOpus() && recommendedCodec == RadioProtocol.CODEC_OPUS16) {
            RadioProtocol.CODEC_OPUS16
        } else {
            RadioProtocol.CODEC_ULAW16
        }

    private fun supportedCodecsJsonArray(txMode: Boolean): JSONArray {
        val arr = JSONArray()
        val opusOk = if (txMode) canEncodeOpus() else canDecodeOpus()
        if (opusOk) {
            arr.put(RadioProtocol.CODEC_OPUS16)
        }
        arr.put(RadioProtocol.CODEC_ULAW16)
        return arr
    }

    private fun updateForegroundServiceNotification(statusOverride: String? = null) {
        val active: Boolean
        val txMode: Boolean
        val activeRoom: String
        val connected: Boolean
        val codecLabel: String
        synchronized(stateLock) {
            active = currentState.isRadioOn
            txMode = isTransmitter
            activeRoom = roomId
            connected = currentState.isConnected
            codecLabel = if (activeTxCodec == RadioProtocol.CODEC_OPUS16) {
                "Opus 20 kbps"
            } else {
                "G.711 μ-law"
            }
        }
        if (!active || activeRoom.isEmpty()) {
            if (RadioForegroundBridge.isRadioActive) {
                SafarRadioForegroundService.stop(appContext)
            }
            return
        }
        val status = statusOverride ?: when {
            !connected -> "Menghubungkan ulang ($codecLabel)..."
            txMode -> "Pemancar aktif · Menyiar ($codecLabel)"
            else -> "Penerima aktif · Mendengarkan ($codecLabel)"
        }
        SafarRadioForegroundService.startOrUpdate(
            context = appContext,
            roomId = activeRoom,
            isTransmitter = txMode,
            statusText = status
        )
    }

    fun setRxDuckGain(multiplier: Float) {
        val clamped = multiplier.coerceIn(0f, 1f)
        rxDuckGain = clamped
        runCatching {
            audioTrack?.setVolume(clamped)
        }
    }

    fun updateSession(
        roomId: String,
        webBaseUrl: String,
        clientId: String,
        userName: String,
        isTransmitter: Boolean
    ) {
        if (isReleased) return
        val cleanRoom = roomId.trim()
        val cleanBase = webBaseUrl.trim()
        val cleanClient = clientId.trim().ifBlank { "android-user" }
        val cleanName = userName.trim().ifBlank {
            if (isTransmitter) "Ketua Rombongan" else "Anggota"
        }

        val shouldReconnect: Boolean
        val shouldTurnOff: Boolean
        val shouldResendJoin: Boolean

        synchronized(stateLock) {
            val roomChanged = cleanRoom != this.roomId
            val baseChanged = cleanBase != this.webBaseUrl
            val roleChanged = isTransmitter != this.isTransmitter
            val identityChanged = cleanClient != this.clientId || cleanName != this.userName

            this.roomId = cleanRoom
            this.webBaseUrl = cleanBase
            this.clientId = cleanClient
            this.userName = cleanName
            this.isTransmitter = isTransmitter

            shouldTurnOff = roomChanged || roleChanged || cleanRoom.isEmpty()
            shouldReconnect = roomChanged || baseChanged
            shouldResendJoin = !shouldReconnect && (roleChanged || identityChanged)

            if (shouldTurnOff) {
                currentState = currentState.copy(
                    isRadioOn = false,
                    isTransmitter = isTransmitter,
                    isTransmitterSpeaking = false,
                    isRemoteTransmitting = false,
                    isRemoteSpeaking = false,
                    remoteTransmitterName = "",
                    listenerCount = 0,
                    isReceivingAudio = false,
                    statusMessage = null
                )
            } else {
                currentState = currentState.copy(isTransmitter = isTransmitter)
            }
            emitStateLocked()
        }

        if (shouldTurnOff) {
            stopTransmitterAudio()
            stopReceiverAudio()
            SafarRadioForegroundService.stop(appContext)
        }

        if (cleanRoom.isEmpty()) {
            disconnectSocket()
            return
        }

        if (isPreviewUrl(cleanBase)) {
            disconnectSocket()
            return
        }

        if (shouldReconnect) {
            disconnectSocket()
            connectSocket()
        } else if (shouldResendJoin) {
            sendJoinFrame()
        }
    }

    private fun isPreviewUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("ais-dev-") || lower.contains("ais-pre-")
    }

    fun toggleRadio() {
        if (isReleased) return
        val currentlyOn: Boolean
        val activeRoom: String
        val txMode: Boolean
        val currentBase: String
        synchronized(stateLock) {
            currentlyOn = currentState.isRadioOn
            activeRoom = roomId
            txMode = isTransmitter
            currentBase = webBaseUrl
        }
        if (activeRoom.isEmpty()) return

        if (currentlyOn) {
            turnOffRadio()
            return
        }

        if (isPreviewUrl(currentBase) || currentBase.isBlank()) {
            synchronized(stateLock) {
                currentState = currentState.copy(
                    isRadioOn = false,
                    statusMessage = "URL server masih preview AI Studio. Ketuk di sini untuk isi URL Cloud Run publik (*.run.app)."
                )
                emitStateLocked()
            }
            return
        }

        if (txMode) {
            val micGranted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!micGranted) {
                synchronized(stateLock) {
                    currentState = currentState.copy(
                        isRadioOn = false,
                        statusMessage = "Izin mikrofon diperlukan agar Ketua Rombongan dapat memancarkan suara radio."
                    )
                    emitStateLocked()
                }
                return
            }

            if (startTransmitterAudio()) {
                synchronized(stateLock) {
                    currentState = currentState.copy(
                        isRadioOn = true,
                        statusMessage = null
                    )
                    emitStateLocked()
                }
                updateForegroundServiceNotification()
                sendJoinFrame()
                sendToggleFrame(true)
            }
        } else {
            if (startReceiverAudio()) {
                synchronized(stateLock) {
                    currentState = currentState.copy(
                        isRadioOn = true,
                        statusMessage = null
                    )
                    emitStateLocked()
                }
                updateForegroundServiceNotification()
                sendJoinFrame()
                sendToggleFrame(true)
            }
        }
    }

    fun turnOffRadio() {
        stopTransmitterAudio()
        stopReceiverAudio()
        SafarRadioForegroundService.stop(appContext)
        synchronized(stateLock) {
            currentState = currentState.copy(
                isRadioOn = false,
                isTransmitterSpeaking = false,
                isReceivingAudio = false,
                statusMessage = null
            )
            emitStateLocked()
        }
        sendToggleFrame(false)
    }

    fun release() {
        isReleased = true
        RadioForegroundBridge.onStopRequested = null
        stopTransmitterAudio()
        stopReceiverAudio()
        SafarRadioForegroundService.stop(appContext)
        disconnectSocket()
        runCatching { scheduler.shutdownNow() }
        runCatching { audioWriteExecutor.shutdownNow() }
    }

    private fun buildWebSocketUrl(baseUrl: String): String? {
        val raw = baseUrl.trim()
        if (raw.isEmpty()) return null
        val parsed = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        val scheme = when (parsed.scheme?.lowercase()) {
            "https", "wss" -> "wss"
            "http", "ws" -> "ws"
            else -> return null
        }
        val authority = parsed.encodedAuthority ?: return null
        return "$scheme://$authority/ws/radio"
    }

    private fun clearHeartbeatTimers() {
        pingFuture?.cancel(false)
        pingFuture = null
        pongTimeoutFuture?.cancel(false)
        pongTimeoutFuture = null
    }

    private fun resetPongWatchdog() {
        pongTimeoutFuture?.cancel(false)
        pongTimeoutFuture = null
    }

    private fun startHeartbeatWatchdog(socket: WebSocket) {
        clearHeartbeatTimers()
        pingFuture = runCatching {
            scheduler.scheduleAtFixedRate({
                if (isReleased) return@scheduleAtFixedRate
                val active = synchronized(stateLock) { webSocket }
                if (active !== socket) return@scheduleAtFixedRate
                val sent = runCatching {
                    socket.send(JSONObject().put("type", "radio:ping").toString())
                }.getOrDefault(false)
                if (!sent) {
                    runCatching { socket.cancel() }
                    return@scheduleAtFixedRate
                }
                resetPongWatchdog()
                pongTimeoutFuture = runCatching {
                    scheduler.schedule({
                        val current = synchronized(stateLock) { webSocket }
                        if (current === socket) {
                            // Missed pong within 5 s -> terminate immediately for instant reconnect
                            runCatching { socket.cancel() }
                        }
                    }, RadioProtocol.PONG_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                }.getOrNull()
            }, RadioProtocol.PING_INTERVAL_MS, RadioProtocol.PING_INTERVAL_MS, TimeUnit.MILLISECONDS)
        }.getOrNull()
    }

    private fun connectSocket() {
        if (isReleased) return
        val targetRoom: String
        val targetBase: String
        synchronized(stateLock) {
            targetRoom = roomId
            targetBase = webBaseUrl
        }
        if (targetRoom.isEmpty() || isPreviewUrl(targetBase)) return

        val wsUrl = buildWebSocketUrl(targetBase)
        if (wsUrl == null) {
            synchronized(stateLock) {
                currentState = currentState.copy(
                    isConnected = false,
                    statusMessage = "URL server radio belum valid."
                )
                emitStateLocked()
            }
            return
        }

        val request = Request.Builder().url(wsUrl).build()
        val socket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (isReleased) {
                    webSocket.close(1000, "released")
                    return
                }
                synchronized(stateLock) {
                    if (this@LiveRadioClient.webSocket !== webSocket) return
                    reconnectAttempts = 0
                    currentState = currentState.copy(
                        isConnected = true,
                        statusMessage = null
                    )
                    emitStateLocked()
                }
                sendJoinFrame()
                startHeartbeatWatchdog(webSocket)
                updateForegroundServiceNotification()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (isReleased) return
                resetPongWatchdog()
                runCatching {
                    val json = JSONObject(text)
                    when (json.optString("type")) {
                        "radio:pong" -> return
                        "radio:state" -> {
                            val remoteTx = json.optBoolean("isTransmitting", false)
                            val remoteSpeaking = json.optBoolean("isTransmitterSpeaking", false)
                            val txName = json.optString("transmitterName", "")
                            val listeners = json.optInt("listenerCount", 0)
                            val nextRecommended = json.optString("recommendedCodec", "")
                            val serverActiveCodec = json.optString("activeCodec", "")
                            var shouldRejoinCodec = false

                            synchronized(stateLock) {
                                currentState = currentState.copy(
                                    isRemoteTransmitting = remoteTx,
                                    isRemoteSpeaking = remoteSpeaking,
                                    remoteTransmitterName = txName,
                                    listenerCount = listeners
                                )
                                emitStateLocked()
                                if (nextRecommended == RadioProtocol.CODEC_OPUS16 ||
                                    nextRecommended == RadioProtocol.CODEC_ULAW16
                                ) {
                                    recommendedCodec = nextRecommended
                                    if (isTransmitter) {
                                        val desired = resolveDesiredTxCodec()
                                        if (desired != activeTxCodec) {
                                            activeTxCodec = desired
                                            txNeedsBurstFlag = true
                                            shouldRejoinCodec = true
                                        }
                                    }
                                }
                                if (!isTransmitter &&
                                    (serverActiveCodec == RadioProtocol.CODEC_OPUS16 ||
                                        serverActiveCodec == RadioProtocol.CODEC_ULAW16)
                                ) {
                                    activeTxCodec = serverActiveCodec
                                }
                            }
                            if (shouldRejoinCodec) {
                                sendJoinFrame()
                            }
                            updateForegroundServiceNotification()
                        }
                        "radio:error" -> {
                            val errMsg = json.optString("error", "")
                            if (errMsg.isNotBlank()) {
                                synchronized(stateLock) {
                                    currentState = currentState.copy(statusMessage = errMsg)
                                    emitStateLocked()
                                }
                            }
                        }
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (isReleased) return
                resetPongWatchdog()
                val shouldPlay: Boolean
                synchronized(stateLock) {
                    shouldPlay = currentState.isRadioOn && !isTransmitter
                }
                if (!shouldPlay) return
                val payload = bytes.toByteArray()
                if (payload.isEmpty()) return
                handleIncomingAudioFrame(payload)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleSocketClosed(webSocket, null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val diagMsg = when {
                    response?.code == 302 || isPreviewUrl(targetBase) ->
                        "Server ($targetBase) dilindungi login preview. Ketuk untuk isi URL Cloud Run publik (*.run.app)."
                    t.message.orEmpty().contains("Expected HTTP 101", ignoreCase = true) ->
                        "Server ($targetBase) belum menjalankan endpoint Radio (/ws/radio). Deploy ulang versi web terbaru ke Cloud Run."
                    else ->
                        "Gagal terhubung ke server Radio ($targetBase). Menghubungkan ulang..."
                }
                handleSocketClosed(webSocket, diagMsg)
            }
        })

        synchronized(stateLock) {
            webSocket = socket
        }
    }

    private fun handleSocketClosed(closedSocket: WebSocket, diagnosticMessage: String?) {
        val shouldScheduleReconnect: Boolean
        synchronized(stateLock) {
            if (webSocket !== closedSocket) return
            webSocket = null
            clearHeartbeatTimers()
            currentState = currentState.copy(
                isConnected = false,
                isReceivingAudio = false,
                statusMessage = if (currentState.isRadioOn && diagnosticMessage != null) {
                    diagnosticMessage
                } else {
                    currentState.statusMessage
                }
            )
            emitStateLocked()
            shouldScheduleReconnect = !isReleased && roomId.isNotEmpty() && !isPreviewUrl(webBaseUrl)
        }

        updateForegroundServiceNotification()
        if (shouldScheduleReconnect) {
            scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        reconnectFuture?.cancel(false)
        if (isReleased) return
        val delayMs: Long
        synchronized(stateLock) {
            val shift = reconnectAttempts.coerceAtMost(5)
            delayMs = (RadioProtocol.BASE_RECONNECT_DELAY_MS shl shift)
                .coerceAtMost(RadioProtocol.MAX_RECONNECT_DELAY_MS)
            reconnectAttempts = (reconnectAttempts + 1).coerceAtMost(5)
        }
        reconnectFuture = runCatching {
            scheduler.schedule({
                if (!isReleased) {
                    val hasRoom = synchronized(stateLock) { roomId.isNotEmpty() && webSocket == null }
                    if (hasRoom) {
                        connectSocket()
                    }
                }
            }, delayMs, TimeUnit.MILLISECONDS)
        }.getOrNull()
    }

    private fun disconnectSocket() {
        reconnectFuture?.cancel(false)
        reconnectFuture = null
        clearHeartbeatTimers()

        val socketToClose: WebSocket?
        synchronized(stateLock) {
            reconnectAttempts = 0
            socketToClose = webSocket
            webSocket = null
            currentState = currentState.copy(
                isConnected = false,
                isTransmitterSpeaking = false,
                isRemoteTransmitting = false,
                isRemoteSpeaking = false,
                remoteTransmitterName = "",
                listenerCount = 0,
                isReceivingAudio = false
            )
            emitStateLocked()
        }
        runCatching { socketToClose?.close(1000, "leave_room") }
    }

    private fun sendJoinFrame() {
        val payload: String
        val socket: WebSocket?
        synchronized(stateLock) {
            if (roomId.isEmpty()) return
            socket = webSocket
            val chosenCodec = if (isTransmitter) {
                resolveDesiredTxCodec()
            } else if (canDecodeOpus()) {
                RadioProtocol.CODEC_OPUS16
            } else {
                RadioProtocol.CODEC_ULAW16
            }
            activeTxCodec = chosenCodec
            payload = JSONObject().apply {
                put("type", "radio:join")
                put("roomId", roomId)
                put("clientId", clientId)
                put("userName", userName)
                put("role", if (isTransmitter) "transmitter" else "receiver")
                put("enabled", currentState.isRadioOn)
                put("codec", chosenCodec)
                put("supportedCodecs", supportedCodecsJsonArray(isTransmitter))
            }.toString()
        }
        socket?.send(payload)
    }

    private fun sendToggleFrame(enabled: Boolean) {
        val socket = synchronized(stateLock) { webSocket } ?: return
        val payload = JSONObject().apply {
            put("type", "radio:toggle")
            put("enabled", enabled)
        }.toString()
        socket.send(payload)
    }

    private fun sendSpeakingFrame(speaking: Boolean) {
        val socket = synchronized(stateLock) { webSocket } ?: return
        val payload = JSONObject().apply {
            put("type", "radio:speaking")
            put("speaking", speaking)
        }.toString()
        socket.send(payload)
    }

    private fun ensureOpusEncoder(): MediaCodec? {
        if (!canEncodeOpus()) return null
        opusEncoder?.let { return it }
        return runCatching {
            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_OPUS,
                SAMPLE_RATE,
                CHANNELS
            ).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, RadioProtocol.OPUS_BITRATE_BPS)
                setInteger(MediaFormat.KEY_COMPLEXITY, 5)
            }
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
        }.onFailure {
            opusRuntimeEncoderFailed = true
            activeTxCodec = RadioProtocol.CODEC_ULAW16
            sendJoinFrame()
        }.getOrNull()?.also {
            opusEncoder = it
            opusEncoderPtsUs = 0L
        }
    }

    private fun releaseOpusEncoder() {
        val enc = opusEncoder
        opusEncoder = null
        opusEncoderPtsUs = 0L
        if (enc != null) {
            runCatching { enc.stop() }
            runCatching { enc.release() }
        }
    }

    private fun encodeAndSendOpusPcmFrame(pcm20ms: ByteArray, length: Int) {
        val encoder = ensureOpusEncoder() ?: return
        val socket = synchronized(stateLock) { webSocket } ?: return
        if (socket.queueSize() > MAX_WS_QUEUE_BYTES_OPUS) return

        runCatching {
            val inIdx = encoder.dequeueInputBuffer(5_000L)
            if (inIdx >= 0) {
                val inBuf = encoder.getInputBuffer(inIdx)
                if (inBuf != null) {
                    inBuf.clear()
                    inBuf.put(pcm20ms, 0, length)
                    encoder.queueInputBuffer(inIdx, 0, length, opusEncoderPtsUs, 0)
                    opusEncoderPtsUs += 20_000L
                }
            }
            val info = MediaCodec.BufferInfo()
            while (true) {
                val outIdx = encoder.dequeueOutputBuffer(info, 0L)
                if (outIdx >= 0) {
                    if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val packet = ByteArray(info.size)
                            outBuf.get(packet)
                            val flags = if (txNeedsBurstFlag) RadioProtocol.FLAG_BURST_START else 0
                            txNeedsBurstFlag = false
                            val seq = txSeq
                            txSeq = (seq + 1) and 0xFFFF
                            val framed = RadioProtocol.encodeFrame(
                                codec = RadioProtocol.CODEC_OPUS16,
                                payload = packet,
                                seq = seq,
                                sentAtMs = System.currentTimeMillis(),
                                flags = flags
                            )
                            socket.send(framed.toByteString(0, framed.size))
                        }
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                } else {
                    break
                }
            }
        }.onFailure {
            opusRuntimeEncoderFailed = true
            releaseOpusEncoder()
            activeTxCodec = RadioProtocol.CODEC_ULAW16
            sendJoinFrame()
        }
    }

    private fun ensureOpusDecoder(): MediaCodec? {
        synchronized(opusDecoderLock) {
            if (!canDecodeOpus()) return null
            opusDecoder?.let { return it }
            return runCatching {
                val format = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_OPUS,
                    SAMPLE_RATE,
                    CHANNELS
                ).apply {
                    setByteBuffer("csd-0", ByteBuffer.wrap(RadioProtocol.buildOpusHeadBytes()))
                    setByteBuffer("csd-1", ByteBuffer.wrap(RadioProtocol.buildOpusPreSkipNsBytes()))
                    setByteBuffer("csd-2", ByteBuffer.wrap(RadioProtocol.buildOpusSeekPreRollNsBytes()))
                }
                MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS).apply {
                    configure(format, null, null, 0)
                    start()
                }
            }.onFailure {
                opusRuntimeDecoderFailed = true
                sendJoinFrame()
            }.getOrNull()?.also {
                opusDecoder = it
                opusDecoderPtsUs = 0L
            }
        }
    }

    private fun releaseOpusDecoder() {
        synchronized(opusDecoderLock) {
            val dec = opusDecoder
            opusDecoder = null
            opusDecoderPtsUs = 0L
            if (dec != null) {
                runCatching { dec.stop() }
                runCatching { dec.release() }
            }
        }
    }

    private fun decodeOpusPacketToPcmChunks(packet: ByteArray): List<ByteArray> {
        val decoder = ensureOpusDecoder() ?: return emptyList()
        val outputs = mutableListOf<ByteArray>()
        synchronized(opusDecoderLock) {
            runCatching {
                val inIdx = decoder.dequeueInputBuffer(5_000L)
                if (inIdx >= 0) {
                    val inBuf = decoder.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        inBuf.clear()
                        inBuf.put(packet)
                        decoder.queueInputBuffer(inIdx, 0, packet.size, opusDecoderPtsUs, 0)
                        opusDecoderPtsUs += 20_000L
                    }
                }
                val info = MediaCodec.BufferInfo()
                while (true) {
                    val outIdx = decoder.dequeueOutputBuffer(info, 0L)
                    if (outIdx >= 0) {
                        if (info.size > 0) {
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val pcm = ByteArray(info.size)
                                outBuf.get(pcm)
                                outputs.add(pcm)
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                    } else {
                        break
                    }
                }
            }.onFailure {
                releaseOpusDecoder()
            }
        }
        return outputs
    }

    private fun computePcm16Rms(pcm: ByteArray, length: Int): Double {
        val evenLen = length - (length % 2)
        if (evenLen <= 0) return 0.0
        var sumSq = 0.0
        var idx = 0
        while (idx + 1 < evenLen) {
            val lo = pcm[idx].toInt() and 0xFF
            val hi = pcm[idx + 1].toInt()
            val sample = (hi shl 8) or lo
            val d = sample.toDouble()
            sumSq += d * d
            idx += 2
        }
        val sampleCount = evenLen / 2
        return if (sampleCount > 0) kotlin.math.sqrt(sumSq / sampleCount) else 0.0
    }

    @SuppressLint("MissingPermission")
    private fun startTransmitterAudio(): Boolean {
        stopTransmitterAudio()
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            synchronized(stateLock) {
                currentState = currentState.copy(
                    isRadioOn = false,
                    statusMessage = "Perangkat tidak mendukung perekaman audio radio 16kHz."
                )
                emitStateLocked()
            }
            return false
        }
        val bufferSize = maxOf(minBuffer * 2, ULAW_CHUNK_BYTES * 4)
        val recorder = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        ).firstNotNullOfOrNull { source ->
            try {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
            } catch (_: Throwable) {
                null
            }
        }

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder?.release() }
            synchronized(stateLock) {
                currentState = currentState.copy(
                    isRadioOn = false,
                    statusMessage = "Gagal membuka mikrofon untuk pemancar radio."
                )
                emitStateLocked()
            }
            return false
        }

        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching {
                AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = runCatching {
                NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
            }.getOrNull()
        }

        activeTxCodec = resolveDesiredTxCodec()
        txNeedsBurstFlag = true
        audioRecord = recorder
        isTxRunning.set(true)

        val thread = Thread {
            val readChunk = ByteArray(OPUS_FRAME_BYTES) // 20 ms low-latency read unit
            val filteredChunk = ByteArray(OPUS_FRAME_BYTES)
            val ulawAccumPcm = ByteArray(ULAW_CHUNK_BYTES)
            var ulawAccumBytes = 0
            val ulawOutBuf = ByteArray(RadioProtocol.ULAW_CHUNK_SAMPLES)
            var txSpeakingActive = false
            var lastSpeechMs = 0L
            var dcPrevX = 0.0
            var dcPrevY = 0.0
            var fadeInRemaining = 0

            runCatching { recorder.startRecording() }.onFailure {
                isTxRunning.set(false)
                return@Thread
            }
            while (isTxRunning.get() && !isReleased) {
                var filled = 0
                while (filled < OPUS_FRAME_BYTES && isTxRunning.get() && !isReleased) {
                    val read = recorder.read(readChunk, filled, OPUS_FRAME_BYTES - filled)
                    if (read > 0) filled += read else break
                }
                val evenBytes = filled - (filled % 2)
                if (evenBytes <= 0 || !isTxRunning.get()) continue

                val sampleCount = evenBytes / 2
                var sumSq = 0.0
                for (i in 0 until sampleCount) {
                    val lo = readChunk[i * 2].toInt() and 0xFF
                    val hi = readChunk[i * 2 + 1].toInt()
                    val raw = ((hi shl 8) or lo).toDouble()
                    val filtered = raw - dcPrevX + 0.945 * dcPrevY
                    dcPrevX = raw
                    dcPrevY = filtered
                    val clamped = filtered.coerceIn(-32000.0, 32000.0).toInt()
                    sumSq += clamped.toDouble() * clamped.toDouble()
                    filteredChunk[i * 2] = (clamped and 0xFF).toByte()
                    filteredChunk[i * 2 + 1] = ((clamped shr 8) and 0xFF).toByte()
                }

                val now = System.currentTimeMillis()
                val rms = kotlin.math.sqrt(sumSq / sampleCount)
                if (rms >= SPEECH_RMS_THRESHOLD) {
                    lastSpeechMs = now
                    if (!txSpeakingActive) {
                        txSpeakingActive = true
                        fadeInRemaining = 128 // 8 ms fade-in at 16 kHz
                        txNeedsBurstFlag = true
                        synchronized(stateLock) {
                            currentState = currentState.copy(isTransmitterSpeaking = true)
                            emitStateLocked()
                        }
                        sendSpeakingFrame(true)
                    }
                } else if (txSpeakingActive && now - lastSpeechMs >= RECEIVER_IDLE_MS) {
                    txSpeakingActive = false
                    ulawAccumBytes = 0
                    txNeedsBurstFlag = true
                    synchronized(stateLock) {
                        currentState = currentState.copy(isTransmitterSpeaking = false)
                        emitStateLocked()
                    }
                    sendSpeakingFrame(false)
                }

                if (!txSpeakingActive) {
                    ulawAccumBytes = 0
                    continue
                }

                if (fadeInRemaining > 0) {
                    for (i in 0 until sampleCount) {
                        if (fadeInRemaining <= 0) break
                        val lo = filteredChunk[i * 2].toInt() and 0xFF
                        val hi = filteredChunk[i * 2 + 1].toInt()
                        val s = ((hi shl 8) or lo).toDouble()
                        val factor = (128 - fadeInRemaining + 1) / 128.0
                        val ramped = (s * factor).toInt()
                        filteredChunk[i * 2] = (ramped and 0xFF).toByte()
                        filteredChunk[i * 2 + 1] = ((ramped shr 8) and 0xFF).toByte()
                        fadeInRemaining--
                    }
                }

                if (activeTxCodec == RadioProtocol.CODEC_OPUS16 && canEncodeOpus()) {
                    ulawAccumBytes = 0
                    encodeAndSendOpusPcmFrame(filteredChunk, evenBytes)
                } else {
                    var offset = 0
                    while (offset < evenBytes) {
                        val copyLen = minOf(ULAW_CHUNK_BYTES - ulawAccumBytes, evenBytes - offset)
                        System.arraycopy(filteredChunk, offset, ulawAccumPcm, ulawAccumBytes, copyLen)
                        ulawAccumBytes += copyLen
                        offset += copyLen
                        if (ulawAccumBytes == ULAW_CHUNK_BYTES) {
                            encodePcm16ToUlaw(ulawAccumPcm, RadioProtocol.ULAW_CHUNK_SAMPLES, ulawOutBuf)
                            val socket = synchronized(stateLock) { webSocket }
                            if (socket != null && socket.queueSize() <= MAX_WS_QUEUE_BYTES_ULAW) {
                                val flags = if (txNeedsBurstFlag) RadioProtocol.FLAG_BURST_START else 0
                                txNeedsBurstFlag = false
                                val seq = txSeq
                                txSeq = (seq + 1) and 0xFFFF
                                val framed = RadioProtocol.encodeFrame(
                                    codec = RadioProtocol.CODEC_ULAW16,
                                    payload = ulawOutBuf,
                                    seq = seq,
                                    sentAtMs = System.currentTimeMillis(),
                                    flags = flags
                                )
                                socket.send(framed.toByteString(0, framed.size))
                            }
                            ulawAccumBytes = 0
                        }
                    }
                }
            }
            if (txSpeakingActive) {
                synchronized(stateLock) {
                    currentState = currentState.copy(isTransmitterSpeaking = false)
                    emitStateLocked()
                }
                sendSpeakingFrame(false)
            }
        }.apply {
            name = "SafarRadioTx"
            isDaemon = true
            start()
        }
        txThread = thread
        return true
    }

    private fun stopTransmitterAudio() {
        isTxRunning.set(false)
        runCatching { audioRecord?.stop() }
        runCatching { txThread?.join(350) }
        txThread = null
        releaseOpusEncoder()
        val wasSpeaking: Boolean
        synchronized(stateLock) {
            wasSpeaking = currentState.isTransmitterSpeaking
            if (wasSpeaking) {
                currentState = currentState.copy(isTransmitterSpeaking = false)
                emitStateLocked()
            }
        }
        if (wasSpeaking) {
            sendSpeakingFrame(false)
        }
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { audioRecord?.release() }
        audioRecord = null
    }

    private fun startReceiverAudio(): Boolean {
        stopReceiverAudio()
        val minBuffer = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            synchronized(stateLock) {
                currentState = currentState.copy(
                    isRadioOn = false,
                    statusMessage = "Speaker perangkat tidak mendukung audio radio 16kHz."
                )
                emitStateLocked()
            }
            return false
        }
        // Keep hardware buffer tight (<= ~600 ms) so Android never accumulates multi-second audio lag
        val bufferSize = minOf(maxOf(minBuffer * 2, ULAW_CHUNK_BYTES * 4), MAX_QUEUED_PCM_BYTES)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull()

        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track?.release() }
            synchronized(stateLock) {
                currentState = currentState.copy(
                    isRadioOn = false,
                    statusMessage = "Gagal mengaktifkan speaker penerima radio."
                )
                emitStateLocked()
            }
            return false
        }

        audioTrack = track
        rxStaleDetector.reset()
        runCatching {
            audioWriteExecutor.execute {
                rxPendingQueue.clear()
                rxPendingBytes = 0
                rxBurstActive = false
                rxLastChunkAtMs = 0L
                rxLpState = 0.0
            }
        }
        runCatching {
            track.setVolume(rxDuckGain)
            track.play()
        }
        return true
    }

    private fun stopReceiverAudio() {
        rxIdleFuture?.cancel(false)
        rxIdleFuture = null
        releaseOpusDecoder()
        rxStaleDetector.reset()
        val track = audioTrack
        audioTrack = null
        runCatching {
            audioWriteExecutor.execute {
                rxPendingQueue.clear()
                rxPendingBytes = 0
                rxBurstActive = false
                rxLastChunkAtMs = 0L
                rxLpState = 0.0
            }
        }
        if (track != null) {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private fun encodePcm16ToUlaw(pcm: ByteArray, sampleCount: Int, outUlaw: ByteArray) {
        for (i in 0 until sampleCount) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            var sample = (hi shl 8) or lo
            val sign = (sample shr 8) and 0x80
            if (sign != 0) sample = -sample
            if (sample > ULAW_CLIP) sample = ULAW_CLIP
            sample += ULAW_BIAS
            var exponent = 7
            var expMask = 0x4000
            while ((sample and expMask) == 0 && exponent > 0) {
                exponent--
                expMask = expMask shr 1
            }
            val mantissa = (sample shr (exponent + 3)) and 0x0F
            outUlaw[i] = (sign or (exponent shl 4) or mantissa).inv().toByte()
        }
    }

    private fun decodeUlawToPcm16(ulaw: ByteArray): ByteArray {
        val pcm = ByteArray(ulaw.size * 2)
        for (i in ulaw.indices) {
            val sample = ULAW_DECODE_TABLE[ulaw[i].toInt() and 0xFF].toInt()
            pcm[i * 2] = (sample and 0xFF).toByte()
            pcm[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        return pcm
    }

    private fun applyDeHissAndOptionalFadeIn(pcm: ByteArray, applyFadeIn: Boolean): ByteArray {
        val sampleCount = pcm.size / 2
        val fadeSamples = if (applyFadeIn) minOf(96, sampleCount) else 0
        for (i in 0 until sampleCount) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            val raw = ((hi shl 8) or lo).toDouble()
            rxLpState += 0.72 * (raw - rxLpState)
            var out = rxLpState
            if (fadeSamples > 0 && i < fadeSamples) {
                out *= (i + 1).toDouble() / fadeSamples.toDouble()
            }
            val clamped = out.coerceIn(-32768.0, 32767.0).toInt()
            pcm[i * 2] = (clamped and 0xFF).toByte()
            pcm[i * 2 + 1] = ((clamped shr 8) and 0xFF).toByte()
        }
        return pcm
    }

    private fun handleIncomingAudioFrame(raw: ByteArray) {
        val frame = RadioProtocol.decodeFrame(raw, RadioProtocol.CODEC_ULAW16) ?: return
        val nowMs = System.currentTimeMillis()
        // Drop stale / delayed / severely out-of-order packets (> 750 ms)
        if (rxStaleDetector.shouldDrop(frame, nowMs, RadioProtocol.MAX_FRAME_AGE_MS)) {
            return
        }

        val pcmChunks: List<ByteArray> = when (frame.codec) {
            RadioProtocol.CODEC_OPUS16 -> decodeOpusPacketToPcmChunks(frame.payload)
            RadioProtocol.CODEC_PCM16 -> listOf(frame.payload)
            else -> listOf(decodeUlawToPcm16(frame.payload))
        }
        for (pcm in pcmChunks) {
            if (pcm.isNotEmpty()) {
                enqueueIncomingPcmChunk(pcm, nowMs)
            }
        }
    }

    private fun enqueueIncomingPcmChunk(pcm: ByteArray, receivedAtMs: Long) {
        val evenLen = pcm.size - (pcm.size % 2)
        if (evenLen <= 0) return
        val track = audioTrack ?: return

        val rms = computePcm16Rms(pcm, evenLen)
        if (rms >= SPEECH_RMS_THRESHOLD) {
            synchronized(stateLock) {
                if (!currentState.isReceivingAudio) {
                    currentState = currentState.copy(isReceivingAudio = true)
                    emitStateLocked()
                }
            }
            rxIdleFuture?.cancel(false)
            rxIdleFuture = runCatching {
                scheduler.schedule({
                    synchronized(stateLock) {
                        if (currentState.isReceivingAudio) {
                            currentState = currentState.copy(isReceivingAudio = false)
                            emitStateLocked()
                        }
                    }
                }, RECEIVER_IDLE_MS, TimeUnit.MILLISECONDS)
            }.getOrNull()
        }

        runCatching {
            audioWriteExecutor.execute {
                val activeTrack = audioTrack
                if (activeTrack == null || activeTrack !== track) return@execute

                val now = System.currentTimeMillis()
                // Drop stale chunk if it waited too long in executor queue
                if (now - receivedAtMs > RadioProtocol.MAX_FRAME_AGE_MS) {
                    return@execute
                }

                if (rxBurstActive && now - rxLastChunkAtMs > 350L) {
                    rxBurstActive = false
                    rxPendingQueue.clear()
                    rxPendingBytes = 0
                    rxLpState = 0.0
                }
                rxLastChunkAtMs = now

                // Evict any expired queued chunks & enforce strict 700 ms buffer cap
                while (rxPendingQueue.isNotEmpty()) {
                    val head = rxPendingQueue.first()
                    if (now - head.enqueuedAtMs > RadioProtocol.MAX_FRAME_AGE_MS ||
                        rxPendingBytes + evenLen > MAX_QUEUED_PCM_BYTES
                    ) {
                        val dropped = rxPendingQueue.removeFirst()
                        rxPendingBytes = (rxPendingBytes - dropped.pcm.size).coerceAtLeast(0)
                    } else {
                        break
                    }
                }

                if (!rxBurstActive) {
                    rxPendingQueue.addLast(QueuedPcmChunk(pcm, receivedAtMs))
                    rxPendingBytes += pcm.size
                    if (rxPendingBytes >= PREBUFFER_PCM_BYTES) {
                        rxBurstActive = true
                        var isFirst = true
                        while (rxPendingQueue.isNotEmpty()) {
                            val item = rxPendingQueue.removeFirst()
                            rxPendingBytes = (rxPendingBytes - item.pcm.size).coerceAtLeast(0)
                            if (now - item.enqueuedAtMs > RadioProtocol.MAX_FRAME_AGE_MS) {
                                continue
                            }
                            val queued = applyDeHissAndOptionalFadeIn(item.pcm, isFirst)
                            isFirst = false
                            runCatching {
                                activeTrack.write(queued, 0, queued.size, AudioTrack.WRITE_NON_BLOCKING)
                            }
                        }
                    }
                } else {
                    val smoothed = applyDeHissAndOptionalFadeIn(pcm, false)
                    runCatching {
                        activeTrack.write(smoothed, 0, smoothed.size, AudioTrack.WRITE_NON_BLOCKING)
                    }
                }
            }
        }
    }

    private fun emitStateLocked() {
        onStateChanged(currentState)
    }
}
