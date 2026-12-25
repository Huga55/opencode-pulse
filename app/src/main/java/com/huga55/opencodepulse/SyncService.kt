package com.huga55.opencodepulse

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class SyncService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var webSocket: WebSocket? = null
    private var reconnectDelaySeconds = 2L
    private var connectInFlight = false
    private var endpointIndex = 0
    private var endpointAttempts = 0
    private var stopping = false
    private val notifiedInteractions = mutableSetOf<String>()
    private val reconnectTask = Runnable { connect() }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handler.post {
                // Prefer the LAN endpoint after a network change (e.g. Wi-Fi at home), even if a
                // Tailscale connection was still alive on mobile data.
                if (!connectInFlight) reconnectNow()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        runCatching {
            getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
                NetworkRequest.Builder().build(),
                networkCallback,
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopping = true
            handler.removeCallbacks(reconnectTask)
            SyncRepository.setCommandSender(null)
            webSocket?.close(1000, "Disconnected by user")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        stopping = false
        val notification = serviceNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                SERVICE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(SERVICE_NOTIFICATION_ID, notification)
        }
        if (intent?.action == ACTION_RECONNECT) reconnectNow() else connect()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopping = true
        handler.removeCallbacks(reconnectTask)
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback) }
        webSocket?.cancel()
        webSocket = null
        SyncRepository.setCommandSender(null)
        SyncRepository.setConnected(false)
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!stopping) {
            val restart = Intent(applicationContext, SyncService::class.java)
            val pending = PendingIntent.getForegroundService(
                this,
                1001,
                restart,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            runCatching {
                getSystemService(AlarmManager::class.java).set(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + 1_500,
                    pending,
                )
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun reconnectNow() {
        if (stopping) return
        handler.removeCallbacks(reconnectTask)
        reconnectDelaySeconds = 2
        connectInFlight = false
        endpointIndex = 0
        endpointAttempts = 0
        val previous = webSocket
        webSocket = null
        SyncRepository.setCommandSender(null)
        SyncRepository.setConnected(false, "Reconnecting to desktop…")
        previous?.cancel()
        connect()
    }

    private fun connect() {
        if (stopping) return
        if (webSocket != null && SyncRepository.state.value.connected) return
        val credentials = try {
            SecureStorage.load(this)
        } catch (error: Exception) {
            SyncRepository.setConnected(false, error.message ?: "Could not read the saved device pairing.")
            stopSelf()
            return
        }
        if (credentials == null) {
            SyncRepository.setConnected(false)
            stopSelf()
            return
        }
        val endpoints = credentials.endpoints()
        val host = endpoints[endpointIndex % endpoints.size]
        SyncRepository.setConnected(false, "Connecting to $host…")
        connectInFlight = true
        val client = PairingClient.pinnedClient(credentials.fingerprint).newBuilder()
            .pingInterval(25, TimeUnit.SECONDS)
            .connectTimeout(6, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url("wss://$host:${credentials.port}/sync")
            .header("Authorization", "Bearer ${credentials.token}")
            .build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (this@SyncService.webSocket !== webSocket) return
                reconnectDelaySeconds = 2
                connectInFlight = false
                endpointAttempts = 0
                SyncRepository.setCommandSender { webSocket.send(it) }
                SyncRepository.setConnected(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (this@SyncService.webSocket !== webSocket) return
                val data = SyncRepository.accept(text) ?: return
                if (data.optString("type") == "event" && data.optBoolean("notify", true)) postSessionNotification(data)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (this@SyncService.webSocket !== webSocket) return
                connectInFlight = false
                SyncRepository.setCommandSender(null)
                if (code == 4001) {
                    stopping = true
                    SyncRepository.setPairingRevoked()
                    stopSelf()
                    return
                }
                connectionLost(reason)
            }

            override fun onFailure(webSocket: WebSocket, error: Throwable, response: Response?) {
                if (this@SyncService.webSocket !== webSocket) return
                connectInFlight = false
                SyncRepository.setCommandSender(null)
                if (response?.code == 401) {
                    stopping = true
                    SyncRepository.setPairingRevoked()
                    stopSelf()
                    return
                }
                connectionLost(error.message ?: "Desktop connection lost.")
            }
        })
    }

    private fun connectionLost(message: String) {
        SyncRepository.setConnected(false, message)
        if (stopping) return
        handler.removeCallbacks(reconnectTask)
        val endpointCount = runCatching { SecureStorage.load(this)?.endpoints()?.size }.getOrNull() ?: 1
        if (endpointCount > 1) {
            endpointIndex = (endpointIndex + 1) % endpointCount
            endpointAttempts += 1
            if (endpointAttempts >= endpointCount) {
                endpointAttempts = 0
                handler.postDelayed(reconnectTask, reconnectDelaySeconds * 1000)
                reconnectDelaySeconds = (reconnectDelaySeconds * 2).coerceAtMost(60)
            } else {
                handler.postDelayed(reconnectTask, 300)
            }
        } else {
            handler.postDelayed(reconnectTask, reconnectDelaySeconds * 1000)
            reconnectDelaySeconds = (reconnectDelaySeconds * 2).coerceAtMost(60)
        }
    }

    private fun postSessionNotification(event: JSONObject) {
        if (event.optBoolean("subagent", false)) return
        val projectName = event.optString("projectName", "OpenCode")
        val sessionName = event.optString("sessionTitle", "Session")
        val sessionId = event.optString("sessionId")
        val question = event.optJSONObject("question")
        val permission = event.optJSONObject("permission")
        val questionId = event.optString("questionId")
        val permissionId = event.optString("permissionId")
        if (questionId.isNotBlank()) notifiedInteractions.remove("question:$questionId")
        if (permissionId.isNotBlank()) notifiedInteractions.remove("permission:$permissionId")

        val body: String
        val notificationKey: String
        when {
            question != null -> {
                val id = question.optString("id")
                notificationKey = "question:$id"
                if (!notifiedInteractions.add(notificationKey)) return
                body = question.optString("title").takeIf { it.isNotBlank() }
                    ?: localizedMessage("Agent is waiting for your answer", "Агент ждёт вашего ответа")
            }
            permission != null -> {
                val id = permission.optString("id")
                notificationKey = "permission:$id"
                if (!notifiedInteractions.add(notificationKey)) return
                body = permission.optString("action").takeIf { it.isNotBlank() }
                    ?: localizedMessage("Agent needs permission", "Агенту нужно разрешение")
            }
            event.optBoolean("testNotification") -> {
                notificationKey = "test:${event.optLong("sentAt")}:$sessionId"
                body = localizedMessage(
                    "Test notification from desktop. Sync notifications are working.",
                    "Тестовое уведомление с компьютера. Уведомления синхронизации работают.",
                )
            }
            else -> {
                val status = event.optString("status").ifBlank { event.optString("sessionStatus") }
                if (status != "completed" && status != "error" && status != "cancelled") return
                val subagents = event.optJSONArray("subagents")
                if (subagents != null) {
                    for (index in 0 until subagents.length()) {
                        val item = subagents.optJSONObject(index) ?: continue
                        val subagentStatus = item.optString("status")
                        if (subagentStatus == "running" || subagentStatus == "waiting") return
                    }
                }
                val jobs = event.optJSONArray("backgroundJobs")
                if (jobs != null) {
                    for (index in 0 until jobs.length()) {
                        val item = jobs.optJSONObject(index) ?: continue
                        if (item.optString("status") == "running") return
                    }
                }
                notificationKey = "session:$sessionId"
                body = when (status) {
                    "completed" -> localizedMessage("Response received", "Ответ готов")
                    "cancelled" -> localizedMessage("The session was stopped", "Работа сессии остановлена")
                    else -> localizedMessage("The session ended with an error", "Сессия завершилась ошибкой")
                }
            }
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$projectName · $sessionName")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setFullScreenIntent(
                PendingIntent.getActivity(
                    this,
                    1,
                    Intent(this, SessionAlertActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
                true,
            )
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        val id = (notificationKey.hashCode() and 0x7fffffff).coerceAtLeast(1)
        getSystemService(NotificationManager::class.java).notify(id, notification)
        wakeScreenForAlert()
    }

    private fun localizedMessage(english: String, russian: String): String =
        if (java.util.Locale.getDefault().language == "ru") russian else english

    @Suppress("DEPRECATION")
    private fun wakeScreenForAlert() {
        val powerManager = getSystemService(PowerManager::class.java)
        if (powerManager.isInteractive) return
        powerManager.newWakeLock(
            PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
            "$packageName:session-alert",
        ).acquire(3_000L)
    }

    private fun serviceNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, SERVICE_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("OpenCode Pulse")
            .setContentText("Listening for desktop session updates")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(SERVICE_CHANNEL, "Desktop connection", NotificationManager.IMPORTANCE_LOW),
        )
        val updates = NotificationChannel(ALERT_CHANNEL, "Session updates", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alerts when a desktop session finishes"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 120, 250)
        }
        manager.createNotificationChannel(updates)
    }

    companion object {
        const val ACTION_STOP = "com.huga55.opencodepulse.STOP_SYNC"
        const val ACTION_RECONNECT = "com.huga55.opencodepulse.RECONNECT_SYNC"
        private const val SERVICE_CHANNEL = "desktop_connection"
        private const val ALERT_CHANNEL = "session_updates_v2"
        private const val SERVICE_NOTIFICATION_ID = 101
    }
}
