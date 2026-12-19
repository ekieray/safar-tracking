import { describe, expect, it } from 'vitest';
import {
  RADIO_FLAG_BURST_START,
  RADIO_FRAME_HEADER_BYTES,
  RADIO_MAX_BUFFER_MS,
  RADIO_MAX_FRAME_AGE_MS,
  RADIO_OPUS_BITRATE_BPS,
  RADIO_PING_INTERVAL_MS,
  RADIO_PONG_TIMEOUT_MS,
  RADIO_SAMPLE_RATE,
  StaleFrameDetector,
  buildOpusHeadBytes,
  decodeRadioAudioFrame,
  encodeRadioAudioFrame,
  estimateHourlyMegabytes,
} from '../radioProtocol';

describe('radioProtocol', () => {
  it('stays within strict user targets for Opus voice, buffer cap, and heartbeat', () => {
    expect(RADIO_SAMPLE_RATE).toBe(16_000);
    expect(RADIO_OPUS_BITRATE_BPS).toBeGreaterThanOrEqual(16_000);
    expect(RADIO_OPUS_BITRATE_BPS).toBeLessThanOrEqual(24_000);
    expect(RADIO_MAX_BUFFER_MS).toBeGreaterThanOrEqual(500);
    expect(RADIO_MAX_BUFFER_MS).toBeLessThanOrEqual(1_000);
    expect(RADIO_MAX_FRAME_AGE_MS).toBeGreaterThanOrEqual(500);
    expect(RADIO_MAX_FRAME_AGE_MS).toBeLessThanOrEqual(1_000);
    expect(RADIO_PING_INTERVAL_MS).toBeGreaterThanOrEqual(5_000);
    expect(RADIO_PING_INTERVAL_MS).toBeLessThanOrEqual(10_000);
    expect(RADIO_PONG_TIMEOUT_MS).toBeGreaterThanOrEqual(3_000);
    expect(RADIO_PONG_TIMEOUT_MS).toBeLessThanOrEqual(8_000);

    // ~7-11 MB/hour at 16-24 kbps continuous voice
    const mbPerHour = estimateHourlyMegabytes(RADIO_OPUS_BITRATE_BPS);
    expect(mbPerHour).toBeGreaterThan(6.5);
    expect(mbPerHour).toBeLessThan(11);
  });

  it('round-trips framed opus16 and ulaw16 audio packets cleanly', () => {
    const opusBytes = new Uint8Array([0xfc, 0x11, 0x22, 0x33, 0x44]);
    const now = 1_760_000_123_456;
    const framed = encodeRadioAudioFrame(
      'opus16',
      opusBytes,
      65535,
      now,
      RADIO_FLAG_BURST_START
    );
    expect(framed.byteLength).toBe(RADIO_FRAME_HEADER_BYTES + opusBytes.byteLength);

    const decoded = decodeRadioAudioFrame(framed, 'ulaw16');
    expect(decoded).not.toBeNull();
    expect(decoded?.isFramed).toBe(true);
    expect(decoded?.codec).toBe('opus16');
    expect(decoded?.flags).toBe(RADIO_FLAG_BURST_START);
    expect(decoded?.seq).toBe(65535);
    expect(decoded?.sentAtMs32).toBe(now >>> 0);
    expect(Array.from(decoded!.payload)).toEqual([0xfc, 0x11, 0x22, 0x33, 0x44]);
  });

  it('falls back cleanly for legacy unframed raw ulaw16 packets', () => {
    const raw = new Uint8Array([0xff, 0x80, 0x7f, 0x01]);
    const decoded = decodeRadioAudioFrame(raw, 'ulaw16');
    expect(decoded).not.toBeNull();
    expect(decoded?.isFramed).toBe(false);
    expect(decoded?.codec).toBe('ulaw16');
    expect(Array.from(decoded!.payload)).toEqual([0xff, 0x80, 0x7f, 0x01]);
  });

  it('drops stale delayed frames and out-of-order frames even with clock skew', () => {
    const detector = new StaleFrameDetector();
    const senderBase = 10_000;
    const receiverSkew = 45_000; // receiver clock is 45s ahead of sender

    // First frame arrives on time
    const f1 = decodeRadioAudioFrame(
      encodeRadioAudioFrame('opus16', new Uint8Array([1]), 1, senderBase, RADIO_FLAG_BURST_START)
    )!;
    expect(detector.shouldDrop(f1, senderBase + receiverSkew + 40)).toBe(false);

    // Second frame delayed by 900 ms (> 750 ms max) -> MUST be dropped
    const f2 = decodeRadioAudioFrame(
      encodeRadioAudioFrame('opus16', new Uint8Array([2]), 2, senderBase + 20)
    )!;
    expect(detector.shouldDrop(f2, senderBase + receiverSkew + 960)).toBe(true);

    // Third frame arrives fresh -> accepted
    const f3 = decodeRadioAudioFrame(
      encodeRadioAudioFrame('opus16', new Uint8Array([3]), 3, senderBase + 100)
    )!;
    expect(detector.shouldDrop(f3, senderBase + receiverSkew + 150)).toBe(false);

    // Delayed older seq=2 arrives right after seq=3 -> dropped as out-of-order
    expect(detector.shouldDrop(f2, senderBase + receiverSkew + 160)).toBe(true);

    // Wrap-around from 65535 -> 0 on a new burst is accepted as forward
    const fWrap1 = decodeRadioAudioFrame(
      encodeRadioAudioFrame(
        'opus16',
        new Uint8Array([4]),
        65535,
        senderBase + 120,
        RADIO_FLAG_BURST_START
      )
    )!;
    const fWrap2 = decodeRadioAudioFrame(
      encodeRadioAudioFrame('opus16', new Uint8Array([5]), 0, senderBase + 140)
    )!;
    expect(detector.shouldDrop(fWrap1, senderBase + receiverSkew + 170)).toBe(false);
    expect(detector.shouldDrop(fWrap2, senderBase + receiverSkew + 190)).toBe(false);
  });

  it('builds a valid 19-byte RFC 7845 OpusHead header for 16 kHz mono', () => {
    const head = buildOpusHeadBytes(16_000, 1, 312);
    expect(head.byteLength).toBe(19);
    const magic = String.fromCharCode(...head.subarray(0, 8));
    expect(magic).toBe('OpusHead');
    expect(head[8]).toBe(1); // version
    expect(head[9]).toBe(1); // mono
    const view = new DataView(head.buffer);
    expect(view.getUint16(10, true)).toBe(312);
    expect(view.getUint32(12, true)).toBe(16_000);
    expect(view.getInt16(16, true)).toBe(0);
    expect(head[18]).toBe(0);
  });
});
