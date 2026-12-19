package com.konvoiku.touring

import com.konvoiku.touring.radio.RadioProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RadioProtocolTest {

    @Test
    fun constantsMatchStrictVoiceBufferAndHeartbeatTargets() {
        assertEquals(16_000, RadioProtocol.SAMPLE_RATE)
        assertEquals(1, RadioProtocol.CHANNELS)
        assertTrue(RadioProtocol.OPUS_BITRATE_BPS in 16_000..24_000)
        assertTrue(RadioProtocol.MAX_BUFFER_MS in 500L..1_000L)
        assertTrue(RadioProtocol.MAX_FRAME_AGE_MS in 500L..1_000L)
        assertTrue(RadioProtocol.PING_INTERVAL_MS in 5_000L..10_000L)
        assertTrue(RadioProtocol.PONG_TIMEOUT_MS in 3_000L..8_000L)

        val mbPerHour = RadioProtocol.estimateHourlyMegabytes(RadioProtocol.OPUS_BITRATE_BPS)
        assertTrue("Expected ~7-11 MB/hr, got $mbPerHour", mbPerHour in 6.5..11.0)
    }

    @Test
    fun encodeDecodeRoundTripOpus16Frame() {
        val opusPayload = byteArrayOf(0xFC.toByte(), 0x11, 0x22, 0x33)
        val sentAt = 1_760_000_123_456L
        val encoded = RadioProtocol.encodeFrame(
            codec = RadioProtocol.CODEC_OPUS16,
            payload = opusPayload,
            seq = 65535,
            sentAtMs = sentAt,
            flags = RadioProtocol.FLAG_BURST_START
        )
        assertEquals(RadioProtocol.HEADER_BYTES + opusPayload.size, encoded.size)

        val decoded = RadioProtocol.decodeFrame(encoded)
        assertNotNull(decoded)
        assertTrue(decoded!!.isFramed)
        assertEquals(RadioProtocol.CODEC_OPUS16, decoded.codec)
        assertEquals(RadioProtocol.FLAG_BURST_START, decoded.flags)
        assertEquals(65535, decoded.seq)
        assertEquals((sentAt and 0xFFFFFFFFL).toInt(), decoded.sentAtMs32)
        assertArrayEquals(opusPayload, decoded.payload)
    }

    @Test
    fun staleAndOutOfOrderFramesAreDroppedEvenWithClockSkew() {
        val detector = RadioProtocol.StaleFrameDetector()
        val senderBase = 10_000L
        val receiverSkew = 45_000L

        val f1 = RadioProtocol.decodeFrame(
            RadioProtocol.encodeFrame(
                RadioProtocol.CODEC_OPUS16,
                byteArrayOf(1),
                1,
                senderBase,
                RadioProtocol.FLAG_BURST_START
            )
        )!!
        assertFalse(detector.shouldDrop(f1, senderBase + receiverSkew + 40L))

        val f2Delayed = RadioProtocol.decodeFrame(
            RadioProtocol.encodeFrame(RadioProtocol.CODEC_OPUS16, byteArrayOf(2), 2, senderBase + 20L)
        )!!
        assertTrue(detector.shouldDrop(f2Delayed, senderBase + receiverSkew + 960L))

        val f3Fresh = RadioProtocol.decodeFrame(
            RadioProtocol.encodeFrame(RadioProtocol.CODEC_OPUS16, byteArrayOf(3), 3, senderBase + 100L)
        )!!
        assertFalse(detector.shouldDrop(f3Fresh, senderBase + receiverSkew + 150L))

        // Out-of-order delayed seq 2 after seq 3
        assertTrue(detector.shouldDrop(f2Delayed, senderBase + receiverSkew + 160L))

        // Sequence wrap 65535 -> 0 on a new burst
        val fWrap1 = RadioProtocol.decodeFrame(
            RadioProtocol.encodeFrame(
                RadioProtocol.CODEC_OPUS16,
                byteArrayOf(4),
                65535,
                senderBase + 120L,
                RadioProtocol.FLAG_BURST_START
            )
        )!!
        val fWrap2 = RadioProtocol.decodeFrame(
            RadioProtocol.encodeFrame(RadioProtocol.CODEC_OPUS16, byteArrayOf(5), 0, senderBase + 140L)
        )!!
        assertFalse(detector.shouldDrop(fWrap1, senderBase + receiverSkew + 170L))
        assertFalse(detector.shouldDrop(fWrap2, senderBase + receiverSkew + 190L))
    }

    @Test
    fun opusHeadBytesMatchRfc7845Spec() {
        val head = RadioProtocol.buildOpusHeadBytes(16_000, 1, 312)
        assertEquals(19, head.size)
        assertEquals("OpusHead", String(head, 0, 8, Charsets.US_ASCII))
        val buf = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, buf.get(8).toInt())
        assertEquals(1, buf.get(9).toInt())
        assertEquals(312.toShort(), buf.getShort(10))
        assertEquals(16_000, buf.getInt(12))
        assertEquals(0.toShort(), buf.getShort(16))
        assertEquals(0, buf.get(18).toInt())
    }
}
