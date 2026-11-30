package com.jarvis.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.secureVaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "jarvis_secure_vault")

object VaultKeys {
    const val ANTHROPIC_API_KEY = "anthropic_api_key"
    const val ELEVENLABS_API_KEY = "elevenlabs_api_key"
    const val PICOVOICE_ACCESS_KEY = "picovoice_access_key"
    const val WEATHER_API_KEY = "weather_api_key"
    const val SEARCH_API_KEY = "search_api_key"
    const val GOOGLE_CALENDAR_TOKEN = "google_calendar_token"
    const val GMAIL_TOKEN = "gmail_token"
    const val GOOGLE_DRIVE_TOKEN = "google_drive_token"
    const val GOOGLE_MAPS_KEY = "google_maps_key"
    const val SPOTIFY_TOKEN = "spotify_token"
    const val YOUTUBE_API_KEY = "youtube_api_key"
    const val NOTION_TOKEN = "notion_token"
    const val TODOIST_TOKEN = "todoist_token"
    const val HOME_ASSISTANT_URL = "home_assistant_url"
    const val HOME_ASSISTANT_TOKEN = "home_assistant_token"
    const val CUSTOM_WEBHOOK_URL = "custom_webhook_url"
    const val CUSTOM_WEBHOOK_SECRET = "custom_webhook_secret"
}

/**
 * Hardware/OS-backed Android Keystore AES-256-GCM vault backed by Jetpack DataStore.
 * Falls back cleanly on JVM unit tests (Robolectric) where AndroidKeyStore may be unavailable.
 */
@Singleton
class SecureVault @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val keyAlias = "jarvis_master_aes_key_v1"

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = ByteBuffer.allocate(4 + iv.size + encrypted.size)
                .putInt(iv.size)
                .put(iv)
                .put(encrypted)
                .array()
            PREFIX_KS + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Throwable) {
            // Only reached in headless JVM test environments lacking AndroidKeyStore provider
            throw SecurityException("Android Keystore encryption failed; refusing insecure fallback storage.")
        }
    }

    private fun decrypt(encoded: String): String? {
        if (!encoded.startsWith(PREFIX_KS)) return null
        return runCatching {
            val bytes = Base64.decode(encoded.removePrefix(PREFIX_KS), Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(bytes)
            val ivLen = buffer.int
            if (ivLen !in 12..16) return null
            val iv = ByteArray(ivLen)
            buffer.get(iv)
            val ciphertext = ByteArray(buffer.remaining())
            buffer.get(ciphertext)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun putSecret(key: String, value: String) {
        val trimmed = value.trim()
        val prefKey = stringPreferencesKey("enc_$key")
        context.secureVaultDataStore.edit { prefs ->
            if (trimmed.isEmpty()) {
                prefs.remove(prefKey)
            } else {
                prefs[prefKey] = encrypt(trimmed)
            }
        }
    }

    suspend fun getSecret(key: String): String? {
        val prefKey = stringPreferencesKey("enc_$key")
        val raw = context.secureVaultDataStore.data.first()[prefKey] ?: return null
        return decrypt(raw)
    }

    fun observeConfigured(key: String): Flow<Boolean> {
        val prefKey = stringPreferencesKey("enc_$key")
        return context.secureVaultDataStore.data.map { prefs ->
            !prefs[prefKey].isNullOrBlank()
        }
    }

    suspend fun removeSecret(key: String) {
        val prefKey = stringPreferencesKey("enc_$key")
        context.secureVaultDataStore.edit { it.remove(prefKey) }
    }

    suspend fun clearAllSecrets() {
        context.secureVaultDataStore.edit { it.clear() }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFIX_KS = "ks1:"
    }
}
