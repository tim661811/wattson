package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertEquals

class CrcTest {
    // "123456789" is the standard check string for CRC catalogues.
    private val check = "123456789".toByteArray(Charsets.US_ASCII)

    @Test
    fun crc8SmbusCheckValue() {
        // CRC-8/SMBUS check value is 0xF4.
        assertEquals(0xF4, Crc.crc8Smbus(check))
    }

    @Test
    fun crc16ArcCheckValue() {
        // CRC-16/ARC check value is 0xBB3D.
        assertEquals(0xBB3D, Crc.crc16Arc(check))
    }
}
