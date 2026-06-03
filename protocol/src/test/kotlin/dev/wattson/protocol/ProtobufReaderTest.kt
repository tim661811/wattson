package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProtobufReaderTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun readsVarintAndFloatScalarsByFieldNumber() {
        // field 3 varint = 50 -> 0x18 0x32 ; field 4 float = 1.5 -> 0x25 + LE(1.5f)=0000c03f
        val message = hex("18322500" + "00c03f")

        val reader = ProtobufReader(message)

        assertEquals(50, reader.uint32(3))
        assertEquals(1.5f, reader.float(4))
    }

    @Test
    fun returnsNullForAbsentFields() {
        val reader = ProtobufReader(hex("1832"))

        assertNull(reader.float(262))
        assertNull(reader.uint32(99))
    }

    @Test
    fun readsAHighFieldNumberFloatPastLengthDelimitedFields() {
        // field 1 length-delimited (2 bytes) must be skipped, then field 262 float = 98.77.
        // tag(262, wt5) varint = 0xb5 0x10, then LE(98.77f).
        val bits = java.lang.Float.floatToRawIntBits(98.77f)
        val littleEndian = (0..3).joinToString("") { "%02x".format((bits ushr (it * 8)) and 0xFF) }
        val message = hex("0a02aabb" + "b510" + littleEndian)

        val reader = ProtobufReader(message)

        assertEquals(98.77f, reader.float(262))
    }
}
