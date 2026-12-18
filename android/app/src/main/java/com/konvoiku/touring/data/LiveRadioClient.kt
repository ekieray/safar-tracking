package com.konvoiku.touring.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import androidx.core.content.ContextCompat
import com.konvoiku.touring.model.RadioUiState
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ephemeral real-time Radio Transmitter & Receiver client over WebSocket (/ws/radio).
 * - Audio format: 16 kHz, Mono, 16-bit signed PCM Little-Endian (3200 bytes / 100 ms chunk).
 * - Interoperable seamlessly with the Web `useLiveRadio` hook.
 * - Strictly ephemeral: no audio is ever saved to disk or persisted to Firestore.
 */
class LiveRadioClient(
    private val appContext: Context,
    private val onStateChanged: (RadioUiState) -> Unit
) {
    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_BYTES = 1_600 // 800 samples * 2 bytes (50ms low-latency capture)
        private const val BASE_RECONNECT_DELAY_MS = 2_500L
        private const val MAX_RECONNECT_DELAY_MS = 30_000L
        private const val RECEIVER_IDLE_MS = 600L
        private const val SPEECH_RMS_THRESHOLD = 460.0
        private const val RX_PREBUFFER_CHUNKS = 2 // ~100ms jitter pre-buffer before burst playback
        private const val RX_MAX_QUEUED_CHUNKS = 7 // ~350ms max burst queue
        private const val ULAW_BIAS = 0x84
        private const val ULAW_CLIP = 32635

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

    private val stateLock = Any()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val audioWriteExecutor = Executors.newSingleThreadExecutor()

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .pingInterval(45, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var isReleased = false

    private var roomId: String = ""
    private var webBaseUrl: String = ""
    private var clientId: String = ""
    private var userName: String = ""
    private var isTransmitter: Boolean = false

    private var currentState = RadioUiState()
    private var webSocket: WebSocket? = null
    private var reconnectFuture: ScheduledFuture<*>? = null
    private var reconnectAttempts: Int = 0
    private var rxIdleFuture: ScheduledFuture<*>? = null

    private val isTxRunning = AtomicBoolean(false)
    private var txThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private var audioTrack: AudioTrack? = null
    @Volatile
    private var rxDuckGain: Float = 1.0f
    private val rxPendingQueue = ArrayDeque<ByteArray>()
    private var rxBurstActive = false
    private var rxLastChunkAtMs = 0L
    private var rxLpState = 0.0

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
                sendToggleFrame(true)
            }
        }
    }

    fun turnOffRadio() {
        stopTransmitterAudio()
        stopReceiverAudio()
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
        stopTransmitterAudio()
        stopReceiverAudio()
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
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (isReleased) return
                runCatching {
                    val json = JSONObject(text)
                    when (json.optString("type")) {
                        "radio:state" -> {
                            val remoteTx = json.optBoolean("isTransmitting", false)
                            val remoteSpeaking = json.optBoolean("isTransmitterSpeaking", false)
                            val txName = json.optString("transmitterName", "")
                            val listeners = json.optInt("listenerCount", 0)
                            synchronized(stateLock) {
                                currentState = currentState.copy(
                                    isRemoteTransmitting = remoteTx,
                                    isRemoteSpeaking = remoteSpeaking,
                                    remoteTransmitterName = txName,
                                    listenerCount = listeners
                                )
                                emitStateLocked()
                            }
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
                val shouldPlay: Boolean
                synchronized(stateLock) {
                    shouldPlay = currentState.isRadioOn && !isTransmitter
                }
                if (!shouldPlay) return
                val payload = bytes.toByteArray()
                if (payload.isEmpty()) return
                playIncomingUlawChunk(payload)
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
                        "Gagal terhubung ke server Radio ($targetBase). Periksa koneksi atau status Cloud Run."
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
            currentState = currentState.copy(
                isConnected = false,
                isReceivingAudio = false,
                statusMessage = if (currentState.isRadioOn && diagnosticMessage != null) {
                    diagnosticMessage
                } else if (!currentState.isRadioOn) {
                    currentState.statusMessage
                } else {
                    currentState.statusMessage
                }
            )
            emitStateLocked()
            shouldScheduleReconnect = !isReleased && roomId.isNotEmpty() && !isPreviewUrl(webBaseUrl)
        }

        if (shouldScheduleReconnect) {
            scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        reconnectFuture?.cancel(false)
        if (isReleased) return
        val delayMs: Long
        synchronized(stateLock) {
            val shift = reconnectAttempts.coerceAtMost(4)
            delayMs = (BASE_RECONNECT_DELAY_MS shl shift).coerceAtMost(MAX_RECONNECT_DELAY_MS)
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
            payload = JSONObject().apply {
                put("type", "radio:join")
                put("roomId", roomId)
                put("clientId", clientId)
                put("userName", userName)
                put("role", if (isTransmitter) "transmitter" else "receiver")
                put("enabled", currentState.isRadioOn)
                put("codec", "ulaw16")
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
        val bufferSize = maxOf(minBuffer * 2, CHUNK_BYTES * 4)
        // Prefer VOICE_RECOGNITION over VOICE_COMMUNICATION to avoid OEM telephony DSP crackles when playing via USAGE_MEDIA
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

        audioRecord = recorder
        isTxRunning.set(true)

        val thread = Thread {
            val chunk = ByteArray(CHUNK_BYTES)
            val filteredChunk = ByteArray(CHUNK_BYTES)
            val ulawBuf = ByteArray(CHUNK_BYTES / 2)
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
                while (filled < CHUNK_BYTES && isTxRunning.get() && !isReleased) {
                    val read = recorder.read(chunk, filled, CHUNK_BYTES - filled)
                    if (read > 0) {
                        filled += read
                    } else {
                        break
                    }
                }
                val evenBytes = filled - (filled % 2)
                if (evenBytes > 0 && isTxRunning.get()) {
                    // Apply 140Hz DC-blocker / high-pass filter before RMS & encoding
                    val sampleCount = evenBytes / 2
                    var sumSq = 0.0
                    for (i in 0 until sampleCount) {
                        val lo = chunk[i * 2].toInt() and 0xFF
                        val hi = chunk[i * 2 + 1].toInt()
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
                    val rms = if (sampleCount > 0) kotlin.math.sqrt(sumSq / sampleCount) else 0.0
                    if (rms >= SPEECH_RMS_THRESHOLD) {
                        lastSpeechMs = now
                        if (!txSpeakingActive) {
                            txSpeakingActive = true
                            fadeInRemaining = 128 // 8 ms fade-in at 16 kHz
                            synchronized(stateLock) {
                                currentState = currentState.copy(isTransmitterSpeaking = true)
                                emitStateLocked()
                            }
                            sendSpeakingFrame(true)
                        }
                    } else if (txSpeakingActive && now - lastSpeechMs >= RECEIVER_IDLE_MS) {
                        txSpeakingActive = false
                        synchronized(stateLock) {
                            currentState = currentState.copy(isTransmitterSpeaking = false)
                            emitStateLocked()
                        }
                        sendSpeakingFrame(false)
                    }
                    // DTX silence suppression + smooth startup ramp + G.711 u-law 8-bit compression
                    if (txSpeakingActive) {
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
                        encodePcm16ToUlaw(filteredChunk, sampleCount, ulawBuf)
                        val socket = synchronized(stateLock) { webSocket }
                        socket?.send(ulawBuf.toByteString(0, sampleCount))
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
        val bufferSize = maxOf(minBuffer * 2, CHUNK_BYTES * 6)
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
        runCatching {
            audioWriteExecutor.execute {
                rxPendingQueue.clear()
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
        val track = audioTrack
        audioTrack = null
        runCatching {
            audioWriteExecutor.execute {
                rxPendingQueue.clear()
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
        val fadeSamples = if (applyFadeIn) minOf(96, sampleCount) else 0 // 6 ms fade-in
        for (i in 0 until sampleCount) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            val raw = ((hi shl 8) or lo).toDouble()
            // Gentle 1-pole low-pass (~6 kHz @ 16 kHz) to smooth u-law quantization steps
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

    private fun playIncomingUlawChunk(ulaw: ByteArray) {
        if (ulaw.isEmpty()) return
        val pcm = decodeUlawToPcm16(ulaw)
        val evenLen = pcm.size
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
                if (rxBurstActive && now - rxLastChunkAtMs > 350L) {
                    rxBurstActive = false
                    rxPendingQueue.clear()
                    rxLpState = 0.0
                }
                rxLastChunkAtMs = now

                if (!rxBurstActive) {
                    rxPendingQueue.addLast(pcm)
                    while (rxPendingQueue.size > RX_MAX_QUEUED_CHUNKS) {
                        rxPendingQueue.removeFirst()
                    }
                    if (rxPendingQueue.size >= RX_PREBUFFER_CHUNKS) {
                        rxBurstActive = true
                        var isFirst = true
                        while (rxPendingQueue.isNotEmpty()) {
                            val queued = applyDeHissAndOptionalFadeIn(
                                rxPendingQueue.removeFirst(),
                                isFirst
                            )
                            isFirst = false
                            runCatching { activeTrack.write(queued, 0, queued.size) }
                        }
                    }
                } else {
                    val smoothed = applyDeHissAndOptionalFadeIn(pcm, false)
                    runCatching { activeTrack.write(smoothed, 0, smoothed.size) }
                }
            }
        }
    }

    private fun emitStateLocked() {
        onStateChanged(currentState)
    }
}
