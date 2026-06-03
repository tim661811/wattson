package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertEquals

class EncPacketTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    // Real unencrypted pubkey-exchange frame captured from the Delta 3 Plus (Phase 0).
    private val realCommandFrame =
        "5a5a00012c000100c6110d30552d70b3daab2a28b9c80a27a164f67487366a8b207c22aa70a60b617daf469daa5e436e647b"

    @Test
    fun framesUnencryptedCommandMatchingRealFrame() {
        val real = hex(realCommandFrame)
        val payload = real.copyOfRange(6, real.size - 2) // strip 6-byte header + 2-byte CRC16
        val built = EncPacket(
            EncPacket.FRAME_TYPE_COMMAND,
            EncPacket.PAYLOAD_TYPE_VX_PROTOCOL,
            payload,
        ).toBytes()
        assertEquals(hexOf(real), hexOf(built))
    }

    @Test
    fun protocolFrameTypeIsShiftedIntoHighNibble() {
        val built = EncPacket(
            EncPacket.FRAME_TYPE_PROTOCOL, // 0x01 -> high nibble 0x10
            EncPacket.PAYLOAD_TYPE_VX_PROTOCOL,
            hex("00"),
        ).toBytes()
        assertEquals(0x10, built[2].toInt() and 0xFF)
        assertEquals(0x01, built[3].toInt() and 0xFF) // the fixed 0x01 byte
    }
}
