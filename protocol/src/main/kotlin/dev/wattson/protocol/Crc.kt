package dev.wattson.protocol

/**
 * The two CRC variants used by the EcoFlow BLE "V2" protocol framing.
 *
 * Ported from the `fastcrc` usage in rabits/ef-ble-reverse (`crc8.smbus`,
 * `crc16.arc`). See NOTICE for attribution.
 */
object Crc {
    /** CRC-8/SMBUS: poly 0x07, init 0x00, no reflection, no final xor. */
    fun crc8Smbus(data: ByteArray): Int {
        var crc = 0
        for (byte in data) {
            crc = crc xor (byte.toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 0x80 != 0) {
                    ((crc shl 1) xor 0x07) and 0xFF
                } else {
                    (crc shl 1) and 0xFF
                }
            }
        }
        return crc
    }

    /** CRC-16/ARC: poly 0x8005, init 0x0000, reflected in/out, no final xor. */
    fun crc16Arc(data: ByteArray): Int {
        var crc = 0
        for (byte in data) {
            crc = crc xor (byte.toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 0x0001 != 0) {
                    (crc ushr 1) xor 0xA001
                } else {
                    crc ushr 1
                }
            }
        }
        return crc and 0xFFFF
    }
}
