package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class ProtobufWriterTest {
    @Test
    fun encodesAVarintFieldWithTheCanonicalWireBytes() {
        // The protobuf documentation's worked example: field 1, value 300 -> 08 AC 02.
        val bytes = ProtobufWriter().varint(1, 300).toBytes()

        assertContentEquals(byteArrayOf(0x08, 0xAC.toByte(), 0x02), bytes)
    }

    @Test
    fun roundTripsThroughProtobufReader() {
        val bytes = ProtobufWriter().varint(1, 1_700_000_000L).toBytes()

        assertEquals(1_700_000_000, ProtobufReader(bytes).uint32(1))
    }
}
