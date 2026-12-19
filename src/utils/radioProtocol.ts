export type RadioCodec = 'opus16' | 'ulaw16' | 'pcm16';

/** Compact binary envelope header: "SR" + codec(1B) + flags(1B) + seq(2B BE) + sentAtMs32(4B BE) */
export const RADIO_FRAME_MAGIC_0 = 0x53; // 'S'
export const RADIO_FRAME_MAGIC_1 = 0x52; // 'R'
export const RADIO_FRAME_HEADER_BYTES = 10;

export const RADIO_CODEC_ID_ULAW16 = 0x01;
export const RADIO_CODEC_ID_OPUS16 = 0x02;
export const RADIO_CODEC_ID_PCM16 = 0x03;

export const RADIO_FLAG_BURST_START = 0x01;

/** Core voice tuning & strict low-latency constraints */
export const RADIO_SAMPLE_RATE = 16_000;
export const RADIO_CHANNELS = 1;
export const RADIO_OPUS_BITRATE_BPS = 20_000; // 20 kbps (~9 MB/hour continuous voice)
export const RADIO_OPUS_FRAME_SAMPLES = 320; // 20 ms @ 16 kHz (matches WebCodecs & Android MediaCodec Opus)
export const RADIO_OPUS_PRE_SKIP_SAMPLES_48K = 312; // standard libopus encoder delay at 48 kHz
export const RADIO_ULAW_CHUNK_SAMPLES = 800; // 50 ms @ 16 kHz fallback

/** Aggressive heartbeat & fast auto-reconnect constants */
export const RADIO_PING_INTERVAL_MS = 7_000; // 7 s ping-pong (within 5-10 s target)
export const RADIO_PONG_TIMEOUT_MS = 5_000; // immediate disconnect + reconnect if pong missing
export const RADIO_BASE_RECONNECT_MS = 350;
export const RADIO_MAX_RECONNECT_MS = 10_000;

/** Strict buffer cap & stale-frame discard thresholds (500 ms - 1 s) */
export const RADIO_MAX_BUFFER_MS = 700;
export const RADIO_MAX_FRAME_AGE_MS = 750;
export const RADIO_PREBUFFER_MS = 120;
export const RADIO_BURST_GAP_RESET_MS = 2_500;

export interface DecodedRadioFrame {
  codec: RadioCodec;
  isFramed: boolean;
  flags: number;
  seq: number;
  sentAtMs32: number;
  payload: Uint8Array;
}

export function codecToId(codec: RadioCodec): number {
  switch (codec) {
    case 'opus16':
      return RADIO_CODEC_ID_OPUS16;
    case 'pcm16':
      return RADIO_CODEC_ID_PCM16;
    case 'ulaw16':
    default:
      return RADIO_CODEC_ID_ULAW16;
  }
}

export function idToCodec(id: number): RadioCodec | null {
  switch (id) {
    case RADIO_CODEC_ID_ULAW16:
      return 'ulaw16';
    case RADIO_CODEC_ID_OPUS16:
      return 'opus16';
    case RADIO_CODEC_ID_PCM16:
      return 'pcm16';
    default:
      return null;
  }
}

export function encodeRadioAudioFrame(
  codec: RadioCodec,
  payload: Uint8Array,
  seq: number,
  sentAtMs: number = Date.now(),
  flags: number = 0
): Uint8Array<ArrayBuffer> {
  const buffer = new ArrayBuffer(RADIO_FRAME_HEADER_BYTES + payload.byteLength);
  const out = new Uint8Array(buffer);
  out[0] = RADIO_FRAME_MAGIC_0;
  out[1] = RADIO_FRAME_MAGIC_1;
  out[2] = codecToId(codec);
  out[3] = flags & 0xff;
  const s = seq & 0xffff;
  out[4] = (s >>> 8) & 0xff;
  out[5] = s & 0xff;
  const ts = sentAtMs >>> 0;
  out[6] = (ts >>> 24) & 0xff;
  out[7] = (ts >>> 16) & 0xff;
  out[8] = (ts >>> 8) & 0xff;
  out[9] = ts & 0xff;
  out.set(payload, RADIO_FRAME_HEADER_BYTES);
  return out;
}

export function decodeRadioAudioFrame(
  raw: Uint8Array,
  fallbackCodec: RadioCodec = 'ulaw16'
): DecodedRadioFrame | null {
  if (raw.byteLength === 0) return null;

  if (
    raw.byteLength >= RADIO_FRAME_HEADER_BYTES &&
    raw[0] === RADIO_FRAME_MAGIC_0 &&
    raw[1] === RADIO_FRAME_MAGIC_1
  ) {
    const codec = idToCodec(raw[2]);
    if (codec) {
      const payload = raw.subarray(RADIO_FRAME_HEADER_BYTES);
      if (payload.byteLength === 0) return null;
      const flags = raw[3];
      const seq = ((raw[4] << 8) | raw[5]) & 0xffff;
      const sentAtMs32 =
        (((raw[6] << 24) >>> 0) | (raw[7] << 16) | (raw[8] << 8) | raw[9]) >>> 0;
      return {
        codec,
        isFramed: true,
        flags,
        seq,
        sentAtMs32,
        payload,
      };
    }
  }

  // Legacy unframed raw audio packet (backward-compatibility with older clients)
  return {
    codec: fallbackCodec,
    isFramed: false,
    flags: 0,
    seq: 0,
    sentAtMs32: 0,
    payload: raw,
  };
}

/**
 * Computes signed 32-bit wrap-safe millisecond delta `(nowMs32 - sentAtMs32)`.
 */
export function signedMsDelta32(nowMs: number, sentAtMs32: number): number {
  return ((nowMs >>> 0) - (sentAtMs32 >>> 0)) | 0;
}

/**
 * Tracks minimum observed one-way delta per burst to detect stale/delayed frames
 * even when sender and receiver device clocks are slightly skewed.
 */
export class StaleFrameDetector {
  private hasBaseline = false;
  private minTransitDeltaMs = 0;
  private lastArrivalMs = 0;
  private lastSeq = -1;

  reset(): void {
    this.hasBaseline = false;
    this.minTransitDeltaMs = 0;
    this.lastArrivalMs = 0;
    this.lastSeq = -1;
  }

  /**
   * Returns `true` when the frame should be dropped (too old or severely out-of-order).
   */
  shouldDrop(
    frame: DecodedRadioFrame,
    localNowMs: number,
    maxFrameAgeMs: number = RADIO_MAX_FRAME_AGE_MS
  ): boolean {
    if (!frame.isFramed) {
      this.lastArrivalMs = localNowMs;
      return false;
    }

    const isBurstReset =
      !this.hasBaseline ||
      (frame.flags & RADIO_FLAG_BURST_START) !== 0 ||
      this.lastArrivalMs === 0 ||
      localNowMs - this.lastArrivalMs > RADIO_BURST_GAP_RESET_MS;

    if (isBurstReset) {
      this.hasBaseline = false;
      this.lastSeq = -1;
    }

    const transitDelta = signedMsDelta32(localNowMs, frame.sentAtMs32);
    if (!this.hasBaseline || transitDelta < this.minTransitDeltaMs) {
      this.minTransitDeltaMs = transitDelta;
      this.hasBaseline = true;
    }

    // Drop late frames that arrived more than maxFrameAgeMs behind the fastest packet in this burst
    const relativeAgeMs = transitDelta - this.minTransitDeltaMs;
    if (relativeAgeMs > maxFrameAgeMs) {
      return true;
    }

    // Drop severely reordered stale sequence numbers (wrap-safe 16-bit comparison)
    if (this.lastSeq >= 0) {
      const seqDiff = ((frame.seq - this.lastSeq) << 16) >> 16;
      if (seqDiff < 0 && Math.abs(seqDiff) <= 1000) {
        return true;
      }
    }

    this.lastSeq = frame.seq;
    this.lastArrivalMs = localNowMs;
    return false;
  }
}

/**
 * Builds an RFC 7845 19-byte `OpusHead` identification header so WebCodecs
 * and Android MediaCodec (`audio/opus`) share identical decoder initialization.
 */
export function buildOpusHeadBytes(
  sampleRate: number = RADIO_SAMPLE_RATE,
  channels: number = RADIO_CHANNELS,
  preSkip48k: number = RADIO_OPUS_PRE_SKIP_SAMPLES_48K
): Uint8Array<ArrayBuffer> {
  const buf = new Uint8Array(new ArrayBuffer(19));
  const view = new DataView(buf.buffer);
  // Magic signature "OpusHead"
  buf[0] = 0x4f; // 'O'
  buf[1] = 0x70; // 'p'
  buf[2] = 0x75; // 'u'
  buf[3] = 0x73; // 's'
  buf[4] = 0x48; // 'H'
  buf[5] = 0x65; // 'e'
  buf[6] = 0x61; // 'a'
  buf[7] = 0x64; // 'd'
  buf[8] = 1; // Version
  buf[9] = channels & 0xff;
  view.setUint16(10, preSkip48k & 0xffff, true); // Pre-skip little-endian
  view.setUint32(12, sampleRate >>> 0, true); // Input sample rate little-endian
  view.setInt16(16, 0, true); // Output gain
  buf[18] = 0; // Channel mapping family 0 (mono/stereo)
  return buf;
}

export function estimateHourlyMegabytes(bitrateBps: number): number {
  return (bitrateBps * 3600) / (8 * 1024 * 1024);
}
