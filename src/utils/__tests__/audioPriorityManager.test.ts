import { describe, expect, it, vi } from 'vitest';
import {
  AUDIO_PRIORITY_RANK,
  AudioPriorityCoordinator,
} from '../audioPriorityManager';

describe('AudioPriorityCoordinator hierarchy (SOS_ALERT > RADIO_LIVE > VOICE_CHAT > AI_AUDIO)', () => {
  it('orders priority ranks strictly from AI_AUDIO to SOS_ALERT', () => {
    expect(AUDIO_PRIORITY_RANK.SOS_ALERT).toBeGreaterThan(
      AUDIO_PRIORITY_RANK.RADIO_LIVE
    );
    expect(AUDIO_PRIORITY_RANK.RADIO_LIVE).toBeGreaterThan(
      AUDIO_PRIORITY_RANK.VOICE_CHAT
    );
    expect(AUDIO_PRIORITY_RANK.VOICE_CHAT).toBeGreaterThan(
      AUDIO_PRIORITY_RANK.AI_AUDIO
    );
  });

  it('blocks AI audio when voice chat is playing and preempts AI audio when voice chat starts', () => {
    const mgr = new AudioPriorityCoordinator();
    const stopAi = vi.fn();
    mgr.registerAiAudioHandler(stopAi);

    expect(mgr.acquireAiAudio(1000).allowed).toBe(true);
    expect(mgr.getSnapshot(1000).activeHighestChannel).toBe('AI_AUDIO');

    const vcResult = mgr.acquireVoiceChat('play', 1050);
    expect(vcResult.allowed).toBe(true);
    expect(stopAi).toHaveBeenCalledWith('VOICE_CHAT');
    expect(mgr.getSnapshot(1050).activeHighestChannel).toBe('VOICE_CHAT');

    const blockedAi = mgr.acquireAiAudio(1100);
    expect(blockedAi.allowed).toBe(false);
    expect(blockedAi.blockedBy).toBe('VOICE_CHAT');

    mgr.releaseVoiceChat('play');
    expect(mgr.acquireAiAudio(1200).allowed).toBe(true);
  });

  it('preempts active voice chat playback and AI audio when live radio starts speaking or transmitting', () => {
    const mgr = new AudioPriorityCoordinator();
    const stopVoicePlay = vi.fn();
    const stopAi = vi.fn();
    mgr.registerVoiceChatHandlers({ onStopPlayback: stopVoicePlay });
    mgr.registerAiAudioHandler(stopAi);

    // Receiver turned on but idle/silent does not block voice chat
    mgr.updateRadioState({
      isOn: true,
      role: 'receiver',
      isSpeakingOrReceiving: false,
    });
    expect(mgr.acquireVoiceChat('play', 2000).allowed).toBe(true);

    // Once Mutawwif speaks on radio, voice chat yields immediately
    mgr.updateRadioState({
      isOn: true,
      role: 'receiver',
      isSpeakingOrReceiving: true,
    });
    expect(stopVoicePlay).toHaveBeenCalledWith('RADIO_LIVE');
    expect(mgr.getSnapshot(2050).activeHighestChannel).toBe('RADIO_LIVE');

    const blockedVoice = mgr.acquireVoiceChat('play', 2100);
    expect(blockedVoice.allowed).toBe(false);
    expect(blockedVoice.blockedBy).toBe('RADIO_LIVE');

    const blockedAi = mgr.acquireAiAudio(2100);
    expect(blockedAi.allowed).toBe(false);
    expect(blockedAi.blockedBy).toBe('RADIO_LIVE');

    // Transmitter active always occupies air and stops AI audio
    mgr.updateRadioState({
      isOn: false,
      role: 'transmitter',
      isSpeakingOrReceiving: false,
    });
    expect(mgr.acquireAiAudio(2200).allowed).toBe(true);
    mgr.updateRadioState({
      isOn: true,
      role: 'transmitter',
      isSpeakingOrReceiving: false,
    });
    expect(stopAi).toHaveBeenCalledWith('RADIO_LIVE');
    expect(mgr.acquireVoiceChat('record', 2250).allowed).toBe(false);
  });

  it('ducks live radio RX during SOS alert chime and pauses voice/AI audio without killing radio', () => {
    const mgr = new AudioPriorityCoordinator();
    const stopVoicePlay = vi.fn();
    const stopAi = vi.fn();
    const duckGain = vi.fn();

    mgr.registerVoiceChatHandlers({ onStopPlayback: stopVoicePlay });
    mgr.registerAiAudioHandler(stopAi);
    mgr.registerRadioDuckHandler(duckGain);

    mgr.updateRadioState({
      isOn: true,
      role: 'receiver',
      isSpeakingOrReceiving: true,
    });
    expect(duckGain).toHaveBeenLastCalledWith(1.0);

    mgr.triggerSosHold(1000, 5000);
    expect(mgr.getSnapshot(5200).activeHighestChannel).toBe('SOS_ALERT');
    expect(mgr.getSnapshot(5200).radioRxDuckGain).toBe(0.15);
    expect(duckGain).toHaveBeenLastCalledWith(0.15);

    // Lower channels blocked during SOS hold
    expect(mgr.canStart('VOICE_CHAT', 5500).blockedBy).toBe('SOS_ALERT');
    expect(mgr.canStart('AI_AUDIO', 5500).blockedBy).toBe('SOS_ALERT');
    // Radio RX/TX still higher than VOICE_CHAT and not disconnected; once SOS hold clears, gain restores
    mgr.clearSosHold();
    expect(mgr.computeRadioRxDuckGain(6500)).toBe(1.0);
    expect(duckGain).toHaveBeenLastCalledWith(1.0);
  });

  it('ducks idle radio receiver slightly while member is recording a voice note to prevent mic echo', () => {
    const mgr = new AudioPriorityCoordinator();
    mgr.updateRadioState({
      isOn: true,
      role: 'receiver',
      isSpeakingOrReceiving: false,
    });
    expect(mgr.acquireVoiceChat('record', 3000).allowed).toBe(true);
    expect(mgr.computeRadioRxDuckGain(3000)).toBe(0.08);
    mgr.releaseVoiceChat('record');
    expect(mgr.computeRadioRxDuckGain(3100)).toBe(1.0);
  });
});
