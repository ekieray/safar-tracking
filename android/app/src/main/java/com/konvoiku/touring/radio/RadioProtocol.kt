package com.konvoiku.touring.radio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Pure JVM protocol helpers matching Web `src/utils/radioProtocol.ts` byte-for-byte.
 * Envelope format: "SR" + codec(1B) + flags(1B) + seq(2B BE) + sentAtMs32(4B BE) + payload
 */
object RadioProtocol {
    const val MAGIC_0: Byte = 0x53 // 'S'
    const val MAGIC_1: Byte = 0x52 // 'R'
    const val HEADER_BYTES = 10

    const val CODEC_ULAW16 = "ulaw16"
    const val CODEC_OPUS16 = "opus16"
    const val CODEC_PCM16 = "pcm16"

    const val CODEC_ID_ULAW16: Byte = 0x01
    const val CODEC_ID_OPUS16: Byte = 0x02
    const val CODEC_ID_PCM16: Byte = 0x03

    const val FLAG_BURST_START: Int = 0x01

    // Core voice & Opus targets (16 kHz mono, 20 kbps ≈ 9 MB/hour)
    const val SAMPLE_RATE = 16_000
    const val CHANNELS = 1
    const val OPUS_BITRATE_BPS = 20_000
    const val OPUS_FRAME_SAMPLES = 320 // 20 ms @ 16 kHz
    const val OPUS_PRE_SKIP_SAMPLES_48K = 312
    const val ULAW_CHUNK_SAMPLES = 800 // 50 ms @ 16 kHz fallback

    // Aggressive ping-pong heartbeat (7 s) & instant auto-reconnect
    const val PING_INTERVAL_MS = 7_000L
    const val PONG_TIMEOUT_MS = 5_000L
    const val BASE_RECONNECT_DELAY_MS = 350L
    const val MAX_RECONNECT_DELAY_MS = 10_000L

    // Strict buffer cap & stale-frame discard thresholds (500 ms - 1 s)
    const val MAX_BUFFER_MS = 700L
    const val MAX_FRAME_AGE_MS = 750L
    const val PREBUFFER_MS = 120L
    const val BURST_GAP_RESET_MS = 2_500L

    fun codecToId(codec: String): Byte = when (codec) {
        CODEC_OPUS16 -> CODEC_ID_OPUS16
        CODEC_PCM16 -> CODEC_ID_PCM16
        else -> CODEC_ID_ULAW16
    }

    fun idToCodec(id: Byte): String? = when (id) {
        CODEC_ID_ULAW16 -> CODEC_ULAW16
        CODEC_ID_OPUS16 -> CODEC_OPUS16
        CODEC_ID_PCM16 -> CODEC_PCM16
        else -> null
    }

    fun encodeFrame(
        codec: String,
        payload: ByteArray,
        seq: Int,
        sentAtMs: Long = System.currentTimeMillis(),
        flags: Int = 0
    ): ByteArray {
        val out = ByteArray(HEADER_BYTES + payload.size)
        out[0] = MAGIC_0
        out[1] = MAGIC_1
        out[2] = codecToId(codec)
        out[3] = (flags and 0xFF).toByte()
        val s = seq and 0xFFFF
        out[4] = ((s ushr 8) and 0xFF).toByte()
        out[5] = (s and 0xFF).toByte()
        val ts32 = (sentAtMs and 0xFFFFFFFFL).toInt()
        out[6] = ((ts32 ushr 24) and 0xFF).toByte()
        out[7] = ((ts32 ushr 16) and 0xFF).toByte()
        out[8] = ((ts32 ushr 8) and 0xFF).toByte()
        out[9] = (ts32 and 0xFF).toByte()
        System.arraycopy(payload, 0, out, HEADER_BYTES, payload.size)
        return out
    }

    data class DecodedFrame(
        val codec: String,
        val isFramed: Boolean,
        val flags: Int,
        val seq: Int,
        val sentAtMs32: Int,
        val payload: ByteArray
    )

    fun decodeFrame(raw: ByteArray, fallbackCodec: String = CODEC_ULAW16): DecodedFrame? {
        if (raw.isEmpty()) return null
        if (raw.size >= HEADER_BYTES && raw[0] == MAGIC_0 && raw[1] == MAGIC_1) {
            val codec = idToCodec(raw[2])
            if (codec != null) {
                val payloadLen = raw.size - HEADER_BYTES
                if (payloadLen <= 0) return null
                val payload = raw.copyOfRange(HEADER_BYTES, raw.size)
                val flags = raw[3].toInt() and 0xFF
                val seq = ((raw[4].toInt() and 0xFF) shl 8) or (raw[5].toInt() and 0xFF)
                val sentAtMs32 =
                    ((raw[6].toInt() and 0xFF) shl 24) or
                        ((raw[7].toInt() and 0xFF) shl 16) or
                        ((raw[8].toInt() and 0xFF) shl 8) or
                        (raw[9].toInt() and 0xFF)
                return DecodedFrame(
                    codec = codec,
                    isFramed = true,
                    flags = flags,
                    seq = seq,
                    sentAtMs32 = sentAtMs32,
                    payload = payload
                )
            }
        }
        return DecodedFrame(
            codec = fallbackCodec,
            isFramed = false,
            flags = 0,
            seq = 0,
            sentAtMs32 = 0,
            payload = raw
        )
    }

    fun signedMsDelta32(nowMs: Long, sentAtMs32: Int): Int {
        val now32 = (nowMs and 0xFFFFFFFFL).toInt()
        return now32 - sentAtMs32
    }

    /**
     * Builds RFC 7845 19-byte `OpusHead` identification header for Android MediaCodec `csd-0`
     * matching WebCodecs `AudioDecoder` description bytes identically.
     */
    fun buildOpusHeadBytes(
        sampleRate: Int = SAMPLE_RATE,
        channels: Int = CHANNELS,
        preSkip48k: Int = OPUS_PRE_SKIP_SAMPLES_48K
    ): ByteArray {
        val buf = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('O'.code.toByte())
        buf.put('p'.code.toByte())
        buf.put('u'.code.toByte())
        buf.put('s'.code.toByte())
        buf.put('H'.code.toByte())
        buf.put('e'.code.toByte())
        buf.put('a'.code.toByte())
        buf.put('d'.code.toByte())
        buf.put(1.toByte()) // Version
        buf.put((channels and 0xFF).toByte())
        buf.putShort((preSkip48k and 0xFFFF).toShort())
        buf.putInt(sampleRate)
        buf.putShort(0.toShort()) // Output gain
        buf.put(0.toByte()) // Mapping family 0
        return buf.array()
    }

    fun buildOpusPreSkipNsBytes(preSkip48k: Int = OPUS_PRE_SKIP_SAMPLES_48K): ByteArray {
        val preSkipNs = (preSkip48k.toLong() * 1_000_000_000L) / 48_000L
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(preSkipNs).array()
    }

    fun buildOpusSeekPreRollNsBytes(): ByteArray {
        val seekPreRollNs = 80_000_000L
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(seekPreRollNs).array()
    }

    fun estimateHourlyMegabytes(bitrateBps: Int): Double {
        return (bitrateBps.toDouble() * 3600.0) / (8.0 * 1024.0 * 1024.0)
    }

    /**
     * Clock-skew-resistant stale/out-of-order frame detector matching Web `StaleFrameDetector`.
     */
    class StaleFrameDetector {
        private var hasBaseline = false
        private var minTransitDeltaMs = 0
        private var lastArrivalMs = 0L
        private var lastSeq = -1

        fun reset() {
            hasBaseline = false
            minTransitDeltaMs = 0
            lastArrivalMs = 0L
            lastSeq = -1
        }

        fun shouldDrop(
            frame: DecodedFrame,
            localNowMs: Long,
            maxFrameAgeMs: Long = MAX_FRAME_AGE_MS
        ): Boolean {
            if (!frame.isFramed) {
                lastArrivalMs = localNowMs
                return false
            }

            val isBurstReset =
                !hasBaseline ||
                    (frame.flags and FLAG_BURST_START) != 0 ||
                    lastArrivalMs == 0L ||
                    localNowMs - lastArrivalMs > BURST_GAP_RESET_MS

            if (isBurstReset) {
                hasBaseline = false
                lastSeq = -1
            }

            val transitDelta = signedMsDelta32(localNowMs, frame.sentAtMs32)
            if (!hasBaseline || transitDelta < minTransitDeltaMs) {
                minTransitDeltaMs = transitDelta
                hasBaseline = true
            }

            val relativeAgeMs = transitDelta - minTransitDeltaMs
            if (relativeAgeMs > maxFrameAgeMs) {
                return true
            }

            if (lastSeq >= 0) {
                val seqDiff = ((frame.seq - lastSeq) shl 16) shr 16
                if (seqDiff < 0 && abs(seqDiff) <= 1000) {
                    return true
                }
            }

            lastSeq = frame.seq
            lastArrivalMs = localNowMs
            return false
        }
    }
}
