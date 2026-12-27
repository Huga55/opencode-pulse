package com.huga55.opencodepulse

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PulseAccent = Color(0xFFC7F36B)
private val PulseMuted = Color(0xFF9097A1)
private val PulsePanel = Color(0xFF15181D)
private val PulseLine = Color(0xFF292D33)

@Composable
fun OpenCodePulseApp(
    paired: Boolean,
    loading: Boolean,
    pairingBusy: Boolean,
    pairingError: String?,
    updateBusy: Boolean,
    updateFileReady: Boolean,
    fullScreenAlertsAllowed: Boolean,
    notificationsAllowed: Boolean,
    notificationsBannerDismissed: Boolean,
    onPair: (PairingTarget, String) -> Unit,
    onDisconnect: () -> Unit,
    onEnableFullScreenAlerts: () -> Unit,
    onEnableNotifications: () -> Unit,
    onDismissNotificationsBanner: () -> Unit,
    onReconnect: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onClearPairingError: () -> Unit,
) {
    val state by SyncRepository.state.collectAsState()
    var sessionSelection by remember { mutableStateOf<Pair<String, String>?>(null) }
    var mediaViewer by remember { mutableStateOf<MediaViewerSelection?>(null) }
    val context = LocalContext.current
    var scannedTarget by remember { mutableStateOf<PairingTarget?>(null) }
    var scannedHosts by remember { mutableStateOf<List<String>>(emptyList()) }
    var pairingScanError by remember { mutableStateOf<String?>(null) }
    val cameraDeniedMessage = localized("Camera permission is needed to scan a pairing QR code.", "Для сканирования QR-кода нужен доступ к камере.")
    val invalidAddressMessage = localized("Enter a valid desktop address and port.", "Введите корректный адрес компьютера и порт.")
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        if (result.contents != null) {
            runCatching { PairingClient.parseQr(result.contents) }
                .onSuccess { scannedTarget = it }
                .onFailure { pairingScanError = it.message ?: "Invalid QR code." }
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanLauncher.launch(scanOptions())
        else pairingScanError = cameraDeniedMessage
    }
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("47621") }
    var code by rememberSaveable { mutableStateOf("") }
    var fingerprint by rememberSaveable { mutableStateOf("") }
    var deviceName by rememberSaveable {
        mutableStateOf(DevicePreferences.name(context) ?: Build.MODEL.ifBlank { "Android phone" })
    }
    var showDisconnectPrompt by remember { mutableStateOf(false) }

    BackHandler {
        when {
            mediaViewer != null -> mediaViewer = null
            showDisconnectPrompt -> showDisconnectPrompt = false
            sessionSelection != null -> sessionSelection = null
        }
    }

    LaunchedEffect(scannedTarget) {
        scannedTarget?.let { target ->
            host = target.host
            port = target.port.toString()
            code = target.code
            fingerprint = target.fingerprint
            scannedHosts = target.endpoints()
            scannedTarget = null
        }
    }
    LaunchedEffect(paired) {
        if (paired && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!paired) {
            sessionSelection = null
            mediaViewer = null
        }
    }
    LaunchedEffect(sessionSelection) {
        sessionSelection?.let { (project, session) ->
            SyncRepository.setVisibleSession(project, session)
        } ?: SyncRepository.clearVisibleSession()
        if (sessionSelection == null) mediaViewer = null
    }

    Box(
        Modifier.fillMaxSize().background(Color(0xFF0D0F12)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> CircularProgressIndicator(color = PulseAccent)
            !paired -> PairingScreen(
                host = host,
                port = port,
                code = code,
                fingerprint = fingerprint,
                deviceName = deviceName,
                busy = pairingBusy,
                error = pairingError ?: pairingScanError,
                updateMessage = state.updateMessage,
                updateBusy = updateBusy,
                updateFileReady = updateFileReady,
                onHost = {
                    host = it
                    scannedHosts = emptyList()
                },
                onPort = { port = it.filter(Char::isDigit).take(5) },
                onCode = { code = it.uppercase().filter(Char::isLetterOrDigit).take(8) },
                onFingerprint = { fingerprint = it.uppercase().filter { char -> char in "0123456789ABCDEF" }.take(64) },
                onDeviceName = {
                    deviceName = it.take(40)
                    DevicePreferences.saveName(context, deviceName)
                },
                onScan = {
                    pairingScanError = null
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        scanLauncher.launch(scanOptions())
                    } else {
                        cameraPermission.launch(Manifest.permission.CAMERA)
                    }
                },
                onPair = {
                    onClearPairingError()
                    pairingScanError = null
                    val target = runCatching {
                        PairingTarget(host.trim(), port.toInt(), code, fingerprint.filterNot(Char::isWhitespace), scannedHosts)
                    }.getOrElse {
                        pairingScanError = invalidAddressMessage
                        return@PairingScreen
                    }
                    DevicePreferences.saveName(context, deviceName.trim())
                    onPair(target, deviceName.trim())
                },
                onCheckUpdate = onCheckUpdate,
                onInstallUpdate = onInstallUpdate,
            )
            sessionSelection == null -> HomeScreen(
                state = state,
                updateMessage = state.updateMessage,
                updateBusy = updateBusy,
                updateFileReady = updateFileReady,
                fullScreenAlertsAllowed = fullScreenAlertsAllowed,
                notificationsAllowed = notificationsAllowed,
                notificationsBannerDismissed = notificationsBannerDismissed,
                onOpenSession = { project, session -> sessionSelection = project to session },
                onDisconnect = { showDisconnectPrompt = true },
                onRenameDevice = { name ->
                    val renamed = SyncRepository.renameDevice(name)
                    if (renamed) DevicePreferences.saveName(context, name)
                    renamed
                },
                onEnableFullScreenAlerts = onEnableFullScreenAlerts,
                onEnableNotifications = onEnableNotifications,
                onDismissNotificationsBanner = onDismissNotificationsBanner,
                onReconnect = onReconnect,
                onCheckUpdate = onCheckUpdate,
                onInstallUpdate = onInstallUpdate,
            )
            else -> {
                val selection = sessionSelection!!
                val project = state.projects.firstOrNull { it.name == selection.first }
                val session = project?.sessions?.firstOrNull { it.id == selection.second }
                if (project == null || session == null) {
                    sessionSelection = null
                } else {
                    SessionScreen(
                        project = project,
                        session = session,
                        connected = state.connected,
                        canSendPrompts = state.canSendPrompts,
                        commandError = state.commandError,
                        onBack = { sessionSelection = null },
                        onDisconnect = { showDisconnectPrompt = true },
                        onOpenMedia = { mediaViewer = it },
                    )
                }
            }
        }
        if (showDisconnectPrompt) {
            AlertDialog(
                onDismissRequest = { showDisconnectPrompt = false },
                title = { Text(localized("Disconnect this phone?", "Отключить этот телефон?")) },
                text = { Text(localized("This removes the saved pairing from this phone. Remove the phone from the desktop device list too to revoke its access.", "С телефона будет удалён ключ подключения. Чтобы отозвать доступ полностью, также удалите устройство в списке на компьютере.")) },
                confirmButton = {
                    TextButton(onClick = {
                        showDisconnectPrompt = false
                        onDisconnect()
                    }) { Text(localized("Disconnect", "Отключить"), color = Color(0xFFE7A198)) }
                },
                dismissButton = {
                    TextButton(onClick = { showDisconnectPrompt = false }) {
                        Text(localized("Cancel", "Отмена"), color = PulseMuted)
                    }
                },
                containerColor = PulsePanel,
                titleContentColor = Color.White,
                textContentColor = PulseMuted,
            )
        }
        mediaViewer?.let { media ->
            MediaViewerOverlay(selection = media, onClose = { mediaViewer = null })
        }
    }
}

@Composable
private fun PairingScreen(
    host: String,
    port: String,
    code: String,
    fingerprint: String,
    deviceName: String,
    busy: Boolean,
    error: String?,
    updateMessage: String?,
    updateBusy: Boolean,
    updateFileReady: Boolean,
    onHost: (String) -> Unit,
    onPort: (String) -> Unit,
    onCode: (String) -> Unit,
    onFingerprint: (String) -> Unit,
    onDeviceName: (String) -> Unit,
    onScan: () -> Unit,
    onPair: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BrandMark()
        Spacer(Modifier.height(18.dp))
        Text("OpenCode Pulse", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(5.dp))
        Text(
            localized("Your desktop sessions, in your pocket.", "Сессии с компьютера — всегда под рукой."),
            color = PulseMuted,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(26.dp))
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = PulsePanel),
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.WifiTethering, null, tint = PulseAccent, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(localized("Connect to your desktop", "Подключение к компьютеру"), color = Color.White, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(15.dp))
                OutlinedButton(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(localized("Scan pairing QR", "Сканировать QR-код"))
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    localized("Or enter the short-lived code shown in desktop Mobile sync.", "Или введите временный код из окна синхронизации на компьютере."),
                    color = PulseMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Spacer(Modifier.height(15.dp))
                OutlinedTextField(host, onHost, modifier = Modifier.fillMaxWidth(), label = { Text(localized("Desktop IP address", "IP-адрес компьютера")) }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    port,
                    onPort,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(localized("Port", "Порт")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    code,
                    onCode,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(localized("8-character pairing code", "Код подключения — 8 символов")) },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, letterSpacing = 2.sp),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    fingerprint,
                    onFingerprint,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(localized("TLS fingerprint (64 hex characters)", "Отпечаток TLS-сертификата (64 hex-символа)")) },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    deviceName,
                    onDeviceName,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(localized("Phone name", "Имя телефона")) },
                    singleLine = true,
                )
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = Color(0xFFE7A198), fontSize = 11.sp, lineHeight = 16.sp)
                }
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onPair,
                    enabled = !busy && host.isNotBlank() && port.toIntOrNull()?.let { it in 1..65535 } == true &&
                        code.filterNot { it == '-' || it.isWhitespace() }.length == 8 &&
                        fingerprint.filterNot(Char::isWhitespace).length == 64 && deviceName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color(0xFF171B12), strokeWidth = 2.dp)
                    else {
                        Icon(Icons.Filled.Sync, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(localized("Connect", "Подключить"))
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF131820)), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(14.dp)) {
                InfoRow(Icons.Filled.Lock, localized("Encrypted and read-only", "Зашифровано и только для чтения"))
                Spacer(Modifier.height(9.dp))
                InfoRow(Icons.Filled.Bolt, localized("Pairing code expires after 60 seconds", "Код подключения действует 60 секунд"))
                Spacer(Modifier.height(9.dp))
                InfoRow(Icons.Filled.NotificationsActive, localized("Session completion notifications", "Уведомления о завершении сессий"))
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1A2016)), shape = RoundedCornerShape(10.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                updateMessage?.let { message ->
                    Text(message, color = Color(0xFFD8E8C1), fontSize = 10.sp, lineHeight = 15.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCheckUpdate, enabled = !updateBusy) {
                        if (updateBusy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = PulseAccent)
                        else Text(localized("Check updates", "Проверить обновления"), color = PulseMuted, fontSize = 10.sp)
                    }
                    if (updateFileReady) TextButton(onClick = onInstallUpdate) {
                        Text(localized("Install", "Установить"), color = PulseAccent, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    state: CompanionState,
    updateMessage: String?,
    updateBusy: Boolean,
    updateFileReady: Boolean,
    fullScreenAlertsAllowed: Boolean,
    notificationsAllowed: Boolean,
    notificationsBannerDismissed: Boolean,
    onOpenSession: (String, String) -> Unit,
    onDisconnect: () -> Unit,
    onRenameDevice: (String) -> Boolean,
    onEnableFullScreenAlerts: () -> Unit,
    onEnableNotifications: () -> Unit,
    onDismissNotificationsBanner: () -> Unit,
    onReconnect: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var deviceNameDraft by rememberSaveable(state.deviceName) { mutableStateOf(state.deviceName) }
    var renameError by remember { mutableStateOf<String?>(null) }
    var createError by remember { mutableStateOf<String?>(null) }
    var creatingProject by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Pair<SyncProject, SyncSession>?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var collapsedProjects by remember { mutableStateOf(CollapsePreferences.collapsedProjects(context)) }
    var collapsedGroups by remember { mutableStateOf(CollapsePreferences.collapsedGroups(context)) }
    val toggleProjectCollapsed: (String) -> Unit = { name ->
        val next = if (name in collapsedProjects) collapsedProjects - name else collapsedProjects + name
        collapsedProjects = next
        CollapsePreferences.saveCollapsedProjects(context, next)
    }
    val toggleGroupCollapsed: (String) -> Unit = { key ->
        val next = if (key in collapsedGroups) collapsedGroups - key else collapsedGroups + key
        collapsedGroups = next
        CollapsePreferences.saveCollapsedGroups(context, next)
    }
    val renameSendError = localized("Could not send the new name to the desktop.", "Не удалось передать новое имя на компьютер.")
    val createSessionError = localized("Could not create a session.", "Не удалось создать сессию.")
    val createSessionMissingIdError = localized("The desktop created a session, but did not return its id.", "Компьютер создал сессию, но не вернул её идентификатор.")
    val deleteSessionError = localized("Could not delete the session.", "Не удалось удалить сессию.")
    val canManage = state.connected && state.canSendPrompts
    Column(Modifier.fillMaxSize().background(Color(0xFF0D0F12))) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(size = 28)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text("OpenCode Pulse", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(if (state.connected) PulseAccent else Color(0xFFE0A198), CircleShape))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (state.connected) localized("Connected to desktop", "Подключено к компьютеру")
                        else localized("Waiting for desktop", "Ожидание компьютера"),
                        color = if (state.connected) Color(0xFFC5D6A9) else PulseMuted,
                        fontSize = 9.sp,
                    )
                }
            }
            IconButton(
                onClick = {
                    deviceNameDraft = state.deviceName
                    renameError = null
                    showSettings = true
                },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Filled.Settings,
                    localized("Settings", "Настройки"),
                    tint = if (!notificationsAllowed) Color(0xFFE7A198) else PulseMuted,
                    modifier = Modifier.size(19.dp),
                )
            }
            IconButton(onClick = onDisconnect, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Close, localized("Disconnect", "Отключиться"), tint = PulseMuted)
            }
        }
        HorizontalDivider(color = PulseLine)
        (renameError ?: createError ?: state.commandError)?.let { error ->
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF251C19)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(error, Modifier.padding(12.dp), color = Color(0xFFE7B0A8), fontSize = 10.sp)
            }
        }

        if (!state.connected) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF251C19)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Row(Modifier.padding(start = 12.dp, top = 8.dp, end = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.WifiTethering, null, tint = Color(0xFFE7A198), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        state.message ?: localized("Reconnect your desktop to resume sync.", "Включите синхронизацию на компьютере, чтобы восстановить связь."),
                        Modifier.weight(1f),
                        color = Color(0xFFE7B0A8),
                        fontSize = 10.sp,
                        lineHeight = 15.sp,
                    )
                    TextButton(onClick = onReconnect) {
                        Text(localized("Reconnect", "Подключиться"), color = PulseAccent, fontSize = 10.sp)
                    }
                }
            }
        }
        updateMessage?.let { update ->
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1A2016)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Refresh, null, tint = PulseAccent, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(update, Modifier.weight(1f), color = Color(0xFFD8E8C1), fontSize = 10.sp)
                    if (updateFileReady) TextButton(onClick = onInstallUpdate) {
                        Text(localized("Install", "Установить"), color = PulseAccent)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(localized("RECENT SESSIONS", "НЕДАВНИЕ СЕССИИ"), Modifier.weight(1f), color = PulseMuted, fontSize = 9.sp, letterSpacing = 1.4.sp)
            TextButton(onClick = onCheckUpdate, enabled = !updateBusy) {
                if (updateBusy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = PulseAccent)
                else Text(localized("Check updates", "Обновления"), color = PulseMuted, fontSize = 10.sp)
            }
        }
        if (state.projects.isEmpty()) {
            EmptyState()
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                state.projects.forEach { project ->
                    val projectCollapsed = project.name in collapsedProjects
                    val hasUnread = project.sessions.any { session ->
                        SyncRepository.sessionKey(project.name, session.id) in state.unreadSessionKeys
                    }
                    item(key = "project-${project.name}") {
                        ProjectHeader(
                            project = project,
                            collapsed = projectCollapsed,
                            hasUnread = hasUnread,
                            canManage = canManage,
                            creating = creatingProject == project.name,
                            onToggle = { toggleProjectCollapsed(project.name) },
                            onCreateSession = {
                                if (creatingProject == null) {
                                    createError = null
                                    scope.launch {
                                        creatingProject = project.name
                                        val result = SyncRepository.createSession(project.name)
                                        creatingProject = null
                                        if (result.ok) {
                                            val sessionId = result.data?.optString("id").orEmpty()
                                            if (sessionId.isNotBlank()) onOpenSession(project.name, sessionId)
                                            else createError = createSessionMissingIdError
                                        } else {
                                            createError = result.error ?: createSessionError
                                        }
                                    }
                                }
                            },
                        )
                    }
                    if (!projectCollapsed) {
                        if (project.sessions.isEmpty()) {
                            item(key = "empty-${project.name}") {
                                Text(
                                    if (canManage) localized("No sessions yet · tap + to start one", "Сессий пока нет · нажмите +, чтобы создать")
                                    else localized("No sessions yet", "Сессий пока нет"),
                                    Modifier.padding(start = 26.dp, bottom = 8.dp),
                                    color = PulseMuted,
                                    fontSize = 10.sp,
                                )
                            }
                        } else {
                            val sessionGroups = groupSessions(project.sessions)
                            sessionGroups.groups.forEach { group ->
                                val groupKey = "${project.name}::${group.name}"
                                val groupCollapsed = groupKey in collapsedGroups
                                val groupUnread = group.sessions.any { session ->
                                    SyncRepository.sessionKey(project.name, session.id) in state.unreadSessionKeys
                                }
                                item(key = "group-$groupKey") {
                                    SessionGroupHeader(
                                        name = group.name,
                                        count = group.sessions.size,
                                        collapsed = groupCollapsed,
                                        unread = groupUnread,
                                        onToggle = { toggleGroupCollapsed(groupKey) },
                                    )
                                }
                                if (!groupCollapsed) {
                                    items(group.sessions, key = { "${project.name}-${it.id}" }) { session ->
                                        SessionCard(
                                            project,
                                            session,
                                            unread = SyncRepository.sessionKey(project.name, session.id) in state.unreadSessionKeys,
                                            canDelete = canManage && !deleting,
                                            onDelete = { pendingDelete = project to session },
                                        ) { onOpenSession(project.name, session.id) }
                                    }
                                }
                            }
                            if (sessionGroups.groups.isNotEmpty() && sessionGroups.ungrouped.isNotEmpty()) {
                                item(key = "ungrouped-${project.name}") {
                                    Text(
                                        localized("UNGROUPED", "БЕЗ ГРУППЫ"),
                                        Modifier.padding(start = 8.dp, top = 4.dp),
                                        color = PulseMuted,
                                        fontSize = 8.sp,
                                        letterSpacing = 1.2.sp,
                                    )
                                }
                            }
                            items(sessionGroups.ungrouped, key = { "${project.name}-${it.id}" }) { session ->
                                SessionCard(
                                    project,
                                    session,
                                    unread = SyncRepository.sessionKey(project.name, session.id) in state.unreadSessionKeys,
                                    canDelete = canManage && !deleting,
                                    onDelete = { pendingDelete = project to session },
                                ) { onOpenSession(project.name, session.id) }
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Lock, null, tint = PulseMuted, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                if (state.canSendPrompts) localized("Prompts run on desktop · files stay on computer", "Запросы выполняются на компьютере · файлы остаются там же")
                else localized("Read-only · files and prompts stay on desktop", "Только чтение · файлы и запросы остаются на компьютере"),
                color = PulseMuted,
                fontSize = 9.sp,
            )
        }
    }
    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text(localized("Settings", "Настройки")) },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    Text(localized("Device name", "Имя устройства"), color = PulseMuted, fontSize = 9.sp)
                    Spacer(Modifier.height(5.dp))
                    OutlinedTextField(
                        value = deviceNameDraft,
                        onValueChange = { deviceNameDraft = it.take(40) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = state.connected,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = {
                                if (onRenameDevice(deviceNameDraft.trim())) {
                                    renameError = null
                                } else {
                                    renameError = renameSendError
                                }
                            },
                            enabled = state.connected && deviceNameDraft.isNotBlank(),
                        ) { Text(localized("Save name", "Сохранить имя"), color = PulseAccent, fontSize = 10.sp) }
                    }
                    renameError?.let {
                        Text(it, color = Color(0xFFE7A198), fontSize = 10.sp)
                    }
                    HorizontalDivider(color = PulseLine, modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        localized("Notifications", "Уведомления"),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        if (notificationsAllowed) localized("Enabled", "Включены")
                        else localized("Disabled — no alerts about finished runs or questions.", "Выключены — нет оповещений о завершении и вопросах."),
                        color = if (notificationsAllowed) Color(0xFFC5D6A9) else Color(0xFFE7B0A8),
                        fontSize = 10.sp,
                        lineHeight = 15.sp,
                    )
                    if (!notificationsAllowed) {
                        TextButton(onClick = onEnableNotifications) {
                            Text(localized("Enable notifications", "Разрешить уведомления"), color = PulseAccent, fontSize = 10.sp)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (fullScreenAlertsAllowed) localized("Screen wake: allowed", "Включение экрана: разрешено")
                        else localized("Screen wake: disabled", "Включение экрана: выключено"),
                        color = if (fullScreenAlertsAllowed) Color(0xFFC5D6A9) else PulseMuted,
                        fontSize = 10.sp,
                    )
                    if (!fullScreenAlertsAllowed) {
                        TextButton(onClick = onEnableFullScreenAlerts) {
                            Text(localized("Allow screen wake", "Разрешить включение экрана"), color = PulseAccent, fontSize = 10.sp)
                        }
                    }
                    HorizontalDivider(color = PulseLine, modifier = Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(localized("Updates", "Обновления"), Modifier.weight(1f), color = Color(0xFFE3E5E9), fontSize = 10.sp)
                        TextButton(onClick = onCheckUpdate, enabled = !updateBusy) {
                            if (updateBusy) CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp, color = PulseAccent)
                            else Text(localized("Check", "Проверить"), color = PulseAccent, fontSize = 10.sp)
                        }
                        if (updateFileReady) {
                            TextButton(onClick = onInstallUpdate) {
                                Text(localized("Install", "Установить"), color = PulseAccent, fontSize = 10.sp)
                            }
                        }
                    }
                    updateMessage?.let {
                        Text(it, color = Color(0xFFD8E8C1), fontSize = 9.sp, lineHeight = 14.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettings = false }) {
                    Text(localized("Close", "Закрыть"), color = PulseMuted)
                }
            },
            containerColor = PulsePanel,
            titleContentColor = Color.White,
            textContentColor = PulseMuted,
        )
    }
    pendingDelete?.let { (project, session) ->
        AlertDialog(
            onDismissRequest = { if (!deleting) pendingDelete = null },
            title = { Text(localized("Delete this session?", "Удалить эту сессию?")) },
            text = {
                Text(
                    localized(
                        "“{title}” will be deleted on the desktop together with its OpenCode history. This cannot be undone.",
                        "«{title}» будет удалена на компьютере вместе с историей OpenCode. Отменить это нельзя.",
                    ).replace("{title}", session.title),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (deleting) return@TextButton
                        deleting = true
                        createError = null
                        scope.launch {
                            val result = SyncRepository.deleteSession(project.name, session.id)
                            deleting = false
                            if (result.ok) {
                                pendingDelete = null
                            } else {
                                createError = result.error ?: deleteSessionError
                                pendingDelete = null
                            }
                        }
                    },
                    enabled = !deleting,
                ) {
                    if (deleting) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Color(0xFFE7A198))
                    else Text(localized("Delete", "Удалить"), color = Color(0xFFE7A198))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }, enabled = !deleting) {
                    Text(localized("Cancel", "Отмена"), color = PulseMuted)
                }
            },
            containerColor = PulsePanel,
            titleContentColor = Color.White,
            textContentColor = PulseMuted,
        )
    }
}

@Composable
private fun ProjectHeader(
    project: SyncProject,
    collapsed: Boolean,
    hasUnread: Boolean,
    canManage: Boolean,
    creating: Boolean,
    onToggle: () -> Unit,
    onCreateSession: () -> Unit,
) {
    val limits = listOfNotNull(
        project.sandboxMemory?.takeIf { it.isNotBlank() }?.let { "SBX $it" },
        project.sandboxCpus?.takeIf { it > 0 }?.let { "$it CPU" },
    ).joinToString(" · ")
    val subtitle = listOfNotNull(
        project.model.takeIf { it.isNotBlank() },
        limits.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    if (collapsed) {
        val shape = RoundedCornerShape(10.dp)
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp)
                .then(
                    if (hasUnread) Modifier.background(PulsePanel, shape).border(1.dp, PulseAccent.copy(alpha = 0.65f), shape)
                    else Modifier,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).clickable(onClick = onToggle).padding(
                    start = if (hasUnread) 10.dp else 4.dp,
                    end = 4.dp,
                    top = 8.dp,
                    bottom = 8.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.FolderOpen, null, tint = Color(0xFFA8B593), modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp))
                Text(
                    project.name,
                    Modifier.weight(1f),
                    color = Color(0xFFB9C1AD),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (project.sessions.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Text(project.sessions.size.toString(), color = PulseMuted, fontSize = 9.sp)
                }
                if (hasUnread) {
                    Spacer(Modifier.width(7.dp))
                    Box(Modifier.size(7.dp).background(PulseAccent, CircleShape))
                }
                if (project.runtimeState == "starting" || project.runtimeState == "stopping") {
                    Spacer(Modifier.width(7.dp))
                    CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 2.dp, color = Color(0xFF9BB5E8))
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Filled.ExpandMore,
                    localized("Expand project", "Развернуть проект"),
                    tint = PulseMuted,
                    modifier = Modifier.size(17.dp),
                )
            }
            if (canManage) {
                IconButton(onClick = onCreateSession, enabled = !creating, modifier = Modifier.size(34.dp)) {
                    if (creating) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = PulseAccent)
                    else Icon(Icons.Filled.Add, localized("New session", "Новая сессия"), tint = PulseAccent, modifier = Modifier.size(18.dp))
                }
            }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 9.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clickable(onClick = onToggle).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.FolderOpen, null, tint = Color(0xFFA8B593), modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(7.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        project.name,
                        color = Color(0xFFB9C1AD),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hasUnread) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(6.dp).background(PulseAccent, CircleShape))
                    }
                }
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = PulseMuted, fontSize = 8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (project.runtimeState == "starting") {
                    Text(
                        if (project.runtimeMode == "sandbox") localized("Starting SBX sandbox…", "Поднимается SBX-песочница…")
                        else localized("Starting OpenCode server…", "Запускается сервер OpenCode…"),
                        color = Color(0xFF9BB5E8),
                        fontSize = 8.sp,
                    )
                } else if (project.runtimeState == "stopping") {
                    Text(
                        localized("Stopping idle server…", "Останавливается неактивный сервер…"),
                        color = PulseMuted,
                        fontSize = 8.sp,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Filled.ExpandLess,
                localized("Collapse project", "Свернуть проект"),
                tint = PulseMuted,
                modifier = Modifier.size(17.dp),
            )
        }
        if (canManage) {
            IconButton(onClick = onCreateSession, enabled = !creating, modifier = Modifier.size(34.dp)) {
                if (creating) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = PulseAccent)
                else Icon(Icons.Filled.Add, localized("New session", "Новая сессия"), tint = PulseAccent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun SessionGroupHeader(
    name: String,
    count: Int,
    collapsed: Boolean,
    unread: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (collapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
            if (collapsed) localized("Expand group", "Развернуть группу") else localized("Collapse group", "Свернуть группу"),
            tint = PulseMuted,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Filled.FolderOpen, null, tint = Color(0xFF8F9BB3), modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            name,
            Modifier.weight(1f),
            color = Color(0xFFC3CBD6),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (unread) {
            Box(Modifier.size(6.dp).background(PulseAccent, CircleShape))
            Spacer(Modifier.width(5.dp))
        }
        Text(count.toString(), color = PulseMuted, fontSize = 9.sp)
    }
}

@Composable
private fun ActiveSubagentsCard(
    subagents: List<SyncSubagent>,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val countLabel = if (subagents.size == 1) {
        localized("1 subagent working", "1 субагент работает")
    } else {
        localized("${subagents.size} subagents working", "Субагентов: ${subagents.size} — работают")
    }
    val more = subagents.size - 2
    val previewText = subagentPreview(subagents) + if (more > 0) "  +$more" else ""
    Column(
        modifier.fillMaxWidth().background(Color(0xFF12151A), RoundedCornerShape(10.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = Color(0xFF9BB5E8))
            Spacer(Modifier.width(6.dp))
            Text(
                countLabel,
                color = Color(0xFF9BB5E8),
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                previewText,
                Modifier.weight(1f),
                color = PulseMuted,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                if (expanded) localized("Collapse subagents", "Свернуть субагентов") else localized("Expand subagents", "Развернуть субагентов"),
                tint = PulseMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        if (expanded) {
            Column(
                Modifier.padding(start = 11.dp, end = 11.dp, bottom = 9.dp, top = 1.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                subagents.forEach { subagent ->
                    Row(verticalAlignment = Alignment.Top) {
                        CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp, color = Color(0xFF9BB5E8))
                        Spacer(Modifier.width(7.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                subagentPrimary(subagent),
                                color = Color(0xFFC9D2BC),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            subagentSecondary(subagent)?.let { detail ->
                                Text(
                                    detail,
                                    Modifier.padding(top = 1.dp),
                                    color = PulseMuted,
                                    fontSize = 9.sp,
                                    lineHeight = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (subagent.status == "waiting") localized("Waiting", "Ждёт") else localized("Working", "Работает"),
                            color = Color(0xFF9BB5E8),
                            fontSize = 8.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveBackgroundJobsCard(jobs: List<SyncBackgroundJob>, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().background(Color(0xFF12161B), RoundedCornerShape(10.dp)).padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = Color(0xFFF0C36A))
            Spacer(Modifier.width(6.dp))
            Text(
                localized("Background task — waiting for result", "Фоновая задача — ждём результат"),
                Modifier.weight(1f),
                color = Color(0xFFF0C36A),
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        jobs.forEach { job ->
            Row(verticalAlignment = Alignment.Top) {
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        backgroundJobKindLabel(job),
                        color = PulseMuted,
                        fontSize = 8.sp,
                        letterSpacing = 0.3.sp,
                    )
                    Text(
                        backgroundJobPrimary(job),
                        Modifier.padding(top = 1.dp),
                        color = Color(0xFFD2D9E2),
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val secondary = backgroundJobSecondary(job)
                    if (secondary != null) {
                        Text(
                            secondary,
                            Modifier.padding(top = 1.dp),
                            color = PulseMuted,
                            fontSize = 9.sp,
                            lineHeight = 13.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    localized("Waiting", "Ждёт"),
                    color = Color(0xFFF0C36A),
                    fontSize = 8.sp,
                )
            }
        }
    }
}

private fun backgroundJobKindLabel(job: SyncBackgroundJob): String = when (job.kind) {
    "shell" -> localizedSimple("BACKGROUND COMMAND", "ФОНОВАЯ КОМАНДА")
    "subagent" -> localizedSimple("BACKGROUND SUBAGENT", "ФОНОВЫЙ СУБАГЕНТ")
    "image" -> localizedSimple("IMAGE GENERATION", "ГЕНЕРАЦИЯ ИЗОБРАЖЕНИЯ")
    "video" -> localizedSimple("VIDEO GENERATION", "ГЕНЕРАЦИЯ ВИДЕО")
    "codemode" -> localizedSimple("BACKGROUND PROGRAM", "ФОНОВАЯ ПРОГРАММА")
    else -> localizedSimple("BACKGROUND JOB", "ФОНОВАЯ ЗАДАЧА")
}

private fun backgroundJobPrimary(job: SyncBackgroundJob): String =
    job.title?.trim()?.takeIf { it.isNotBlank() }
        ?: job.description?.trim()?.takeIf { it.isNotBlank() }
        ?: job.command?.trim()?.takeIf { it.isNotBlank() }
        ?: job.path?.trim()?.takeIf { it.isNotBlank() }
        ?: job.agent?.trim()?.takeIf { it.isNotBlank() }
        ?: job.kind

private fun backgroundJobSecondary(job: SyncBackgroundJob): String? {
    val primary = backgroundJobPrimary(job)
    return listOfNotNull(
        job.command?.trim()?.takeIf { it.isNotBlank() && it != primary },
        job.agent?.trim()?.takeIf { it.isNotBlank() && it != primary },
        job.description?.trim()?.takeIf { it.isNotBlank() && it != primary },
        job.path?.trim()?.takeIf { it.isNotBlank() && it != primary },
    ).firstOrNull()
}

@Composable
private fun SessionCard(
    project: SyncProject,
    session: SyncSession,
    unread: Boolean,
    canDelete: Boolean,
    onDelete: () -> Unit,
    onClick: () -> Unit,
) {
    val lastAssistant = session.messages.lastOrNull { it.role == "assistant" }
    val effectiveStatus = session.status?.let { sessionStatusToMessageStatus(it) } ?: lastAssistant?.status
    val activeSubagents = session.subagents.filter { it.isActive }
    val activeBackgroundJobs = session.backgroundJobs.filter { it.isActive }
    val statusColor = when (effectiveStatus) {
        "running" -> Color(0xFF9BB5E8)
        "error" -> Color(0xFFE7A198)
        "completed" -> PulseAccent
        else -> PulseMuted
    }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        border = if (unread) androidx.compose.foundation.BorderStroke(1.dp, PulseAccent.copy(alpha = 0.7f)) else null,
        colors = CardDefaults.cardColors(containerColor = PulsePanel),
        shape = RoundedCornerShape(11.dp),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PhoneAndroid, null, tint = statusColor, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(9.dp))
                Text(session.title, Modifier.weight(1f), color = Color(0xFFE3E5E9), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (unread) {
                    Surface(color = PulseAccent, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            localized("NEW", "НОВОЕ"),
                            Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            color = Color(0xFF171B12),
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                StatusPill(effectiveStatus)
                if (canDelete) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Filled.Delete,
                            localized("Delete session", "Удалить сессию"),
                            tint = Color(0xFF8E6B66),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(
                if (session.messages.isEmpty() && !session.historyReady) {
                    localized("Open to load messages", "Откройте, чтобы загрузить сообщения")
                } else if (session.messages.isEmpty() && session.historyError != null) {
                    localized("History unavailable", "История недоступна")
                } else {
                    lastAssistant?.content?.takeIf { it.isNotBlank() }
                        ?: session.messages.lastOrNull()?.content.orEmpty().ifBlank { localized("No messages yet", "Сообщений пока нет") }
                },
                color = PulseMuted,
                fontSize = 10.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (activeBackgroundJobs.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp, color = Color(0xFFF0C36A))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        localized("Waiting for background task: ", "Ожидает фоновую задачу: ") +
                            backgroundJobPrimary(activeBackgroundJobs.first()),
                        Modifier.weight(1f),
                        color = Color(0xFFF0C36A),
                        fontSize = 9.sp,
                        lineHeight = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (activeSubagents.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp, color = Color(0xFF9BB5E8))
                    Spacer(Modifier.width(6.dp))
                    val prefix = if (activeSubagents.size == 1) localized("Subagent: ", "Подагент: ")
                    else localized("${activeSubagents.size} subagents: ", "Подагенты (${activeSubagents.size}): ")
                    val more = activeSubagents.size - 2
                    val summary = subagentPreview(activeSubagents) + if (more > 0) "  +$more" else ""
                    Text(
                        prefix + summary,
                        Modifier.weight(1f),
                        color = Color(0xFF9BB5E8),
                        fontSize = 9.sp,
                        lineHeight = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            val isRussian = LocalConfiguration.current.locales[0].language == "ru"
            val created = session.createdAt?.takeIf { session.messages.isNotEmpty() }?.let {
                localized("created {time}", "создана {time}").replace("{time}", formatDateTime(it))
            }
            session.usage?.total?.takeIf { it.hasData }?.let { total ->
                Text(
                    formatUsageSummary(total, isRussian).orEmpty(),
                    color = Color(0xFFB9CAA8),
                    fontSize = 9.sp,
                )
                Spacer(Modifier.height(4.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(project.name, session.backend?.takeIf { it == "codex" }?.let { "Codex" }, created, relativeTime(session.updatedAt)).joinToString("  ·  "),
                    Modifier.weight(1f),
                    color = Color(0xFF6F7782),
                    fontSize = 9.sp,
                )
                session.contextUsage?.percent?.let { percent ->
                    Spacer(Modifier.width(8.dp))
                    ContextBadge(percent)
                }
            }
        }
    }
}

@Composable
private fun SessionScreen(
    project: SyncProject,
    session: SyncSession,
    connected: Boolean,
    canSendPrompts: Boolean,
    commandError: String?,
    onBack: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenMedia: (MediaViewerSelection) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isRussian = LocalConfiguration.current.locales[0].language == "ru"
    val listState = remember(session.id) { androidx.compose.foundation.lazy.LazyListState() }
    var autoScroll by remember(session.id) { mutableStateOf(true) }
    var programmaticScroll by remember { mutableStateOf(false) }
    val atBottom by remember { derivedStateOf { !listState.canScrollForward } }
    var draft by rememberSaveable(project.name, session.id) { mutableStateOf("") }
    val defaultVoiceLanguage = if (Locale.getDefault().language == "ru") "ru-RU" else "en-US"
    var voiceLanguage by rememberSaveable(project.name, session.id) { mutableStateOf(defaultVoiceLanguage) }
    var voiceInputError by remember { mutableStateOf<String?>(null) }
    var voiceActive by remember(project.name, session.id) { mutableStateOf(false) }
    var voiceBase by remember { mutableStateOf("") }
    var voiceCommitted by remember { mutableStateOf("") }
    var voicePartial by remember { mutableStateOf("") }
    var actionError by remember { mutableStateOf<String?>(null) }
    var sendBusy by remember { mutableStateOf(false) }
    var interruptBusy by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    val modelListState = androidx.compose.foundation.lazy.rememberLazyListState()
    var models by remember(project.name) { mutableStateOf<List<String>>(emptyList()) }
    var modelsLoading by remember { mutableStateOf(false) }
    var modelsError by remember { mutableStateOf<String?>(null) }
    var modelQuery by remember { mutableStateOf("") }
    var modelSaving by remember { mutableStateOf(false) }
    var favoriteModels by remember { mutableStateOf(ModelPreferences.favorites(context)) }
    var recentModels by remember { mutableStateOf(ModelPreferences.recents(context)) }
    var questionDrafts by remember(session.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var replyBusyId by remember { mutableStateOf<String?>(null) }
    var replyError by remember { mutableStateOf<String?>(null) }
    var replyErrorId by remember { mutableStateOf<String?>(null) }
    var activeSubagentsExpanded by rememberSaveable(session.id) { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf(session.title) }
    var renameBusy by remember { mutableStateOf(false) }
    var renameError by remember { mutableStateOf<String?>(null) }
    val microphonePermissionError = localized("Microphone permission is required for voice input.", "Для голосового ввода нужен доступ к микрофону.")
    val modelsLoadError = localized("Could not load models from the desktop.", "Не удалось загрузить модели с компьютера.")
    val stopAgentError = localized("Could not stop the agent.", "Не удалось остановить агента.")
    val sendMessageError = localized("Could not send the message.", "Не удалось отправить сообщение.")
    val changeModelError = localized("Could not change the model.", "Не удалось сменить модель.")
    val replyErrorText = localized("Could not send the answer to the desktop.", "Не удалось отправить ответ на компьютер.")
    val renameSessionError = localized("Could not rename the session.", "Не удалось переименовать сессию.")
    val running = isSessionRunning(session.status) ||
        session.messages.lastOrNull()?.let { it.role == "assistant" && it.status == "running" } == true
    val feed = remember(session.messages, session.tasks, isRussian) { buildSessionFeed(session.messages, session.tasks) }
    val activeSubagents = session.subagents.filter { it.isActive }
    val activeBackgroundJobs = session.backgroundJobs.filter { it.isActive }
    val activeSubagentSummary = run {
        val more = activeSubagents.size - 2
        subagentPreview(activeSubagents) + if (more > 0) "  +$more" else ""
    }
    LaunchedEffect(project.name, session.id) {
        if (!session.historyReady || session.historyError != null) {
            SyncRepository.loadSession(project.name, session.id)
        }
    }

    val voiceTextHandler by rememberUpdatedState { committed: String, partial: String ->
        if (voiceActive) {
            voiceCommitted = committed
            voicePartial = partial
            draft = appendTranscript(voiceBase, committed, partial).take(6_000)
        }
    }
    val voiceErrorHandler by rememberUpdatedState { message: String ->
        if (voiceActive) {
            voiceInputError = message
            voiceActive = false
            voiceCommitted = ""
            voicePartial = ""
        }
    }
    val dictation = remember {
        VoiceDictation(
            context = context,
            onText = { committed, partial -> voiceTextHandler(committed, partial) },
            onError = { message -> voiceErrorHandler(message) },
        )
    }
    DisposableEffect(Unit) {
        onDispose { dictation.destroy() }
    }
    LaunchedEffect(project.name, session.id) {
        if (dictation.isListening) {
            dictation.stop()
            voiceActive = false
            voiceCommitted = ""
            voicePartial = ""
        }
    }
    LaunchedEffect(connected) {
        if (!connected && voiceActive) {
            dictation.stop()
            voiceActive = false
            voiceCommitted = ""
            voicePartial = ""
        }
    }

    val startVoice: () -> Unit = {
        voiceInputError = null
        voiceBase = draft.trimEnd()
        voiceCommitted = ""
        voicePartial = ""
        voiceActive = true
        dictation.start(voiceLanguage)
    }
    val stopVoice: () -> Unit = {
        val finalText = dictation.stop()
        voiceActive = false
        draft = appendTranscript(voiceBase, finalText, "").take(6_000)
        voiceCommitted = ""
        voicePartial = ""
    }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoice()
        else voiceInputError = microphonePermissionError
    }

    val openModelPicker: () -> Unit = {
        showModelPicker = true
        modelQuery = ""
        modelsError = null
        models = emptyList()
        modelsLoading = true
        scope.launch {
            val result = SyncRepository.listModels(project.name)
            modelsLoading = false
            if (result.ok) {
                val array = result.data?.optJSONArray("models")
                models = buildList {
                    if (array != null) {
                        for (index in 0 until array.length()) {
                            val value = array.optString(index)
                            if (value.isNotBlank()) add(value)
                        }
                    }
                }
            } else {
                modelsError = result.error ?: modelsLoadError
            }
        }
    }
    val selectModel: (String) -> Unit = { model ->
        if (!modelSaving) {
            modelSaving = true
            modelsError = null
            scope.launch {
                val result = SyncRepository.setModel(project.name, model)
                modelSaving = false
                if (result.ok) {
                    recentModels = ModelPreferences.addRecent(context, model)
                    showModelPicker = false
                } else {
                    modelsError = result.error ?: changeModelError
                }
            }
        }
    }
    val toggleFavoriteModel: (String) -> Unit = { model ->
        favoriteModels = ModelPreferences.toggleFavorite(context, model)
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to !listState.canScrollForward }
            .collect { (scrolling, bottom) ->
                if (scrolling && !programmaticScroll) autoScroll = false
                else if (!scrolling && bottom) autoScroll = true
            }
    }
    val scrollToBottom: suspend () -> Unit = {
        if (feed.isNotEmpty()) {
            programmaticScroll = true
            try {
                listState.animateScrollToItem(feed.lastIndex)
            } finally {
                programmaticScroll = false
                autoScroll = true
            }
        }
    }
    LaunchedEffect(feed.size, session.updatedAt, session.pendingQuestions.size, session.pendingPermissions.size) {
        if (autoScroll) scrollToBottom()
    }
    LaunchedEffect(showModelPicker, modelQuery) {
        if (showModelPicker) modelListState.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF0D0F12))) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, localized("Back", "Назад"), tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(session.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = canSendPrompts && connected, onClick = openModelPicker),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        listOfNotNull(project.name, session.backend?.takeIf { it == "codex" }?.let { "Codex" }, project.model.ifBlank { localized("Default model", "Модель по умолчанию") }).joinToString(" · "),
                        Modifier.weight(1f),
                        color = PulseMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (canSendPrompts && connected) {
                        Icon(Icons.Filled.KeyboardArrowDown, localized("Change model", "Сменить модель"), tint = Color(0xFF9EB47A), modifier = Modifier.size(14.dp))
                    }
                }
                session.usage?.let { usage -> if (usage.total.hasData) SessionUsageHeader(usage) }
                if (activeBackgroundJobs.isNotEmpty()) {
                    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = Color(0xFFF0C36A))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            localized("Waiting: ", "Ожидание: ") + backgroundJobPrimary(activeBackgroundJobs.first()),
                            color = Color(0xFFF0C36A),
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (activeSubagents.isNotEmpty()) {
                    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = Color(0xFF9BB5E8))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            localized("Subagents: ", "Подагенты: ") + activeSubagentSummary,
                            color = Color(0xFF9BB5E8),
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            session.contextUsage?.percent?.let { percent ->
                ContextBadge(percent)
                Spacer(Modifier.width(6.dp))
            }
            Box(Modifier.size(7.dp).background(if (connected) PulseAccent else Color(0xFFE0A198), CircleShape))
            Spacer(Modifier.width(8.dp))
            if (canSendPrompts && connected) {
                IconButton(onClick = {
                    renameDraft = session.title
                    renameError = null
                    showRenameDialog = true
                }) { Icon(Icons.Filled.Edit, localized("Rename session", "Переименовать сессию"), tint = PulseMuted, modifier = Modifier.size(18.dp)) }
            }
            IconButton(onClick = onDisconnect) { Icon(Icons.Filled.Close, null, tint = PulseMuted) }
        }
        HorizontalDivider(color = PulseLine)
        Column(Modifier.weight(1f).fillMaxWidth()) {
            if (activeBackgroundJobs.isNotEmpty()) {
                ActiveBackgroundJobsCard(
                    activeBackgroundJobs,
                    Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp),
                )
            }
            if (activeSubagents.isNotEmpty()) {
                ActiveSubagentsCard(
                    activeSubagents,
                    expanded = activeSubagentsExpanded,
                    onToggle = { activeSubagentsExpanded = !activeSubagentsExpanded },
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = if (activeBackgroundJobs.isNotEmpty()) 6.dp else 10.dp),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (feed.isEmpty() && session.pendingQuestions.isEmpty() && session.pendingPermissions.isEmpty()) {
                    item {
                        when {
                            !session.historyReady -> Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp, color = PulseAccent)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (project.runtimeState == "starting") {
                                        if (project.runtimeMode == "sandbox") localized("Starting SBX sandbox…", "Поднимается SBX-песочница…")
                                        else localized("Starting OpenCode server…", "Запускается сервер OpenCode…")
                                    } else {
                                        localized("Loading session history…", "Загрузка истории сессии…")
                                    },
                                    color = PulseMuted,
                                    fontSize = 12.sp,
                                )
                            }
                            session.historyError != null -> Text(
                                localized("Could not load session history.", "Не удалось загрузить историю сессии.")
                                    + " " + session.historyError,
                                color = Color(0xFFE7A198),
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            )
                            else -> Text(localized("This session has no messages yet.", "В этой сессии пока нет сообщений."), color = PulseMuted, fontSize = 12.sp)
                        }
                    }
                }
                items(feed, key = { it.key }) { item ->
                    when (item) {
                        is SessionFeedItem.Day -> DayHeader(item.label)
                        is SessionFeedItem.Message -> MessageFeedRow(item.message, item.block, project.name, onOpenMedia)
                        is SessionFeedItem.Activity -> ActivityGroupRow(item)
                        is SessionFeedItem.TaskUsage -> TaskUsageRow(item.task)
                    }
                }
                session.pendingPermissions.forEach { permission ->
                    item(key = "permission:${permission.id}") {
                        PendingPermissionCard(
                            permission = permission,
                            busy = replyBusyId == permission.id,
                            error = replyError.takeIf { replyErrorId == permission.id },
                            onDecision = { decision ->
                                replyBusyId = permission.id
                                replyError = null
                                replyErrorId = null
                                scope.launch {
                                    val result = SyncRepository.replyPermission(project.name, session.id, permission.id, decision)
                                    replyBusyId = null
                                    if (!result.ok) {
                                        replyError = result.error ?: replyErrorText
                                        replyErrorId = permission.id
                                    }
                                }
                            },
                        )
                    }
                }
                session.pendingQuestions.forEach { question ->
                    item(key = "question:${question.id}") {
                        PendingQuestionCard(
                            question = question,
                            draft = questionDrafts[question.id].orEmpty(),
                            busy = replyBusyId == question.id,
                            error = replyError.takeIf { replyErrorId == question.id },
                            onDraftChange = { value -> questionDrafts = questionDrafts + (question.id to value.take(4_000)) },
                            onSubmit = { raw ->
                                replyBusyId = question.id
                                replyError = null
                                replyErrorId = null
                                scope.launch {
                                    val result = SyncRepository.replyQuestion(
                                        project.name,
                                        session.id,
                                        question.id,
                                        buildQuestionAnswer(raw, question.fields),
                                    )
                                    replyBusyId = null
                                    if (result.ok) {
                                        questionDrafts = questionDrafts - question.id
                                    } else {
                                        replyError = result.error ?: replyErrorText
                                        replyErrorId = question.id
                                    }
                                }
                            },
                        )
                    }
                }
                session.lastTurn?.takeIf { it.outcome != "failed" }?.let { turn ->
                    item(key = "turn-summary") {
                        Text(
                            localized("Turn {outcome} in {duration}", "Ход {outcome} за {duration}")
                                .replace("{outcome}", if (turn.outcome == "cancelled") localized("cancelled", "отменён") else localized("completed", "завершён"))
                                .replace("{duration}", formatDuration(turn.durationMs, isRussian)),
                            Modifier.padding(top = 4.dp),
                            color = PulseMuted,
                            fontSize = 9.sp,
                        )
                    }
                }
            }
            if (!atBottom && feed.isNotEmpty()) {
                SmallFloatingActionButton(
                    onClick = { scope.launch { scrollToBottom() } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp),
                    containerColor = PulsePanel,
                    contentColor = PulseAccent,
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, localized("Scroll to bottom", "Прокрутить вниз"))
                }
            }
            }
        }
        HorizontalDivider(color = PulseLine)
        if (canSendPrompts) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (running || sendBusy) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp, color = Color(0xFF9BB5E8))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (sendBusy) localized("Sending to the desktop…", "Отправка на компьютер…")
                            else localized("Agent is working…", "Агент работает…"),
                            Modifier.weight(1f),
                            color = Color(0xFF9BB5E8),
                            fontSize = 10.sp,
                        )
                        if (running && !interruptBusy) {
                            TextButton(onClick = {
                                interruptBusy = true
                                actionError = null
                                scope.launch {
                                    val result = SyncRepository.interrupt(project.name, session.id)
                                    interruptBusy = false
                                    if (!result.ok) actionError = result.error ?: stopAgentError
                                }
                            }) { Text(localized("Stop", "Остановить"), color = Color(0xFFE7A198), fontSize = 10.sp) }
                        } else if (interruptBusy) {
                            Text(localized("Stopping…", "Остановка…"), color = PulseMuted, fontSize = 10.sp)
                        }
                    }
                }
                (actionError ?: commandError)?.let { Text(it, Modifier.padding(bottom = 5.dp), color = Color(0xFFE7A198), fontSize = 10.sp) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (voiceActive) localized("Listening · tap the mic to stop", "Слушаю · нажмите микрофон, чтобы закончить")
                        else localized("Voice input", "Голосовой ввод"),
                        color = if (voiceActive) Color(0xFFE7A198) else PulseMuted,
                        fontSize = 10.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            if (voiceActive) stopVoice()
                            voiceLanguage = if (voiceLanguage == "ru-RU") "en-US" else "ru-RU"
                        },
                        enabled = connected,
                    ) {
                        Text(
                            if (voiceLanguage == "ru-RU") "RU" else "EN",
                            color = if (connected) PulseAccent else PulseMuted,
                            fontSize = 11.sp,
                        )
                    }
                }
                voiceInputError?.let {
                    Text(it, Modifier.padding(bottom = 5.dp), color = Color(0xFFE7A198), fontSize = 10.sp)
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(6_000) },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(localized("Message the desktop agent…", "Написать агенту на компьютере…"), fontSize = 11.sp) },
                        enabled = connected && !voiceActive && !sendBusy,
                        minLines = 1,
                        maxLines = 4,
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            if (voiceActive) {
                                stopVoice()
                            } else if (Build.VERSION.SDK_INT < 23 ||
                                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            ) {
                                startVoice()
                            } else {
                                microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        enabled = connected && !sendBusy,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(
                            if (voiceActive) Icons.Filled.Stop else Icons.Filled.Mic,
                            if (voiceActive) localized("Stop dictation", "Закончить диктовку") else localized("Start dictation", "Начать диктовку"),
                            tint = when {
                                voiceActive -> Color(0xFFE7A198)
                                connected -> PulseAccent
                                else -> PulseMuted
                            },
                        )
                    }
                    IconButton(
                        onClick = {
                            val prompt = draft.trim()
                            if (prompt.isNotBlank() && !running && !sendBusy) {
                                actionError = null
                                sendBusy = true
                                scope.launch {
                                    val result = SyncRepository.sendPromptRequest(project.name, session.id, prompt)
                                    if (result.ok) {
                                        if (draft.trim() == prompt) draft = ""
                                    } else {
                                        actionError = result.error ?: sendMessageError
                                    }
                                    sendBusy = false
                                }
                            }
                        },
                        enabled = connected && draft.isNotBlank() && !running && !sendBusy,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            localized("Send message", "Отправить сообщение"),
                            tint = if (connected && draft.isNotBlank() && !running && !sendBusy) PulseAccent else PulseMuted,
                        )
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, tint = PulseMuted, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(6.dp))
                Text(localized("View only · prompts are disabled for this device", "Только просмотр · отправка запросов этому устройству запрещена"), color = PulseMuted, fontSize = 9.sp)
            }
        }
    }
    if (showModelPicker) {
        val options = remember(models, project.model) {
            (listOf(project.model).filter { it.isNotBlank() } + models).distinct()
        }
        val filtered = options.filter { model ->
            modelQuery.isBlank() || model.contains(modelQuery.trim(), ignoreCase = true)
        }
        val selectedOptions = filtered.filter { it == project.model }
        val favoriteOptions = filtered.filter { it != project.model && it in favoriteModels }
        val recentOptions = filtered.filter { it != project.model && it in recentModels && it !in favoriteModels }
        val otherOptions = filtered.filter { it != project.model && it !in favoriteModels && it !in recentModels }
        AlertDialog(
            onDismissRequest = { if (!modelSaving) showModelPicker = false },
            title = { Text(localized("Choose a model", "Выбор модели")) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = modelQuery,
                        onValueChange = { modelQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(localized("Search models", "Поиск моделей"), fontSize = 11.sp) },
                        leadingIcon = { Icon(Icons.Filled.Search, null, tint = PulseMuted, modifier = Modifier.size(17.dp)) },
                        singleLine = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    modelsError?.let {
                        Text(it, Modifier.padding(bottom = 6.dp), color = Color(0xFFE7A198), fontSize = 10.sp)
                    }
                    if (modelsLoading) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = PulseAccent)
                        }
                    } else {
                        LazyColumn(state = modelListState, modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                            if (filtered.isEmpty()) {
                                item {
                                    Text(
                                        localized("No models found", "Модели не найдены"),
                                        Modifier.padding(vertical = 10.dp),
                                        color = PulseMuted,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            if (selectedOptions.isNotEmpty()) {
                                item { ModelSectionLabel(localized("SELECTED", "ВЫБРАННАЯ")) }
                                items(selectedOptions) { model ->
                                    ModelOptionRow(
                                        model = model,
                                        selected = true,
                                        favorite = model in favoriteModels,
                                        enabled = !modelSaving,
                                        onSelect = { selectModel(model) },
                                        onToggleFavorite = { toggleFavoriteModel(model) },
                                    )
                                }
                            }
                            if (favoriteOptions.isNotEmpty()) {
                                item { ModelSectionLabel(localized("FAVORITES", "ИЗБРАННЫЕ")) }
                                items(favoriteOptions) { model ->
                                    ModelOptionRow(
                                        model = model,
                                        selected = model == project.model,
                                        favorite = true,
                                        enabled = !modelSaving,
                                        onSelect = { selectModel(model) },
                                        onToggleFavorite = { toggleFavoriteModel(model) },
                                    )
                                }
                            }
                            if (recentOptions.isNotEmpty()) {
                                item { ModelSectionLabel(localized("RECENT", "НЕДАВНИЕ")) }
                                items(recentOptions) { model ->
                                    ModelOptionRow(
                                        model = model,
                                        selected = model == project.model,
                                        favorite = false,
                                        enabled = !modelSaving,
                                        onSelect = { selectModel(model) },
                                        onToggleFavorite = { toggleFavoriteModel(model) },
                                    )
                                }
                            }
                            if (otherOptions.isNotEmpty()) {
                                if (selectedOptions.isNotEmpty() || favoriteOptions.isNotEmpty() || recentOptions.isNotEmpty()) {
                                    item { ModelSectionLabel(localized("ALL MODELS", "ВСЕ МОДЕЛИ")) }
                                }
                                items(otherOptions) { model ->
                                    ModelOptionRow(
                                        model = model,
                                        selected = model == project.model,
                                        favorite = false,
                                        enabled = !modelSaving,
                                        onSelect = { selectModel(model) },
                                        onToggleFavorite = { toggleFavoriteModel(model) },
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { if (!modelSaving) showModelPicker = false }) {
                    Text(localized("Close", "Закрыть"), color = PulseMuted)
                }
            },
            containerColor = PulsePanel,
            titleContentColor = Color.White,
            textContentColor = PulseMuted,
        )
    }
    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { if (!renameBusy) showRenameDialog = false },
            title = { Text(localized("Rename session", "Переименовать сессию")) },
            text = {
                Column {
                    OutlinedTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it.take(120) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(localized("Session name", "Название сессии")) },
                        singleLine = true,
                    )
                    renameError?.let {
                        Text(it, Modifier.padding(top = 6.dp), color = Color(0xFFE7A198), fontSize = 10.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameBusy) return@TextButton
                        renameBusy = true
                        renameError = null
                        scope.launch {
                            val result = SyncRepository.renameSession(project.name, session.id, renameDraft.trim())
                            renameBusy = false
                            if (result.ok) {
                                showRenameDialog = false
                            } else {
                                renameError = result.error ?: renameSessionError
                            }
                        }
                    },
                    enabled = !renameBusy && renameDraft.isNotBlank(),
                ) {
                    if (renameBusy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = PulseAccent)
                    else Text(localized("Save", "Сохранить"), color = PulseAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }, enabled = !renameBusy) {
                    Text(localized("Cancel", "Отмена"), color = PulseMuted)
                }
            },
            containerColor = PulsePanel,
            titleContentColor = Color.White,
            textContentColor = PulseMuted,
        )
    }
}

private sealed interface MarkdownBlock {
    data class Paragraph(val text: String) : MarkdownBlock
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Bullet(val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Code(val language: String?, val text: String) : MarkdownBlock
}

private fun parseMarkdown(source: String): List<MarkdownBlock> {
    val lines = source.split('\n')
    val blocks = mutableListOf<MarkdownBlock>()
    val numberPrefix = Regex("^\\d+[.)]\\s+")
    fun isSpecial(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.isEmpty() ||
            trimmed.startsWith("```") ||
            trimmed.startsWith("#") ||
            trimmed.startsWith("- ") ||
            trimmed.startsWith("* ") ||
            trimmed.startsWith("+ ") ||
            trimmed.startsWith(">") ||
            numberPrefix.containsMatchIn(trimmed)
    }
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            val language = trimmed.removePrefix("```").trim().ifBlank { null }
            index += 1
            val code = StringBuilder()
            while (index < lines.size && !lines[index].trim().startsWith("```")) {
                if (code.isNotEmpty()) code.append('\n')
                code.append(lines[index])
                index += 1
            }
            if (index < lines.size) index += 1
            blocks += MarkdownBlock.Code(language, code.toString())
            continue
        }
        when {
            trimmed.isEmpty() -> index += 1
            trimmed.startsWith("#") -> {
                val level = trimmed.takeWhile { it == '#' }.length.coerceIn(1, 6)
                blocks += MarkdownBlock.Heading(level, trimmed.drop(level).trim())
                index += 1
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> {
                blocks += MarkdownBlock.Bullet(trimmed.drop(2).trim())
                index += 1
            }
            numberPrefix.containsMatchIn(trimmed) -> {
                blocks += MarkdownBlock.Bullet(trimmed.replaceFirst(numberPrefix, ""))
                index += 1
            }
            trimmed.startsWith(">") -> {
                blocks += MarkdownBlock.Quote(trimmed.removePrefix(">").trim())
                index += 1
            }
            else -> {
                val paragraph = StringBuilder()
                while (index < lines.size && !isSpecial(lines[index])) {
                    if (paragraph.isNotEmpty()) paragraph.append('\n')
                    paragraph.append(lines[index])
                    index += 1
                }
                blocks += MarkdownBlock.Paragraph(paragraph.toString())
            }
        }
    }
    return blocks
}

private const val MEDIA_LINK_TAG = "local-media"

private fun encodeMediaRef(ref: LocalMediaRef): String = JSONObject()
    .put("project", ref.projectName)
    .put("path", ref.path)
    .put("label", ref.label)
    .put("kind", if (ref.kind == LocalMediaKind.Video) "video" else "image")
    .toString()

private fun decodeMediaRef(raw: String): LocalMediaRef? = runCatching {
    val json = JSONObject(raw)
    LocalMediaRef(
        projectName = json.optString("project"),
        path = json.optString("path"),
        label = json.optString("label"),
        kind = if (json.optString("kind") == "video") LocalMediaKind.Video else LocalMediaKind.Image,
    )
}.getOrNull()?.takeIf { it.projectName.isNotBlank() && it.path.isNotBlank() }

private fun collectMediaRefs(raw: String, projectName: String): List<LocalMediaRef> {
    val annotated = inlineMarkdown(raw, projectName)
    return annotated.getStringAnnotations(MEDIA_LINK_TAG, 0, annotated.length)
        .sortedBy { it.start }
        .mapNotNull { decodeMediaRef(it.item) }
}

private fun collectMessageMediaRefs(message: ChatMessage, projectName: String): List<LocalMediaRef> {
    val blockTexts = message.blocks.filterIsInstance<ChatBlock.Text>().map { it.text }.filter { it.isNotBlank() }
    val sources = blockTexts.ifEmpty { listOf(message.content) }
    return sources.flatMap { collectMediaRefs(it, projectName) }
        .distinctBy { it.projectName + "\u0000" + it.path }
}

private fun AnnotatedString.Builder.appendMediaLink(
    label: String,
    ref: LocalMediaRef,
    prefix: String = "",
    codeStyle: Boolean = false,
) {
    val start = length
    if (prefix.isNotEmpty()) append(prefix)
    if (codeStyle) {
        withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0xFF101216), color = PulseAccent, textDecoration = TextDecoration.Underline)) {
            append(label)
        }
    } else {
        withStyle(SpanStyle(color = PulseAccent, textDecoration = TextDecoration.Underline)) {
            append(label)
        }
    }
    addStringAnnotation(MEDIA_LINK_TAG, encodeMediaRef(ref), start, length)
}

private fun inlineMarkdown(raw: String, projectName: String): AnnotatedString = buildAnnotatedString {
    var index = 0
    while (index < raw.length) {
        if (raw.startsWith("`", index)) {
            val end = raw.indexOf('`', index + 1)
            if (end > index) {
                val content = raw.substring(index + 1, end)
                val ref = resolveLocalMediaReference(content, projectName, content.substringAfterLast('/'))
                if (ref != null) {
                    appendMediaLink(content, ref, codeStyle = true)
                } else {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0xFF101216), color = Color(0xFFD8E8C1))) {
                        append(content)
                    }
                }
                index = end + 1
                continue
            }
        }
        if (raw.startsWith("**", index)) {
            val end = raw.indexOf("**", index + 2)
            if (end > index) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(raw.substring(index + 2, end)) }
                index = end + 2
                continue
            }
        }
        if (raw.startsWith("*", index)) {
            val end = raw.indexOf('*', index + 1)
            if (end > index + 1) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(raw.substring(index + 1, end)) }
                index = end + 1
                continue
            }
        }
        if (raw[index] == '[' || (raw[index] == '!' && index + 1 < raw.length && raw[index + 1] == '[')) {
            val isImage = raw[index] == '!'
            val open = if (isImage) index + 1 else index
            val close = raw.indexOf(']', open + 1)
            if (close > open && close + 1 < raw.length && raw[close + 1] == '(') {
                var depth = 1
                var end = close + 2
                while (end < raw.length && depth > 0) {
                    when (raw[end]) {
                        '(' -> depth += 1
                        ')' -> depth -= 1
                        '\\' -> if (end + 1 < raw.length) end += 1
                    }
                    end += 1
                }
                if (depth == 0) {
                    val labelRaw = raw.substring(open + 1, close)
                    val destination = raw.substring(close + 2, end - 1)
                    val ref = resolveLocalMediaReference(destination, projectName, labelRaw.takeIf { it.isNotBlank() })
                    if (ref != null) {
                        val label = labelRaw.takeIf { it.isNotBlank() } ?: ref.path.substringAfterLast('/')
                        appendMediaLink(label, ref, prefix = if (isImage) "🖼 " else "")
                        index = end
                        continue
                    }
                }
            }
        }
        val atBoundary = index == 0 || raw[index - 1].isWhitespace() || raw[index - 1] in "([{\"'«„>"
        if (atBoundary && !raw[index].isWhitespace() && raw[index] !in "([{\"'«„>") {
            var end = index
            while (end < raw.length && !raw[end].isWhitespace() && raw[end] !in "<>\"'") end += 1
            if (end > index) {
                val token = raw.substring(index, end)
                var trimmed = token
                while (trimmed.isNotEmpty() && trimmed.last() in ".,;:!?)]}") trimmed = trimmed.dropLast(1)
                if (trimmed.length >= 3) {
                    val ref = resolveLocalMediaReference(trimmed, projectName, trimmed.substringAfterLast('/'))
                    if (ref != null) {
                        appendMediaLink(trimmed, ref)
                        if (trimmed.length < token.length) append(token.substring(trimmed.length))
                        index = end
                        continue
                    }
                }
            }
        }
        append(raw[index])
        index += 1
    }
}

@Composable
private fun InlineMarkdownText(
    raw: String,
    projectName: String,
    onOpenMedia: (LocalMediaRef) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color(0xFFE1E4E8),
    fontSize: TextUnit = 12.sp,
    lineHeight: TextUnit = 19.sp,
    fontWeight: FontWeight? = null,
    fontStyle: FontStyle? = null,
) {
    val annotated = remember(raw, projectName) { inlineMarkdown(raw, projectName) }
    val style = TextStyle(
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        fontStyle = fontStyle,
    )
    val hasMediaLink = remember(annotated) {
        annotated.getStringAnnotations(MEDIA_LINK_TAG, 0, annotated.length).isNotEmpty()
    }
    if (!hasMediaLink) {
        Text(annotated, modifier = modifier, style = style)
    } else {
        ClickableText(
            text = annotated,
            modifier = modifier,
            style = style,
            onClick = { offset ->
                val position = offset.coerceIn(0, (annotated.length - 1).coerceAtLeast(0))
                val item = annotated.getStringAnnotations(MEDIA_LINK_TAG, position, position + 1).firstOrNull()?.item
                if (item != null) decodeMediaRef(item)?.let(onOpenMedia)
            },
        )
    }
}

@Composable
private fun MarkdownText(text: String, projectName: String, onOpenMedia: (LocalMediaRef) -> Unit) {
    val blocks = remember(text) { parseMarkdown(text) }
    if (blocks.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Paragraph -> InlineMarkdownText(
                    block.text,
                    projectName,
                    onOpenMedia,
                    color = Color(0xFFE1E4E8),
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                )
                is MarkdownBlock.Heading -> InlineMarkdownText(
                    block.text,
                    projectName,
                    onOpenMedia,
                    color = Color(0xFFE7E9ED),
                    fontSize = if (block.level <= 2) 15.sp else 13.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 20.sp,
                )
                is MarkdownBlock.Bullet -> Row(verticalAlignment = Alignment.Top) {
                    Text("•", color = Color(0xFF9EB47A), fontSize = 12.sp, lineHeight = 19.sp)
                    Spacer(Modifier.width(6.dp))
                    InlineMarkdownText(
                        block.text,
                        projectName,
                        onOpenMedia,
                        Modifier.weight(1f),
                        color = Color(0xFFE1E4E8),
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                    )
                }
                is MarkdownBlock.Quote -> InlineMarkdownText(
                    block.text,
                    projectName,
                    onOpenMedia,
                    Modifier.fillMaxWidth().background(Color(0xFF101216), RoundedCornerShape(7.dp)).padding(8.dp),
                    color = Color(0xFFB7BEC7),
                    fontSize = 11.sp,
                    fontStyle = FontStyle.Italic,
                    lineHeight = 17.sp,
                )
                is MarkdownBlock.Code -> {
                    val scroll = rememberScrollState()
                    Surface(color = Color(0xFF101216), shape = RoundedCornerShape(7.dp)) {
                        Column(Modifier.fillMaxWidth().padding(9.dp)) {
                            block.language?.let {
                                Text(it, color = Color(0xFF9EB47A), fontSize = 8.sp)
                                Spacer(Modifier.height(3.dp))
                            }
                            Text(
                                block.text,
                                Modifier.horizontalScroll(scroll),
                                color = Color(0xFFD8E8C1),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 15.sp,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelSectionLabel(label: String) {
    Text(
        label,
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
        color = PulseMuted,
        fontSize = 8.sp,
        letterSpacing = 1.sp,
    )
}

@Composable
private fun ModelOptionRow(
    model: String,
    selected: Boolean,
    favorite: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val separator = model.indexOf('/')
    val provider = if (separator > 0) model.substring(0, separator) else ""
    val name = if (separator > 0) model.substring(separator + 1) else model
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelect)
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (provider.isNotBlank()) {
                Text(provider, color = PulseMuted, fontSize = 8.sp)
            }
            Text(name, color = if (selected) PulseAccent else Color(0xFFE3E5E9), fontSize = 12.sp)
        }
        IconButton(onClick = onToggleFavorite, enabled = enabled, modifier = Modifier.size(30.dp)) {
            Icon(
                if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                if (favorite) localized("Remove from favorites", "Убрать из избранного") else localized("Add to favorites", "Добавить в избранное"),
                tint = if (favorite) PulseAccent else PulseMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        if (selected) {
            Icon(Icons.Filled.Check, localized("Selected", "Выбрана"), tint = PulseAccent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun PendingPermissionCard(
    permission: ChatPermission,
    busy: Boolean,
    error: String?,
    onDecision: (String) -> Unit,
) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF251C19)),
        shape = RoundedCornerShape(11.dp),
    ) {
        Column(Modifier.padding(13.dp)) {
            Text(
                localized("Permission required", "Требуется разрешение"),
                color = Color(0xFFE7A198),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
            )
            Spacer(Modifier.height(5.dp))
            Text(permission.action, color = Color(0xFFE1E4E8), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            permission.message?.let {
                Text(it, Modifier.padding(top = 4.dp), color = PulseMuted, fontSize = 10.sp, lineHeight = 15.sp)
            }
            if (permission.resources.isNotEmpty()) {
                Text(
                    permission.resources.joinToString("\n"),
                    Modifier.padding(top = 6.dp).fillMaxWidth().background(Color(0xFF101216), RoundedCornerShape(7.dp)).padding(8.dp),
                    color = Color(0xFFB7BEC7),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            error?.let {
                Text(it, Modifier.padding(top = 6.dp), color = Color(0xFFE7A198), fontSize = 10.sp)
            }
            Spacer(Modifier.height(9.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { onDecision("reject") }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(localized("Reject", "Запретить"), color = Color(0xFFE7A198), fontSize = 9.sp)
                }
                OutlinedButton(onClick = { onDecision("once") }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(localized("Once", "Один раз"), fontSize = 9.sp)
                }
                Button(onClick = { onDecision("always") }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    if (busy) CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp, color = Color(0xFF171B12))
                    else Text(localized("Always", "Всегда"), fontSize = 9.sp)
                }
            }
        }
    }
}

@Composable
private fun PendingQuestionCard(
    question: ChatQuestion,
    draft: String,
    busy: Boolean,
    error: String?,
    onDraftChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2028)),
        shape = RoundedCornerShape(11.dp),
    ) {
        Column(Modifier.padding(13.dp)) {
            Text(
                localized("Question from the agent", "Вопрос от агента"),
                color = Color(0xFF9BB5E8),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
            )
            question.title?.let {
                Text(it, Modifier.padding(top = 5.dp), color = Color(0xFFE1E4E8), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            question.fields.forEach { field ->
                Column(Modifier.padding(top = 6.dp)) {
                    Text(
                        field.title ?: field.key ?: localized("Answer", "Ответ"),
                        color = Color(0xFFC9D2BC),
                        fontSize = 10.sp,
                    )
                    field.type?.let { Text(it, color = PulseMuted, fontSize = 8.sp) }
                    if (field.options.isNotEmpty()) {
                        Text(field.options.joinToString(" · "), color = PulseMuted, fontSize = 9.sp, lineHeight = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(7.dp))
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        localized("Type an answer, or JSON like {\"field\":\"value\"}", "Введите ответ или JSON вида {\"field\":\"value\"}"),
                        fontSize = 10.sp,
                    )
                },
                minLines = 1,
                maxLines = 4,
                enabled = !busy,
            )
            error?.let {
                Text(it, Modifier.padding(top = 5.dp), color = Color(0xFFE7A198), fontSize = 10.sp)
            }
            Spacer(Modifier.height(7.dp))
            Button(
                onClick = { onSubmit(draft) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Color(0xFF171B12))
                else Text(localized("Send answer", "Отправить ответ"), fontSize = 10.sp)
            }
        }
    }
}

private fun buildQuestionAnswer(raw: String, fields: List<ChatQuestionField>): Any {
    val trimmed = raw.trim()
    if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
        runCatching { JSONObject(trimmed) }.getOrNull()?.let { return it }
    }
    val first = fields.firstOrNull()
    val value: Any = when (first?.type) {
        "number", "integer" -> trimmed.toDoubleOrNull() ?: raw
        "boolean" -> trimmed.equals("true", ignoreCase = true) ||
            trimmed == "1" ||
            trimmed.equals("yes", ignoreCase = true) ||
            trimmed.equals("y", ignoreCase = true)
        else -> raw
    }
    return JSONObject().put(first?.key ?: "answer", value)
}

private sealed interface SessionFeedItem {
    val key: String

    data class Day(override val key: String, val label: String) : SessionFeedItem
    data class Message(override val key: String, val message: ChatMessage, val block: ChatBlock?) : SessionFeedItem
    data class Activity(override val key: String, val activities: List<ChatBlock.Activity>) : SessionFeedItem
    data class TaskUsage(override val key: String, val task: SyncTaskUsage) : SessionFeedItem
}

/**
 * Mirrors the desktop feed: consecutive technical parts, even across assistant messages, collapse
 * into one activity group. Visible text or a user message ends the group.
 */
private fun buildSessionFeed(messages: List<ChatMessage>, tasks: List<SyncTaskUsage> = emptyList()): List<SessionFeedItem> {
    val flat = mutableListOf<SessionFeedItem>()
    val group = mutableListOf<ChatBlock.Activity>()
    var groupKey = ""
    val taskByUserMessage = tasks.filter { it.total.hasData }.associateBy { it.id }
    var pendingTask: SyncTaskUsage? = null
    fun flushGroup() {
        if (group.isEmpty()) return
        flat += SessionFeedItem.Activity(groupKey, group.toList())
        group.clear()
        groupKey = ""
    }
    fun flushTask() {
        val task = pendingTask ?: return
        flushGroup()
        flat += SessionFeedItem.TaskUsage("task:${task.id}", task)
        pendingTask = null
    }
    messages.forEachIndexed { messageIndex, message ->
        val messageKey = message.id ?: "message-$messageIndex"
        if (message.role != "assistant") {
            flushGroup()
            if (message.role == "user") flushTask()
            flat += SessionFeedItem.Message("message:$messageKey:$messageIndex", message, null)
            if (message.role == "user") {
                pendingTask = message.id?.let { taskByUserMessage[it] }
            }
            return@forEachIndexed
        }
        val blocks = message.blocks
        if (blocks.isEmpty()) {
            if (message.content.isNotBlank()) {
                flushGroup()
                flat += SessionFeedItem.Message(
                    "message:$messageKey:$messageIndex:legacy",
                    message,
                    ChatBlock.Text("legacy", message.content, message.startedAt),
                )
            }
            return@forEachIndexed
        }
        blocks.forEachIndexed { blockIndex, block ->
            if (block is ChatBlock.Activity) {
                if (group.isEmpty()) groupKey = "activity:$messageKey:${block.id}"
                group += block
            } else {
                flushGroup()
                flat += SessionFeedItem.Message("message:$messageKey:$messageIndex:$blockIndex:${block.id}", message, block)
            }
        }
    }
    flushGroup()
    flushTask()

    val withDays = mutableListOf<SessionFeedItem>()
    var lastDay: LocalDate? = null
    for (item in flat) {
        val timestamp = feedTimestamp(item)
        if (timestamp != null) {
            val day = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
            if (day != lastDay) {
                withDays += SessionFeedItem.Day("day:$day", formatDayLabel(timestamp))
                lastDay = day
            }
        }
        withDays += item
    }
    return withDays
}

private fun feedTimestamp(item: SessionFeedItem): Long? = when (item) {
    is SessionFeedItem.Day -> null
    is SessionFeedItem.Message -> item.block?.createdAt ?: item.message.startedAt
    is SessionFeedItem.Activity -> item.activities.firstOrNull()?.createdAt ?: item.activities.firstOrNull()?.updatedAt
    is SessionFeedItem.TaskUsage -> null
}

@Composable
private fun DayHeader(label: String) {
    Text(
        label,
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp),
        color = PulseMuted,
        fontSize = 9.sp,
        letterSpacing = 1.2.sp,
    )
}

@Composable
private fun MessageFeedRow(
    message: ChatMessage,
    block: ChatBlock?,
    projectName: String,
    onOpenMedia: (MediaViewerSelection) -> Unit,
) {
    val isUser = message.role == "user"
    val isError = block is ChatBlock.Error
    val text = when (block) {
        is ChatBlock.Text -> block.text
        is ChatBlock.Error -> block.text
        else -> message.content
    }
    val clipboard = LocalClipboardManager.current
    var copied by remember(message.id, block?.id) { mutableStateOf(false) }
    val lastTextId = message.blocks.filterIsInstance<ChatBlock.Text>().lastOrNull()?.id
    val showMessageMeta = isUser || (block != null && block.id == lastTextId)
    val elapsedMs by produceState(
        initialValue = message.durationMs
            ?: message.startedAt?.let { (System.currentTimeMillis() - it).coerceAtLeast(0) },
        key1 = message.startedAt,
        key2 = message.durationMs,
        key3 = message.status,
    ) {
        val startedAt = message.startedAt ?: return@produceState
        if (message.durationMs != null) {
            value = message.durationMs
            return@produceState
        }
        while (message.status == "running") {
            value = (System.currentTimeMillis() - startedAt).coerceAtLeast(0)
            delay(1_000)
        }
    }
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Row(
            Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (isUser) {
                    val sender = localized("YOU", "ВЫ")
                    if (message.sourceDevice.isNullOrBlank()) sender else "$sender (${message.sourceDevice})"
                } else localized("OPENCODE", "OPENCODE"),
                color = if (isUser) Color(0xFFB5D58B) else Color(0xFF99A8C4),
                fontSize = 8.sp,
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.Bold,
            )
            val time = formatClock(block?.createdAt ?: message.startedAt)
            if (time.isNotBlank()) {
                Spacer(Modifier.width(7.dp))
                Text(time, color = Color(0xFF6F7782), fontSize = 8.sp)
            }
            if (!isUser && showMessageMeta) {
                Spacer(Modifier.width(7.dp))
                StatusPill(message.status)
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(if (isUser) .9f else 1f),
            shape = RoundedCornerShape(12.dp),
            color = if (isUser) Color(0xFF1E271A) else PulsePanel,
        ) {
            Column(Modifier.padding(12.dp)) {
                if (!isUser && text.isNotBlank() && message.status != "running") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(text))
                                copied = true
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                if (copied) Icons.Filled.CheckCircle else Icons.Filled.ContentCopy,
                                localized("Copy response", "Скопировать ответ"),
                                tint = if (copied) PulseAccent else PulseMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
                val displayText = text.ifBlank { if (message.status == "running") localized("Working…", "Выполняется…") else "" }
                if (isUser || isError) {
                    Text(
                        displayText,
                        color = if (isError) Color(0xFFE7A198) else Color(0xFFE1E4E8),
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                    )
                } else {
                    val mediaItems = remember(message, projectName) { collectMessageMediaRefs(message, projectName) }
                    MarkdownText(displayText, projectName) { ref ->
                        val index = mediaItems.indexOfFirst { it.projectName == ref.projectName && it.path == ref.path }
                        val selection = if (index >= 0) {
                            MediaViewerSelection(mediaItems, index)
                        } else {
                            MediaViewerSelection(listOf(ref), 0)
                        }
                        onOpenMedia(selection)
                    }
                }
                if (!isUser && showMessageMeta) {
                    elapsedMs?.let { duration ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            localized("Agent time", "Время агента") + " · " +
                                formatDuration(duration, LocalConfiguration.current.locales[0].language == "ru"),
                            color = PulseMuted,
                            fontSize = 9.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityGroupRow(item: SessionFeedItem.Activity) {
    val isRussian = LocalConfiguration.current.locales[0].language == "ru"
    var expanded by remember(item.key) { mutableStateOf(false) }
    val running = item.activities.any { it.status == "running" }
    val errors = item.activities.count { it.status == "error" }
    val summary = formatActivitySummary(item.activities, isRussian)
    val time = formatActivityTime(item.activities)
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF12151A), RoundedCornerShape(10.dp)).padding(horizontal = 9.dp, vertical = 7.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                if (expanded) localized("Collapse activity", "Свернуть активность") else localized("Expand activity", "Развернуть активность"),
                tint = Color(0xFF9EB47A),
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(4.dp))
            if (running) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp, color = Color(0xFF9BB5E8))
                Spacer(Modifier.width(7.dp))
            }
            Text(summary, Modifier.weight(1f), color = Color(0xFFC9D2BC), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (errors > 0) Text("⚠ $errors", color = Color(0xFFE7A198), fontSize = 9.sp)
            if (time.isNotBlank()) {
                Spacer(Modifier.width(7.dp))
                Text(time, color = Color(0xFF6F7782), fontSize = 8.sp)
            }
        }
        if (expanded) {
            Spacer(Modifier.height(7.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item.activities.forEach { activity -> ActivityDetailRow(activity) }
            }
        }
    }
}

@Composable
private fun ActivityDetailRow(activity: ChatBlock.Activity) {
    val statusColor = when (activity.status) {
        "running" -> Color(0xFF9BB5E8)
        "error" -> Color(0xFFE7A198)
        else -> Color(0xFF9EB47A)
    }
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF101216), RoundedCornerShape(7.dp)).padding(9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 4.dp).size(6.dp).background(statusColor, CircleShape))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(activity.title, Modifier.weight(1f), color = Color(0xFFC9D2BC), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                Text(activity.status.replaceFirstChar { it.uppercase() }, color = statusColor, fontSize = 8.sp)
            }
            activity.detail?.let {
                Text(it, Modifier.padding(top = 2.dp), color = PulseMuted, fontSize = 9.sp, lineHeight = 14.sp, maxLines = 8, overflow = TextOverflow.Ellipsis)
            }
            val time = formatActivityTime(listOf(activity))
            if (time.isNotBlank()) {
                Text(time, Modifier.padding(top = 3.dp), color = Color(0xFF6F7782), fontSize = 8.sp)
            }
        }
    }
}

private fun formatActivitySummary(activities: List<ChatBlock.Activity>, isRussian: Boolean): String {
    val counts = mutableMapOf<String, Int>()
    for (activity in activities) {
        val category = activityCategory(activity)
        counts[category] = (counts[category] ?: 0) + 1
    }
    val order = listOf("commands", "reads", "edits", "searches", "thoughts", "files", "tools")
    val summary = order.mapNotNull { category ->
        val count = counts[category] ?: 0
        if (count == 0) null else "${count} ${activityLabel(category, count, isRussian)}"
    }.joinToString(", ")
    return summary.ifBlank { if (isRussian) "активность" else "activity" }
}

private fun activityCategory(activity: ChatBlock.Activity): String {
    if (activity.kind == "reasoning") return "thoughts"
    if (activity.kind == "patch") return "files"
    if (activity.kind == "status") return "tools"
    return when ((activity.toolName ?: activity.title).lowercase(Locale.ROOT)) {
        "bash", "shell", "execute", "run", "terminal" -> "commands"
        "read", "view", "cat" -> "reads"
        "edit", "write", "patch", "apply_patch", "multiedit", "create" -> "edits"
        "glob", "grep", "search", "find", "ls", "list", "webfetch", "websearch" -> "searches"
        else -> "tools"
    }
}

private fun activityLabel(category: String, count: Int, isRussian: Boolean): String = when (category) {
    "commands" -> if (isRussian) pluralRu(count, "команда", "команды", "команд") else if (count == 1) "command" else "commands"
    "reads" -> if (isRussian) pluralRu(count, "чтение", "чтения", "чтений") else if (count == 1) "read" else "reads"
    "edits" -> if (isRussian) pluralRu(count, "изменение", "изменения", "изменений") else if (count == 1) "edit" else "edits"
    "searches" -> if (isRussian) pluralRu(count, "поиск", "поиска", "поисков") else if (count == 1) "search" else "searches"
    "thoughts" -> if (isRussian) pluralRu(count, "рассуждение", "рассуждения", "рассуждений") else if (count == 1) "thought" else "thoughts"
    "files" -> if (isRussian) pluralRu(count, "файл", "файла", "файлов") else if (count == 1) "file" else "files"
    else -> if (isRussian) pluralRu(count, "инструмент", "инструмента", "инструментов") else if (count == 1) "tool" else "tools"
}

private fun pluralRu(count: Int, one: String, few: String, many: String): String {
    val mod10 = count % 10
    val mod100 = count % 100
    return when {
        mod10 == 1 && mod100 != 11 -> one
        mod10 in 2..4 && (mod100 < 12 || mod100 > 14) -> few
        else -> many
    }
}

private fun formatTokenCount(tokens: Long): String {
    val value = tokens.coerceAtLeast(0)
    return when {
        value >= 1_000_000 -> {
            val millions = value / 1_000_000.0
            val text = if (value >= 10_000_000) String.format(Locale.US, "%.0f", millions)
            else String.format(Locale.US, "%.2f", millions).trimEnd('0').trimEnd('.')
            "${text}M"
        }
        value >= 1_000 -> {
            val thousands = value / 1_000.0
            val text = if (value >= 100_000) String.format(Locale.US, "%.0f", thousands)
            else String.format(Locale.US, "%.1f", thousands).trimEnd('0').trimEnd('.')
            "${text}k"
        }
        else -> value.toString()
    }
}

private fun formatUsageCost(cost: Double?): String? {
    if (cost == null || cost.isNaN() || !cost.isFinite()) return null
    return when {
        cost <= 0.0 -> "$0"
        cost < 0.01 -> String.format(Locale.US, "$%.4f", cost)
        else -> String.format(Locale.US, "$%.2f", cost)
    }
}

private fun formatUsageSummary(usage: ChatUsage?, isRussian: Boolean): String? {
    if (usage == null || !usage.hasData) return null
    val tokens = formatTokenCount(usage.totalTokens)
    val tokenText = if (isRussian) "$tokens токенов" else "$tokens tokens"
    val cost = formatUsageCost(usage.cost)
    return if (cost != null) "$tokenText · $cost" else tokenText
}

private fun formatUsageBreakdown(usage: ChatUsage?, isRussian: Boolean): String? {
    if (usage == null || !usage.hasData) return null
    val parts = mutableListOf<String>()
    if (usage.input > 0) parts += (if (isRussian) "вход " else "in ") + formatTokenCount(usage.input)
    if (usage.output > 0) parts += (if (isRussian) "выход " else "out ") + formatTokenCount(usage.output)
    if (usage.reasoning > 0) parts += (if (isRussian) "рассуждения " else "reasoning ") + formatTokenCount(usage.reasoning)
    val cache = usage.cacheRead + usage.cacheWrite
    if (cache > 0) parts += (if (isRussian) "кэш " else "cache ") + formatTokenCount(cache)
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private fun taskSubagentLabel(subagent: SyncTaskSubagent): String =
    subagent.agent?.trim()?.takeIf { it.isNotBlank() }
        ?: subagent.title?.trim()?.takeIf { it.isNotBlank() }
        ?: subagent.description?.trim()?.takeIf { it.isNotBlank() }
        ?: subagent.sessionId

@Composable
private fun UsageDetailLine(
    label: String,
    usage: ChatUsage,
    isRussian: Boolean,
    nested: Boolean = false,
    emphasis: Boolean = false,
) {
    if (!usage.hasData) return
    Column(
        Modifier.fillMaxWidth()
            .padding(start = if (nested) 12.dp else 0.dp)
            .padding(top = if (emphasis) 4.dp else 0.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                Modifier.weight(1f),
                color = if (emphasis) Color(0xFFE3E5E9) else Color(0xFFAEB8C4),
                fontSize = 9.sp,
                fontWeight = if (emphasis) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                formatUsageSummary(usage, isRussian).orEmpty(),
                color = Color(0xFFD8E8C8),
                fontSize = 9.sp,
                fontWeight = if (emphasis) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
        }
        formatUsageBreakdown(usage, isRussian)?.let { breakdown ->
            Text(
                breakdown,
                color = PulseMuted,
                fontSize = 8.sp,
                lineHeight = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TaskUsageRow(task: SyncTaskUsage) {
    if (!task.total.hasData) return
    val isRussian = LocalConfiguration.current.locales[0].language == "ru"
    var expanded by remember(task.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                if (expanded) localized("Collapse task usage", "Свернуть расход задачи") else localized("Expand task usage", "Показать расход задачи"),
                tint = PulseMuted,
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                (if (isRussian) "Задача: " else "Task: ") + formatUsageSummary(task.total, isRussian).orEmpty(),
                color = Color(0xFFB9CAA8),
                fontSize = 9.sp,
                lineHeight = 13.sp,
            )
        }
        if (expanded) {
            val subagentIds = task.subagents.map { it.sessionId }.toSet()
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF12151A), RoundedCornerShape(8.dp)).padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                UsageDetailLine(localized("Orchestrator", "Оркестратор"), task.orchestrator, isRussian)
                task.subagents.forEach { subagent ->
                    UsageDetailLine(
                        taskSubagentLabel(subagent),
                        subagent.usage,
                        isRussian,
                        nested = subagent.parentSessionId?.let { it in subagentIds } == true,
                    )
                }
                if (task.subagents.isNotEmpty()) {
                    UsageDetailLine(localized("Total", "Итого"), task.total, isRussian, emphasis = true)
                }
            }
        }
    }
}

@Composable
private fun SessionUsageHeader(usage: SyncSessionUsage) {
    val isRussian = LocalConfiguration.current.locales[0].language == "ru"
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(top = 3.dp)) {
        Text(
            (if (isRussian) "Сессия: " else "Session: ") +
                formatUsageSummary(usage.total, isRussian).orEmpty() +
                (if (isRussian) " · нажмите для деталей" else " · tap for details"),
            color = Color(0xFFB9CAA8),
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (expanded) {
            Column(
                Modifier.fillMaxWidth().padding(top = 4.dp).background(Color(0xFF12151A), RoundedCornerShape(8.dp)).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                UsageDetailLine(localized("Orchestrator", "Оркестратор"), usage.orchestrator, isRussian)
                UsageDetailLine(localized("Subagents", "Субагенты"), usage.subagents, isRussian)
            }
        }
    }
}

private fun formatDuration(durationMs: Long, isRussian: Boolean): String {
    if (durationMs < 1_000) return if (isRussian) "${durationMs.coerceAtLeast(0)} мс" else "${durationMs.coerceAtLeast(0)} ms"
    val totalSeconds = (durationMs / 1_000).coerceAtLeast(0)
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> if (isRussian) "${hours} ч ${minutes} мин" else "${hours}h ${minutes}m"
        minutes > 0 -> if (isRussian) "${minutes} мин ${seconds} с" else "${minutes}m ${seconds}s"
        else -> if (isRussian) "${seconds} с" else "${seconds}s"
    }
}

private fun formatClock(timestamp: Long?): String {
    if (timestamp == null || timestamp <= 0) return ""
    return DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
        .format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))
}

private fun formatDateTime(timestamp: Long): String {
    val isRussian = Locale.getDefault().language == "ru"
    val pattern = if (isRussian) "d MMMM, HH:mm" else "MMM d, HH:mm"
    val locale = if (isRussian) Locale("ru", "RU") else Locale.US
    return DateTimeFormatter.ofPattern(pattern, locale)
        .format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))
}

private fun formatDayLabel(timestamp: Long): String {
    val isRussian = Locale.getDefault().language == "ru"
    val date = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when (date) {
        today -> if (isRussian) "Сегодня" else "Today"
        today.minusDays(1) -> if (isRussian) "Вчера" else "Yesterday"
        else -> {
            val pattern = if (isRussian) "d MMMM yyyy" else "MMM d, yyyy"
            val locale = if (isRussian) Locale("ru", "RU") else Locale.US
            DateTimeFormatter.ofPattern(pattern, locale).format(date)
        }
    }
}

private fun formatActivityTime(activities: List<ChatBlock.Activity>): String {
    val start = activities.minOfOrNull { it.createdAt ?: Long.MAX_VALUE }?.takeIf { it != Long.MAX_VALUE }
    if (start == null) return ""
    val end = activities.maxOfOrNull { it.updatedAt ?: it.createdAt ?: start } ?: start
    val first = formatClock(start)
    val last = formatClock(end)
    return if (last.isBlank() || last == first) first else "$first–$last"
}

private fun appendTranscript(base: String, committed: String, partial: String): String {
    val speech = listOf(committed, partial).map(String::trim).filter(String::isNotBlank).joinToString(" ")
    if (speech.isBlank()) return base
    return if (base.isBlank()) speech else base.trimEnd() + "\n" + speech
}

private fun isSessionRunning(status: String?): Boolean = when (status) {
    null, "idle", "completed", "failed", "cancelled", "stale" -> false
    else -> true
}

private fun sessionStatusToMessageStatus(status: String): String? = when (status) {
    "failed" -> "error"
    "completed" -> "completed"
    "cancelled" -> "cancelled"
    "running", "starting", "waiting", "needs-input" -> "running"
    else -> null
}

@Composable
private fun StatusPill(status: String?) {
    if (status.isNullOrBlank()) return
    val color = when (status) {
        "running" -> Color(0xFF9BB5E8)
        "error" -> Color(0xFFE7A198)
        "completed" -> PulseAccent
        "cancelled" -> PulseMuted
        else -> PulseMuted
    }
    Surface(color = color.copy(alpha = .12f), shape = RoundedCornerShape(20.dp)) {
        Text(status.replaceFirstChar { it.uppercase() }, Modifier.padding(horizontal = 7.dp, vertical = 3.dp), color = color, fontSize = 8.sp)
    }
}

@Composable
private fun ContextBadge(percent: Int, modifier: Modifier = Modifier) {
    Text(
        localized("ctx $percent%", "контекст $percent%"),
        modifier,
        color = contextLevelColor(percent),
        fontSize = 8.sp,
        fontWeight = if (percent >= 30) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
    )
}

private fun contextLevelColor(percent: Int): Color = when {
    percent >= 80 -> Color(0xFFE7A198)
    percent >= 60 -> Color(0xFFE8C96A)
    percent >= 30 -> Color(0xFF8FDB55)
    else -> Color(0xFFA9C996)
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFF71824F), modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(12.dp))
        Text(localized("Connected and waiting", "Подключено, ожидаем сессии"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(5.dp))
        Text(localized("Projects and session history will appear here.", "Здесь появятся проекты и история сессий."), color = PulseMuted, fontSize = 11.sp)
    }
}

@Composable
private fun BrandMark(size: Int = 48) {
    Surface(color = PulsePanel, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(size.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Bolt, null, tint = PulseAccent, modifier = Modifier.size((size * .52).dp))
        }
    }
}

@Composable
private fun InfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color(0xFF9FB67A), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = Color(0xFFB7BEC7), fontSize = 10.sp)
    }
}

private fun scanOptions(): ScanOptions {
    val prompt = if (java.util.Locale.getDefault().language == "ru") {
        "Наведите камеру на QR-код компьютера"
    } else {
        "Scan the desktop pairing QR code"
    }
    return ScanOptions()
        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        .setPrompt(prompt)
        .setBeepEnabled(false)
        .setOrientationLocked(false)
}

private fun subagentPrimary(subagent: SyncSubagent): String =
    subagent.agent?.trim()?.takeIf { it.isNotBlank() }
        ?: subagent.title?.trim()?.takeIf { it.isNotBlank() }
        ?: subagent.sessionId

private fun subagentSecondary(subagent: SyncSubagent): String? {
    val primary = subagentPrimary(subagent)
    return subagent.description?.trim()?.takeIf { it.isNotBlank() }
        ?: subagent.title?.trim()?.takeIf { it.isNotBlank() && it != primary }
}

private fun subagentPreviewLabel(subagent: SyncSubagent): String {
    val primary = subagentPrimary(subagent)
    val secondary = subagentSecondary(subagent)
    return when {
        secondary.isNullOrBlank() || secondary == primary -> primary
        primary == subagent.sessionId -> secondary
        else -> "$primary — $secondary"
    }
}

private fun subagentPreview(subagents: List<SyncSubagent>): String =
    subagents.take(2).joinToString("  ·  ") { subagentPreviewLabel(it) }

@Composable
private fun localized(english: String, russian: String): String {
    val language = LocalConfiguration.current.locales[0].language
    return if (language == "ru") russian else english
}

private fun relativeTime(timestamp: Long): String {
    val seconds = ((System.currentTimeMillis() - timestamp).coerceAtLeast(0) / 1000)
    return when {
        seconds < 60 -> localizedSimple("just now", "только что")
        seconds < 3600 -> localizedSimple("${seconds / 60}m ago", "${seconds / 60} мин назад")
        seconds < 86400 -> localizedSimple("${seconds / 3600}h ago", "${seconds / 3600} ч назад")
        else -> localizedSimple("${seconds / 86400}d ago", "${seconds / 86400} д назад")
    }
}

private fun localizedSimple(english: String, russian: String): String =
    if (java.util.Locale.getDefault().language == "ru") russian else english
