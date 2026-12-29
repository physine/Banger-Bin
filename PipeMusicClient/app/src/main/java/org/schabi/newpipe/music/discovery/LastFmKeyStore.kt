package org.schabi.newpipe.music.discovery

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
 * Stores the optional Last.fm API key encrypted with an Android Keystore AES-GCM key. Only
 * ciphertext is written to app-private preferences; the key is never logged.
 */
class LastFmKeyStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasKey(): Boolean = prefs.contains(KEY_API_KEY)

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
        } catch (error: Exception) {
            Log.w(TAG, "Stored Last.fm key could not be decrypted: ${error.javaClass.simpleName}")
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
        } catch (error: Exception) {
            Log.w(TAG, "Last.fm key could not be encrypted: ${error.javaClass.simpleName}")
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
        const val TAG = "MusicDiscovery"
        const val PREFS = "pipemusic_discovery_secret"
        const val KEY_API_KEY = "lastfm_api_key"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "pipemusic_lastfm_api"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
