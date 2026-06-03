package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertEquals

class SessionCryptoTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private val key = hex("000102030405060708090a0b0c0d0e0f")
    private val iv = hex("101112131415161718191a1b1c1d1e1f")

    @Test
    fun encryptThenDecryptRoundTrips() {
        val plaintext = "wattson-session-frame".toByteArray()
        val decrypted = AesCbc.decrypt(AesCbc.encrypt(plaintext, key, iv), key, iv)
        assertEquals(hexOf(plaintext), hexOf(decrypted))
    }

    @Test
    fun decryptMatchesEncPacketEncryption() {
        // EncPacket encrypts its payload the same way; decrypt must invert it.
        val payload = hex("aa03020001020304")
        val encrypted = EncPacket(
            EncPacket.FRAME_TYPE_PROTOCOL, EncPacket.PAYLOAD_TYPE_VX_PROTOCOL, payload, key, iv,
        ).encryptPayload()
        assertEquals(hexOf(payload), hexOf(AesCbc.decrypt(encrypted, key, iv)))
    }

    @Test
    fun buildsAuthPayloadAsUppercaseHexMd5Ascii() {
        // Synthetic id/serial (never the real account values).
        val payload = Auth.payload(userId = "1234567890123456789", serial = "TEST1234567890AB")
        assertEquals("8DD6178614EF3E1AD82962458FE2CE6F", String(payload, Charsets.US_ASCII))
    }
}
