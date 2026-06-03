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

        val sharedFromOurs = ours.deriveShared(theirs.publicKey)
        val sharedFromTheirs = theirs.deriveShared(ours.publicKey)

        assertEquals(hexOf(sharedFromTheirs.key), hexOf(sharedFromOurs.key))
        assertEquals(hexOf(sharedFromTheirs.iv), hexOf(sharedFromOurs.iv))
        assertEquals(16, sharedFromOurs.key.size)
        assertEquals(16, sharedFromOurs.iv.size)
    }
}
