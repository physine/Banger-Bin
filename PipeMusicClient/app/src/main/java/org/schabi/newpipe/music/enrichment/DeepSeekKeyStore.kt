package org.schabi.newpipe.music.enrichment

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the DeepSeek API key encrypted with an AES-GCM key that stays in the Android Keystore.
 * Only ciphertext is written to app-private preferences; the key is never logged or backed up in
 * plain text. This follows the same security model as the existing GitHub sync token store.
 */
class DeepSeekKeyStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasKey(): Boolean = prefs.contains(KEY_API_KEY)

    /** Returns the saved key, or null when none is stored or the ciphertext cannot be decrypted. */
    fun read(): String? {
        val stored = prefs.getString(KEY_API_KEY, null) ?: return null
        return try {
            val (ivText, dataText) = stored.split(':', limit = 2).takeIf { it.size == 2 }
                ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(128, Base64.decode(ivText, Base64.NO_WRAP))
            )
            String(cipher.doFinal(Base64.decode(dataText, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "Stored DeepSeek key could not be decrypted: ${e.javaClass.simpleName}")
            null
        }
    }

    /** @return false when the keystore is unavailable; nothing is stored in that case. */
    fun write(apiKey: String): Boolean {
        val clean = apiKey.trim()
        if (clean.isEmpty()) {
            return false
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val data = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val value = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(data, Base64.NO_WRAP)
            prefs.edit().putString(KEY_API_KEY, value).commit()
        } catch (e: Exception) {
            Log.w(TAG, "DeepSeek key could not be encrypted: ${e.javaClass.simpleName}")
            false
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_API_KEY).commit()
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val TAG = "MusicEnrich"
        const val PREFS = "pipemusic_deepseek_secret"
        const val KEY_API_KEY = "deepseek_api_key"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "pipemusic_deepseek_api"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
