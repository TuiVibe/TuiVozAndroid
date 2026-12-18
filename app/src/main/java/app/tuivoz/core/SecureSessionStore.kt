/** Keystore-backed session token store. */
package app.tuivoz.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureSessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tuivoz_secure", Context.MODE_PRIVATE)

    fun getToken(): String? {
        val encrypted = prefs.getString(KEY_TOKEN, null) ?: return null
        return try {
            decrypt(encrypted)
        } catch (_: Exception) {
            prefs.edit().remove(KEY_TOKEN).apply()
            null
        }
    }

    fun setToken(token: String?) {
        if (token.isNullOrBlank()) {
            prefs.edit().remove(KEY_TOKEN).apply()
            return
        }
        try {
            prefs.edit().putString(KEY_TOKEN, encrypt(token)).apply()
        } catch (_: Exception) {
            prefs.edit().remove(KEY_TOKEN).apply()
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivSize = 12
        if (combined.size <= ivSize) throw IllegalArgumentException("bad token")
        val iv = combined.copyOfRange(0, ivSize)
        val ciphertext = combined.copyOfRange(ivSize, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    companion object {
        private const val ALIAS = "tuivoz_session_key"
        private const val KEY_TOKEN = "session_token"
    }
}
