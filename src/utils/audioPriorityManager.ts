export type AudioChannelPriority =
  | 'SOS_ALERT'
  | 'RADIO_LIVE'
  | 'VOICE_CHAT'
  | 'AI_AUDIO';

export const AUDIO_PRIORITY_RANK: Record<AudioChannelPriority, number> = {
  AI_AUDIO: 1,
  VOICE_CHAT: 2,
  RADIO_LIVE: 3,
  SOS_ALERT: 4,
};

export type AudioInterruptReason = 'SOS_ALERT' | 'RADIO_LIVE' | 'VOICE_CHAT';

export interface AudioPrioritySnapshot {
  sosHoldActive: boolean;
  radioOn: boolean;
  radioRole: 'transmitter' | 'receiver';
  radioSpeakingOrReceiving: boolean;
  voiceChatPlaying: boolean;
  voiceChatRecording: boolean;
  aiAudioPlaying: boolean;
  activeHighestChannel: AudioChannelPriority | null;
  radioRxDuckGain: number;
}

export interface AudioAcquireResult {
  allowed: boolean;
  blockedBy: AudioChannelPriority | null;
  reasonMessage: string | null;
}

export class AudioPriorityCoordinator {
  private sosHoldUntilMs = 0;
  private sosReleaseTimer: ReturnType<typeof setTimeout> | null = null;

  private radioOn = false;
  private radioRole: 'transmitter' | 'receiver' = 'receiver';
  private radioSpeakingOrReceiving = false;

  private voiceChatPlaying = false;
  private voiceChatRecording = false;
  private aiAudioPlaying = false;

  private sharedAudioCtx: AudioContext | null = null;

  private stopVoicePlaybackCb: ((reason: AudioInterruptReason) => void) | null = null;
  private stopVoiceRecordCb: ((reason: AudioInterruptReason) => void) | null = null;
  private stopAiAudioCb: ((reason: AudioInterruptReason) => void) | null = null;
  private radioDuckGainCb: ((gain: number) => void) | null = null;
  private listeners = new Set<(snapshot: AudioPrioritySnapshot) => void>();

  private now(nowMs?: number): number {
    return typeof nowMs === 'number' ? nowMs : Date.now();
  }

  public isSosHoldActive(nowMs?: number): boolean {
    return this.sosHoldUntilMs > this.now(nowMs);
  }

  public isRadioOccupyingAir(nowMs?: number): boolean {
    void nowMs;
    if (!this.radioOn) return false;
    return this.radioRole === 'transmitter' || this.radioSpeakingOrReceiving;
  }

  public computeRadioRxDuckGain(nowMs?: number): number {
    if (this.isSosHoldActive(nowMs)) return 0.15;
    if (this.voiceChatRecording && this.radioOn && this.radioRole === 'receiver' && !this.radioSpeakingOrReceiving) {
      return 0.08;
    }
    return 1.0;
  }

  public getSnapshot(nowMs?: number): AudioPrioritySnapshot {
    const t = this.now(nowMs);
    const sosHoldActive = this.isSosHoldActive(t);
    const radioActive = this.isRadioOccupyingAir(t);
    const voiceActive = this.voiceChatPlaying || this.voiceChatRecording;

    let activeHighestChannel: AudioChannelPriority | null = null;
    if (sosHoldActive) activeHighestChannel = 'SOS_ALERT';
    else if (radioActive) activeHighestChannel = 'RADIO_LIVE';
    else if (voiceActive) activeHighestChannel = 'VOICE_CHAT';
    else if (this.aiAudioPlaying) activeHighestChannel = 'AI_AUDIO';

    return {
      sosHoldActive,
      radioOn: this.radioOn,
      radioRole: this.radioRole,
      radioSpeakingOrReceiving: this.radioSpeakingOrReceiving,
      voiceChatPlaying: this.voiceChatPlaying,
      voiceChatRecording: this.voiceChatRecording,
      aiAudioPlaying: this.aiAudioPlaying,
      activeHighestChannel,
      radioRxDuckGain: this.computeRadioRxDuckGain(t),
    };
  }

  public subscribe(listener: (snapshot: AudioPrioritySnapshot) => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  private notify(nowMs?: number): void {
    const snap = this.getSnapshot(nowMs);
    this.radioDuckGainCb?.(snap.radioRxDuckGain);
    for (const listener of this.listeners) {
      listener(snap);
    }
  }

  public registerVoiceChatHandlers(handlers: {
    onStopPlayback?: (reason: AudioInterruptReason) => void;
    onStopRecord?: (reason: AudioInterruptReason) => void;
  }): () => void {
    this.stopVoicePlaybackCb = handlers.onStopPlayback ?? null;
    this.stopVoiceRecordCb = handlers.onStopRecord ?? null;
    return () => {
      if (this.stopVoicePlaybackCb === handlers.onStopPlayback) {
        this.stopVoicePlaybackCb = null;
      }
      if (this.stopVoiceRecordCb === handlers.onStopRecord) {
        this.stopVoiceRecordCb = null;
      }
    };
  }

  public registerAiAudioHandler(onStop: (reason: AudioInterruptReason) => void): () => void {
    this.stopAiAudioCb = onStop;
    return () => {
      if (this.stopAiAudioCb === onStop) {
        this.stopAiAudioCb = null;
      }
    };
  }

  public registerRadioDuckHandler(onGainChange: (gain: number) => void): () => void {
    this.radioDuckGainCb = onGainChange;
    onGainChange(this.computeRadioRxDuckGain());
    return () => {
      if (this.radioDuckGainCb === onGainChange) {
        this.radioDuckGainCb = null;
      }
    };
  }

  public canStart(channel: AudioChannelPriority, nowMs?: number): AudioAcquireResult {
    const t = this.now(nowMs);
    const rank = AUDIO_PRIORITY_RANK[channel];

    if (rank < AUDIO_PRIORITY_RANK.SOS_ALERT && this.isSosHoldActive(t)) {
      return {
        allowed: false,
        blockedBy: 'SOS_ALERT',
        reasonMessage: 'Peringatan SOS Darurat sedang berbunyi — audio lain ditahan.',
      };
    }

    if (rank < AUDIO_PRIORITY_RANK.RADIO_LIVE && this.isRadioOccupyingAir(t)) {
      return {
        allowed: false,
        blockedBy: 'RADIO_LIVE',
        reasonMessage:
          this.radioRole === 'transmitter'
            ? 'Pemancar Radio Live sedang aktif — matikan pemancar sebelum memutar audio lain.'
            : 'Radio Live Mutawwif sedang berbicara — audio lain ditahan agar tidak bertumpuk.',
      };
    }

    if (
      rank < AUDIO_PRIORITY_RANK.VOICE_CHAT &&
      (this.voiceChatPlaying || this.voiceChatRecording)
    ) {
      return {
        allowed: false,
        blockedBy: 'VOICE_CHAT',
        reasonMessage: this.voiceChatRecording
          ? 'Sedang merekam pesan suara — audio AI ditahan sementara.'
          : 'Pesan suara sedang diputar — audio AI ditahan agar tidak bertumpuk.',
      };
    }

    return { allowed: true, blockedBy: null, reasonMessage: null };
  }

  private preemptLowerThan(channel: AudioInterruptReason): void {
    const rank = AUDIO_PRIORITY_RANK[channel];

    if (rank > AUDIO_PRIORITY_RANK.AI_AUDIO && this.aiAudioPlaying) {
      this.aiAudioPlaying = false;
      this.stopAiAudioCb?.(channel);
    }

    if (rank > AUDIO_PRIORITY_RANK.VOICE_CHAT) {
      if (this.voiceChatPlaying) {
        this.voiceChatPlaying = false;
        this.stopVoicePlaybackCb?.(channel);
      }
      if (channel === 'RADIO_LIVE' && this.voiceChatRecording) {
        this.voiceChatRecording = false;
        this.stopVoiceRecordCb?.(channel);
      }
    }
  }

  public triggerSosHold(durationMs = 1100, nowMs?: number): void {
    const t = this.now(nowMs);
    const nextUntil = t + Math.max(250, durationMs);
    if (nextUntil > this.sosHoldUntilMs) {
      this.sosHoldUntilMs = nextUntil;
    }
    this.preemptLowerThan('SOS_ALERT');
    this.notify(t);

    if (typeof nowMs !== 'number') {
      if (this.sosReleaseTimer) {
        clearTimeout(this.sosReleaseTimer);
      }
      this.sosReleaseTimer = setTimeout(() => {
        this.sosReleaseTimer = null;
        if (Date.now() >= this.sosHoldUntilMs) {
          this.sosHoldUntilMs = 0;
          this.notify();
        }
      }, Math.max(250, durationMs) + 40);
    }
  }

  public clearSosHold(): void {
    if (this.sosReleaseTimer) {
      clearTimeout(this.sosReleaseTimer);
      this.sosReleaseTimer = null;
    }
    this.sosHoldUntilMs = 0;
    this.notify();
  }

  public updateRadioState(state: {
    isOn: boolean;
    role: 'transmitter' | 'receiver';
    isSpeakingOrReceiving: boolean;
  }): void {
    const changed =
      this.radioOn !== state.isOn ||
      this.radioRole !== state.role ||
      this.radioSpeakingOrReceiving !== state.isSpeakingOrReceiving;

    this.radioOn = state.isOn;
    this.radioRole = state.role;
    this.radioSpeakingOrReceiving = state.isSpeakingOrReceiving;

    if (this.isRadioOccupyingAir()) {
      this.preemptLowerThan('RADIO_LIVE');
    }

    if (changed) {
      this.notify();
    }
  }

  public acquireVoiceChat(mode: 'play' | 'record', nowMs?: number): AudioAcquireResult {
    const check = this.canStart('VOICE_CHAT', nowMs);
    if (!check.allowed) return check;

    if (mode === 'play') {
      this.voiceChatPlaying = true;
    } else {
      this.voiceChatPlaying = false;
      this.voiceChatRecording = true;
    }
    this.preemptLowerThan('VOICE_CHAT');
    this.notify(nowMs);
    return check;
  }

  public releaseVoiceChat(mode?: 'play' | 'record'): void {
    let changed = false;
    if (!mode || mode === 'play') {
      if (this.voiceChatPlaying) {
        this.voiceChatPlaying = false;
        changed = true;
      }
    }
    if (!mode || mode === 'record') {
      if (this.voiceChatRecording) {
        this.voiceChatRecording = false;
        changed = true;
      }
    }
    if (changed) {
      this.notify();
    }
  }

  public acquireAiAudio(nowMs?: number): AudioAcquireResult {
    const check = this.canStart('AI_AUDIO', nowMs);
    if (!check.allowed) return check;

    this.aiAudioPlaying = true;
    this.notify();
    return check;
  }

  public releaseAiAudio(): void {
    if (this.aiAudioPlaying) {
      this.aiAudioPlaying = false;
      this.notify();
    }
  }

  private getSharedAudioContext(): AudioContext | null {
    if (typeof window === 'undefined') return null;
    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext?: typeof AudioContext })
        .webkitAudioContext;
    if (!AudioCtx) return null;
    if (!this.sharedAudioCtx || this.sharedAudioCtx.state === 'closed') {
      this.sharedAudioCtx = new AudioCtx();
    }
    if (this.sharedAudioCtx.state === 'suspended') {
      void this.sharedAudioCtx.resume().catch(() => {});
    }
    return this.sharedAudioCtx;
  }

  public playCoordinatedTone(params: {
    priority: 'SOS_ALERT' | 'BROADCAST' | 'CHAT';
    notes: Array<{
      offsetSec: number;
      freqHz: number;
      durationSec: number;
      wave?: OscillatorType;
      gain?: number;
    }>;
    holdMs?: number;
  }): boolean {
    const { priority, notes, holdMs = 950 } = params;

    if (priority === 'SOS_ALERT') {
      this.triggerSosHold(holdMs);
    } else if (priority === 'CHAT') {
      const check = this.canStart('AI_AUDIO');
      if (!check.allowed) return false;
    } else if (priority === 'BROADCAST') {
      if (this.isSosHoldActive()) return false;
    }

    const volumeScale =
      priority === 'BROADCAST' &&
      (this.isRadioOccupyingAir() || this.voiceChatPlaying || this.voiceChatRecording)
        ? 0.35
        : 1.0;

    try {
      const ctx = this.getSharedAudioContext();
      if (!ctx) return false;
      notes.forEach((n) => {
        const osc = ctx.createOscillator();
        const gainNode = ctx.createGain();
        osc.type = n.wave ?? 'triangle';
        const startAt = ctx.currentTime + Math.max(0, n.offsetSec);
        const endAt = startAt + Math.max(0.05, n.durationSec);
        const peakGain = Math.max(0.005, (n.gain ?? 0.1) * volumeScale);
        osc.frequency.setValueAtTime(n.freqHz, startAt);
        gainNode.gain.setValueAtTime(peakGain, startAt);
        gainNode.gain.exponentialRampToValueAtTime(0.001, endAt);
        osc.connect(gainNode);
        gainNode.connect(ctx.destination);
        osc.start(startAt);
        osc.stop(endAt);
      });
      return true;
    } catch {
      return false;
    }
  }
}

export const audioPriorityManager = new AudioPriorityCoordinator();

export function speakAiTextWithPriority(
  text: string,
  callbacks?: {
    onStart?: () => void;
    onEnd?: () => void;
    onBlocked?: (reason: string) => void;
  }
): { started: boolean; reasonMessage: string | null } {
  if (
    typeof window === 'undefined' ||
    !('speechSynthesis' in window) ||
    typeof SpeechSynthesisUtterance === 'undefined'
  ) {
    const msg = 'Browser ini tidak mendukung pemutaran suara AI (Speech Synthesis).';
    callbacks?.onBlocked?.(msg);
    return { started: false, reasonMessage: msg };
  }

  const cleanText = text.replace(/[*_`#>]/g, ' ').replace(/\s+/g, ' ').trim();
  if (!cleanText) {
    return { started: false, reasonMessage: null };
  }

  const acquire = audioPriorityManager.acquireAiAudio();
  if (!acquire.allowed) {
    const msg = acquire.reasonMessage || 'Audio prioritas lebih tinggi sedang aktif.';
    callbacks?.onBlocked?.(msg);
    return { started: false, reasonMessage: msg };
  }

  try {
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(cleanText.slice(0, 1200));
    utterance.lang = 'id-ID';
    utterance.rate = 1.0;

    let unregisterStop: (() => void) | null = null;
    const finish = () => {
      unregisterStop?.();
      unregisterStop = null;
      audioPriorityManager.releaseAiAudio();
      callbacks?.onEnd?.();
    };

    unregisterStop = audioPriorityManager.registerAiAudioHandler(() => {
      try {
        window.speechSynthesis.cancel();
      } catch {
        // ignore cancel errors
      }
      unregisterStop = null;
      callbacks?.onEnd?.();
    });

    utterance.onend = finish;
    utterance.onerror = finish;
    callbacks?.onStart?.();
    window.speechSynthesis.speak(utterance);
    return { started: true, reasonMessage: null };
  } catch {
    audioPriorityManager.releaseAiAudio();
    const msg = 'Gagal memutar suara asisten AI.';
    callbacks?.onBlocked?.(msg);
    return { started: false, reasonMessage: msg };
  }
}

export function stopAiSpeechWithPriority(): void {
  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    try {
      window.speechSynthesis.cancel();
    } catch {
      // ignore cancel errors
    }
  }
  audioPriorityManager.releaseAiAudio();
}
