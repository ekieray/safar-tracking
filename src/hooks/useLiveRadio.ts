import { useCallback, useEffect, useRef, useState } from 'react';
import { audioPriorityManager } from '../utils/audioPriorityManager';
import {
  RADIO_BASE_RECONNECT_MS,
  RADIO_CHANNELS,
  RADIO_FLAG_BURST_START,
  RADIO_MAX_BUFFER_MS,
  RADIO_MAX_FRAME_AGE_MS,
  RADIO_MAX_RECONNECT_MS,
  RADIO_OPUS_BITRATE_BPS,
  RADIO_OPUS_FRAME_SAMPLES,
  RADIO_PING_INTERVAL_MS,
  RADIO_PONG_TIMEOUT_MS,
  RADIO_PREBUFFER_MS,
  RADIO_SAMPLE_RATE,
  RADIO_ULAW_CHUNK_SAMPLES,
  RadioCodec,
  StaleFrameDetector,
  buildOpusHeadBytes,
  decodeRadioAudioFrame,
  encodeRadioAudioFrame,
} from '../utils/radioProtocol';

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
  activeCodec?: RadioCodec;
  toggleRadio: () => Promise<void>;
  turnOffRadio: () => void;
}

// Minimal WebCodecs interfaces for portable TypeScript compilation
interface WcEncodedAudioChunk {
  byteLength: number;
  copyTo(destination: BufferSource): void;
}

interface WcAudioData {
  numberOfFrames: number;
  copyTo(destination: BufferSource, options: { planeIndex: number; format?: string }): void;
  close(): void;
}

interface WcAudioEncoder {
  state: string;
  configure(config: Record<string, unknown>): void;
  encode(data: WcAudioData): void;
  flush(): Promise<void>;
  close(): void;
}

interface WcAudioDecoder {
  state: string;
  configure(config: Record<string, unknown>): void;
  decode(chunk: WcEncodedAudioChunk): void;
  close(): void;
}

interface WcConstructors {
  AudioEncoder?: {
    new (init: {
      output: (chunk: WcEncodedAudioChunk) => void;
      error: (err: unknown) => void;
    }): WcAudioEncoder;
    isConfigSupported(config: Record<string, unknown>): Promise<{ supported?: boolean }>;
  };
  AudioDecoder?: {
    new (init: {
      output: (data: WcAudioData) => void;
      error: (err: unknown) => void;
    }): WcAudioDecoder;
    isConfigSupported(config: Record<string, unknown>): Promise<{ supported?: boolean }>;
  };
  AudioData?: new (init: {
    format: string;
    sampleRate: number;
    numberOfFrames: number;
    numberOfChannels: number;
    timestamp: number;
    data: Float32Array;
  }) => WcAudioData;
  EncodedAudioChunk?: new (init: {
    type: 'key' | 'delta';
    timestamp: number;
    duration?: number;
    data: Uint8Array;
  }) => WcEncodedAudioChunk;
}

function getWebCodecs(): WcConstructors {
  if (typeof globalThis === 'undefined') return {};
  return globalThis as unknown as WcConstructors;
}

async function probeOpusSupport(): Promise<{ canEncode: boolean; canDecode: boolean }> {
  const wc = getWebCodecs();
  let canEncode = false;
  let canDecode = false;
  if (wc.AudioEncoder?.isConfigSupported && wc.AudioData) {
    try {
      const res = await wc.AudioEncoder.isConfigSupported({
        codec: 'opus',
        sampleRate: RADIO_SAMPLE_RATE,
        numberOfChannels: RADIO_CHANNELS,
        bitrate: RADIO_OPUS_BITRATE_BPS,
        opus: {
          frameDuration: 20_000, // 20 ms
          application: 'voip',
        },
      });
      canEncode = Boolean(res.supported);
    } catch {
      try {
        const res = await wc.AudioEncoder.isConfigSupported({
          codec: 'opus',
          sampleRate: RADIO_SAMPLE_RATE,
          numberOfChannels: RADIO_CHANNELS,
          bitrate: RADIO_OPUS_BITRATE_BPS,
        });
        canEncode = Boolean(res.supported);
      } catch {
        canEncode = false;
      }
    }
  }
  if (wc.AudioDecoder?.isConfigSupported && wc.EncodedAudioChunk) {
    const opusHead = buildOpusHeadBytes(RADIO_SAMPLE_RATE, RADIO_CHANNELS);
    try {
      const res = await wc.AudioDecoder.isConfigSupported({
        codec: 'opus',
        sampleRate: RADIO_SAMPLE_RATE,
        numberOfChannels: RADIO_CHANNELS,
        description: opusHead,
      });
      canDecode = Boolean(res.supported);
    } catch {
      try {
        const res = await wc.AudioDecoder.isConfigSupported({
          codec: 'opus',
          sampleRate: RADIO_SAMPLE_RATE,
          numberOfChannels: RADIO_CHANNELS,
        });
        canDecode = Boolean(res.supported);
      } catch {
        canDecode = false;
      }
    }
  }
  return { canEncode, canDecode };
}

const TARGET_SAMPLE_RATE = RADIO_SAMPLE_RATE;
const SPEECH_RMS_THRESHOLD = 0.016;
const SPEECH_HOLD_MS = 600;

const RX_RING_CAPACITY = TARGET_SAMPLE_RATE; // 1.0 s ring buffer @ 16 kHz
const RX_PREBUFFER_SAMPLES = Math.round((TARGET_SAMPLE_RATE * RADIO_PREBUFFER_MS) / 1000); // 120 ms
const RX_MAX_BUFFER_SAMPLES = Math.round((TARGET_SAMPLE_RATE * RADIO_MAX_BUFFER_MS) / 1000); // 700 ms hard cap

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
  const [activeCodec, setActiveCodec] = useState<RadioCodec>('ulaw16');
  const [storedServerUrl, setStoredServerUrl] = useState<string>(() =>
    getStoredRadioServerUrl()
  );

  const wsRef = useRef<WebSocket | null>(null);
  const reconnectTimerRef = useRef<number | null>(null);
  const reconnectAttemptRef = useRef<number>(0);
  const pingTimerRef = useRef<number | null>(null);
  const pongTimeoutRef = useRef<number | null>(null);
  const audioActivityTimerRef = useRef<number | null>(null);
  const txSpeakingTimerRef = useRef<number | null>(null);

  const isRadioOnRef = useRef(false);
  const txSpeakingRef = useRef(false);
  const roleRef = useRef<RadioRole>(role);
  const roomIdRef = useRef<string | null>(roomId);
  const userNameRef = useRef(userName);
  const clientIdRef = useRef(clientId);

  // Codec negotiation & Opus WebCodecs state
  const opusSupportRef = useRef<{ canEncode: boolean; canDecode: boolean }>({
    canEncode: false,
    canDecode: false,
  });
  const recommendedCodecRef = useRef<RadioCodec>('opus16');
  const txActiveCodecRef = useRef<RadioCodec>('ulaw16');
  const txSeqRef = useRef<number>(0);
  const txNeedsBurstFlagRef = useRef<boolean>(true);
  const txOpusEncoderRef = useRef<WcAudioEncoder | null>(null);
  const txOpusTimestampUsRef = useRef<number>(0);
  const txFloatBufferRef = useRef<number[]>([]);
  const rxOpusDecoderRef = useRef<WcAudioDecoder | null>(null);
  const rxOpusTimestampUsRef = useRef<number>(0);
  const rxStaleDetectorRef = useRef<StaleFrameDetector>(new StaleFrameDetector());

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

  const getSupportedCodecs = useCallback((): RadioCodec[] => {
    const sup = opusSupportRef.current;
    if (roleRef.current === 'transmitter' ? sup.canEncode : sup.canDecode) {
      return ['opus16', 'ulaw16'];
    }
    return ['ulaw16'];
  }, []);

  const resolveDesiredTxCodec = useCallback((): RadioCodec => {
    if (opusSupportRef.current.canEncode && recommendedCodecRef.current === 'opus16') {
      return 'opus16';
    }
    return 'ulaw16';
  }, []);

  const sendJoinFrame = useCallback(
    (ws: WebSocket | null) => {
      const activeRoomId = roomIdRef.current?.trim();
      if (!ws || ws.readyState !== WebSocket.OPEN || !activeRoomId) return;
      const supported = getSupportedCodecs();
      const chosenCodec: RadioCodec =
        roleRef.current === 'transmitter'
          ? resolveDesiredTxCodec()
          : supported.includes('opus16')
            ? 'opus16'
            : 'ulaw16';
      txActiveCodecRef.current = chosenCodec;
      setActiveCodec(chosenCodec);
      ws.send(
        JSON.stringify({
          type: 'radio:join',
          roomId: activeRoomId,
          clientId: clientIdRef.current,
          userName: userNameRef.current,
          role: roleRef.current,
          enabled: isRadioOnRef.current,
          codec: chosenCodec,
          supportedCodecs: supported,
        })
      );
    },
    [getSupportedCodecs, resolveDesiredTxCodec]
  );

  // Probe WebCodecs Opus capability once on mount
  useEffect(() => {
    let active = true;
    void probeOpusSupport().then((result) => {
      if (!active) return;
      opusSupportRef.current = result;
      const nextPreferred: RadioCodec =
        roleRef.current === 'transmitter'
          ? result.canEncode
            ? 'opus16'
            : 'ulaw16'
          : result.canDecode
            ? 'opus16'
            : 'ulaw16';
      txActiveCodecRef.current = nextPreferred;
      setActiveCodec(nextPreferred);
      sendJoinFrame(wsRef.current);
    });
    return () => {
      active = false;
    };
  }, [sendJoinFrame]);

  const closeTxOpusEncoder = useCallback(() => {
    if (txOpusEncoderRef.current) {
      try {
        txOpusEncoderRef.current.close();
      } catch {
        // Ignore close errors
      }
      txOpusEncoderRef.current = null;
    }
    txFloatBufferRef.current = [];
    txOpusTimestampUsRef.current = 0;
  }, []);

  const closeRxOpusDecoder = useCallback(() => {
    if (rxOpusDecoderRef.current) {
      try {
        rxOpusDecoderRef.current.close();
      } catch {
        // Ignore close errors
      }
      rxOpusDecoderRef.current = null;
    }
    rxOpusTimestampUsRef.current = 0;
  }, []);

  const ensureTxOpusEncoder = useCallback((): WcAudioEncoder | null => {
    if (!opusSupportRef.current.canEncode) return null;
    if (txOpusEncoderRef.current && txOpusEncoderRef.current.state === 'configured') {
      return txOpusEncoderRef.current;
    }
    const wc = getWebCodecs();
    if (!wc.AudioEncoder) return null;
    try {
      const encoder = new wc.AudioEncoder({
        output: (chunk: WcEncodedAudioChunk) => {
          const ws = wsRef.current;
          if (!isRadioOnRef.current || !ws || ws.readyState !== WebSocket.OPEN) return;
          if (chunk.byteLength <= 0 || chunk.byteLength > 2_048) return;
          const payload = new Uint8Array(chunk.byteLength);
          chunk.copyTo(payload);
          const flags = txNeedsBurstFlagRef.current ? RADIO_FLAG_BURST_START : 0;
          txNeedsBurstFlagRef.current = false;
          const seq = txSeqRef.current;
          txSeqRef.current = (seq + 1) & 0xffff;
          const framed = encodeRadioAudioFrame('opus16', payload, seq, Date.now(), flags);
          // Avoid sending into a heavily backed-up WebSocket (> ~800 ms)
          if (ws.bufferedAmount <= 4_096) {
            ws.send(framed.buffer);
          }
        },
        error: () => {
          // Graceful runtime fallback to G.711 u-law
          opusSupportRef.current = { ...opusSupportRef.current, canEncode: false };
          closeTxOpusEncoder();
          txActiveCodecRef.current = 'ulaw16';
          setActiveCodec('ulaw16');
          sendJoinFrame(wsRef.current);
        },
      });
      encoder.configure({
        codec: 'opus',
        sampleRate: RADIO_SAMPLE_RATE,
        numberOfChannels: RADIO_CHANNELS,
        bitrate: RADIO_OPUS_BITRATE_BPS,
        opus: {
          frameDuration: 20_000,
          application: 'voip',
        },
      });
      txOpusEncoderRef.current = encoder;
      return encoder;
    } catch {
      opusSupportRef.current = { ...opusSupportRef.current, canEncode: false };
      txActiveCodecRef.current = 'ulaw16';
      setActiveCodec('ulaw16');
      return null;
    }
  }, [closeTxOpusEncoder, sendJoinFrame]);

  const pushDecodedFloatSamples = useCallback((samples: Float32Array, sampleCount: number) => {
    const ctx = rxAudioCtxRef.current;
    if (!ctx || sampleCount <= 0) return;

    const ring = rxRingRef.current;
    let writePos = rxWritePosRef.current;
    let sumSq = 0;

    for (let i = 0; i < sampleCount; i++) {
      const val = samples[i];
      ring[writePos] = val;
      writePos = (writePos + 1) % RX_RING_CAPACITY;
      sumSq += val * val;
    }
    rxWritePosRef.current = writePos;

    let buffered = rxBufferedCountRef.current + sampleCount;
    if (buffered > RX_MAX_BUFFER_SAMPLES) {
      // Strict 700 ms latency cap: trim oldest stale audio cleanly
      const drop = buffered - RX_PREBUFFER_SAMPLES;
      rxReadPosRef.current = (rxReadPosRef.current + drop) % RX_RING_CAPACITY;
      buffered = RX_PREBUFFER_SAMPLES;
    }
    rxBufferedCountRef.current = buffered;

    if (rxBufferingRef.current && buffered >= RX_PREBUFFER_SAMPLES) {
      rxBufferingRef.current = false;
      rxFadeInSamplesRef.current = Math.max(1, Math.round(ctx.sampleRate * 0.006));
    }

    const rms = Math.sqrt(sumSq / sampleCount);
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

  const ensureRxOpusDecoder = useCallback((): WcAudioDecoder | null => {
    if (!opusSupportRef.current.canDecode) return null;
    if (rxOpusDecoderRef.current && rxOpusDecoderRef.current.state === 'configured') {
      return rxOpusDecoderRef.current;
    }
    const wc = getWebCodecs();
    if (!wc.AudioDecoder || !wc.EncodedAudioChunk) return null;
    try {
      const decoder = new wc.AudioDecoder({
        output: (audioData: WcAudioData) => {
          try {
            if (!isRadioOnRef.current || roleRef.current !== 'receiver') return;
            const frames = audioData.numberOfFrames;
            if (frames > 0) {
              const floats = new Float32Array(frames);
              audioData.copyTo(floats, { planeIndex: 0, format: 'f32-planar' });
              pushDecodedFloatSamples(floats, frames);
            }
          } finally {
            audioData.close();
          }
        },
        error: () => {
          closeRxOpusDecoder();
        },
      });
      decoder.configure({
        codec: 'opus',
        sampleRate: RADIO_SAMPLE_RATE,
        numberOfChannels: RADIO_CHANNELS,
        description: buildOpusHeadBytes(RADIO_SAMPLE_RATE, RADIO_CHANNELS),
      });
      rxOpusDecoderRef.current = decoder;
      return decoder;
    } catch {
      opusSupportRef.current = { ...opusSupportRef.current, canDecode: false };
      sendJoinFrame(wsRef.current);
      return null;
    }
  }, [closeRxOpusDecoder, pushDecodedFloatSamples, sendJoinFrame]);

  const stopTransmitterAudio = useCallback(() => {
    closeTxOpusEncoder();
    txSampleBufferRef.current = [];
    txFloatBufferRef.current = [];
    txTailRef.current = new Float32Array(0);
    txPhaseRef.current = 0;
    txDcPrevXRef.current = 0;
    txDcPrevYRef.current = 0;
    txFadeInRemainingRef.current = 0;
    txNeedsBurstFlagRef.current = true;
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
  }, [closeTxOpusEncoder]);

  const stopReceiverAudio = useCallback(() => {
    closeRxOpusDecoder();
    rxStaleDetectorRef.current.reset();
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
  }, [closeRxOpusDecoder]);

  const playIncomingAudioFrame = useCallback(
    (buffer: ArrayBuffer) => {
      if (!isRadioOnRef.current || roleRef.current !== 'receiver') return;
      const ctx = rxAudioCtxRef.current;
      if (!ctx) return;
      if (ctx.state === 'suspended') {
        void ctx.resume();
      }

      const raw = new Uint8Array(buffer);
      const frame = decodeRadioAudioFrame(raw, 'ulaw16');
      if (!frame || frame.payload.byteLength === 0) return;

      // Drop delayed / stale / severely out-of-order frames (> 750 ms)
      if (rxStaleDetectorRef.current.shouldDrop(frame, Date.now(), RADIO_MAX_FRAME_AGE_MS)) {
        return;
      }

      if (frame.codec === 'opus16') {
        const decoder = ensureRxOpusDecoder();
        const wc = getWebCodecs();
        if (!decoder || !wc.EncodedAudioChunk) return;
        try {
          const tsUs = rxOpusTimestampUsRef.current;
          rxOpusTimestampUsRef.current = tsUs + 20_000;
          const chunk = new wc.EncodedAudioChunk({
            type: 'key',
            timestamp: tsUs,
            data: frame.payload,
          });
          decoder.decode(chunk);
        } catch {
          closeRxOpusDecoder();
        }
        return;
      }

      if (frame.codec === 'pcm16') {
        const sampleCount = Math.floor(frame.payload.byteLength / 2);
        if (sampleCount <= 0) return;
        const floats = new Float32Array(sampleCount);
        const view = new DataView(
          frame.payload.buffer,
          frame.payload.byteOffset,
          sampleCount * 2
        );
        for (let i = 0; i < sampleCount; i++) {
          floats[i] = view.getInt16(i * 2, true) / 32768;
        }
        pushDecodedFloatSamples(floats, sampleCount);
        return;
      }

      // G.711 u-law 16 kHz fallback
      const u8 = frame.payload;
      const floats = new Float32Array(u8.length);
      for (let i = 0; i < u8.length; i++) {
        floats[i] = ULAW_TO_FLOAT32[u8[i]];
      }
      pushDecodedFloatSamples(floats, u8.length);
    },
    [closeRxOpusDecoder, ensureRxOpusDecoder, pushDecodedFloatSamples]
  );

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

  // Maintain resilient WebSocket connection with aggressive 7s heartbeat & instant reconnect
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

    const clearHeartbeats = () => {
      if (pingTimerRef.current) {
        window.clearInterval(pingTimerRef.current);
        pingTimerRef.current = null;
      }
      if (pongTimeoutRef.current) {
        window.clearTimeout(pongTimeoutRef.current);
        pongTimeoutRef.current = null;
      }
    };

    const scheduleReconnectNow = (immediate = false) => {
      if (disposed) return;
      if (reconnectTimerRef.current) {
        window.clearTimeout(reconnectTimerRef.current);
        reconnectTimerRef.current = null;
      }
      const attempt = reconnectAttemptRef.current;
      const delay = immediate
        ? 150
        : Math.min(RADIO_MAX_RECONNECT_MS, RADIO_BASE_RECONNECT_MS * Math.pow(2, attempt));
      reconnectAttemptRef.current = immediate ? 0 : Math.min(attempt + 1, 5);
      reconnectTimerRef.current = window.setTimeout(connect, delay);
    };

    const connect = () => {
      if (disposed) return;
      clearHeartbeats();
      if (wsRef.current) {
        try {
          wsRef.current.close();
        } catch {
          // Ignore stale close errors
        }
        wsRef.current = null;
      }

      const ws = LiveRadioClient.connect(serverUrl || storedServerUrl);
      wsRef.current = ws;

      const resetPongWatchdog = () => {
        if (pongTimeoutRef.current) {
          window.clearTimeout(pongTimeoutRef.current);
          pongTimeoutRef.current = null;
        }
      };

      const startHeartbeat = () => {
        clearHeartbeats();
        pingTimerRef.current = window.setInterval(() => {
          if (ws.readyState !== WebSocket.OPEN) return;
          try {
            ws.send(JSON.stringify({ type: 'radio:ping' }));
            resetPongWatchdog();
            pongTimeoutRef.current = window.setTimeout(() => {
              // Missed pong -> force instant reconnect
              try {
                ws.close(4000, 'Heartbeat timeout');
              } catch {
                // Ignore close error
              }
            }, RADIO_PONG_TIMEOUT_MS);
          } catch {
            try {
              ws.close();
            } catch {
              // Ignore close error
            }
          }
        }, RADIO_PING_INTERVAL_MS);
      };

      ws.onopen = () => {
        if (disposed || wsRef.current !== ws) {
          ws.close();
          return;
        }
        reconnectAttemptRef.current = 0;
        setIsConnected(true);
        sendJoinFrame(ws);
        startHeartbeat();
      };

      ws.onmessage = (event) => {
        if (disposed || wsRef.current !== ws) return;
        resetPongWatchdog();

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
              activeCodec?: RadioCodec;
              recommendedCodec?: RadioCodec;
              error?: string;
            };
            if (msg.type === 'radio:pong') {
              return;
            }
            if (msg.type === 'radio:state') {
              setIsRemoteTransmitting(Boolean(msg.isTransmitting));
              setIsRemoteSpeaking(Boolean(msg.isTransmitterSpeaking));
              setRemoteTransmitterName(msg.transmitterName || '');
              setListenerCount(
                typeof msg.listenerCount === 'number' ? msg.listenerCount : 0
              );
              if (
                msg.recommendedCodec === 'opus16' ||
                msg.recommendedCodec === 'ulaw16'
              ) {
                recommendedCodecRef.current = msg.recommendedCodec;
                if (roleRef.current === 'transmitter') {
                  const desired = resolveDesiredTxCodec();
                  if (desired !== txActiveCodecRef.current) {
                    txActiveCodecRef.current = desired;
                    setActiveCodec(desired);
                    txSampleBufferRef.current = [];
                    txFloatBufferRef.current = [];
                    txNeedsBurstFlagRef.current = true;
                    sendJoinFrame(ws);
                  }
                }
              }
              if (msg.activeCodec && roleRef.current === 'receiver') {
                setActiveCodec(msg.activeCodec);
              }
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
        clearHeartbeats();
        if (!disposed) {
          scheduleReconnectNow(false);
        }
      };

      ws.onerror = () => {
        setIsConnected(false);
      };
    };

    const handleOnlineOrWake = () => {
      if (disposed) return;
      if (document.visibilityState === 'hidden') return;
      const ws = wsRef.current;
      if (!ws || ws.readyState === WebSocket.CLOSED || ws.readyState === WebSocket.CLOSING) {
        scheduleReconnectNow(true);
      } else if (ws.readyState === WebSocket.OPEN) {
        try {
          ws.send(JSON.stringify({ type: 'radio:ping' }));
        } catch {
          scheduleReconnectNow(true);
        }
      }
    };

    window.addEventListener('online', handleOnlineOrWake);
    document.addEventListener('visibilitychange', handleOnlineOrWake);

    reconnectAttemptRef.current = 0;
    connect();

    return () => {
      disposed = true;
      window.removeEventListener('online', handleOnlineOrWake);
      document.removeEventListener('visibilitychange', handleOnlineOrWake);
      reconnectAttemptRef.current = 0;
      if (reconnectTimerRef.current) {
        window.clearTimeout(reconnectTimerRef.current);
        reconnectTimerRef.current = null;
      }
      clearHeartbeats();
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
  }, [
    playIncomingAudioFrame,
    resolveDesiredTxCodec,
    resolvedWsUrl,
    roomId,
    sendJoinFrame,
    serverUrl,
    stopReceiverAudio,
    stopTransmitterAudio,
    storedServerUrl,
  ]);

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
          txNeedsBurstFlagRef.current = true;
          setIsTransmitterSpeaking(true);
          if (ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ type: 'radio:speaking', speaking: true }));
          }
        }
      } else if (txSpeakingRef.current && !txSpeakingTimerRef.current) {
        txSpeakingTimerRef.current = window.setTimeout(() => {
          txSpeakingTimerRef.current = null;
          txSampleBufferRef.current = [];
          txFloatBufferRef.current = [];
          if (txSpeakingRef.current) {
            txSpeakingRef.current = false;
            txNeedsBurstFlagRef.current = true;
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
        txFloatBufferRef.current = [];
        return;
      }

      const useOpus =
        txActiveCodecRef.current === 'opus16' && opusSupportRef.current.canEncode;
      if (useOpus) {
        const encoder = ensureTxOpusEncoder();
        const wc = getWebCodecs();
        if (encoder && wc.AudioData) {
          const fbuf = txFloatBufferRef.current;
          for (let i = 0; i < resampled.length; i++) {
            let s = resampled[i];
            if (txFadeInRemainingRef.current > 0) {
              const factor = (128 - txFadeInRemainingRef.current + 1) / 128;
              s *= factor;
              txFadeInRemainingRef.current -= 1;
            }
            fbuf.push(s);
          }
          while (fbuf.length >= RADIO_OPUS_FRAME_SAMPLES) {
            const frame = new Float32Array(fbuf.splice(0, RADIO_OPUS_FRAME_SAMPLES));
            const tsUs = txOpusTimestampUsRef.current;
            txOpusTimestampUsRef.current = tsUs + 20_000;
            try {
              const audioData = new wc.AudioData({
                format: 'f32-planar',
                sampleRate: RADIO_SAMPLE_RATE,
                numberOfFrames: RADIO_OPUS_FRAME_SAMPLES,
                numberOfChannels: RADIO_CHANNELS,
                timestamp: tsUs,
                data: frame,
              });
              encoder.encode(audioData);
              audioData.close();
            } catch {
              opusSupportRef.current = { ...opusSupportRef.current, canEncode: false };
              closeTxOpusEncoder();
              txActiveCodecRef.current = 'ulaw16';
              setActiveCodec('ulaw16');
              sendJoinFrame(wsRef.current);
              break;
            }
          }
          return;
        }
      }

      // G.711 u-law 16 kHz fallback framed with "SR" header for stale-frame drop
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
      while (buf.length >= RADIO_ULAW_CHUNK_SAMPLES) {
        const chunkSamples = buf.splice(0, RADIO_ULAW_CHUNK_SAMPLES);
        const ulawChunk = new Uint8Array(RADIO_ULAW_CHUNK_SAMPLES);
        for (let i = 0; i < RADIO_ULAW_CHUNK_SAMPLES; i++) {
          ulawChunk[i] = linearToUlawByte(chunkSamples[i]);
        }
        if (ws.readyState === WebSocket.OPEN && ws.bufferedAmount <= 16_384) {
          const flags = txNeedsBurstFlagRef.current ? RADIO_FLAG_BURST_START : 0;
          txNeedsBurstFlagRef.current = false;
          const seq = txSeqRef.current;
          txSeqRef.current = (seq + 1) & 0xffff;
          const framed = encodeRadioAudioFrame('ulaw16', ulawChunk, seq, Date.now(), flags);
          ws.send(framed.buffer);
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
  }, [closeTxOpusEncoder, ensureTxOpusEncoder, sendJoinFrame]);

  const startReceiverAudio = useCallback(async () => {
    stopReceiverAudio();
    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext })
        .webkitAudioContext;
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
          sendJoinFrame(ws);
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
          sendJoinFrame(ws);
          ws.send(JSON.stringify({ type: 'radio:toggle', enabled: true }));
        }
      } catch {
        isRadioOnRef.current = false;
        setIsRadioOn(false);
        stopReceiverAudio();
        setRadioStatusMessage('Gagal mengaktifkan speaker penerima radio.');
      }
    }
  }, [
    sendJoinFrame,
    startReceiverAudio,
    startTransmitterAudio,
    stopReceiverAudio,
    stopTransmitterAudio,
    turnOffRadio,
  ]);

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
    activeCodec,
    toggleRadio,
    turnOffRadio,
  };
}
