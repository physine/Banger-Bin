package org.schabi.newpipe.music.sync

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
 * Keeps the GitHub token encrypted with an AES key that never leaves the Android Keystore. Only
 * the ciphertext is written to the app's private preferences, and it is excluded from backups
 * because the key cannot be restored on another device anyway.
 */
class SecureTokenStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasToken(): Boolean = prefs.contains(KEY_TOKEN)

    /** Returns the stored token, or null when there is none or it can no longer be decrypted. */
    fun read(): String? {
        val stored = prefs.getString(KEY_TOKEN, null) ?: return null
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
            Log.w(TAG, "Stored GitHub token could not be decrypted: ${e.javaClass.simpleName}")
            null
        }
    }

    /** @return false when the keystore is unavailable; nothing is stored in that case. */
    fun write(token: String): Boolean = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val value = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(data, Base64.NO_WRAP)
        prefs.edit().putString(KEY_TOKEN, value).commit()
    } catch (e: Exception) {
        Log.w(TAG, "GitHub token could not be encrypted: ${e.javaClass.simpleName}")
        false
    }

    fun clear() {
        prefs.edit().remove(KEY_TOKEN).commit()
        runCatching {
            KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
        }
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
        const val TAG = "MusicSync"
        const val PREFS = "pipemusic_sync_secret"
        const val KEY_TOKEN = "github_token"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "pipemusic_github_sync"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
