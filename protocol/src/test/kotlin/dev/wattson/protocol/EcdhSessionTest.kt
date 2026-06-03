package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertEquals

class EcdhSessionTest {
    private fun hexOf(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun publicKeyIs40Bytes() {
        // SECP160r1: 20-byte X || 20-byte Y.
        assertEquals(40, EcdhSession.generate().publicKey.size)
    }

    @Test
    fun bothPartiesDeriveSameSharedKeyAndIv() {
        val ours = EcdhSession.generate()
        val theirs = EcdhSession.generate()

        val a = ours.deriveShared(theirs.publicKey)
        val b = theirs.deriveShared(ours.publicKey)

        assertEquals(hexOf(b.key), hexOf(a.key))
        assertEquals(hexOf(b.iv), hexOf(a.iv))
        assertEquals(16, a.key.size)
        assertEquals(16, a.iv.size)
    }
}
