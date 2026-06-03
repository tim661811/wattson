package dev.wattson.protocol

import java.io.ByteArrayOutputStream

/**
 * The inner application frame of the EcoFlow BLE "V2" protocol (prefix 0xAA).
 *
 * Carries a routed command (src/dst/cmdSet/cmdId) and a payload, wrapped with a
 * header CRC8 and a whole-frame CRC16. Ported from rabits/ef-ble-reverse
 * `Packet` (Apache-2.0; see NOTICE).
 */
class Packet(
    val src: Int,
    val dst: Int,
    val cmdSet: Int,
    val cmdId: Int,
    val payload: ByteArray = ByteArray(0),
    val dsrc: Int = 1,
    val ddst: Int = 1,
    val version: Int = 3,
    val seq: ByteArray = ByteArray(4),
    val productId: Int = 0,
) {
    fun toBytes(): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(PREFIX)
        output.write(version and 0xFF)
        writeUInt16LE(output, payload.size)
        // Header CRC8 over the 4 bytes written so far.
        output.write(Crc.crc8Smbus(output.toByteArray()))
        output.write(productByte())
        output.write(seq)
        output.write(byteArrayOf(0x00, 0x00)) // static zeroes
        output.write(src and 0xFF)
        output.write(dst and 0xFF)
        output.write(dsrc and 0xFF)
        output.write(ddst and 0xFF)
        output.write(cmdSet and 0xFF)
        output.write(cmdId and 0xFF)
        output.write(payload)
        writeUInt16LE(output, Crc.crc16Arc(output.toByteArray()))
        return output.toByteArray()
    }

    private fun productByte(): Int = if (productId >= 0) 0x0D else 0x0C

    companion object {
        const val PREFIX = 0xAA

        fun fromBytes(data: ByteArray, isXor: Boolean = false): Packet? {
            if (data.size < 20) return null
            if (data[0].toInt() and 0xFF != PREFIX) return null

            val version = data[1].toInt() and 0xFF
            val payloadLength = readUInt16LE(data, 2)

            if (version == 3) {
                val expectedCrc = readUInt16LE(data, data.size - 2)
                if (Crc.crc16Arc(data.copyOfRange(0, data.size - 2)) != expectedCrc) return null
            }
            if (Crc.crc8Smbus(data.copyOfRange(0, 4)) != (data[4].toInt() and 0xFF)) return null

            val seq = data.copyOfRange(6, 10)
            val src = data[12].toInt() and 0xFF
            val dst = data[13].toInt() and 0xFF
            val dsrc = data[14].toInt() and 0xFF
            val ddst = data[15].toInt() and 0xFF
            val cmdSet = data[16].toInt() and 0xFF
            val cmdId = data[17].toInt() and 0xFF

            var payload = ByteArray(0)
            if (payloadLength > 0) {
                payload = data.copyOfRange(18, 18 + payloadLength)
                if (isXor && seq[0].toInt() != 0) {
                    val mask = seq[0]
                    payload = ByteArray(payload.size) { (payload[it].toInt() xor mask.toInt()).toByte() }
                }
                if (version == 19 && payload.size >= 2 &&
                    payload[payload.size - 2] == 0xBB.toByte() && payload[payload.size - 1] == 0xBB.toByte()
                ) {
                    payload = payload.copyOfRange(0, payload.size - 2)
                }
            }

            return Packet(src, dst, cmdSet, cmdId, payload, dsrc, ddst, version, seq)
        }
    }
}

internal fun writeUInt16LE(output: ByteArrayOutputStream, value: Int) {
    output.write(value and 0xFF)
    output.write((value ushr 8) and 0xFF)
}

internal fun readUInt16LE(data: ByteArray, offset: Int): Int =
    (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
