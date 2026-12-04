package com.huga55.opencodepulse

import android.app.Activity
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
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
    onPair: (PairingTarget, String) -> Unit,
    onDisconnect: () -> Unit,
    onEnableFullScreenAlerts: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onClearPairingError: () -> Unit,
) {
    val state by SyncRepository.state.collectAsState()
    var sessionSelection by remember { mutableStateOf<Pair<String, String>?>(null) }
    val context = LocalContext.current
    var scannedTarget by remember { mutableStateOf<PairingTarget?>(null) }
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
    var deviceName by rememberSaveable { mutableStateOf(Build.MODEL.ifBlank { "Android phone" }) }
    var showDisconnectPrompt by remember { mutableStateOf(false) }

    BackHandler {
        when {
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
            scannedTarget = null
        }
    }
    LaunchedEffect(paired) {
        if (paired && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!paired) sessionSelection = null
    }
    LaunchedEffect(sessionSelection) {
        sessionSelection?.let { (project, session) ->
            SyncRepository.setVisibleSession(project, session)
        } ?: SyncRepository.clearVisibleSession()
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
                onHost = { host = it },
                onPort = { port = it.filter(Char::isDigit).take(5) },
                onCode = { code = it.uppercase().filter(Char::isLetterOrDigit).take(8) },
                onFingerprint = { fingerprint = it.uppercase().filter { char -> char in "0123456789ABCDEF" }.take(64) },
                onDeviceName = { deviceName = it.take(40) },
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
                        PairingTarget(host.trim(), port.toInt(), code, fingerprint.filterNot(Char::isWhitespace))
                    }.getOrElse {
                        pairingScanError = invalidAddressMessage
                        return@PairingScreen
                    }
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
                onOpenSession = { project, session -> sessionSelection = project to session },
                onDisconnect = { showDisconnectPrompt = true },
                onRenameDevice = SyncRepository::renameDevice,
                onEnableFullScreenAlerts = onEnableFullScreenAlerts,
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
                        onSendPrompt = SyncRepository::sendPrompt,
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
    onOpenSession: (String, String) -> Unit,
    onDisconnect: () -> Unit,
    onRenameDevice: (String) -> Boolean,
    onEnableFullScreenAlerts: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
) {
    var showRenameDialog by rememberSaveable { mutableStateOf(false) }
    var deviceNameDraft by rememberSaveable(state.deviceName) { mutableStateOf(state.deviceName) }
    var renameError by remember { mutableStateOf<String?>(null) }
    val renameSendError = localized("Could not send the new name to the desktop.", "Не удалось передать новое имя на компьютер.")
    Column(Modifier.fillMaxSize().background(Color(0xFF0D0F12))) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(size = 36)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text("OpenCode Pulse", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(if (state.connected) PulseAccent else Color(0xFFE0A198), CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (state.connected) localized("Connected to desktop", "Подключено к компьютеру")
                        else localized("Waiting for desktop", "Ожидание компьютера"),
                        color = if (state.connected) Color(0xFFC5D6A9) else PulseMuted,
                        fontSize = 10.sp,
                    )
                }
                TextButton(
                    onClick = {
                        deviceNameDraft = state.deviceName
                        renameError = null
                        showRenameDialog = true
                    },
                    enabled = state.connected,
                ) {
                    Text(
                        localized("Device name: {name}", "Имя устройства: {name}").replace("{name}", state.deviceName.ifBlank { localized("Phone", "Телефон") }),
                        color = PulseMuted,
                        fontSize = 9.sp,
                    )
                }
            }
            IconButton(onClick = onDisconnect) {
                Icon(Icons.Filled.Close, localized("Disconnect", "Отключиться"), tint = PulseMuted)
            }
        }
        HorizontalDivider(color = PulseLine)
        (renameError ?: state.commandError)?.let { error ->
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF251C19)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(error, Modifier.padding(12.dp), color = Color(0xFFE7B0A8), fontSize = 10.sp)
            }
        }
        if (!fullScreenAlertsAllowed) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF251C19)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(13.dp)) {
                    Text(
                        localized(
                            "Allow full-screen alerts so session updates can wake the display.",
                            "Разрешите полноэкранные уведомления, чтобы экран загорался при обновлениях сессий.",
                        ),
                        color = Color(0xFFE7B0A8),
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    )
                    TextButton(onClick = onEnableFullScreenAlerts) {
                        Text(localized("Enable screen wake", "Разрешить включение экрана"), color = PulseAccent)
                    }
                }
            }
        }
        if (!state.connected) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF251C19)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.WifiTethering, null, tint = Color(0xFFE7A198), modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(state.message ?: localized("Reconnect your desktop to resume sync.", "Включите синхронизацию на компьютере, чтобы восстановить связь."), color = Color(0xFFE7B0A8), fontSize = 11.sp)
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
                    item(key = "project-${project.name}") {
                        Row(Modifier.padding(start = 4.dp, top = 9.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.FolderOpen, null, tint = Color(0xFFA8B593), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(project.name, color = Color(0xFFB9C1AD), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    if (project.sessions.isEmpty()) {
                        item(key = "empty-${project.name}") {
                            Text(localized("No sessions yet", "Сессий пока нет"), Modifier.padding(start = 26.dp, bottom = 8.dp), color = PulseMuted, fontSize = 10.sp)
                        }
                    } else {
                        items(project.sessions, key = { "${project.name}-${it.id}" }) { session ->
                            SessionCard(
                                project,
                                session,
                                unread = SyncRepository.sessionKey(project.name, session.id) in state.unreadSessionKeys,
                            ) { onOpenSession(project.name, session.id) }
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
    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(localized("Rename this device", "Переименовать устройство")) },
            text = {
                OutlinedTextField(
                    value = deviceNameDraft,
                    onValueChange = { deviceNameDraft = it.take(40) },
                    label = { Text(localized("Device name", "Имя устройства")) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (onRenameDevice(deviceNameDraft.trim())) {
                            showRenameDialog = false
                        } else {
                            renameError = renameSendError
                        }
                    },
                    enabled = deviceNameDraft.isNotBlank(),
                ) { Text(localized("Save", "Сохранить"), color = PulseAccent) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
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
private fun SessionCard(project: SyncProject, session: SyncSession, unread: Boolean, onClick: () -> Unit) {
    val lastAssistant = session.messages.lastOrNull { it.role == "assistant" }
    val statusColor = when (lastAssistant?.status) {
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
                StatusPill(lastAssistant?.status)
            }
            Spacer(Modifier.height(7.dp))
            Text(
                lastAssistant?.content?.takeIf { it.isNotBlank() }
                    ?: session.messages.lastOrNull()?.content.orEmpty().ifBlank { localized("No messages yet", "Сообщений пока нет") },
                color = PulseMuted,
                fontSize = 10.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text("${project.name}  ·  ${relativeTime(session.updatedAt)}", color = Color(0xFF6F7782), fontSize = 9.sp)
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
    onSendPrompt: (String, String, String) -> Boolean,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var draft by rememberSaveable(project.name, session.id) { mutableStateOf("") }
    val defaultVoiceLanguage = if (Locale.getDefault().language == "ru") "ru-RU" else "en-US"
    var voiceLanguage by rememberSaveable(project.name, session.id) { mutableStateOf(defaultVoiceLanguage) }
    var voiceInputError by remember { mutableStateOf<String?>(null) }
    val noSpeechRecognizedMessage = localized("No speech was recognized. Try again.", "Не удалось распознать речь. Попробуйте ещё раз.")
    val speechRecognitionUnavailableMessage = localized(
        "Speech recognition is not available on this device.",
        "На этом устройстве недоступно распознавание речи.",
    )
    val voiceInputLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val recognizedText = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!recognizedText.isNullOrBlank()) {
                draft = listOf(draft.trimEnd(), recognizedText)
                    .filter(String::isNotBlank)
                    .joinToString("\n")
                    .take(6_000)
                voiceInputError = null
            } else {
                voiceInputError = noSpeechRecognizedMessage
            }
        }
    }
    val promptRunning = session.messages.lastOrNull()?.let { it.role == "assistant" && it.status == "running" } == true
    LaunchedEffect(session.messages.size) {
        if (session.messages.isNotEmpty()) listState.animateScrollToItem(session.messages.lastIndex)
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF0D0F12))) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, localized("Back", "Назад"), tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(session.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(project.name, color = PulseMuted, fontSize = 10.sp)
            }
            Box(Modifier.size(7.dp).background(if (connected) PulseAccent else Color(0xFFE0A198), CircleShape))
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onDisconnect) { Icon(Icons.Filled.Close, null, tint = PulseMuted) }
        }
        HorizontalDivider(color = PulseLine)
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (session.messages.isEmpty()) {
                item { Text(localized("This session has no messages yet.", "В этой сессии пока нет сообщений."), color = PulseMuted, fontSize = 12.sp) }
            }
            items(session.messages) { message -> MessageBubble(message) }
        }
        HorizontalDivider(color = PulseLine)
        if (canSendPrompts) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                commandError?.let { Text(it, Modifier.padding(bottom = 5.dp), color = Color(0xFFE7A198), fontSize = 10.sp) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(localized("Voice input", "Голосовой ввод"), color = PulseMuted, fontSize = 10.sp)
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { voiceLanguage = if (voiceLanguage == "ru-RU") "en-US" else "ru-RU" },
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
                        enabled = connected,
                        minLines = 1,
                        maxLines = 4,
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            voiceInputError = null
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLanguage)
                                putExtra(RecognizerIntent.EXTRA_PROMPT, if (voiceLanguage == "ru-RU") "Говорите" else "Speak now")
                                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                            }
                            try {
                                voiceInputLauncher.launch(intent)
                            } catch (_: ActivityNotFoundException) {
                                voiceInputError = speechRecognitionUnavailableMessage
                            }
                        },
                        enabled = connected,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(
                            Icons.Filled.Mic,
                            localized("Dictate message", "Надиктовать сообщение"),
                            tint = if (connected) PulseAccent else PulseMuted,
                        )
                    }
                    IconButton(
                        onClick = {
                            if (onSendPrompt(project.name, session.id, draft.trim())) draft = ""
                        },
                        enabled = connected && draft.isNotBlank() && !promptRunning,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, localized("Send message", "Отправить сообщение"), tint = if (connected && draft.isNotBlank() && !promptRunning) PulseAccent else PulseMuted)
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
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    val isUser = message.role == "user"
    val clipboard = LocalClipboardManager.current
    var showLogs by remember(message) { mutableStateOf(false) }
    var copied by remember(message) { mutableStateOf(false) }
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
        Text(
            if (isUser) {
                val sender = localized("YOU", "ВЫ")
                if (message.sourceDevice.isNullOrBlank()) sender else "$sender (${message.sourceDevice})"
            } else localized("OPENCODE", "OPENCODE"),
            Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
            color = if (isUser) Color(0xFFB5D58B) else Color(0xFF99A8C4),
            fontSize = 8.sp,
            letterSpacing = 1.1.sp,
            fontWeight = FontWeight.Bold,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(if (isUser) .9f else 1f),
            shape = RoundedCornerShape(12.dp),
            color = if (isUser) Color(0xFF1E271A) else PulsePanel,
        ) {
            Column(Modifier.padding(12.dp)) {
                if (!isUser && message.content.isNotBlank() && message.status != "running") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(message.content))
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
                Text(
                    message.content.ifBlank { if (message.status == "running") localized("Working…", "Выполняется…") else "" },
                    color = Color(0xFFE1E4E8),
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                )
                if (!isUser && message.status != null) {
                    Spacer(Modifier.height(7.dp))
                    StatusPill(message.status)
                }
                if (!isUser) elapsedMs?.let { duration ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        localized("Agent time", "Время агента") +
                            " · " +
                            formatDuration(duration, LocalConfiguration.current.locales[0].language == "ru"),
                        color = PulseMuted,
                        fontSize = 9.sp,
                    )
                }
                if (!isUser && message.activities.isNotEmpty()) {
                    Spacer(Modifier.height(9.dp))
                    TextButton(onClick = { showLogs = !showLogs }, modifier = Modifier.height(32.dp)) {
                        Text(
                            if (showLogs) localized("Hide activity log", "Скрыть журнал")
                            else localized("Show activity log · ${message.activities.size}", "Показать журнал · ${message.activities.size}"),
                            color = Color(0xFF9EB47A),
                            fontSize = 10.sp,
                        )
                    }
                    if (showLogs) {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            message.activities.forEach { activity ->
                                Column(Modifier.fillMaxWidth().background(Color(0xFF101216), RoundedCornerShape(7.dp)).padding(9.dp)) {
                                    Text(activity.title, color = Color(0xFFC9D2BC), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                    activity.detail?.let { Text(it, color = PulseMuted, fontSize = 9.sp, lineHeight = 14.sp) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDuration(durationMs: Long, isRussian: Boolean): String {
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
