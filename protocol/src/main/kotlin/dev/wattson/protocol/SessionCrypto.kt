package dev.wattson.protocol

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-CBC (PKCS7) used for both the shared-key and session-key payloads.
 * Ported from rabits/ef-ble-reverse `decryptShared`/`decryptSession`/`encryptSession`
 * (Apache-2.0; see NOTICE).
 */
object AesCbc {
    fun encrypt(plaintext: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(plaintext)
    }

    fun decrypt(ciphertext: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(ciphertext)
    }
}

/**
 * The auto-authentication payload: uppercase-hex of MD5(userId + serial), encoded
 * as ASCII. Ported from rabits/ef-ble-reverse `autoAuthentication` (Apache-2.0).
 */
object Auth {
    fun payload(userId: String, serial: String): ByteArray {
        val digest = MessageDigest.getInstance("MD5").digest((userId + serial).toByteArray(Charsets.US_ASCII))
        val upperHex = digest.joinToString("") { "%02X".format(it) }
        return upperHex.toByteArray(Charsets.US_ASCII)
    }
}
