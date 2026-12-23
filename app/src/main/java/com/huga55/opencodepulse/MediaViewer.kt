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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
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

    suspend fun fetch(
        context: Context,
        projectName: String,
        path: String,
        onProgress: (Float?) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        val credentials = SecureStorage.load(context.applicationContext)
            ?: throw IllegalStateException(viewerText("This phone is not paired with a desktop.", "Телефон не подключён к компьютеру."))
        val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR).apply { mkdirs() }
        val key = sha256("$projectName\u0000$path")
        val target = File(cacheDir, key + extensionOf(path))
        val etagFile = File(cacheDir, "$key.etag")
        val cachedEtag = if (target.isFile && target.length() > 0 && etagFile.isFile) {
            etagFile.readText().trim().takeIf { it.isNotEmpty() }
        } else null
        val client = PairingClient.pinnedClient(credentials.fingerprint)
        var lastError: String? = null
        for (host in credentials.endpoints()) {
            val url = "https://$host:${credentials.port}/media".toHttpUrl().newBuilder()
                .addQueryParameter("project", projectName)
                .addQueryParameter("path", path)
                .build()
            val builder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${credentials.token}")
            if (cachedEtag != null) builder.header("If-None-Match", cachedEtag)
            try {
                client.newCall(builder.build()).execute().use { response ->
                    if (response.code == 304 && target.isFile && target.length() > 0) {
                        withContext(Dispatchers.Main) { onProgress(1f) }
                        return@withContext target
                    }
                    if (!response.isSuccessful) {
                        val body = runCatching { response.body?.string() }.getOrNull().orEmpty()
                        val detail = runCatching { JSONObject(body).optString("error") }.getOrNull()?.takeIf { it.isNotBlank() }
                        val message = detail ?: "Desktop returned HTTP ${response.code}."
                        if (response.code == 401 || response.code == 403) throw IllegalStateException(message)
                        lastError = message
                        return@use
                    }
                    val body = response.body ?: throw IllegalStateException(viewerText("The desktop returned an empty media response.", "Компьютер вернул пустой ответ с медиафайлом."))
                    val length = body.contentLength()
                    val temp = File(cacheDir, "$key.tmp")
                    var downloaded = 0L
                    var lastPercent = -1
                    body.byteStream().use { input ->
                        temp.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (length > 0) {
                                    val percent = ((downloaded * 100) / length).toInt().coerceIn(0, 100)
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        withContext(Dispatchers.Main) { onProgress(percent / 100f) }
                                    }
                                } else {
                                    yield()
                                }
                            }
                        }
                    }
                    if (temp.length() <= 0L) {
                        temp.delete()
                        throw IllegalStateException(viewerText("The desktop returned an empty media file.", "Компьютер вернул пустой медиафайл."))
                    }
                    if (target.exists()) target.delete()
                    if (!temp.renameTo(target)) {
                        temp.copyTo(target, overwrite = true)
                        temp.delete()
                    }
                    val newEtag = response.header("ETag")
                    if (newEtag != null) etagFile.writeText(newEtag) else etagFile.delete()
                    withContext(Dispatchers.Main) { onProgress(1f) }
                    return@withContext target
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastError = error.message ?: viewerText("Could not reach the desktop.", "Не удалось связаться с компьютером.")
            }
        }
        throw IllegalStateException(lastError ?: viewerText("Could not load the media file.", "Не удалось загрузить медиафайл."))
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
fun MediaViewerOverlay(ref: LocalMediaRef, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    var file by remember(ref.projectName, ref.path) { mutableStateOf<File?>(null) }
    var error by remember(ref.projectName, ref.path) { mutableStateOf<String?>(null) }
    var progress by remember(ref.projectName, ref.path) { mutableStateOf<Float?>(null) }
    var reloadToken by remember(ref.projectName, ref.path) { mutableStateOf(0) }
    LaunchedEffect(ref.projectName, ref.path, reloadToken) {
        file = null
        error = null
        progress = null
        try {
            file = MediaClient.fetch(context, ref.projectName, ref.path) { value -> progress = value }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            error = failure.message ?: viewerText("Could not load the media file.", "Не удалось загрузить медиафайл.")
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxSize().padding(top = 54.dp)) {
            when {
                error != null -> MediaErrorState(error.orEmpty()) { reloadToken += 1 }
                file == null -> MediaLoadingState(ref.label, progress)
                ref.kind == LocalMediaKind.Image -> ImageMediaContent(ref, file!!)
                else -> VideoMediaContent(ref, file!!)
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
private fun ImageMediaContent(ref: LocalMediaRef, file: File) {
    var bitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var decodeError by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var decodeToken by remember(file.absolutePath) { mutableStateOf(0) }
    LaunchedEffect(file.absolutePath, decodeToken) {
        decodeError = null
        try {
            bitmap = MediaClient.decodeImage(file)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            decodeError = failure.message ?: viewerText("Could not decode this image.", "Не удалось открыть это изображение.")
        }
    }
    val image = bitmap
    Box(Modifier.fillMaxSize()) {
        when {
            decodeError != null -> MediaErrorState(decodeError.orEmpty()) { decodeToken += 1 }
            image == null -> Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = ViewerAccent)
            }
            else -> ZoomableMediaBox(Modifier.fillMaxSize()) { transform ->
                Image(
                    bitmap = image!!.asImageBitmap(),
                    contentDescription = ref.label,
                    modifier = Modifier.fillMaxSize().then(transform),
                    contentScale = ContentScale.Fit,
                )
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
    content: @Composable BoxScope.(Modifier) -> Unit,
) {
    val scale = remember { mutableStateOf(1f) }
    val offset = remember { mutableStateOf(Offset.Zero) }
    val size = remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { size.value = it }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val oldScale = scale.value
                    val newScale = (oldScale * zoom).coerceIn(1f, 8f)
                    val center = Offset(size.value.width / 2f, size.value.height / 2f)
                    val factor = newScale / oldScale
                    val rawOffset = Offset(
                        centroid.x - center.x - (centroid.x - center.x - offset.value.x) * factor + pan.x,
                        centroid.y - center.y - (centroid.y - center.y - offset.value.y) * factor + pan.y,
                    )
                    scale.value = newScale
                    offset.value = clampZoomOffset(rawOffset, newScale, size.value)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap?.invoke() },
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
private fun VideoMediaContent(ref: LocalMediaRef, file: File) {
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
            Modifier.fillMaxSize().padding(bottom = 64.dp),
            onTap = { controlsVisible = !controlsVisible },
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
