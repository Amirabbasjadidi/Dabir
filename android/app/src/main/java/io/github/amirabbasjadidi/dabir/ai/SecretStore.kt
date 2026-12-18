package io.github.amirabbasjadidi.dabir.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The AI API key, encrypted with an AES-256-GCM key that lives in the Android Keystore and cannot be exported.
 * Only the ciphertext is stored, in "secure.xml", which is excluded from backups (res/xml/backup_rules.xml).
 */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("secure", Context.MODE_PRIVATE)
    private val alias = "dabir_api_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }

    private val _keySet = MutableStateFlow(prefs.contains("api_key"))
    /** Whether a key is saved (the UI enables AI features with it). */
    val keySet: StateFlow<Boolean> = _keySet

    fun setApiKey(value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ct = cipher.doFinal(value.trim().toByteArray())
        prefs.edit(commit = true) {
            putString("api_key", Base64.encodeToString(ct, Base64.NO_WRAP))
            putString("api_key_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
        }
        _keySet.value = true
    }

    /** Null when none is saved, or when it cannot be decrypted (Keystore key gone, e.g. after a device restore). */
    fun apiKey(): String? {
        val ct = prefs.getString("api_key", null) ?: return null
        val iv = prefs.getString("api_key_iv", null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                .apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))) }
            String(cipher.doFinal(Base64.decode(ct, Base64.NO_WRAP)))
        }.getOrNull()
    }

    fun clear() {
        prefs.edit(commit = true) { remove("api_key"); remove("api_key_iv") }
        _keySet.value = false
    }
}
