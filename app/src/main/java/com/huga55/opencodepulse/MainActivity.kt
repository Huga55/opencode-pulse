package com.huga55.opencodepulse

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    private var paired by mutableStateOf(false)
    private var loading by mutableStateOf(true)
    private var pairingBusy by mutableStateOf(false)
    private var pairingError by mutableStateOf<String?>(null)
    private var updateFile by mutableStateOf<File?>(null)
    private var updateBusy by mutableStateOf(false)
    private var fullScreenAlertsAllowed by mutableStateOf(true)
    private var notificationsAllowed by mutableStateOf(true)
    private var notificationsBannerDismissed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SyncRepository.initialize(this)
        notificationsBannerDismissed = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
            .getBoolean(NOTIFICATIONS_BANNER_DISMISSED, false)
        window.statusBarColor = android.graphics.Color.rgb(13, 15, 18)
        window.navigationBarColor = android.graphics.Color.rgb(13, 15, 18)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = androidx.compose.ui.graphics.Color(0xFFC7F36B),
                onPrimary = androidx.compose.ui.graphics.Color(0xFF171B12),
                background = androidx.compose.ui.graphics.Color(0xFF0D0F12),
                surface = androidx.compose.ui.graphics.Color(0xFF15181D),
                onBackground = androidx.compose.ui.graphics.Color(0xFFE7E9ED),
                onSurface = androidx.compose.ui.graphics.Color(0xFFE7E9ED),
                secondary = androidx.compose.ui.graphics.Color(0xFF9BB5E8),
            )) {
                OpenCodePulseApp(
                    paired = paired,
                    loading = loading,
                    pairingBusy = pairingBusy,
                    pairingError = pairingError,
                    updateBusy = updateBusy,
                    updateFileReady = updateFile != null,
                    fullScreenAlertsAllowed = fullScreenAlertsAllowed,
                    notificationsAllowed = notificationsAllowed,
                    notificationsBannerDismissed = notificationsBannerDismissed,
                    onPair = ::pairDevice,
                    onDisconnect = ::disconnect,
                    onEnableFullScreenAlerts = ::enableFullScreenAlerts,
                    onEnableNotifications = ::enableNotifications,
                    onDismissNotificationsBanner = ::dismissNotificationsBanner,
                    onReconnect = ::reconnectSync,
                    onCheckUpdate = ::checkForUpdate,
                    onInstallUpdate = ::installUpdate,
                    onClearPairingError = { pairingError = null },
                )
            }
        }
        loadPairing()
        checkForUpdate()
        lifecycleScope.launch {
            SyncRepository.state.collect { state ->
                if (state.pairingRevoked) {
                    paired = false
                    SyncRepository.clearPairingRevoked()
                    withContext(Dispatchers.IO) { SecureStorage.clear(this@MainActivity) }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        fullScreenAlertsAllowed = Build.VERSION.SDK_INT < 34 ||
            getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        notificationsAllowed = NotificationManagerCompat.from(this).areNotificationsEnabled()
        if (notificationsAllowed && notificationsBannerDismissed) {
            notificationsBannerDismissed = false
            getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                .putBoolean(NOTIFICATIONS_BANNER_DISMISSED, false)
                .apply()
        }
        if (paired) {
            ContextCompat.startForegroundService(
                this,
                Intent(this, SyncService::class.java).setAction(SyncService.ACTION_RECONNECT),
            )
        }
    }

    private fun loadPairing() {
        lifecycleScope.launch {
            try {
                val credentials = withContext(Dispatchers.IO) { SecureStorage.load(this@MainActivity) }
                paired = credentials != null
                if (credentials != null) {
                    ContextCompat.startForegroundService(
                        this@MainActivity,
                        Intent(this@MainActivity, SyncService::class.java),
                    )
                }
            } catch (error: Exception) {
                pairingError = error.message ?: "Could not read the saved device pairing."
            } finally {
                loading = false
            }
        }
    }

    private fun pairDevice(target: PairingTarget, deviceName: String) {
        if (pairingBusy) return
        pairingBusy = true
        pairingError = null
        lifecycleScope.launch {
            try {
                val credentials = PairingClient.pair(target, deviceName)
                withContext(Dispatchers.IO) { SecureStorage.save(this@MainActivity, credentials) }
                paired = true
                ContextCompat.startForegroundService(
                    this@MainActivity,
                    Intent(this@MainActivity, SyncService::class.java),
                )
            } catch (error: Exception) {
                pairingError = error.message ?: "Could not pair with the desktop."
            } finally {
                pairingBusy = false
            }
        }
    }

    private fun disconnect() {
        SecureStorage.clear(this)
        stopService(Intent(this, SyncService::class.java).setAction(SyncService.ACTION_STOP))
        paired = false
        SyncRepository.setConnected(false)
        SyncRepository.accept("""{"type":"snapshot","projects":[]}""")
    }

    private fun checkForUpdate() {
        if (updateBusy) return
        updateBusy = true
        lifecycleScope.launch {
            try {
                val update = AppUpdates.findUpdate(BuildConfig.VERSION_NAME)
                if (update == null) {
                    SyncRepository.setUpdateMessage(null)
                } else {
                    SyncRepository.setUpdateMessage("Downloading OpenCode Pulse ${update.version}…")
                    val file = AppUpdates.download(this@MainActivity, update) { progress ->
                        runOnUiThread { SyncRepository.setUpdateMessage("Downloading update… $progress%") }
                    }
                    updateFile = file
                    SyncRepository.setUpdateMessage("Version ${update.version} is ready to install.")
                }
            } catch (error: Exception) {
                SyncRepository.setUpdateMessage("Update check failed: ${error.message ?: "network error"}")
            } finally {
                updateBusy = false
            }
        }
    }

    private fun installUpdate() {
        val apk = updateFile ?: return
        if (!AppUpdates.canRequestInstall(this)) {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName"),
                ),
            )
            return
        }
        AppUpdates.install(this, apk)
    }

    private fun enableFullScreenAlerts() {
        if (Build.VERSION.SDK_INT < 34) return
        startActivity(
            Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.parse("package:$packageName"),
            ),
        )
    }

    private fun enableNotifications() {
        val intent = if (Build.VERSION.SDK_INT >= 26) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        }
        startActivity(intent)
    }

    private fun reconnectSync() {
        if (!paired) return
        ContextCompat.startForegroundService(
            this,
            Intent(this, SyncService::class.java).setAction(SyncService.ACTION_RECONNECT),
        )
    }

    private fun dismissNotificationsBanner() {
        notificationsBannerDismissed = true
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
            .putBoolean(NOTIFICATIONS_BANNER_DISMISSED, true)
            .apply()
    }

    private companion object {
        const val UI_PREFS = "ui_prefs"
        const val NOTIFICATIONS_BANNER_DISMISSED = "notifications_banner_dismissed"
    }
}
