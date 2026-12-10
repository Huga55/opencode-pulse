package com.huga55.opencodepulse

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PairingCredentials(
    val host: String,
    val port: Int,
    val fingerprint: String,
    val deviceId: String,
    val token: String,
    val hosts: List<String> = emptyList(),
) {
    fun endpoints(): List<String> = (listOf(host) + hosts).map(String::trim).filter(String::isNotBlank).distinct()
}

object SecureStorage {
    private const val KEY_ALIAS = "opencode-pulse-pairing-v1"
    private const val PREFS = "pairing"
    private const val CREDENTIALS = "encrypted"

    fun load(context: Context): PairingCredentials? {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CREDENTIALS, null) ?: return null
        val data = Base64.decode(encoded, Base64.NO_WRAP)
        val iv = data.copyOfRange(0, 12)
        val encrypted = data.copyOfRange(12, data.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val json = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        val hosts = buildList {
            val array = json.optJSONArray("hosts")
            if (array != null) {
                for (index in 0 until array.length()) {
                    val value = array.optString(index).trim()
                    if (value.isNotBlank()) add(value)
                }
            }
        }
        return PairingCredentials(
            host = json.getString("host"),
            port = json.getInt("port"),
            fingerprint = json.getString("fingerprint"),
            deviceId = json.getString("deviceId"),
            token = json.getString("token"),
            hosts = hosts,
        )
    }

    fun save(context: Context, credentials: PairingCredentials) {
        val hosts = org.json.JSONArray()
        credentials.endpoints().forEach { hosts.put(it) }
        val json = JSONObject()
            .put("host", credentials.host)
            .put("hosts", hosts)
            .put("port", credentials.port)
            .put("fingerprint", credentials.fingerprint)
            .put("deviceId", credentials.deviceId)
            .put("token", credentials.token)
            .toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        val data = cipher.iv + encrypted
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(CREDENTIALS, Base64.encodeToString(data, Base64.NO_WRAP))
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(CREDENTIALS).apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }
}
