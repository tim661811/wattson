package dev.wattson.protocol

import java.io.ByteArrayOutputStream

/**
 * A minimal protobuf wire-format writer, the encode counterpart of [ProtobufReader].
 * Only varint fields so far: that is all the outgoing time-sync messages need.
 * Phase 4 (control writes) extends this with the field types its commands require.
 */
class ProtobufWriter {
    private val output = ByteArrayOutputStream()

    fun varint(fieldNumber: Int, value: Long): ProtobufWriter {
        writeVarint((fieldNumber.toLong() shl 3) or WIRE_VARINT)
        writeVarint(value)
        return this
    }

    fun toBytes(): ByteArray = output.toByteArray()

    private fun writeVarint(value: Long) {
        var remaining = value
        while (true) {
            val sevenBits = (remaining and 0x7F).toInt()
            remaining = remaining ushr 7
            if (remaining == 0L) {
                output.write(sevenBits)
                return
            }
            output.write(sevenBits or 0x80)
        }
    }

    private companion object {
        const val WIRE_VARINT = 0L
    }
}
