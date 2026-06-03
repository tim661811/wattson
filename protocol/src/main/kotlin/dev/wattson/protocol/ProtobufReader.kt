package dev.wattson.protocol

/**
 * A minimal protobuf wire-format reader for pulling individual scalar fields out
 * of a message by field number, without a compiled `.proto` or any codegen.
 *
 * The device heartbeats are large protobuf messages where we only need a handful
 * of named scalars (battery %, watts, remaining time). Rather than depend on
 * protobuf-java plus generated classes, this walks the wire format once and indexes
 * the varint and 32-bit fields it sees; length-delimited and 64-bit fields are
 * skipped. For repeated scalars the last occurrence wins, matching proto3.
 */
class ProtobufReader(message: ByteArray) {
    private val varints = HashMap<Int, Long>()
    private val fixed32Bits = HashMap<Int, Int>()

    init {
        var offset = 0
        while (offset < message.size) {
            val (tag, afterTag) = readVarint(message, offset)
            offset = afterTag
            val fieldNumber = (tag ushr 3).toInt()
            when (val wireType = (tag and 0x7).toInt()) {
                WIRE_VARINT -> {
                    val (value, next) = readVarint(message, offset)
                    varints[fieldNumber] = value
                    offset = next
                }
                WIRE_FIXED32 -> {
                    fixed32Bits[fieldNumber] = readFixed32(message, offset)
                    offset += 4
                }
                WIRE_LENGTH_DELIMITED -> {
                    val (length, next) = readVarint(message, offset)
                    offset = next + length.toInt()
                }
                WIRE_FIXED64 -> offset += 8
                else -> error("unsupported protobuf wire type $wireType")
            }
        }
    }

    /** The varint field as an unsigned-ish 32-bit Int, or null if absent. */
    fun uint32(fieldNumber: Int): Int? = varints[fieldNumber]?.toInt()

    /** The 32-bit float field, or null if absent. */
    fun float(fieldNumber: Int): Float? = fixed32Bits[fieldNumber]?.let { Float.fromBits(it) }

    private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var offset = start
        while (true) {
            val byte = data[offset].toInt() and 0xFF
            offset += 1
            result = result or ((byte and 0x7F).toLong() shl shift)
            if (byte and 0x80 == 0) break
            shift += 7
        }
        return result to offset
    }

    private fun readFixed32(data: ByteArray, start: Int): Int =
        (data[start].toInt() and 0xFF) or
            ((data[start + 1].toInt() and 0xFF) shl 8) or
            ((data[start + 2].toInt() and 0xFF) shl 16) or
            ((data[start + 3].toInt() and 0xFF) shl 24)

    private companion object {
        const val WIRE_VARINT = 0
        const val WIRE_FIXED64 = 1
        const val WIRE_LENGTH_DELIMITED = 2
        const val WIRE_FIXED32 = 5
    }
}
