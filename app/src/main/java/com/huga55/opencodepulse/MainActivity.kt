package com.huga55.opencodepulse

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SyncRepository.initialize(this)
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
                    onPair = ::pairDevice,
                    onDisconnect = ::disconnect,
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

}
