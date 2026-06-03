package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PacketTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    // Real decrypted auth-status frame captured from the Delta 3 Plus (Phase 0).
    private val authStatusFrame = "aa030200f40e00000000064f3521010135890100accf"

    @Test
    fun parsesRealAuthStatusFrame() {
        val packet = Packet.fromBytes(hex(authStatusFrame))!!
        assertEquals(0x35, packet.src)
        assertEquals(0x21, packet.dst)
        assertEquals(0x35, packet.cmdSet)
        assertEquals(0x89, packet.cmdId)
        assertEquals(3, packet.version)
        assertEquals("0100", hexOf(packet.payload))
    }

    @Test
    fun rejectsFrameWithIncorrectCrc16() {
        // Flip the final CRC byte.
        val corrupted = authStatusFrame.dropLast(2) + "ce"
        assertNull(Packet.fromBytes(hex(corrupted)))
    }

    @Test
    fun rejectsFrameWithoutPrefix() {
        assertNull(Packet.fromBytes(hex("bb030200f40e00000000064f3521010135890100accf")))
    }

    @Test
    fun roundTripsThroughToBytes() {
        val original = Packet(
            src = 0x21, dst = 0x35, cmdSet = 0x35, cmdId = 0x86,
            payload = hex("deadbeef"),
            seq = hex("01020304"),
        )
        val reparsed = Packet.fromBytes(original.toBytes())!!
        assertEquals(original.src, reparsed.src)
        assertEquals(original.dst, reparsed.dst)
        assertEquals(original.cmdSet, reparsed.cmdSet)
        assertEquals(original.cmdId, reparsed.cmdId)
        assertEquals(hexOf(original.payload), hexOf(reparsed.payload))
        assertEquals(hexOf(original.seq), hexOf(reparsed.seq))
    }
}
