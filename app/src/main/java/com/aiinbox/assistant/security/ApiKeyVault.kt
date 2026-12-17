package com.aiinbox.assistant.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class ApiKeyVault(context: Context) {
    private val prefs = context.getSharedPreferences("ai_secrets", Context.MODE_PRIVATE)
    private val alias = "ai_inbox_api_key_v1"

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun createKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(spec)
        }.generateKey()
    }

    @Synchronized
    fun saveApiKey(apiKey: String, endpoint: String) {
        require(apiKey.isNotBlank() && apiKey.all { it.code in 33..126 })
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyStore().getKey(alias, null) as? SecretKey ?: createKey())
        cipher.updateAAD(endpoint.toByteArray())
        val encrypted = cipher.doFinal(apiKey.toByteArray())
        check(prefs.edit().putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
    }

    @Synchronized
    fun getApiKey(endpoint: String): String? = runCatching {
        val key = keyStore().getKey(alias, null) as? SecretKey ?: return null
        fun decode(name: String) = Base64.decode(requireNotNull(prefs.getString(name, null)), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, decode("iv")))
        cipher.updateAAD(endpoint.toByteArray())
        String(cipher.doFinal(decode("ciphertext")), Charsets.UTF_8)
    }.getOrNull()

    fun hasApiKey() = prefs.contains("ciphertext") && prefs.contains("iv")
    fun maskedPreview() = if (hasApiKey()) "••••••••" else "未保存"

    @Synchronized
    fun clearApiKey() {
        check(prefs.edit().clear().commit())
        keyStore().deleteEntry(alias)
    }
}
