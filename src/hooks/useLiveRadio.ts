import { useCallback, useEffect, useRef, useState } from 'react';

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
const CHUNK_SAMPLES = 1600; // 100 ms @ 16 kHz = 3200 bytes PCM16 LE
const SPEECH_RMS_THRESHOLD = 0.012;
const SPEECH_HOLD_MS = 480;

function downsampleToInt16(input: Float32Array, inputRate: number): Int16Array {
  if (inputRate === TARGET_SAMPLE_RATE) {
    const out = new Int16Array(input.length);
    for (let i = 0; i < input.length; i++) {
      const s = Math.max(-1, Math.min(1, input[i]));
      out[i] = s < 0 ? s * 0x8000 : s * 0x7fff;
    }
    return out;
  }
  const ratio = inputRate / TARGET_SAMPLE_RATE;
  const outLength = Math.max(1, Math.floor(input.length / ratio));
  const out = new Int16Array(outLength);
  for (let i = 0; i < outLength; i++) {
    const srcIdx = i * ratio;
    const i0 = Math.floor(srcIdx);
    const i1 = Math.min(input.length - 1, i0 + 1);
    const frac = srcIdx - i0;
    const sample = input[i0] + (input[i1] - input[i0]) * frac;
    const clamped = Math.max(-1, Math.min(1, sample));
    out[i] = clamped < 0 ? clamped * 0x8000 : clamped * 0x7fff;
  }
  return out;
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
  const pingTimerRef = useRef<number | null>(null);
  const audioActivityTimerRef = useRef<number | null>(null);
  const txSpeakingTimerRef = useRef<number | null>(null);

  const isRadioOnRef = useRef(false);
  const txSpeakingRef = useRef(false);
  const roleRef = useRef<RadioRole>(role);
  const roomIdRef = useRef<string | null>(roomId);
  const userNameRef = useRef(userName);
  const clientIdRef = useRef(clientId);

  // Transmitter audio capture refs (never persisted)
  const txStreamRef = useRef<MediaStream | null>(null);
  const txAudioCtxRef = useRef<AudioContext | null>(null);
  const txSourceRef = useRef<MediaStreamAudioSourceNode | null>(null);
  const txProcessorRef = useRef<ScriptProcessorNode | null>(null);
  const txSampleBufferRef = useRef<number[]>([]);

  // Receiver audio playback refs (auto-plays without play button)
  const rxAudioCtxRef = useRef<AudioContext | null>(null);
  const rxNextPlayTimeRef = useRef<number>(0);

  roleRef.current = role;
  roomIdRef.current = roomId;
  userNameRef.current = userName;
  clientIdRef.current = clientId;

  const stopTransmitterAudio = useCallback(() => {
    txSampleBufferRef.current = [];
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
    if (txSourceRef.current) {
      try {
        txSourceRef.current.disconnect();
      } catch {
        // Ignore cleanup errors
      }
      txSourceRef.current = null;
    }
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
    rxNextPlayTimeRef.current = 0;
    setIsReceivingAudio(false);
    if (audioActivityTimerRef.current) {
      window.clearTimeout(audioActivityTimerRef.current);
      audioActivityTimerRef.current = null;
    }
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
      })
    );
  }, []);

  const playIncomingPcmFrame = useCallback((buffer: ArrayBuffer) => {
    if (!isRadioOnRef.current || roleRef.current !== 'receiver') return;
    const ctx = rxAudioCtxRef.current;
    if (!ctx) return;
    if (ctx.state === 'suspended') {
      void ctx.resume();
    }

    const usableBytes = buffer.byteLength - (buffer.byteLength % 2);
    if (usableBytes <= 0) return;

    const int16 = new Int16Array(buffer, 0, usableBytes / 2);
    const float32 = new Float32Array(int16.length);
    let sumSq = 0;
    for (let i = 0; i < int16.length; i++) {
      const val = int16[i] / 32768;
      float32[i] = val;
      sumSq += val * val;
    }
    const rms = int16.length > 0 ? Math.sqrt(sumSq / int16.length) : 0;

    const audioBuffer = ctx.createBuffer(1, float32.length, TARGET_SAMPLE_RATE);
    audioBuffer.copyToChannel(float32, 0);

    const source = ctx.createBufferSource();
    source.buffer = audioBuffer;
    source.connect(ctx.destination);

    const now = ctx.currentTime;
    if (
      rxNextPlayTimeRef.current < now ||
      rxNextPlayTimeRef.current - now > 0.45
    ) {
      rxNextPlayTimeRef.current = now + 0.04;
    }
    source.start(rxNextPlayTimeRef.current);
    rxNextPlayTimeRef.current += audioBuffer.duration;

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
        setIsConnected(true);
        sendJoinFrame(ws);
        if (pingTimerRef.current) window.clearInterval(pingTimerRef.current);
        pingTimerRef.current = window.setInterval(() => {
          if (ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ type: 'radio:ping' }));
          }
        }, 20_000);
      };

      ws.onmessage = (event) => {
        if (disposed) return;
        if (event.data instanceof ArrayBuffer) {
          playIncomingPcmFrame(event.data);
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
          reconnectTimerRef.current = window.setTimeout(connect, 2500);
        }
      };

      ws.onerror = () => {
        setIsConnected(false);
      };
    };

    connect();

    return () => {
      disposed = true;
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
  }, [playIncomingPcmFrame, resolvedWsUrl, roomId, sendJoinFrame, serverUrl, stopReceiverAudio, stopTransmitterAudio, storedServerUrl]);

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
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true,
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
    txSourceRef.current = source;

    const processor = ctx.createScriptProcessor(2048, 1, 1);
    txProcessorRef.current = processor;

    processor.onaudioprocess = (e) => {
      if (!isRadioOnRef.current || roleRef.current !== 'transmitter') return;
      const ws = wsRef.current;
      if (!ws || ws.readyState !== WebSocket.OPEN) return;

      const input = e.inputBuffer.getChannelData(0);
      let sumSq = 0;
      for (let i = 0; i < input.length; i++) {
        sumSq += input[i] * input[i];
      }
      const rms = input.length > 0 ? Math.sqrt(sumSq / input.length) : 0;
      if (rms >= SPEECH_RMS_THRESHOLD) {
        if (txSpeakingTimerRef.current) {
          window.clearTimeout(txSpeakingTimerRef.current);
          txSpeakingTimerRef.current = null;
        }
        if (!txSpeakingRef.current) {
          txSpeakingRef.current = true;
          setIsTransmitterSpeaking(true);
          if (ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ type: 'radio:speaking', speaking: true }));
          }
        }
      } else if (txSpeakingRef.current && !txSpeakingTimerRef.current) {
        txSpeakingTimerRef.current = window.setTimeout(() => {
          txSpeakingTimerRef.current = null;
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

      const pcm = downsampleToInt16(input, ctx.sampleRate);
      const buf = txSampleBufferRef.current;
      for (let i = 0; i < pcm.length; i++) {
        buf.push(pcm[i]);
      }
      while (buf.length >= CHUNK_SAMPLES) {
        const chunk = new Int16Array(buf.splice(0, CHUNK_SAMPLES));
        if (ws.readyState === WebSocket.OPEN) {
          ws.send(chunk.buffer);
        }
      }
    };

    // Route through zero-gain sink so ScriptProcessor executes without local mic echo
    const silentGain = ctx.createGain();
    silentGain.gain.value = 0;
    source.connect(processor);
    processor.connect(silentGain);
    silentGain.connect(ctx.destination);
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
        const AudioCtx =
          window.AudioContext ||
          (window as unknown as { webkitAudioContext: typeof AudioContext })
            .webkitAudioContext;
        const ctx = new AudioCtx({ sampleRate: TARGET_SAMPLE_RATE });
        if (ctx.state === 'suspended') {
          await ctx.resume();
        }
        rxAudioCtxRef.current = ctx;
        rxNextPlayTimeRef.current = ctx.currentTime + 0.04;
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
  }, [startTransmitterAudio, stopReceiverAudio, stopTransmitterAudio, turnOffRadio]);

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
