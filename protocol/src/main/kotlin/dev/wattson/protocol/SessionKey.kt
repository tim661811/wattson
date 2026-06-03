package dev.wattson.protocol

import java.security.MessageDigest

/** The bundled static EcoFlow login key (a 65280-byte lookup table). */
object LoginKey {
    val bytes: ByteArray by lazy {
        LoginKey::class.java.getResourceAsStream("/login_key.bin")
            ?.use { it.readBytes() }
            ?: error("login_key.bin resource missing")
    }
}

/**
 * Derives the AES session key from the device-supplied seed + srand and the
 * static login key. Ported from rabits/ef-ble-reverse `genSessionKey`
 * (Apache-2.0; see NOTICE).
 *
 * The original reads two little-endian u64s from the login key and two from
 * srand, then re-packs them little-endian before hashing; that round-trip is the
 * identity, so the hashed buffer is simply `loginKey[pos..pos+16] + srand[0..16]`.
 */
object SessionKey {
    fun derive(seed: ByteArray, srand: ByteArray, loginKey: ByteArray): ByteArray {
        val position = (seed[0].toInt() and 0xFF) * 0x10 +
            (((seed[1].toInt() and 0xFF) - 1) and 0xFF) * 0x100
        val buffer = ByteArray(32)
        System.arraycopy(loginKey, position, buffer, 0, 16)
        System.arraycopy(srand, 0, buffer, 16, 16)
        return MessageDigest.getInstance("MD5").digest(buffer)
    }
}
