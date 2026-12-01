package com.hfatech.artu.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.hfatech.artu.core.KeyProvider
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Where API keys and the activation token live: encrypted with an AES-256-GCM key that stays inside the Android
 * Keystore (it never leaves the phone's secure hardware and cannot be exported). The encrypted values sit in a
 * private preferences file that is excluded from backups. Values are never logged or shown again in full.
 */
class KeyVault(context: Context) : KeyProvider {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val cache = HashMap<String, String?>()

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    @Synchronized
    fun put(name: String, value: String?) {
        if (value.isNullOrBlank()) {
            prefs.edit().remove(name).apply()
            cache[name] = null
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val sealed = cipher.iv + cipher.doFinal(value.trim().toByteArray(Charsets.UTF_8))
        prefs.edit().putString(name, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
        cache[name] = value.trim()
    }

    @Synchronized
    override fun key(name: String): String? {
        if (cache.containsKey(name)) return cache[name]
        val stored = prefs.getString(name, null) ?: return null.also { cache[name] = null }
        val value = try {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw, 0, 12))
            String(cipher.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
        } catch (e: Exception) {
            null // the Keystore key was reset (e.g. after a restore): the owner types the key again
        }
        cache[name] = value
        return value
    }

    fun has(name: String) = !key(name).isNullOrBlank()

    /** For Settings: "gsk_…9f2c" — enough to recognise a key, never enough to use it. */
    fun hint(name: String): String {
        val k = key(name) ?: return ""
        return if (k.length <= 8) "••••" else k.take(4) + "…" + k.takeLast(4)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "artu_vault_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val RELAY = "HFA_RELAY_TOKEN"
    }
}
