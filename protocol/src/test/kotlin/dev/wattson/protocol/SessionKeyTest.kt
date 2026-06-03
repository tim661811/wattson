package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertEquals

class SessionKeyTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun loadsBundledLoginKey() {
        assertEquals(65280, LoginKey.bytes.size)
    }

    @Test
    fun derivesReferenceSessionKey() {
        // Reference computed independently in Python from the real login_key.bin.
        val seed = hex("0503")
        val srand = hex("000102030405060708090a0b0c0d0e0f")
        assertEquals(
            "1b5bc234c648130095ffa1bb39872fee",
            hexOf(SessionKey.derive(seed, srand, LoginKey.bytes)),
        )
    }
}
