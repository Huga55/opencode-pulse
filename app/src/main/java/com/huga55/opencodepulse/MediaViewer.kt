package com.huga55.opencodepulse

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.ExifInterface
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

private val ViewerAccent = Color(0xFFC7F36B)
private val ViewerMuted = Color(0xFF9097A1)

enum class LocalMediaKind { Image, Video }

data class LocalMediaRef(
    val projectName: String,
    val path: String,
    val label: String,
    val kind: LocalMediaKind,
)

data class MediaViewerSelection(
    val items: List<LocalMediaRef>,
    val index: Int,
)

private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "avif", "heic", "heif")
private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "m4v", "mov", "ogv", "mkv", "3gp")

fun mediaKindForPath(path: String): LocalMediaKind? {
    val clean = path.substringBefore('?').substringBefore('#').trimEnd('/')
    val dot = clean.lastIndexOf('.')
    if (dot < 0) return null
    return when (clean.substring(dot + 1).lowercase(Locale.ROOT)) {
        in IMAGE_EXTENSIONS -> LocalMediaKind.Image
        in VIDEO_EXTENSIONS -> LocalMediaKind.Video
        else -> null
    }
}

/**
 * Turns a link destination from an agent reply into a project-local media reference.
 * Supports relative paths, Markdown file titles, file:// URIs and desktop-style ocfile:// links.
 */
fun resolveLocalMediaReference(rawDestination: String, defaultProject: String, preferredLabel: String? = null): LocalMediaRef? {
    var destination = rawDestination.trim()
    if (destination.isEmpty()) return null
    if (destination.startsWith("<")) {
        val end = destination.indexOf('>')
        if (end <= 1) return null
        destination = destination.substring(1, end)
    } else {
        val withTitle = Regex("^(.+?)\\s+[\"'][^\"']*[\"']$").matchEntire(destination)
        if (withTitle != null) destination = withTitle.groupValues[1].trim()
    }
    if (destination.isEmpty()) return null

    var project = defaultProject
    var path = destination
    val isOcfile = destination.startsWith("ocfile://", ignoreCase = true)
    val isFileUri = destination.startsWith("file://", ignoreCase = true)
    if (!isOcfile && !isFileUri && destination.contains("://")) return null
    if (isOcfile) {
        val uri = runCatching { Uri.parse(destination) }.getOrNull() ?: return null
        project = uri.getQueryParameter("project")?.takeIf { it.isNotBlank() } ?: defaultProject
        path = uri.getQueryParameter("path") ?: return null
    } else if (isFileUri) {
        val uri = runCatching { Uri.parse(destination) }.getOrNull() ?: return null
        path = uri.path ?: return null
        if (path.matches(Regex("^/[A-Za-z]:/.*"))) path = path.substring(1)
    } else {
        val scheme = Regex("^([A-Za-z][A-Za-z0-9+.-]*):").find(destination)?.groupValues?.get(1)
        val isWindowsDrive = Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(destination)
        if (scheme != null && !isWindowsDrive) return null
        path = runCatching { Uri.decode(destination) }.getOrDefault(destination)
    }
    if (!isOcfile && !isFileUri) {
        path = path.substringBefore('?').substringBefore('#')
    }
    path = path.replace('\\', '/').trim()
    while (path.startsWith("./")) path = path.substring(2)
    if (path.isEmpty() || path.contains('\u0000')) return null
    val kind = mediaKindForPath(path) ?: return null
    val fallbackName = path.substringAfterLast('/').ifBlank { path }
    val label = preferredLabel?.trim()?.takeIf { it.isNotBlank() } ?: fallbackName
    return LocalMediaRef(project, path, label, kind)
}

object MediaClient {
    private const val CACHE_DIR = "media-viewer"
    private const val MAX_CACHE_BYTES = 200L * 1024 * 1024
    private const val MAX_CACHE_AGE_MS = 7L * 24 * 60 * 60 * 1000
    private const val FRESH_CACHE_MS = 2L * 60 * 1000
    private const val STALE_TEMP_MS = 60L * 60 * 1000
    private const val MAX_DOWNLOAD_ATTEMPTS = 5
    private const val HOST_FAILURE_BACKOFF_MS = 30L * 1000
    private const val MEDIA_PREFS = "media_client"
    private const val RETRY_BASE_DELAY_MS = 500L
    private const val RETRY_MAX_DELAY_MS = 4_000L

    private data class CacheEntry(val key: String, val files: List<File>, val bytes: Long, val touched: Long)
    private data class ContentRange(val start: Long, val end: Long, val total: Long)

    @Volatile private var clientFingerprint: String? = null
    @Volatile private var client: OkHttpClient? = null
    private val hostFailures = mutableMapOf<String, Long>()

    @Synchronized
    private fun mediaClient(fingerprint: String): OkHttpClient {
        val existing = client
        if (existing != null && clientFingerprint == fingerprint) return existing
        val created = PairingClient.pinnedClient(fingerprint).newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
        clientFingerprint = fingerprint
        client = created
        return created
    }

    private fun parseContentRange(header: String?): ContentRange? {
        val value = header?.trim() ?: return null
        val match = Regex("^bytes (\\d+)-(\\d+)/(\\d+|\\*)$").matchEntire(value) ?: return null
        return ContentRange(
            start = match.groupValues[1].toLong(),
            end = match.groupValues[2].toLong(),
            total = match.groupValues[3].toLongOrNull() ?: -1L,
        )
    }

    @Synchronized
    private fun orderedEndpoints(context: Context, credentials: PairingCredentials): List<String> {
        val endpoints = credentials.endpoints()
        if (endpoints.isEmpty()) return endpoints
        val prefs = context.applicationContext.getSharedPreferences(MEDIA_PREFS, Context.MODE_PRIVATE)
        val preferred = prefs.getString("preferred_host:${credentials.deviceId}", null)
        val now = System.currentTimeMillis()
        val healthy = endpoints.filter { (hostFailures[it] ?: 0L) <= now }
        val ordered = mutableListOf<String>()
        if (preferred != null && preferred in endpoints && (hostFailures[preferred] ?: 0L) <= now) ordered += preferred
        ordered += healthy.filter { it != preferred }
        ordered += endpoints.filter { it !in ordered }
        return ordered.distinct()
    }

    @Synchronized
    private fun markHostSuccess(context: Context, deviceId: String, host: String) {
        hostFailures.remove(host)
        context.applicationContext.getSharedPreferences(MEDIA_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("preferred_host:$deviceId", host)
            .apply()
    }

    @Synchronized
    private fun markHostFailure(host: String) {
        hostFailures[host] = System.currentTimeMillis() + HOST_FAILURE_BACKOFF_MS
    }

    private fun writeDownloadMeta(metaFile: File, etag: String?, total: Long, projectName: String, path: String) {
        val json = JSONObject()
            .put("etag", etag.orEmpty())
            .put("total", total)
            .put("project", projectName)
            .put("path", path)
        metaFile.writeText(json.toString())
    }

    suspend fun fetch(
        context: Context,
        projectName: String,
        path: String,
        onProgress: (Float?) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR).apply { mkdirs() }
        val key = sha256("$projectName\u0000$path")
        pruneCache(cacheDir, keepKey = key)
        val target = File(cacheDir, key + extensionOf(path))
        val etagFile = File(cacheDir, "$key.etag")
        val partial = File(cacheDir, "$key.download")
        val partialMetaFile = File(cacheDir, "$key.download.meta")
        val now = System.currentTimeMillis()
        if (target.isFile && target.length() > 0 && now - target.lastModified() <= FRESH_CACHE_MS) {
            target.setLastModified(now)
            withContext(Dispatchers.Main) { onProgress(1f) }
            return@withContext target
        }
        if (target.isFile && (target.length() == 0L || now - target.lastModified() > MAX_CACHE_AGE_MS)) {
            target.delete()
            etagFile.delete()
        }
        if (partial.isFile && now - partial.lastModified() > MAX_CACHE_AGE_MS) {
            partial.delete()
            partialMetaFile.delete()
        }
        val hasUsableCache = target.isFile && target.length() > 0
        val cachedEtag = if (hasUsableCache && etagFile.isFile) {
            etagFile.readText().trim().takeIf { it.isNotEmpty() }
        } else null
        val credentials = SecureStorage.load(context.applicationContext)
            ?: throw IllegalStateException(viewerText("This phone is not paired with a desktop.", "Телефон не подключён к компьютеру."))
        val client = mediaClient(credentials.fingerprint)
        var lastError: String? = null
        var fatalError: String? = null
        var hadNetworkError = false
        var retryDelay = RETRY_BASE_DELAY_MS
        var attempt = 0
        while (attempt < MAX_DOWNLOAD_ATTEMPTS) {
            attempt += 1
            val endpoints = orderedEndpoints(context, credentials)
            if (endpoints.isEmpty()) {
                lastError = viewerText("No desktop address is available.", "Нет адреса компьютера для подключения.")
                break
            }
            val host = endpoints[(attempt - 1) % endpoints.size]
            var partialMeta = runCatching { JSONObject(partialMetaFile.readText()) }.getOrNull()
            val partialValid = partialMeta != null &&
                partialMeta.optString("project") == projectName &&
                partialMeta.optString("path") == path
            if (!partialValid && partial.exists()) {
                partial.delete()
                partialMetaFile.delete()
                partialMeta = null
            }
            val existingBytes = if (partial.isFile && partial.length() > 0 && partialValid) partial.length() else 0L
            var resumeEtag = if (existingBytes > 0) partialMeta?.optString("etag")?.takeIf { it.isNotBlank() } else null
            var resumeTotal = if (existingBytes > 0) partialMeta?.optLong("total", -1L) ?: -1L else -1L
            if (existingBytes > 0 && resumeTotal > 0 && existingBytes >= resumeTotal) {
                if (target.exists()) target.delete()
                if (!partial.renameTo(target)) {
                    partial.copyTo(target, overwrite = true)
                    partial.delete()
                }
                target.setLastModified(System.currentTimeMillis())
                if (!resumeEtag.isNullOrBlank()) etagFile.writeText(resumeEtag) else etagFile.delete()
                partialMetaFile.delete()
                pruneCache(cacheDir, keepKey = key)
                withContext(Dispatchers.Main) { onProgress(1f) }
                return@withContext target
            }
            val resuming = existingBytes > 0 && (resumeTotal <= 0 || existingBytes < resumeTotal)
            val url = "https://$host:${credentials.port}/media".toHttpUrl().newBuilder()
                .addQueryParameter("project", projectName)
                .addQueryParameter("path", path)
                .build()
            val builder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${credentials.token}")
            if (resuming) {
                builder.header("Range", "bytes=$existingBytes-")
                if (!resumeEtag.isNullOrBlank()) builder.header("If-Range", resumeEtag)
            } else if (cachedEtag != null && hasUsableCache) {
                builder.header("If-None-Match", cachedEtag)
            }
            try {
                client.newCall(builder.build()).execute().use { response ->
                    if (response.code == 304 && hasUsableCache) {
                        target.setLastModified(System.currentTimeMillis())
                        markHostSuccess(context, credentials.deviceId, host)
                        withContext(Dispatchers.Main) { onProgress(1f) }
                        return@withContext target
                    }
                    if (response.code == 416) {
                        partial.delete()
                        partialMetaFile.delete()
                        lastError = viewerText("The cached download expired. Retrying…", "Загрузка устарела. Повторяем…")
                        markHostFailure(host)
                        return@use
                    }
                    if (!response.isSuccessful) {
                        val body = runCatching { response.body?.string() }.getOrNull().orEmpty()
                        val detail = runCatching { JSONObject(body).optString("error") }.getOrNull()?.takeIf { it.isNotBlank() }
                        val message = detail ?: "Desktop returned HTTP ${response.code}."
                        if (response.code == 401 || response.code == 403 || response.code == 404 ||
                            response.code == 410 || response.code == 415 || response.code == 400) {
                            fatalError = message
                        } else {
                            lastError = message
                        }
                        return@use
                    }
                    val body = response.body ?: throw IllegalStateException(viewerText("The desktop returned an empty media response.", "Компьютер вернул пустой ответ с медиафайлом."))
                    val isPartialResponse = response.code == 206
                    val contentRange = if (isPartialResponse) parseContentRange(response.header("Content-Range")) else null
                    if (isPartialResponse && (contentRange == null || contentRange.start != existingBytes)) {
                        partial.delete()
                        partialMetaFile.delete()
                        lastError = viewerText("The partial download was out of sync. Retrying…", "Не удалось продолжить загрузку. Повторяем…")
                        return@use
                    }
                    val startOffset = if (isPartialResponse) contentRange?.start ?: existingBytes else 0L
                    val total = when {
                        isPartialResponse && contentRange != null && contentRange.total > 0 -> contentRange.total
                        else -> response.header("Content-Length")?.toLongOrNull() ?: body.contentLength().takeIf { it > 0 } ?: resumeTotal
                    }
                    val responseEtag = response.header("ETag")?.takeIf { it.isNotBlank() } ?: resumeEtag
                    if (startOffset == 0L) partial.delete()
                    writeDownloadMeta(partialMetaFile, responseEtag, total, projectName, path)
                    resumeEtag = responseEtag
                    resumeTotal = total
                    val append = startOffset > 0 && partial.isFile
                    val length = body.contentLength()
                    var downloaded = 0L
                    var lastPercent = -1
                    body.byteStream().use { input ->
                        FileOutputStream(partial, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val written = startOffset + downloaded
                                if (total > 0) {
                                    val percent = ((written * 100) / total).toInt().coerceIn(0, 100)
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        withContext(Dispatchers.Main) { onProgress(percent / 100f) }
                                    }
                                }
                                if (downloaded % (256 * 1024) < buffer.size) yield()
                            }
                        }
                    }
                    val completedLength = if (partial.isFile) partial.length() else 0L
                    if (completedLength <= 0L) {
                        throw IllegalStateException(viewerText("The desktop returned an empty media file.", "Компьютер вернул пустой медиафайл."))
                    }
                    if (total > 0 && completedLength < total) {
                        lastError = viewerText("The connection dropped before the file finished. Continuing…", "Соединение прервалось до конца загрузки. Продолжаем…")
                        return@use
                    }
                    if (target.exists()) target.delete()
                    if (!partial.renameTo(target)) {
                        partial.copyTo(target, overwrite = true)
                        partial.delete()
                    }
                    target.setLastModified(System.currentTimeMillis())
                    if (!responseEtag.isNullOrBlank()) etagFile.writeText(responseEtag) else etagFile.delete()
                    partialMetaFile.delete()
                    markHostSuccess(context, credentials.deviceId, host)
                    pruneCache(cacheDir, keepKey = key)
                    withContext(Dispatchers.Main) { onProgress(1f) }
                    return@withContext target
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                hadNetworkError = true
                lastError = error.message ?: viewerText("Could not reach the desktop.", "Не удалось связаться с компьютером.")
                markHostFailure(host)
            }
            if (fatalError != null) break
            if (attempt < MAX_DOWNLOAD_ATTEMPTS) {
                delay(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_DELAY_MS)
            }
        }
        if (fatalError != null) {
            partial.delete()
            partialMetaFile.delete()
            throw IllegalStateException(fatalError)
        }
        if (hadNetworkError && hasUsableCache) {
            target.setLastModified(System.currentTimeMillis())
            withContext(Dispatchers.Main) { onProgress(1f) }
            return@withContext target
        }
        throw IllegalStateException(lastError ?: viewerText("Could not load the media file.", "Не удалось загрузить медиафайл."))
    }

    fun freshCachedFile(context: Context, projectName: String, path: String): File? {
        val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR)
        val key = sha256("$projectName\u0000$path")
        val target = File(cacheDir, key + extensionOf(path))
        val now = System.currentTimeMillis()
        return if (target.isFile && target.length() > 0 && now - target.lastModified() <= FRESH_CACHE_MS) {
            target.setLastModified(now)
            target
        } else null
    }

    suspend fun fetchPreview(
        context: Context,
        projectName: String,
        path: String,
        maxEdge: Int = 1280,
    ): File? = withContext(Dispatchers.IO) {
        val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR).apply { mkdirs() }
        val key = sha256("$projectName\u0000$path")
        val target = File(cacheDir, "$key.preview")
        val now = System.currentTimeMillis()
        if (target.isFile && target.length() > 0 && now - target.lastModified() <= FRESH_CACHE_MS) {
            target.setLastModified(now)
            return@withContext target
        }
        if (target.isFile && now - target.lastModified() > MAX_CACHE_AGE_MS) target.delete()
        val credentials = SecureStorage.load(context.applicationContext) ?: return@withContext null
        val client = mediaClient(credentials.fingerprint).newBuilder()
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
        for (host in orderedEndpoints(context, credentials)) {
            val url = "https://$host:${credentials.port}/media".toHttpUrl().newBuilder()
                .addQueryParameter("project", projectName)
                .addQueryParameter("path", path)
                .addQueryParameter("preview", "1")
                .addQueryParameter("maxEdge", maxEdge.toString())
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${credentials.token}")
                .build()
            val temp = File(cacheDir, "$key.preview.tmp")
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body ?: return@use
                    body.byteStream().use { input ->
                        temp.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                    }
                    if (temp.length() <= 0L) {
                        temp.delete()
                        return@use
                    }
                    if (target.exists()) target.delete()
                    if (!temp.renameTo(target)) {
                        temp.copyTo(target, overwrite = true)
                        temp.delete()
                    }
                    target.setLastModified(System.currentTimeMillis())
                    markHostSuccess(context, credentials.deviceId, host)
                    return@withContext target
                }
            } catch (cancelled: CancellationException) {
                temp.delete()
                throw cancelled
            } catch (error: Exception) {
                temp.delete()
                markHostFailure(host)
            }
        }
        null
    }

    private fun pruneCache(cacheDir: File, keepKey: String) {
        val now = System.currentTimeMillis()
        val files = cacheDir.listFiles()?.filter { it.isFile } ?: return
        val groups = mutableMapOf<String, MutableList<File>>()
        for (file in files) {
            val name = file.name
            if (name.endsWith(".tmp") || name.endsWith(".download") || name.endsWith(".download.meta")) {
                if (name.endsWith(".tmp") && now - file.lastModified() > STALE_TEMP_MS) file.delete()
                continue
            }
            val key = name.substringBefore('.')
            if (key.length != 64) continue
            groups.getOrPut(key) { mutableListOf() }.add(file)
        }
        val entries = mutableListOf<CacheEntry>()
        var total = 0L
        for ((key, group) in groups) {
            val dataFiles = group.filter { !it.name.endsWith(".etag") }
            val bytes = group.sumOf { it.length() }
            val touched = group.maxOf { it.lastModified() }
            val expired = dataFiles.isEmpty() || dataFiles.all { it.length() <= 0L } || now - touched > MAX_CACHE_AGE_MS
            if (expired && key != keepKey) {
                group.forEach { it.delete() }
                continue
            }
            total += bytes
            entries += CacheEntry(key, group, bytes, touched)
        }
        if (total <= MAX_CACHE_BYTES) return
        entries.sortBy { it.touched }
        for (entry in entries) {
            if (total <= MAX_CACHE_BYTES) break
            if (entry.key == keepKey) continue
            entry.files.forEach { it.delete() }
            total -= entry.bytes
        }
    }

    suspend fun decodeImage(file: File): Bitmap = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        val pixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()
        while (sample < 16 && pixels / (sample.toLong() * sample.toLong()) > 24_000_000L) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: throw IllegalStateException(viewerText("Could not decode this image.", "Не удалось открыть это изображение."))
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        if (orientation == ExifInterface.ORIENTATION_NORMAL) return@withContext decoded
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        rotated
    }

    private fun extensionOf(path: String): String {
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return ""
        val extension = name.substring(dot + 1).lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        return if (extension.isEmpty()) "" else ".$extension"
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

@Composable
fun MediaViewerOverlay(selection: MediaViewerSelection, onClose: () -> Unit) {
    val items = selection.items
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    var currentIndex by remember(selection) { mutableStateOf(selection.index.coerceIn(0, items.lastIndex)) }
    val safeIndex = currentIndex.coerceIn(0, items.lastIndex)
    val ref = items[safeIndex]
    val goPrevious: () -> Unit = { if (safeIndex > 0) currentIndex = safeIndex - 1 }
    val goNext: () -> Unit = { if (safeIndex < items.lastIndex) currentIndex = safeIndex + 1 }
    var file by remember(ref.projectName, ref.path) { mutableStateOf<File?>(null) }
    var previewFile by remember(ref.projectName, ref.path) { mutableStateOf<File?>(null) }
    var error by remember(ref.projectName, ref.path) { mutableStateOf<String?>(null) }
    var progress by remember(ref.projectName, ref.path) { mutableStateOf<Float?>(null) }
    var reloadToken by remember(ref.projectName, ref.path) { mutableStateOf(0) }
    LaunchedEffect(ref.projectName, ref.path, reloadToken) {
        file = null
        previewFile = null
        error = null
        progress = null
        val freshFull = if (ref.kind == LocalMediaKind.Image) {
            MediaClient.freshCachedFile(context, ref.projectName, ref.path)
        } else null
        if (freshFull != null) file = freshFull
        val previewJob = if (ref.kind == LocalMediaKind.Image && freshFull == null) {
            launch {
                val preview = MediaClient.fetchPreview(context, ref.projectName, ref.path)
                if (preview != null) previewFile = preview
            }
        } else null
        try {
            file = MediaClient.fetch(context, ref.projectName, ref.path) { value -> progress = value }
            previewJob?.cancel()
            for (neighborIndex in listOf(safeIndex + 1, safeIndex - 1)) {
                val neighbor = items.getOrNull(neighborIndex) ?: continue
                try {
                    MediaClient.fetch(context, neighbor.projectName, neighbor.path)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    // Preloading a neighboring item is best-effort and never blocks the viewer.
                }
            }
        } catch (cancelled: CancellationException) {
            previewJob?.cancel()
            throw cancelled
        } catch (failure: Throwable) {
            previewJob?.cancel()
            error = failure.message ?: viewerText("Could not load the media file.", "Не удалось загрузить медиафайл.")
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxSize().padding(top = 54.dp)) {
            when {
                ref.kind == LocalMediaKind.Image -> {
                    if (file == null && previewFile == null) {
                        if (error != null) {
                            MediaErrorState(error.orEmpty()) { reloadToken += 1 }
                        } else {
                            MediaLoadingState(ref.label, progress)
                        }
                    } else {
                        key(ref.projectName, ref.path) {
                            ImageMediaContent(
                                ref = ref,
                                previewFile = previewFile,
                                fullFile = file,
                                fullLoading = file == null && error == null,
                                fullError = error,
                                onRetry = { reloadToken += 1 },
                                onSwipeLeft = goNext,
                                onSwipeRight = goPrevious,
                            )
                        }
                    }
                }
                error != null -> MediaErrorState(error.orEmpty()) { reloadToken += 1 }
                file == null -> MediaLoadingState(ref.label, progress)
                else -> key(ref.projectName, ref.path) {
                    VideoMediaContent(
                        ref = ref,
                        file = file!!,
                        onSwipeLeft = goNext,
                        onSwipeRight = goPrevious,
                    )
                }
            }
        }
        if (items.size > 1) {
            if (safeIndex > 0) {
                IconButton(
                    onClick = goPrevious,
                    modifier = Modifier.align(Alignment.CenterStart)
                        .padding(start = 6.dp)
                        .size(40.dp)
                        .background(Color(0x990D0F12), CircleShape),
                ) {
                    Icon(Icons.Filled.ChevronLeft, viewerText("Previous", "Предыдущее"), tint = Color.White)
                }
            }
            if (safeIndex < items.lastIndex) {
                IconButton(
                    onClick = goNext,
                    modifier = Modifier.align(Alignment.CenterEnd)
                        .padding(end = 6.dp)
                        .size(40.dp)
                        .background(Color(0x990D0F12), CircleShape),
                ) {
                    Icon(Icons.Filled.ChevronRight, viewerText("Next", "Следующее"), tint = Color.White)
                }
            }
        }
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color(0xCC0D0F12)).padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.size(42.dp)) {
                Icon(Icons.Filled.Close, viewerText("Close", "Закрыть"), tint = Color.White)
            }
            Text(
                ref.label,
                Modifier.weight(1f),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (items.size > 1) {
                Text(
                    "${safeIndex + 1} / ${items.size}",
                    Modifier.padding(horizontal = 10.dp),
                    color = ViewerMuted,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun MediaLoadingState(label: String, progress: Float?) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(color = ViewerAccent)
        Spacer(Modifier.size(14.dp))
        val percent = progress?.let { (it * 100f).roundToInt().coerceIn(0, 100) }
        Text(
            viewerText("Loading media…", "Загрузка медиафайла…") + (percent?.let { " $it%" } ?: ""),
            color = ViewerMuted,
            fontSize = 12.sp,
        )
        if (label.isNotBlank()) {
            Spacer(Modifier.size(6.dp))
            Text(label, color = Color(0xFFB7BEC7), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MediaErrorState(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, color = Color(0xFFE7A198), fontSize = 12.sp, lineHeight = 18.sp)
        Spacer(Modifier.size(10.dp))
        TextButton(onClick = onRetry) {
            Text(viewerText("Try again", "Повторить"), color = ViewerAccent)
        }
    }
}

@Composable
private fun ImageMediaContent(
    ref: LocalMediaRef,
    previewFile: File?,
    fullFile: File?,
    fullLoading: Boolean,
    fullError: String?,
    onRetry: () -> Unit,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
) {
    var previewBitmap by remember(ref.projectName, ref.path) { mutableStateOf<Bitmap?>(null) }
    var fullBitmap by remember(ref.projectName, ref.path) { mutableStateOf<Bitmap?>(null) }
    var fullDecodeError by remember(ref.projectName, ref.path) { mutableStateOf<String?>(null) }
    var decodeToken by remember(ref.projectName, ref.path) { mutableStateOf(0) }
    LaunchedEffect(previewFile?.absolutePath, decodeToken) {
        val source = previewFile ?: return@LaunchedEffect
        try {
            previewBitmap = MediaClient.decodeImage(source)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // The full-resolution download remains the primary source.
        }
    }
    LaunchedEffect(fullFile?.absolutePath, decodeToken) {
        val source = fullFile ?: return@LaunchedEffect
        fullDecodeError = null
        try {
            fullBitmap = MediaClient.decodeImage(source)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            fullDecodeError = failure.message ?: viewerText("Could not decode this image.", "Не удалось открыть это изображение.")
        }
    }
    val image = fullBitmap ?: previewBitmap
    val showingPreview = previewBitmap != null && fullBitmap == null
    val failureMessage = fullDecodeError ?: fullError
    val fullPending = fullLoading || (fullFile != null && fullBitmap == null && failureMessage == null)
    val retryAll: () -> Unit = {
        decodeToken += 1
        onRetry()
    }
    Box(Modifier.fillMaxSize()) {
        when {
            image != null -> ZoomableMediaBox(
                modifier = Modifier.fillMaxSize(),
                onSwipeLeft = onSwipeLeft,
                onSwipeRight = onSwipeRight,
            ) { transform ->
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = ref.label,
                    modifier = Modifier.fillMaxSize().then(transform),
                    contentScale = ContentScale.Fit,
                )
            }
            failureMessage != null -> MediaErrorState(failureMessage, retryAll)
            else -> Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = ViewerAccent)
            }
        }
        if (image != null && showingPreview && (fullPending || failureMessage != null)) {
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 46.dp)
                    .background(Color(0xB30D0F12), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (fullPending) {
                    CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp, color = ViewerAccent)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        viewerText("Loading full quality…", "Загружается полное качество…"),
                        color = Color(0xFFB7BEC7),
                        fontSize = 10.sp,
                    )
                } else {
                    Text(
                        viewerText("Preview · full quality failed", "Превью · полное качество не загрузилось"),
                        color = Color(0xFFE7A198),
                        fontSize = 10.sp,
                    )
                    TextButton(onClick = retryAll, modifier = Modifier.padding(start = 2.dp)) {
                        Text(viewerText("Retry", "Повторить"), color = ViewerAccent, fontSize = 10.sp)
                    }
                }
            }
        }
        Text(
            viewerText("Pinch or double-tap to zoom", "Сведите или разведите пальцы, двойное касание — масштаб"),
            Modifier.align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
                .background(Color(0x990D0F12), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            color = Color(0xFFB7BEC7),
            fontSize = 10.sp,
        )
    }
}

@Composable
private fun ZoomableMediaBox(
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
    onSwipeLeft: (() -> Unit)? = null,
    onSwipeRight: (() -> Unit)? = null,
    content: @Composable BoxScope.(Modifier) -> Unit,
) {
    val scale = remember { mutableStateOf(1f) }
    val offset = remember { mutableStateOf(Offset.Zero) }
    val size = remember { mutableStateOf(IntSize.Zero) }
    val currentSwipeLeft by rememberUpdatedState(onSwipeLeft)
    val currentSwipeRight by rememberUpdatedState(onSwipeRight)
    val currentTap by rememberUpdatedState(onTap)
    Box(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { size.value = it }
            .pointerInput(Unit) {
                val swipeThreshold = 56.dp.toPx()
                awaitEachGesture {
                    var accumulatedZoom = 1f
                    var accumulatedPan = Offset.Zero
                    var pastTouchSlop = false
                    val touchSlop = viewConfiguration.touchSlop
                    var multiTouch = false
                    var transformed = false
                    var swipePan = Offset.Zero
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (event.changes.count { it.pressed } > 1) multiTouch = true
                            if (!pastTouchSlop) {
                                accumulatedZoom *= zoomChange
                                accumulatedPan += panChange
                                val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                val zoomMotion = abs(1f - accumulatedZoom) * centroidSize
                                if (zoomMotion > touchSlop || accumulatedPan.getDistance() > touchSlop) pastTouchSlop = true
                            }
                            if (pastTouchSlop) {
                                val centroid = event.calculateCentroid(useCurrent = false)
                                val oldScale = scale.value
                                if (zoomChange != 1f) {
                                    val newScale = (oldScale * zoomChange).coerceIn(1f, 8f)
                                    val center = Offset(size.value.width / 2f, size.value.height / 2f)
                                    val factor = newScale / oldScale
                                    val rawOffset = Offset(
                                        centroid.x - center.x - (centroid.x - center.x - offset.value.x) * factor + panChange.x,
                                        centroid.y - center.y - (centroid.y - center.y - offset.value.y) * factor + panChange.y,
                                    )
                                    scale.value = newScale
                                    offset.value = clampZoomOffset(rawOffset, newScale, size.value)
                                    transformed = true
                                } else if (oldScale > 1.01f) {
                                    offset.value = clampZoomOffset(offset.value + panChange, oldScale, size.value)
                                    transformed = true
                                } else if (!multiTouch) {
                                    swipePan += panChange
                                }
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        }
                    } while (!canceled && event.changes.any { it.pressed })
                    if (!transformed && !multiTouch && scale.value <= 1.01f && pastTouchSlop) {
                        if (swipePan.x <= -swipeThreshold && abs(swipePan.x) > abs(swipePan.y)) {
                            currentSwipeLeft?.invoke()
                        } else if (swipePan.x >= swipeThreshold && abs(swipePan.x) > abs(swipePan.y)) {
                            currentSwipeRight?.invoke()
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { currentTap?.invoke() },
                    onDoubleTap = {
                        if (scale.value > 1.05f) {
                            scale.value = 1f
                            offset.value = Offset.Zero
                        } else {
                            scale.value = 2.5f
                            offset.value = Offset.Zero
                        }
                    },
                )
            },
    ) {
        content(
            Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                translationX = offset.value.x
                translationY = offset.value.y
            },
        )
    }
}

private fun clampZoomOffset(offset: Offset, scale: Float, size: IntSize): Offset {
    if (scale <= 1f || size.width == 0 || size.height == 0) return Offset.Zero
    val maxX = ((scale - 1f) * size.width) / 2f
    val maxY = ((scale - 1f) * size.height) / 2f
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

@Composable
private fun VideoMediaContent(
    ref: LocalMediaRef,
    file: File,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
) {
    val player = remember(file.absolutePath) { MediaPlayer() }
    var surface by remember(file.absolutePath) { mutableStateOf<Surface?>(null) }
    var prepared by remember(file.absolutePath) { mutableStateOf(false) }
    var playing by remember(file.absolutePath) { mutableStateOf(false) }
    var started by remember(file.absolutePath) { mutableStateOf(false) }
    var durationMs by remember(file.absolutePath) { mutableStateOf(0L) }
    var positionMs by remember(file.absolutePath) { mutableStateOf(0L) }
    var seekMs by remember(file.absolutePath) { mutableStateOf<Long?>(null) }
    var videoWidth by remember(file.absolutePath) { mutableStateOf(0) }
    var videoHeight by remember(file.absolutePath) { mutableStateOf(0) }
    var playerError by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var controlsVisible by remember(file.absolutePath) { mutableStateOf(true) }

    DisposableEffect(player) {
        onDispose {
            val currentSurface = surface
            surface = null
            runCatching { currentSurface?.release() }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
    }
    LaunchedEffect(file.absolutePath) {
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener { media ->
                prepared = true
                durationMs = media.duration.coerceAtLeast(0).toLong()
                videoWidth = media.videoWidth
                videoHeight = media.videoHeight
            }
            player.setOnCompletionListener {
                playing = false
                positionMs = durationMs
            }
            player.setOnErrorListener { _, _, _ ->
                playerError = viewerText("Could not play this video.", "Не удалось воспроизвести видео.")
                playing = false
                true
            }
            player.prepareAsync()
        } catch (failure: Throwable) {
            playerError = failure.message ?: viewerText("Could not play this video.", "Не удалось воспроизвести видео.")
        }
    }
    LaunchedEffect(prepared, surface) {
        val currentSurface = surface
        if (prepared && currentSurface != null && playerError == null) {
            runCatching { player.setSurface(currentSurface) }
            if (!started) {
                started = true
                runCatching {
                    player.start()
                    playing = true
                }.onFailure { failure ->
                    playerError = failure.message ?: viewerText("Could not play this video.", "Не удалось воспроизвести видео.")
                }
            }
        }
    }
    LaunchedEffect(playing, prepared) {
        while (prepared && playing && playerError == null) {
            if (seekMs == null) {
                positionMs = runCatching { player.currentPosition.toLong() }.getOrDefault(positionMs)
            }
            delay(250)
        }
    }

    val aspect = if (videoWidth > 0 && videoHeight > 0) videoWidth.toFloat() / videoHeight.toFloat() else 16f / 9f
    Box(Modifier.fillMaxSize()) {
        ZoomableMediaBox(
            modifier = Modifier.fillMaxSize().padding(bottom = 64.dp),
            onTap = { controlsVisible = !controlsVisible },
            onSwipeLeft = onSwipeLeft,
            onSwipeRight = onSwipeRight,
        ) { transform ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val containerAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 16f / 9f
                val contentWidth: Dp
                val contentHeight: Dp
                if (containerAspect > aspect) {
                    contentHeight = maxHeight
                    contentWidth = maxHeight * aspect
                } else {
                    contentWidth = maxWidth
                    contentHeight = maxWidth / aspect
                }
                Box(Modifier.size(contentWidth, contentHeight).align(Alignment.Center).then(transform)) {
                    AndroidView(
                        factory = { context ->
                            TextureView(context).apply {
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                                        val previous = surface
                                        surface = Surface(texture)
                                        runCatching { previous?.release() }
                                    }

                                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

                                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                                        val previous = surface
                                        surface = null
                                        runCatching { previous?.release() }
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        playerError?.let { message ->
            Text(
                message,
                Modifier.align(Alignment.Center).padding(24.dp),
                color = Color(0xFFE7A198),
                fontSize = 12.sp,
            )
        }
        if (controlsVisible || !playing) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC0D0F12)).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        if (prepared && playerError == null) {
                            if (playing) {
                                runCatching { player.pause() }
                                playing = false
                                positionMs = runCatching { player.currentPosition.toLong() }.getOrDefault(positionMs)
                            } else {
                                if (durationMs > 0 && positionMs >= durationMs - 100) {
                                    runCatching { player.seekTo(0) }
                                    positionMs = 0L
                                }
                                runCatching { player.start() }
                                playing = true
                            }
                        }
                    },
                ) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (playing) viewerText("Pause", "Пауза") else viewerText("Play", "Воспроизвести"),
                        tint = Color.White,
                    )
                }
                val shownPosition = seekMs ?: positionMs
                Slider(
                    value = if (durationMs > 0) (shownPosition.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                    onValueChange = { value -> seekMs = (value * durationMs).toLong() },
                    onValueChangeFinished = {
                        val target = seekMs
                        seekMs = null
                        if (target != null && prepared) {
                            runCatching { player.seekTo(target.coerceIn(0L, durationMs).toInt()) }
                            positionMs = target
                        }
                    },
                    enabled = prepared && playerError == null && durationMs > 0,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    "${formatMediaTime(shownPosition)} / ${formatMediaTime(durationMs)}",
                    color = Color(0xFFD5DCE4),
                    fontSize = 10.sp,
                )
            }
        }
    }
}

private fun formatMediaTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.US, "%d:%02d", minutes, seconds)
}

private fun viewerText(english: String, russian: String): String =
    if (Locale.getDefault().language == "ru") russian else english
