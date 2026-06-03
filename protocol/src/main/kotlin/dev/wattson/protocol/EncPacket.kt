package dev.wattson.protocol

import java.io.ByteArrayOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The outer transport frame of the EcoFlow BLE "V2" protocol (prefix 0x5A5A).
 *
 * Wraps a (optionally AES-CBC encrypted) payload with a frame-type byte and a
 * CRC16. Ported from rabits/ef-ble-reverse `EncPacket` (Apache-2.0; see NOTICE).
 *
 * When [encKey] and [iv] are both null the payload is sent in the clear (used
 * for the initial key-exchange command frames); otherwise it is AES-CBC encrypted
 * with PKCS7 padding (the session/shared key).
 */
class EncPacket(
    private val frameType: Int,
    @Suppress("unused") private val payloadType: Int,
    private val payload: ByteArray,
    private val encKey: ByteArray? = null,
    private val iv: ByteArray? = null,
) {
    fun encryptPayload(): ByteArray {
        if (encKey == null && iv == null) return payload
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(payload)
    }

    fun toBytes(): ByteArray {
        val body = encryptPayload()
        val output = ByteArrayOutputStream()
        output.write(0x5A)
        output.write(0x5A)
        output.write((frameType shl 4) and 0xFF)
        output.write(0x01) // fixed unknown byte
        writeUInt16LE(output, body.size + 2) // +2 for the trailing CRC16
        output.write(body)
        writeUInt16LE(output, Crc.crc16Arc(output.toByteArray()))
        return output.toByteArray()
    }

    companion object {
        const val FRAME_TYPE_COMMAND = 0x00
        const val FRAME_TYPE_PROTOCOL = 0x01
        const val FRAME_TYPE_PROTOCOL_INT = 0x10

        const val PAYLOAD_TYPE_VX_PROTOCOL = 0x00
        const val PAYLOAD_TYPE_ODM_PROTOCOL = 0x04
    }
}
