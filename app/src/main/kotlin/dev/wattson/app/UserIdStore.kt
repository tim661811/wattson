package dev.wattson.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists the EcoFlow User ID encrypted at rest (design: secrets live only
 * on-device, encrypted). The AES-256/GCM key lives in the Android Keystore and
 * never leaves secure hardware; SharedPreferences holds only the ciphertext and
 * IV. Jetpack's EncryptedSharedPreferences is deprecated, hence this direct
 * Keystore implementation.
 */
class UserIdStore(context: Context) {
    private val preferences = context.getSharedPreferences("wattson_secrets", Context.MODE_PRIVATE)

    fun save(userId: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val ciphertext = cipher.doFinal(userId.toByteArray(Charsets.UTF_8))
        preferences.edit()
            .putString(KEY_INITIALIZATION_VECTOR, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .apply()
    }

    /**
     * The stored User ID, or null when nothing is stored or decryption fails.
     * When decryption can never succeed again (tampered ciphertext, or a key
     * permanently invalidated by an OS restore to a new device) the stored value
     * is also cleared, so onboarding runs again. Transient Keystore failures
     * return null WITHOUT clearing: the next attempt may succeed and a wipe
     * would force a needless re-login.
     */
    fun load(): String? {
        val initializationVector = preferences.getString(KEY_INITIALIZATION_VECTOR, null) ?: return null
        val ciphertext = preferences.getString(KEY_CIPHERTEXT, null) ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                keystoreKey(),
                GCMParameterSpec(GCM_TAG_BITS, Base64.decode(initializationVector, Base64.NO_WRAP)),
            )
            cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)).toString(Charsets.UTF_8)
        } catch (decryptionError: GeneralSecurityException) {
            val unrecoverable = decryptionError is AEADBadTagException ||
                decryptionError is KeyPermanentlyInvalidatedException
            if (unrecoverable) clear()
            null
        }
    }

    fun clear() {
        preferences.edit().remove(KEY_INITIALIZATION_VECTOR).remove(KEY_CIPHERTEXT).apply()
    }

    /**
     * No setUserAuthenticationRequired on purpose: the foreground service decrypts
     * the User ID headlessly while driving with the screen off, and an auth-bound
     * key would block that. StrongBox is also skipped (needs a per-device
     * availability fallback for a low-sensitivity identifier).
     */
    private fun keystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "wattson-user-id"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val KEY_INITIALIZATION_VECTOR = "user_id_iv"
        const val KEY_CIPHERTEXT = "user_id_ciphertext"
    }
}
