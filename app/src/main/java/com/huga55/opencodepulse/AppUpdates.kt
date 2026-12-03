package com.huga55.opencodepulse

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AppUpdate(
    val version: String,
    val downloadUrl: String,
)

object AppUpdates {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun findUpdate(currentVersion: String): AppUpdate? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/${BuildConfig.GITHUB_REPOSITORY}/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "OpenCode-Pulse-Android")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) throw IllegalStateException("GitHub update check failed (${response.code}).")
            val release = JSONObject(response.body?.string().orEmpty())
            val tag = release.optString("tag_name").removePrefix("v")
            if (!isNewer(tag, currentVersion)) return@withContext null
            val assets = release.optJSONArray("assets") ?: return@withContext null
            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                val name = asset.optString("name")
                val url = asset.optString("browser_download_url")
                if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                    return@withContext AppUpdate(tag, url)
                }
            }
            null
        }
    }

    suspend fun download(context: Context, update: AppUpdate, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(update.downloadUrl).header("User-Agent", "OpenCode-Pulse-Android").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IllegalStateException("APK download failed (${response.code}).")
                val body = response.body ?: throw IllegalStateException("GitHub returned an empty APK.")
                val destination = File(context.getExternalFilesDir("Download"), "OpenCode-Pulse-${update.version}.apk")
                destination.parentFile?.mkdirs()
                body.byteStream().use { input ->
                    FileOutputStream(destination).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var received = 0L
                        val total = body.contentLength()
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            received += count
                            if (total > 0) onProgress(((received * 100) / total).toInt())
                        }
                        output.fd.sync()
                    }
                }
                destination
            }
        }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(intent)
    }

    fun canRequestInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    private fun isNewer(candidate: String, current: String): Boolean {
        val candidateParts = candidate.split(".").map { it.toIntOrNull() ?: return false }
        val currentParts = current.split(".").map { it.toIntOrNull() ?: return false }
        for (index in 0 until maxOf(candidateParts.size, currentParts.size)) {
            val candidatePart = candidateParts.getOrElse(index) { 0 }
            val currentPart = currentParts.getOrElse(index) { 0 }
            if (candidatePart != currentPart) return candidatePart > currentPart
        }
        return false
    }
}
