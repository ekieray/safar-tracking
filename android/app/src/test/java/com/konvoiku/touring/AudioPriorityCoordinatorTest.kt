package com.konvoiku.touring

import com.konvoiku.touring.util.AudioChannelPriority
import com.konvoiku.touring.util.AudioInterruptReason
import com.konvoiku.touring.util.AudioPriorityCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPriorityCoordinatorTest {

    @Test
    fun strictPriorityRankOrderMatchesSosRadioVoiceAi() {
        assertTrue(AudioChannelPriority.SOS_ALERT.rank > AudioChannelPriority.RADIO_LIVE.rank)
        assertTrue(AudioChannelPriority.RADIO_LIVE.rank > AudioChannelPriority.VOICE_CHAT.rank)
        assertTrue(AudioChannelPriority.VOICE_CHAT.rank > AudioChannelPriority.AI_AUDIO.rank)
    }

    @Test
    fun radioTxAndActiveRxPreemptVoiceChatAndAiWhileIdleRxAllowsVoiceChat() {
        val manager = AudioPriorityCoordinator()
        var stopVoiceReason: AudioInterruptReason? = null
        var stopAiReason: AudioInterruptReason? = null
        manager.setHandlers(
            stopVoicePlayback = { stopVoiceReason = it },
            stopAiAudio = { stopAiReason = it }
        )

        // Radio RX on standby/silent allows Voice Chat
        manager.updateRadioState(isOn = true, isTransmitter = false, isSpeakingOrReceiving = false)
        assertTrue(manager.acquireVoiceChat(isRecording = false, nowMs = 1000L).allowed)

        // Remote Mutawwif begins speaking -> Voice Chat preempted
        manager.updateRadioState(isOn = true, isTransmitter = false, isSpeakingOrReceiving = true)
        assertEquals(AudioInterruptReason.RADIO_LIVE, stopVoiceReason)
        assertFalse(manager.canStart(AudioChannelPriority.VOICE_CHAT, nowMs = 1100L).allowed)
        assertFalse(manager.canStart(AudioChannelPriority.AI_AUDIO, nowMs = 1100L).allowed)

        // Speech stops -> Voice Chat & AI allowed again
        manager.updateRadioState(isOn = true, isTransmitter = false, isSpeakingOrReceiving = false)
        assertTrue(manager.acquireAiAudio(nowMs = 1200L).allowed)
        assertTrue(manager.acquireVoiceChat(isRecording = false, nowMs = 1250L).allowed)
        assertEquals(AudioInterruptReason.VOICE_CHAT, stopAiReason)
    }

    @Test
    fun sosAlertDucksRadioRxAndRestoresAfterHoldExpires() {
        val manager = AudioPriorityCoordinator()
        val observedGains = mutableListOf<Float>()
        var stopVoiceReason: AudioInterruptReason? = null
        manager.setHandlers(
            stopVoicePlayback = { stopVoiceReason = it },
            radioDuckGainChanged = { observedGains.add(it) }
        )

        manager.updateRadioState(isOn = true, isTransmitter = false, isSpeakingOrReceiving = true)
        manager.triggerSosHold(durationMs = 1000L, nowMs = 5000L)

        assertTrue(manager.isSosHoldActive(5500L))
        assertEquals(0.15f, manager.computeRadioRxDuckGain(5500L), 0.001f)
        assertFalse(manager.canStart(AudioChannelPriority.VOICE_CHAT, nowMs = 5500L).allowed)
        assertEquals(null, stopVoiceReason)

        assertFalse(manager.isSosHoldActive(6100L))
        assertEquals(1.0f, manager.computeRadioRxDuckGain(6100L), 0.001f)
        assertTrue(observedGains.contains(0.15f))
    }

    @Test
    fun idleRadioRxDucksDuringVoiceRecordingAndRestoresOnRelease() {
        val manager = AudioPriorityCoordinator()
        manager.updateRadioState(isOn = true, isTransmitter = false, isSpeakingOrReceiving = false)
        assertTrue(manager.acquireVoiceChat(isRecording = true, nowMs = 2000L).allowed)
        assertEquals(0.08f, manager.computeRadioRxDuckGain(2000L), 0.001f)

        manager.releaseVoiceChat(isRecording = true, nowMs = 2500L)
        assertEquals(1.0f, manager.computeRadioRxDuckGain(2500L), 0.001f)
    }
}
