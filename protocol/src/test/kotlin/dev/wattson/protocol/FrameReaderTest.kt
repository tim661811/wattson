package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FrameReaderTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    // A real, complete outer transport frame captured from the Delta 3 Plus (Phase 0).
    // Header is 6 bytes (5a5a + frametype + 01 + u16LE length); the trailing 2 bytes are CRC16.
    private val realFrame =
        "5a5a00012c000100c6110d30552d70b3daab2a28b9c80a27a164f67487366a8b207c22aa70a60b617daf469daa5e436e647b"

    @Test
    fun returnsInnerPayloadOfOneCompleteFrame() {
        val frame = hex(realFrame)
        val expectedInnerPayload = frame.copyOfRange(6, frame.size - 2)

        val payloads = FrameReader().feed(frame)

        assertEquals(1, payloads.size)
        assertEquals(hexOf(expectedInnerPayload), hexOf(payloads[0]))
    }

    @Test
    fun buffersAPartialFrameUntilTheRestArrives() {
        val frame = hex(realFrame)
        val reader = FrameReader()

        val firstChunk = reader.feed(frame.copyOfRange(0, 20))
        val secondChunk = reader.feed(frame.copyOfRange(20, frame.size))

        assertTrue(firstChunk.isEmpty())
        assertEquals(1, secondChunk.size)
        assertEquals(hexOf(frame.copyOfRange(6, frame.size - 2)), hexOf(secondChunk[0]))
    }

    @Test
    fun splitsTwoConcatenatedFramesInOneFeed() {
        val frame = hex(realFrame)

        val payloads = FrameReader().feed(frame + frame)

        assertEquals(2, payloads.size)
        assertEquals(hexOf(frame.copyOfRange(6, frame.size - 2)), hexOf(payloads[0]))
        assertEquals(hexOf(frame.copyOfRange(6, frame.size - 2)), hexOf(payloads[1]))
    }

    @Test
    fun dropsAFrameWhoseCrcIsWrong() {
        val frame = hex(realFrame)
        val corrupted = frame.copyOf()
        corrupted[10] = (corrupted[10].toInt() xor 0xFF).toByte() // flip a payload byte, CRC no longer matches

        val payloads = FrameReader().feed(corrupted)

        assertTrue(payloads.isEmpty())
    }
}
