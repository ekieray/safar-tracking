import { useCallback, useEffect, useRef, useState } from 'react';
import { audioPriorityManager } from '../utils/audioPriorityManager';

export type RadioRole = 'transmitter' | 'receiver';

export interface UseLiveRadioOptions {
  roomId: string | null;
  role: RadioRole;
  userName: string;
  clientId: string;
  serverUrl?: string | null;
}

export const RADIO_SERVER_URL_STORAGE_KEY = 'RADIO_SERVER_URL';

export function normalizeRadioServerUrl(raw?: string | null): string {
  if (typeof raw !== 'string') return '';
  const trimmed = raw.trim().replace(/\/+$/, '');
  if (!trimmed) return '';
  try {
    const parsed = new URL(trimmed);
    const protocol = parsed.protocol.toLowerCase();
    if (
      protocol !== 'https:' &&
      protocol !== 'http:' &&
      protocol !== 'wss:' &&
      protocol !== 'ws:'
    ) {
      return '';
    }
    const hostLower = parsed.hostname.toLowerCase();
    if (hostLower.startsWith('ais-dev-') || hostLower.startsWith('ais-pre-')) {
      return '';
    }
    return `${protocol}//${parsed.host}`;
  } catch {
    return '';
  }
}

export function getStoredRadioServerUrl(): string {
  if (typeof window === 'undefined') return '';
  try {
    const fromLocal = normalizeRadioServerUrl(
      window.localStorage.getItem(RADIO_SERVER_URL_STORAGE_KEY)
    );
    if (fromLocal) return fromLocal;
    const fromSession = normalizeRadioServerUrl(
      window.sessionStorage.getItem(RADIO_SERVER_URL_STORAGE_KEY)
    );
    if (fromSession) return fromSession;
  } catch {
    // Ignore storage access restrictions
  }
  return '';
}

export function resolveRadioWebSocketUrl(explicitBaseUrl?: string | null): string {
  const candidate =
    normalizeRadioServerUrl(explicitBaseUrl) || getStoredRadioServerUrl();
  if (candidate) {
    try {
      const parsed = new URL(candidate);
      const wsProto =
        parsed.protocol === 'https:' || parsed.protocol === 'wss:'
          ? 'wss:'
          : 'ws:';
      return `${wsProto}//${parsed.host}/ws/radio`;
    } catch {
      // Fall through to current origin
    }
  }
  if (typeof window !== 'undefined') {
    const wsProto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    return `${wsProto}//${window.location.host}/ws/radio`;
  }
  return '';
}

export class LiveRadioClient {
  static getStoredServerUrl(): string {
    return getStoredRadioServerUrl();
  }

  static resolveWebSocketUrl(explicitBaseUrl?: string | null): string {
    return resolveRadioWebSocketUrl(explicitBaseUrl);
  }

  static connect(explicitBaseUrl?: string | null): WebSocket {
    const wsUrl = resolveRadioWebSocketUrl(explicitBaseUrl);
    const ws = new WebSocket(wsUrl);
    ws.binaryType = 'arraybuffer';
    return ws;
  }
}

export interface LiveRadioHookState {
  isRadioOn: boolean;
  isConnected: boolean;
  isTransmitterSpeaking: boolean;
  isRemoteTransmitting: boolean;
  isRemoteSpeaking: boolean;
  remoteTransmitterName: string;
  listenerCount: number;
  isReceivingAudio: boolean;
  radioStatusMessage: string | null;
  toggleRadio: () => Promise<void>;
  turnOffRadio: () => void;
}

const TARGET_SAMPLE_RATE = 16000;
const CHUNK_SAMPLES = 800; // 50 ms @ 16 kHz = 800 bytes u-law (low latency, smooth jitter recovery)
const SPEECH_RMS_THRESHOLD = 0.016;
const SPEECH_HOLD_MS = 600;
const PING_INTERVAL_MS = 45_000;
const BASE_RECONNECT_MS = 2_500;
const MAX_RECONNECT_MS = 30_000;

const RX_RING_CAPACITY = 16000; // 1.0 s ring buffer @ 16 kHz
const RX_PREBUFFER_SAMPLES = 1920; // 120 ms jitter cushion before playback starts
const RX_MAX_BUFFER_SAMPLES = 5600; // 350 ms latency cap

const ULAW_BIAS = 0x84;
const ULAW_CLIP = 32635;

const ULAW_TO_FLOAT32 = (() => {
  const table = new Float32Array(256);
  for (let i = 0; i < 256; i++) {
    const u = ~i & 0xff;
    const sign = u & 0x80;
    const exponent = (u >> 4) & 0x07;
    const mantissa = u & 0x0f;
    let sample = ((mantissa << 3) + ULAW_BIAS) << exponent;
    sample -= ULAW_BIAS;
    const signed = sign !== 0 ? -sample : sample;
    table[i] = signed / 32768;
  }
  return table;
})();

function linearToUlawByte(sample: number): number {
  let s = sample | 0;
  const sign = (s >> 8) & 0x80;
  if (sign !== 0) s = -s;
  if (s > ULAW_CLIP) s = ULAW_CLIP;
  s += ULAW_BIAS;
  let exponent = 7;
  for (
    let expMask = 0x4000;
    (s & expMask) === 0 && exponent > 0;
    exponent--, expMask >>= 1
  ) {
    // Find highest bit
  }
  const mantissa = (s >> (exponent + 3)) & 0x0f;
  return ~(sign | (exponent << 4) | mantissa) & 0xff;
}

/**
 * Anti-aliased fractional boxcar decimation from arbitrary `inputRate` to 16 kHz,
 * carrying leftover tail samples across callbacks so zero samples are ever dropped.
 */
function resampleToTargetFloat(
  input: Float32Array,
  inputRate: number,
  carryTail: Float32Array,
  phaseOffset: number
): { samples: Float32Array; nextTail: Float32Array; nextPhase: number } {
  const combined =
    carryTail.length > 0 ? new Float32Array(carryTail.length + input.length) : input;
  if (carryTail.length > 0) {
    combined.set(carryTail, 0);
    combined.set(input, carryTail.length);
  }

  if (inputRate === TARGET_SAMPLE_RATE) {
    return {
      samples: combined === input ? input.slice() : combined,
      nextTail: new Float32Array(0),
      nextPhase: 0,
    };
  }

  const ratio = inputRate / TARGET_SAMPLE_RATE;
  const usable = combined.length - phaseOffset;
  const outLength = usable > 0 ? Math.floor(usable / ratio) : 0;
  if (outLength <= 0) {
    return {
      samples: new Float32Array(0),
      nextTail: combined === input ? input.slice() : combined,
      nextPhase: phaseOffset,
    };
  }

  const out = new Float32Array(outLength);
  for (let i = 0; i < outLength; i++) {
    const start = phaseOffset + i * ratio;
    const end = phaseOffset + (i + 1) * ratio;
    const iStart = Math.floor(start);
    const iEnd = Math.min(combined.length - 1, Math.floor(end));

    let sum = 0;
    let weightSum = 0;
    for (let j = iStart; j <= iEnd; j++) {
      const segStart = Math.max(start, j);
      const segEnd = Math.min(end, j + 1);
      const w = segEnd - segStart;
      if (w > 0) {
        sum += combined[j] * w;
        weightSum += w;
      }
    }
    out[i] = weightSum > 0 ? sum / weightSum : combined[iStart];
  }

  const totalEnd = phaseOffset + outLength * ratio;
  const consumed = Math.floor(totalEnd);
  const nextPhase = totalEnd - consumed;
  const remainingCount = combined.length - consumed;
  const nextTail =
    remainingCount > 0 ? combined.slice(consumed) : new Float32Array(0);
  return { samples: out, nextTail, nextPhase };
}

export function useLiveRadio({
  roomId,
  role,
  userName,
  clientId,
  serverUrl,
}: UseLiveRadioOptions): LiveRadioHookState {
  const [isRadioOn, setIsRadioOn] = useState(false);
  const [isConnected, setIsConnected] = useState(false);
  const [isTransmitterSpeaking, setIsTransmitterSpeaking] = useState(false);
  const [isRemoteTransmitting, setIsRemoteTransmitting] = useState(false);
  const [isRemoteSpeaking, setIsRemoteSpeaking] = useState(false);
  const [remoteTransmitterName, setRemoteTransmitterName] = useState('');
  const [listenerCount, setListenerCount] = useState(0);
  const [isReceivingAudio, setIsReceivingAudio] = useState(false);
  const [radioStatusMessage, setRadioStatusMessage] = useState<string | null>(null);
  const [storedServerUrl, setStoredServerUrl] = useState<string>(() =>
    getStoredRadioServerUrl()
  );

  const wsRef = useRef<WebSocket | null>(null);
  const reconnectTimerRef = useRef<number | null>(null);
  const reconnectAttemptRef = useRef<number>(0);
  const pingTimerRef = useRef<number | null>(null);
  const audioActivityTimerRef = useRef<number | null>(null);
  const txSpeakingTimerRef = useRef<number | null>(null);

  const isRadioOnRef = useRef(false);
  const txSpeakingRef = useRef(false);
  const roleRef = useRef<RadioRole>(role);
  const roomIdRef = useRef<string | null>(roomId);
  const userNameRef = useRef(userName);
  const clientIdRef = useRef(clientId);

  // Transmitter audio capture & DSP refs (never persisted)
  const txStreamRef = useRef<MediaStream | null>(null);
  const txAudioCtxRef = useRef<AudioContext | null>(null);
  const txNodesRef = useRef<AudioNode[]>([]);
  const txProcessorRef = useRef<ScriptProcessorNode | null>(null);
  const txSampleBufferRef = useRef<number[]>([]);
  const txTailRef = useRef<Float32Array>(new Float32Array(0));
  const txPhaseRef = useRef<number>(0);
  const txDcPrevXRef = useRef<number>(0);
  const txDcPrevYRef = useRef<number>(0);
  const txFadeInRemainingRef = useRef<number>(0);

  // Receiver jitter ring-buffer & native-rate playback refs
  const rxAudioCtxRef = useRef<AudioContext | null>(null);
  const rxMasterGainRef = useRef<GainNode | null>(null);
  const rxNodesRef = useRef<AudioNode[]>([]);
  const rxProcessorRef = useRef<ScriptProcessorNode | null>(null);
  const rxRingRef = useRef<Float32Array>(new Float32Array(RX_RING_CAPACITY));
  const rxWritePosRef = useRef<number>(0);
  const rxReadPosRef = useRef<number>(0);
  const rxBufferedCountRef = useRef<number>(0);
  const rxBufferingRef = useRef<boolean>(true);
  const rxFadeInSamplesRef = useRef<number>(0);
  const rxLastOutputRef = useRef<number>(0);

  roleRef.current = role;
  roomIdRef.current = roomId;
  userNameRef.current = userName;
  clientIdRef.current = clientId;

  const stopTransmitterAudio = useCallback(() => {
    txSampleBufferRef.current = [];
    txTailRef.current = new Float32Array(0);
    txPhaseRef.current = 0;
    txDcPrevXRef.current = 0;
    txDcPrevYRef.current = 0;
    txFadeInRemainingRef.current = 0;
    if (txSpeakingTimerRef.current) {
      window.clearTimeout(txSpeakingTimerRef.current);
      txSpeakingTimerRef.current = null;
    }
    if (txSpeakingRef.current) {
      txSpeakingRef.current = false;
      setIsTransmitterSpeaking(false);
      const ws = wsRef.current;
      if (ws && ws.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify({ type: 'radio:speaking', speaking: false }));
      }
    }
    if (txProcessorRef.current) {
      try {
        txProcessorRef.current.disconnect();
        txProcessorRef.current.onaudioprocess = null;
      } catch {
        // Ignore cleanup errors
      }
      txProcessorRef.current = null;
    }
    for (const node of txNodesRef.current) {
      try {
        node.disconnect();
      } catch {
        // Ignore cleanup errors
      }
    }
    txNodesRef.current = [];
    if (txStreamRef.current) {
      txStreamRef.current.getTracks().forEach((track) => {
        try {
          track.stop();
        } catch {
          // Ignore stop errors
        }
      });
      txStreamRef.current = null;
    }
    if (txAudioCtxRef.current) {
      try {
        void txAudioCtxRef.current.close();
      } catch {
        // Ignore close errors
      }
      txAudioCtxRef.current = null;
    }
  }, []);

  const stopReceiverAudio = useCallback(() => {
    rxWritePosRef.current = 0;
    rxReadPosRef.current = 0;
    rxBufferedCountRef.current = 0;
    rxBufferingRef.current = true;
    rxFadeInSamplesRef.current = 0;
    rxLastOutputRef.current = 0;
    setIsReceivingAudio(false);
    if (audioActivityTimerRef.current) {
      window.clearTimeout(audioActivityTimerRef.current);
      audioActivityTimerRef.current = null;
    }
    if (rxProcessorRef.current) {
      try {
        rxProcessorRef.current.disconnect();
        rxProcessorRef.current.onaudioprocess = null;
      } catch {
        // Ignore cleanup errors
      }
      rxProcessorRef.current = null;
    }
    for (const node of rxNodesRef.current) {
      try {
        node.disconnect();
      } catch {
        // Ignore cleanup errors
      }
    }
    rxNodesRef.current = [];
    rxMasterGainRef.current = null;
    if (rxAudioCtxRef.current) {
      try {
        void rxAudioCtxRef.current.close();
      } catch {
        // Ignore close errors
      }
      rxAudioCtxRef.current = null;
    }
  }, []);

  const sendJoinFrame = useCallback((ws: WebSocket | null) => {
    const activeRoomId = roomIdRef.current?.trim();
    if (!ws || ws.readyState !== WebSocket.OPEN || !activeRoomId) return;
    ws.send(
      JSON.stringify({
        type: 'radio:join',
        roomId: activeRoomId,
        clientId: clientIdRef.current,
        userName: userNameRef.current,
        role: roleRef.current,
        enabled: isRadioOnRef.current,
        codec: 'ulaw16',
      })
    );
  }, []);

  const playIncomingAudioFrame = useCallback((buffer: ArrayBuffer) => {
    if (!isRadioOnRef.current || roleRef.current !== 'receiver') return;
    const ctx = rxAudioCtxRef.current;
    if (!ctx) return;
    if (ctx.state === 'suspended') {
      void ctx.resume();
    }

    const u8 = new Uint8Array(buffer);
    if (u8.length === 0) return;

    const ring = rxRingRef.current;
    let writePos = rxWritePosRef.current;
    let sumSq = 0;

    for (let i = 0; i < u8.length; i++) {
      const val = ULAW_TO_FLOAT32[u8[i]];
      ring[writePos] = val;
      writePos = (writePos + 1) % RX_RING_CAPACITY;
      sumSq += val * val;
    }
    rxWritePosRef.current = writePos;

    let buffered = rxBufferedCountRef.current + u8.length;
    if (buffered > RX_MAX_BUFFER_SAMPLES) {
      // Trim excess latency cleanly instead of accumulating delay
      const drop = buffered - RX_PREBUFFER_SAMPLES;
      rxReadPosRef.current =
        (rxReadPosRef.current + drop) % RX_RING_CAPACITY;
      buffered = RX_PREBUFFER_SAMPLES;
    }
    rxBufferedCountRef.current = buffered;

    if (rxBufferingRef.current && buffered >= RX_PREBUFFER_SAMPLES) {
      rxBufferingRef.current = false;
      rxFadeInSamplesRef.current = Math.max(1, Math.round(ctx.sampleRate * 0.006));
    }

    const rms = Math.sqrt(sumSq / u8.length);
    if (rms >= SPEECH_RMS_THRESHOLD) {
      setIsReceivingAudio(true);
      if (audioActivityTimerRef.current) {
        window.clearTimeout(audioActivityTimerRef.current);
      }
      audioActivityTimerRef.current = window.setTimeout(() => {
        setIsReceivingAudio(false);
      }, SPEECH_HOLD_MS);
    }
  }, []);

  const turnOffRadio = useCallback(() => {
    isRadioOnRef.current = false;
    setIsRadioOn(false);
    setRadioStatusMessage(null);
    stopTransmitterAudio();
    stopReceiverAudio();
    const ws = wsRef.current;
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: 'radio:toggle', enabled: false }));
    }
  }, [stopReceiverAudio, stopTransmitterAudio]);

  // Turn off automatically if user switches role or room
  useEffect(() => {
    turnOffRadio();
    setIsRemoteTransmitting(false);
    setIsRemoteSpeaking(false);
    setRemoteTransmitterName('');
    setListenerCount(0);
  }, [roomId, role, turnOffRadio]);

  // Sync RADIO_SERVER_URL updates from localStorage / sessionStorage or App.tsx event
  useEffect(() => {
    if (typeof window === 'undefined') return;
    const refreshStored = () => {
      setStoredServerUrl(getStoredRadioServerUrl());
    };
    const handleStorage = (e: StorageEvent) => {
      if (!e.key || e.key === RADIO_SERVER_URL_STORAGE_KEY) {
        refreshStored();
      }
    };
    window.addEventListener('storage', handleStorage);
    window.addEventListener('radio-server-url-updated', refreshStored);
    return () => {
      window.removeEventListener('storage', handleStorage);
      window.removeEventListener('radio-server-url-updated', refreshStored);
    };
  }, []);

  const resolvedWsUrl = resolveRadioWebSocketUrl(serverUrl || storedServerUrl);

  // Maintain lightweight WebSocket connection while inside an active room
  useEffect(() => {
    if (typeof window === 'undefined') return;
    const cleanRoomId = roomId?.trim();
    if (!cleanRoomId || !resolvedWsUrl) {
      if (wsRef.current) {
        wsRef.current.close();
        wsRef.current = null;
      }
      setIsConnected(false);
      return;
    }

    let disposed = false;

    const connect = () => {
      if (disposed) return;
      const ws = LiveRadioClient.connect(serverUrl || storedServerUrl);
      wsRef.current = ws;

      ws.onopen = () => {
        if (disposed) {
          ws.close();
          return;
        }
        reconnectAttemptRef.current = 0;
        setIsConnected(true);
        sendJoinFrame(ws);
        if (pingTimerRef.current) window.clearInterval(pingTimerRef.current);
        pingTimerRef.current = window.setInterval(() => {
          if (ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ type: 'radio:ping' }));
          }
        }, PING_INTERVAL_MS);
      };

      ws.onmessage = (event) => {
        if (disposed) return;
        if (event.data instanceof ArrayBuffer) {
          playIncomingAudioFrame(event.data);
          return;
        }
        if (typeof event.data === 'string') {
          try {
            const msg = JSON.parse(event.data) as {
              type?: string;
              isTransmitting?: boolean;
              isTransmitterSpeaking?: boolean;
              transmitterName?: string;
              listenerCount?: number;
              error?: string;
            };
            if (msg.type === 'radio:state') {
              setIsRemoteTransmitting(Boolean(msg.isTransmitting));
              setIsRemoteSpeaking(Boolean(msg.isTransmitterSpeaking));
              setRemoteTransmitterName(msg.transmitterName || '');
              setListenerCount(
                typeof msg.listenerCount === 'number' ? msg.listenerCount : 0
              );
            } else if (msg.type === 'radio:error' && msg.error) {
              setRadioStatusMessage(msg.error);
            }
          } catch {
            // Ignore malformed JSON frames
          }
        }
      };

      ws.onclose = () => {
        if (wsRef.current === ws) {
          wsRef.current = null;
        }
        setIsConnected(false);
        if (pingTimerRef.current) {
          window.clearInterval(pingTimerRef.current);
          pingTimerRef.current = null;
        }
        if (!disposed) {
          const attempt = reconnectAttemptRef.current;
          const delay = Math.min(
            MAX_RECONNECT_MS,
            BASE_RECONNECT_MS * Math.pow(2, attempt)
          );
          reconnectAttemptRef.current = Math.min(attempt + 1, 5);
          reconnectTimerRef.current = window.setTimeout(connect, delay);
        }
      };

      ws.onerror = () => {
        setIsConnected(false);
      };
    };

    reconnectAttemptRef.current = 0;
    connect();

    return () => {
      disposed = true;
      reconnectAttemptRef.current = 0;
      if (reconnectTimerRef.current) {
        window.clearTimeout(reconnectTimerRef.current);
        reconnectTimerRef.current = null;
      }
      if (pingTimerRef.current) {
        window.clearInterval(pingTimerRef.current);
        pingTimerRef.current = null;
      }
      if (wsRef.current) {
        try {
          wsRef.current.close();
        } catch {
          // Ignore close errors
        }
        wsRef.current = null;
      }
      stopTransmitterAudio();
      stopReceiverAudio();
    };
  }, [playIncomingAudioFrame, resolvedWsUrl, roomId, sendJoinFrame, serverUrl, stopReceiverAudio, stopTransmitterAudio, storedServerUrl]);

  // Re-sync display name / role if updated while connected
  useEffect(() => {
    sendJoinFrame(wsRef.current);
  }, [role, userName, sendJoinFrame]);

  const startTransmitterAudio = useCallback(async () => {
    if (
      typeof navigator === 'undefined' ||
      !navigator.mediaDevices?.getUserMedia
    ) {
      throw new Error('Browser tidak mendukung akses mikrofon live.');
    }
    // Disable browser autoGainControl so silence/pauses do not amplify room hiss into static
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: false,
        channelCount: 1,
      },
    });
    txStreamRef.current = stream;

    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext })
        .webkitAudioContext;
    const ctx = new AudioCtx();
    if (ctx.state === 'suspended') {
      await ctx.resume();
    }
    txAudioCtxRef.current = ctx;

    const source = ctx.createMediaStreamSource(stream);
    // Speech bandpass & anti-aliasing conditioning prior to 16 kHz decimation
    const highpass = ctx.createBiquadFilter();
    highpass.type = 'highpass';
    highpass.frequency.value = 140;
    highpass.Q.value = 0.707;

    const lowpass = ctx.createBiquadFilter();
    lowpass.type = 'lowpass';
    lowpass.frequency.value = 6600;
    lowpass.Q.value = 0.707;

    const compressor = ctx.createDynamicsCompressor();
    compressor.threshold.value = -24;
    compressor.knee.value = 18;
    compressor.ratio.value = 4;
    compressor.attack.value = 0.004;
    compressor.release.value = 0.14;

    const makeupGain = ctx.createGain();
    makeupGain.gain.value = 1.45;

    const processor = ctx.createScriptProcessor(1024, 1, 1);
    txProcessorRef.current = processor;

    processor.onaudioprocess = (e) => {
      if (!isRadioOnRef.current || roleRef.current !== 'transmitter') return;
      const ws = wsRef.current;
      if (!ws || ws.readyState !== WebSocket.OPEN) return;

      const input = e.inputBuffer.getChannelData(0);
      const { samples: resampled, nextTail, nextPhase } = resampleToTargetFloat(
        input,
        ctx.sampleRate,
        txTailRef.current,
        txPhaseRef.current
      );
      txTailRef.current = nextTail;
      txPhaseRef.current = nextPhase;
      if (resampled.length === 0) return;

      // Apply 1st-order DC blocker & calculate clean post-filter speech RMS
      let prevX = txDcPrevXRef.current;
      let prevY = txDcPrevYRef.current;
      let sumSq = 0;
      for (let i = 0; i < resampled.length; i++) {
        const x = resampled[i];
        const y = x - prevX + 0.992 * prevY;
        prevX = x;
        prevY = y;
        const clamped = Math.max(-0.98, Math.min(0.98, y));
        resampled[i] = clamped;
        sumSq += clamped * clamped;
      }
      txDcPrevXRef.current = prevX;
      txDcPrevYRef.current = prevY;

      const rms = Math.sqrt(sumSq / resampled.length);
      if (rms >= SPEECH_RMS_THRESHOLD) {
        if (txSpeakingTimerRef.current) {
          window.clearTimeout(txSpeakingTimerRef.current);
          txSpeakingTimerRef.current = null;
        }
        if (!txSpeakingRef.current) {
          txSpeakingRef.current = true;
          txFadeInRemainingRef.current = 128; // 8 ms fade-in at 16 kHz
          setIsTransmitterSpeaking(true);
          if (ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ type: 'radio:speaking', speaking: true }));
          }
        }
      } else if (txSpeakingRef.current && !txSpeakingTimerRef.current) {
        txSpeakingTimerRef.current = window.setTimeout(() => {
          txSpeakingTimerRef.current = null;
          txSampleBufferRef.current = [];
          if (txSpeakingRef.current) {
            txSpeakingRef.current = false;
            setIsTransmitterSpeaking(false);
            const activeWs = wsRef.current;
            if (activeWs && activeWs.readyState === WebSocket.OPEN) {
              activeWs.send(JSON.stringify({ type: 'radio:speaking', speaking: false }));
            }
          }
        }, SPEECH_HOLD_MS);
      }

      // DTX silence suppression: transmit zero audio bytes during silence
      if (!txSpeakingRef.current) {
        txSampleBufferRef.current = [];
        return;
      }

      const buf = txSampleBufferRef.current;
      for (let i = 0; i < resampled.length; i++) {
        let s = resampled[i];
        if (txFadeInRemainingRef.current > 0) {
          const factor = (128 - txFadeInRemainingRef.current + 1) / 128;
          s *= factor;
          txFadeInRemainingRef.current -= 1;
        }
        const intSample = s < 0 ? Math.round(s * 0x8000) : Math.round(s * 0x7fff);
        buf.push(intSample);
      }
      while (buf.length >= CHUNK_SAMPLES) {
        const chunkSamples = buf.splice(0, CHUNK_SAMPLES);
        const ulawChunk = new Uint8Array(CHUNK_SAMPLES);
        for (let i = 0; i < CHUNK_SAMPLES; i++) {
          ulawChunk[i] = linearToUlawByte(chunkSamples[i]);
        }
        if (ws.readyState === WebSocket.OPEN) {
          ws.send(ulawChunk.buffer);
        }
      }
    };

    // Route through zero-gain sink so ScriptProcessor executes without local mic echo
    const silentGain = ctx.createGain();
    silentGain.gain.value = 0;
    source.connect(highpass);
    highpass.connect(lowpass);
    lowpass.connect(compressor);
    compressor.connect(makeupGain);
    makeupGain.connect(processor);
    processor.connect(silentGain);
    silentGain.connect(ctx.destination);
    txNodesRef.current = [source, highpass, lowpass, compressor, makeupGain, silentGain];
  }, []);

  const startReceiverAudio = useCallback(async () => {
    stopReceiverAudio();
    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext })
        .webkitAudioContext;
    // Use device native sample rate to avoid OS mixer resampling crackles
    const ctx = new AudioCtx();
    if (ctx.state === 'suspended') {
      await ctx.resume();
    }
    rxAudioCtxRef.current = ctx;

    const processor = ctx.createScriptProcessor(1024, 1, 1);
    rxProcessorRef.current = processor;

    const rxHighpass = ctx.createBiquadFilter();
    rxHighpass.type = 'highpass';
    rxHighpass.frequency.value = 120;
    rxHighpass.Q.value = 0.707;

    const rxLowpass = ctx.createBiquadFilter();
    rxLowpass.type = 'lowpass';
    rxLowpass.frequency.value = 6600;
    rxLowpass.Q.value = 0.707;

    const fadeTotal = Math.max(1, Math.round(ctx.sampleRate * 0.006));
    const step = TARGET_SAMPLE_RATE / ctx.sampleRate;

    processor.onaudioprocess = (e) => {
      const output = e.outputBuffer.getChannelData(0);
      const ring = rxRingRef.current;

      for (let i = 0; i < output.length; i++) {
        if (rxBufferingRef.current) {
          // Smooth exponential decay to 0 on underrun so there is no click
          const decayed = rxLastOutputRef.current * 0.94;
          rxLastOutputRef.current = Math.abs(decayed) < 1e-5 ? 0 : decayed;
          output[i] = rxLastOutputRef.current;
          continue;
        }

        if (rxBufferedCountRef.current < 2) {
          rxBufferingRef.current = true;
          const decayed = rxLastOutputRef.current * 0.94;
          rxLastOutputRef.current = Math.abs(decayed) < 1e-5 ? 0 : decayed;
          output[i] = rxLastOutputRef.current;
          continue;
        }

        const readPos = rxReadPosRef.current;
        const idx0 = Math.floor(readPos) % RX_RING_CAPACITY;
        const idx1 = (idx0 + 1) % RX_RING_CAPACITY;
        const frac = readPos - Math.floor(readPos);
        let sample = ring[idx0] + (ring[idx1] - ring[idx0]) * frac;

        if (rxFadeInSamplesRef.current > 0) {
          const factor = (fadeTotal - rxFadeInSamplesRef.current + 1) / fadeTotal;
          sample *= factor;
          rxFadeInSamplesRef.current -= 1;
        }

        const nextReadPos = readPos + step;
        const integerAdvance = Math.floor(nextReadPos) - Math.floor(readPos);
        rxReadPosRef.current =
          nextReadPos >= RX_RING_CAPACITY
            ? nextReadPos - RX_RING_CAPACITY
            : nextReadPos;
        rxBufferedCountRef.current = Math.max(
          0,
          rxBufferedCountRef.current - integerAdvance
        );

        rxLastOutputRef.current = sample;
        output[i] = sample;
      }
    };

    const masterGain = ctx.createGain();
    masterGain.gain.value = audioPriorityManager.computeRadioRxDuckGain();
    rxMasterGainRef.current = masterGain;

    processor.connect(rxHighpass);
    rxHighpass.connect(rxLowpass);
    rxLowpass.connect(masterGain);
    masterGain.connect(ctx.destination);
    rxNodesRef.current = [rxHighpass, rxLowpass, masterGain];
  }, [stopReceiverAudio]);

  useEffect(() => {
    return audioPriorityManager.registerRadioDuckHandler((gain) => {
      const ctx = rxAudioCtxRef.current;
      const gainNode = rxMasterGainRef.current;
      if (!ctx || !gainNode) return;
      try {
        gainNode.gain.setTargetAtTime(gain, ctx.currentTime, 0.025);
      } catch {
        gainNode.gain.value = gain;
      }
    });
  }, []);

  useEffect(() => {
    audioPriorityManager.updateRadioState({
      isOn: isRadioOn,
      role,
      isSpeakingOrReceiving:
        role === 'transmitter'
          ? isTransmitterSpeaking
          : isReceivingAudio || isRemoteSpeaking,
    });
  }, [isRadioOn, role, isTransmitterSpeaking, isReceivingAudio, isRemoteSpeaking]);

  useEffect(() => {
    return () => {
      audioPriorityManager.updateRadioState({
        isOn: false,
        role: 'receiver',
        isSpeakingOrReceiving: false,
      });
    };
  }, []);

  const toggleRadio = useCallback(async () => {
    if (!roomIdRef.current) return;

    if (isRadioOnRef.current) {
      turnOffRadio();
      return;
    }

    setRadioStatusMessage(null);

    if (roleRef.current === 'transmitter') {
      try {
        isRadioOnRef.current = true;
        await startTransmitterAudio();
        setIsRadioOn(true);
        const ws = wsRef.current;
        if (ws && ws.readyState === WebSocket.OPEN) {
          ws.send(JSON.stringify({ type: 'radio:toggle', enabled: true }));
        }
      } catch (err) {
        isRadioOnRef.current = false;
        setIsRadioOn(false);
        stopTransmitterAudio();
        setRadioStatusMessage(
          err instanceof Error &&
            (err.name === 'NotAllowedError' || err.name === 'PermissionDeniedError')
            ? 'Izin mikrofon ditolak. Izinkan mikrofon agar suara pemancar Ketua Rombongan dapat dipancarkan.'
            : err instanceof Error
              ? err.message
              : 'Gagal mengaktifkan pemancar radio.'
        );
      }
    } else {
      try {
        await startReceiverAudio();
        isRadioOnRef.current = true;
        setIsRadioOn(true);
        const ws = wsRef.current;
        if (ws && ws.readyState === WebSocket.OPEN) {
          ws.send(JSON.stringify({ type: 'radio:toggle', enabled: true }));
        }
      } catch {
        isRadioOnRef.current = false;
        setIsRadioOn(false);
        stopReceiverAudio();
        setRadioStatusMessage('Gagal mengaktifkan speaker penerima radio.');
      }
    }
  }, [startReceiverAudio, startTransmitterAudio, stopReceiverAudio, stopTransmitterAudio, turnOffRadio]);

  return {
    isRadioOn,
    isConnected,
    isTransmitterSpeaking,
    isRemoteTransmitting,
    isRemoteSpeaking,
    remoteTransmitterName,
    listenerCount,
    isReceivingAudio,
    radioStatusMessage,
    toggleRadio,
    turnOffRadio,
  };
}
