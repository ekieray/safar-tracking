package com.konvoiku.touring.util

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

enum class AudioChannelPriority(val rank: Int) {
    AI_AUDIO(1),
    VOICE_CHAT(2),
    RADIO_LIVE(3),
    SOS_ALERT(4)
}

enum class AudioInterruptReason {
    SOS_ALERT,
    RADIO_LIVE,
    VOICE_CHAT
}

data class AudioAcquireResult(
    val allowed: Boolean,
    val blockedBy: AudioChannelPriority? = null,
    val reasonMessage: String? = null
)

data class AlertToneDecision(
    val shouldPlay: Boolean,
    val volumeMultiplier: Float
)

/**
 * Enforces a strict 4-tier audio priority hierarchy:
 * 4. SOS_ALERT (Highest: SOS Darurat, off-route / straggler / missing alerts)
 * 3. RADIO_LIVE (Live Radio Transmitter TX & active Mutawwif RX speech)
 * 2. VOICE_CHAT (Walkie-Talkie Voice Note recording & playback)
 * 1. AI_AUDIO (Lowest: AI Assistant speech & chat chimes)
 */
class AudioPriorityCoordinator {
    companion object {
        val Shared = AudioPriorityCoordinator()
    }

    private val lock = Any()
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "AudioPriorityTimer").apply { isDaemon = true }
    }

    private var sosHoldUntilMs: Long = 0L
    private var sosReleaseFuture: ScheduledFuture<*>? = null

    private var radioOn: Boolean = false
    private var radioIsTransmitter: Boolean = false
    private var radioSpeakingOrReceiving: Boolean = false

    private var voiceChatPlaying: Boolean = false
    private var voiceChatRecording: Boolean = false
    private var aiAudioPlaying: Boolean = false

    private var onStopVoicePlayback: ((AudioInterruptReason) -> Unit)? = null
    private var onStopVoiceRecord: ((AudioInterruptReason) -> Unit)? = null
    private var onStopAiAudio: ((AudioInterruptReason) -> Unit)? = null
    private var onRadioDuckGainChanged: ((Float) -> Unit)? = null

    fun setHandlers(
        stopVoicePlayback: ((AudioInterruptReason) -> Unit)? = null,
        stopVoiceRecord: ((AudioInterruptReason) -> Unit)? = null,
        stopAiAudio: ((AudioInterruptReason) -> Unit)? = null,
        radioDuckGainChanged: ((Float) -> Unit)? = null
    ) {
        val gain: Float
        synchronized(lock) {
            onStopVoicePlayback = stopVoicePlayback
            onStopVoiceRecord = stopVoiceRecord
            onStopAiAudio = stopAiAudio
            onRadioDuckGainChanged = radioDuckGainChanged
            gain = computeRadioRxDuckGainLocked(System.currentTimeMillis())
        }
        radioDuckGainChanged?.invoke(gain)
    }

    fun isSosHoldActive(nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        sosHoldUntilMs > nowMs
    }

    fun isRadioOccupyingAir(): Boolean = synchronized(lock) {
        isRadioOccupyingAirLocked()
    }

    private fun isRadioOccupyingAirLocked(): Boolean {
        if (!radioOn) return false
        return radioIsTransmitter || radioSpeakingOrReceiving
    }

    fun computeRadioRxDuckGain(nowMs: Long = System.currentTimeMillis()): Float = synchronized(lock) {
        computeRadioRxDuckGainLocked(nowMs)
    }

    private fun computeRadioRxDuckGainLocked(nowMs: Long): Float {
        if (sosHoldUntilMs > nowMs) return 0.15f
        if (voiceChatRecording && radioOn && !radioIsTransmitter && !radioSpeakingOrReceiving) {
            return 0.08f
        }
        return 1.0f
    }

    fun canStart(
        channel: AudioChannelPriority,
        nowMs: Long = System.currentTimeMillis()
    ): AudioAcquireResult = synchronized(lock) {
        if (channel.rank < AudioChannelPriority.SOS_ALERT.rank && sosHoldUntilMs > nowMs) {
            return AudioAcquireResult(
                allowed = false,
                blockedBy = AudioChannelPriority.SOS_ALERT,
                reasonMessage = "Peringatan SOS Darurat sedang berbunyi — audio lain ditahan."
            )
        }
        if (channel.rank < AudioChannelPriority.RADIO_LIVE.rank && isRadioOccupyingAirLocked()) {
            val msg = if (radioIsTransmitter) {
                "Pemancar Radio Live sedang aktif — matikan pemancar sebelum memutar audio lain."
            } else {
                "Radio Live Mutawwif sedang berbicara — audio lain ditahan agar tidak bertumpuk."
            }
            return AudioAcquireResult(
                allowed = false,
                blockedBy = AudioChannelPriority.RADIO_LIVE,
                reasonMessage = msg
            )
        }
        if (channel.rank < AudioChannelPriority.VOICE_CHAT.rank &&
            (voiceChatPlaying || voiceChatRecording)
        ) {
            val msg = if (voiceChatRecording) {
                "Sedang merekam pesan suara — audio AI ditahan sementara."
            } else {
                "Pesan suara sedang diputar — audio AI ditahan agar tidak bertumpuk."
            }
            return AudioAcquireResult(
                allowed = false,
                blockedBy = AudioChannelPriority.VOICE_CHAT,
                reasonMessage = msg
            )
        }
        return AudioAcquireResult(allowed = true)
    }

    fun triggerSosHold(
        durationMs: Long = 1100L,
        nowMs: Long? = null
    ) {
        val effectiveNow = nowMs ?: System.currentTimeMillis()
        val boundedDuration = durationMs.coerceAtLeast(250L)
        val pendingCallbacks: List<() -> Unit>
        val duckGain: Float

        synchronized(lock) {
            val nextUntil = effectiveNow + boundedDuration
            if (nextUntil > sosHoldUntilMs) {
                sosHoldUntilMs = nextUntil
            }
            pendingCallbacks = collectPreemptionsLocked(AudioInterruptReason.SOS_ALERT)
            duckGain = computeRadioRxDuckGainLocked(effectiveNow)

            if (nowMs == null) {
                sosReleaseFuture?.cancel(false)
                sosReleaseFuture = runCatching {
                    scheduler.schedule({
                        val releaseGain: Float?
                        synchronized(lock) {
                            if (System.currentTimeMillis() >= sosHoldUntilMs) {
                                sosHoldUntilMs = 0L
                                releaseGain = computeRadioRxDuckGainLocked(System.currentTimeMillis())
                            } else {
                                releaseGain = null
                            }
                        }
                        if (releaseGain != null) {
                            onRadioDuckGainChanged?.invoke(releaseGain)
                        }
                    }, boundedDuration + 40L, TimeUnit.MILLISECONDS)
                }.getOrNull()
            }
        }

        pendingCallbacks.forEach { it() }
        onRadioDuckGainChanged?.invoke(duckGain)
    }

    fun clearSosHold(nowMs: Long = System.currentTimeMillis()) {
        val duckGain: Float
        synchronized(lock) {
            sosReleaseFuture?.cancel(false)
            sosReleaseFuture = null
            sosHoldUntilMs = 0L
            duckGain = computeRadioRxDuckGainLocked(nowMs)
        }
        onRadioDuckGainChanged?.invoke(duckGain)
    }

    fun updateRadioState(
        isOn: Boolean,
        isTransmitter: Boolean,
        isSpeakingOrReceiving: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val pendingCallbacks: List<() -> Unit>
        val duckGain: Float

        synchronized(lock) {
            radioOn = isOn
            radioIsTransmitter = isTransmitter
            radioSpeakingOrReceiving = isSpeakingOrReceiving
            pendingCallbacks = if (isRadioOccupyingAirLocked()) {
                collectPreemptionsLocked(AudioInterruptReason.RADIO_LIVE)
            } else {
                emptyList()
            }
            duckGain = computeRadioRxDuckGainLocked(nowMs)
        }

        pendingCallbacks.forEach { it() }
        onRadioDuckGainChanged?.invoke(duckGain)
    }

    fun acquireVoiceChat(
        isRecording: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): AudioAcquireResult {
        val check: AudioAcquireResult
        val pendingCallbacks: List<() -> Unit>
        val duckGain: Float

        synchronized(lock) {
            check = canStartLocked(AudioChannelPriority.VOICE_CHAT, nowMs)
            if (!check.allowed) return check

            if (isRecording) {
                voiceChatPlaying = false
                voiceChatRecording = true
            } else {
                voiceChatPlaying = true
            }
            pendingCallbacks = collectPreemptionsLocked(AudioInterruptReason.VOICE_CHAT)
            duckGain = computeRadioRxDuckGainLocked(nowMs)
        }

        pendingCallbacks.forEach { it() }
        onRadioDuckGainChanged?.invoke(duckGain)
        return check
    }

    fun releaseVoiceChat(isRecording: Boolean? = null, nowMs: Long = System.currentTimeMillis()) {
        var duckGain: Float? = null
        synchronized(lock) {
            var changed = false
            if (isRecording == null || !isRecording) {
                if (voiceChatPlaying) {
                    voiceChatPlaying = false
                    changed = true
                }
            }
            if (isRecording == null || isRecording) {
                if (voiceChatRecording) {
                    voiceChatRecording = false
                    changed = true
                }
            }
            if (changed) {
                duckGain = computeRadioRxDuckGainLocked(nowMs)
            }
        }
        if (duckGain != null) {
            onRadioDuckGainChanged?.invoke(duckGain!!)
        }
    }

    fun acquireAiAudio(nowMs: Long = System.currentTimeMillis()): AudioAcquireResult = synchronized(lock) {
        val check = canStartLocked(AudioChannelPriority.AI_AUDIO, nowMs)
        if (!check.allowed) return check
        aiAudioPlaying = true
        return check
    }

    fun releaseAiAudio() = synchronized(lock) {
        aiAudioPlaying = false
    }

    fun evaluateNotificationTone(
        isSos: Boolean,
        isChatOnly: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): AlertToneDecision {
        if (isSos) {
            triggerSosHold(1100L, nowMs = if (nowMs == 0L) 0L else null)
            return AlertToneDecision(shouldPlay = true, volumeMultiplier = 1.0f)
        }
        synchronized(lock) {
            if (sosHoldUntilMs > nowMs) {
                return AlertToneDecision(shouldPlay = false, volumeMultiplier = 0f)
            }
            if (isChatOnly) {
                val allowed = !isRadioOccupyingAirLocked() && !voiceChatPlaying && !voiceChatRecording
                return AlertToneDecision(
                    shouldPlay = allowed,
                    volumeMultiplier = if (allowed) 1.0f else 0f
                )
            }
            val speechBusy = isRadioOccupyingAirLocked() || voiceChatPlaying || voiceChatRecording
            return AlertToneDecision(
                shouldPlay = true,
                volumeMultiplier = if (speechBusy) 0.35f else 1.0f
            )
        }
    }

    fun resetForTest() {
        synchronized(lock) {
            sosReleaseFuture?.cancel(false)
            sosReleaseFuture = null
            sosHoldUntilMs = 0L
            radioOn = false
            radioIsTransmitter = false
            radioSpeakingOrReceiving = false
            voiceChatPlaying = false
            voiceChatRecording = false
            aiAudioPlaying = false
            onStopVoicePlayback = null
            onStopVoiceRecord = null
            onStopAiAudio = null
            onRadioDuckGainChanged = null
        }
    }

    private fun canStartLocked(channel: AudioChannelPriority, nowMs: Long): AudioAcquireResult {
        if (channel.rank < AudioChannelPriority.SOS_ALERT.rank && sosHoldUntilMs > nowMs) {
            return AudioAcquireResult(
                allowed = false,
                blockedBy = AudioChannelPriority.SOS_ALERT,
                reasonMessage = "Peringatan SOS Darurat sedang berbunyi — audio lain ditahan."
            )
        }
        if (channel.rank < AudioChannelPriority.RADIO_LIVE.rank && isRadioOccupyingAirLocked()) {
            val msg = if (radioIsTransmitter) {
                "Pemancar Radio Live sedang aktif — matikan pemancar sebelum memutar audio lain."
            } else {
                "Radio Live Mutawwif sedang berbicara — audio lain ditahan agar tidak bertumpuk."
            }
            return AudioAcquireResult(
                allowed = false,
                blockedBy = AudioChannelPriority.RADIO_LIVE,
                reasonMessage = msg
            )
        }
        if (channel.rank < AudioChannelPriority.VOICE_CHAT.rank &&
            (voiceChatPlaying || voiceChatRecording)
        ) {
            val msg = if (voiceChatRecording) {
                "Sedang merekam pesan suara — audio AI ditahan sementara."
            } else {
                "Pesan suara sedang diputar — audio AI ditahan agar tidak bertumpuk."
            }
            return AudioAcquireResult(
                allowed = false,
                blockedBy = AudioChannelPriority.VOICE_CHAT,
                reasonMessage = msg
            )
        }
        return AudioAcquireResult(allowed = true)
    }

    private fun collectPreemptionsLocked(reason: AudioInterruptReason): List<() -> Unit> {
        val actions = mutableListOf<() -> Unit>()
        val triggerRank = when (reason) {
            AudioInterruptReason.SOS_ALERT -> AudioChannelPriority.SOS_ALERT.rank
            AudioInterruptReason.RADIO_LIVE -> AudioChannelPriority.RADIO_LIVE.rank
            AudioInterruptReason.VOICE_CHAT -> AudioChannelPriority.VOICE_CHAT.rank
        }
        if (triggerRank > AudioChannelPriority.AI_AUDIO.rank && aiAudioPlaying) {
            aiAudioPlaying = false
            onStopAiAudio?.let { cb -> actions.add { cb(reason) } }
        }
        if (triggerRank > AudioChannelPriority.VOICE_CHAT.rank) {
            if (voiceChatPlaying) {
                voiceChatPlaying = false
                onStopVoicePlayback?.let { cb -> actions.add { cb(reason) } }
            }
            if (reason == AudioInterruptReason.RADIO_LIVE && voiceChatRecording) {
                voiceChatRecording = false
                onStopVoiceRecord?.let { cb -> actions.add { cb(reason) } }
            }
        }
        return actions
    }
}
