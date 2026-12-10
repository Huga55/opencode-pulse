package com.huga55.opencodepulse

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

data class PairingTarget(
    val host: String,
    val port: Int,
    val code: String,
    val fingerprint: String,
    val hosts: List<String> = emptyList(),
) {
    fun endpoints(): List<String> = (listOf(host) + hosts).map(String::trim).filter(String::isNotBlank).distinct()
}

object PairingClient {
    fun parseQr(payload: String): PairingTarget {
        val json = JSONObject(payload)
        require(json.optInt("version") == 1) { "Unsupported pairing QR code." }
        val host = json.getString("host")
        val port = json.getInt("port")
        val code = json.getString("code")
        val fingerprint = json.getString("fingerprint")
        validate(host, port, code, fingerprint)
        val hosts = buildList {
            val array = json.optJSONArray("hosts")
            if (array != null) {
                for (index in 0 until array.length()) {
                    val value = array.optString(index).trim()
                    if (value.isNotBlank()) add(value)
                }
            }
        }
        return PairingTarget(host, port, code, fingerprint, hosts)
    }

    suspend fun pair(target: PairingTarget, deviceName: String): PairingCredentials = withContext(Dispatchers.IO) {
        validate(target.host, target.port, target.code, target.fingerprint)
        val client = pinnedClient(target.fingerprint)
        val payload = JSONObject()
            .put("code", target.code)
            .put("deviceName", deviceName)
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        var lastError: Exception? = null
        for (host in target.endpoints()) {
            try {
                val request = Request.Builder()
                    .url("https://$host:${target.port}/pair")
                    .post(payload)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val detail = response.body?.string()?.let { JSONObject(it).optString("error") }
                        throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "Pairing failed (${response.code}).")
                    }
                    val result = JSONObject(response.body?.string().orEmpty())
                    return@withContext PairingCredentials(
                        host = host,
                        port = target.port,
                        fingerprint = target.fingerprint,
                        deviceId = result.getString("deviceId"),
                        token = result.getString("token"),
                        hosts = target.endpoints(),
                    )
                }
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw lastError ?: IllegalStateException("Pairing failed.")
    }

    fun pinnedClient(fingerprint: String): OkHttpClient {
        val expected = fingerprint.filterNot(Char::isWhitespace).uppercase()
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val certificate = chain?.firstOrNull() ?: throw CertificateException("Desktop did not provide a certificate.")
                val actual = MessageDigest.getInstance("SHA-256")
                    .digest(certificate.encoded)
                    .joinToString("") { "%02X".format(it) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw CertificateException("Desktop certificate fingerprint did not match.")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), SecureRandom())
        }
        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    private fun validate(host: String, port: Int, code: String, fingerprint: String) {
        require(host.isNotBlank() && host.length <= 253) { "Enter a valid desktop address." }
        require(port in 1..65535) { "Enter a valid port." }
        require(code.filterNot { it.isWhitespace() || it == '-' }.matches(Regex("[A-HJ-NP-Z2-9]{8}", RegexOption.IGNORE_CASE))) {
            "Enter the 8-character pairing code."
        }
        require(fingerprint.filterNot(Char::isWhitespace).matches(Regex("[A-F0-9]{64}", RegexOption.IGNORE_CASE))) {
            "Enter the 64-character certificate fingerprint."
        }
    }
}
