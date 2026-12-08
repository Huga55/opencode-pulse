package com.huga55.opencodepulse

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class ChatActivity(
    val id: String,
    val title: String,
    val detail: String?,
    val status: String,
)

data class ChatMessage(
    val role: String,
    val content: String,
    val status: String?,
    val progress: String?,
    val activities: List<ChatActivity>,
    val startedAt: Long? = null,
    val durationMs: Long? = null,
    val sourceDevice: String? = null,
    /** OpenCode message id. Live events carry it so text binds to the correct assistant message. */
    val id: String? = null,
)

data class SyncSession(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val messages: List<ChatMessage>,
)

data class SyncProject(
    val name: String,
    val activeSessionId: String,
    val sessions: List<SyncSession>,
)

data class CompanionState(
    val connected: Boolean = false,
    val pairingRevoked: Boolean = false,
    val canSendPrompts: Boolean = false,
    val deviceName: String = "",
    val projects: List<SyncProject> = emptyList(),
    val unreadSessionKeys: Set<String> = emptySet(),
    val message: String? = null,
    val commandError: String? = null,
    val updateMessage: String? = null,
)

object SyncRepository {
    private val mutableState = MutableStateFlow(CompanionState())
    private val trackingLock = Any()
    private val lastSeenAt = mutableMapOf<String, Long>()
    private var preferences: SharedPreferences? = null
    private var visibleSessionKey: String? = null
    private var commandSender: ((String) -> Boolean)? = null
    val state: StateFlow<CompanionState> = mutableState

    fun initialize(context: Context) {
        synchronized(trackingLock) {
            if (preferences != null) return
            preferences = context.applicationContext.getSharedPreferences(READ_STATE_PREFS, Context.MODE_PRIVATE)
            preferences?.all?.forEach { (key, value) ->
                if (key.startsWith(READ_STATE_PREFIX) && value is Long) {
                    lastSeenAt[key.removePrefix(READ_STATE_PREFIX)] = value
                }
            }
        }
    }

    fun sessionKey(projectName: String, sessionId: String): String = "$projectName|$sessionId"

    fun setVisibleSession(projectName: String, sessionId: String) {
        synchronized(trackingLock) {
            val key = sessionKey(projectName, sessionId)
            visibleSessionKey = key
            findSession(mutableState.value.projects, projectName, sessionId)?.let {
                markSeenLocked(key, it.updatedAt)
            }
            mutableState.value = mutableState.value.copy(unreadSessionKeys = updateUnreadLocked(mutableState.value.projects))
        }
    }

    fun clearVisibleSession() {
        synchronized(trackingLock) {
            visibleSessionKey = null
            mutableState.value = mutableState.value.copy(unreadSessionKeys = updateUnreadLocked(mutableState.value.projects))
        }
    }

    fun setConnected(connected: Boolean, message: String? = null) {
        mutableState.value = mutableState.value.copy(connected = connected, message = message)
    }

    fun setCommandSender(sender: ((String) -> Boolean)?) {
        synchronized(trackingLock) {
            commandSender = sender
        }
    }

    fun sendPrompt(projectName: String, sessionId: String, prompt: String): Boolean {
        val current = mutableState.value
        if (!current.connected || !current.canSendPrompts || !prompt.isNotBlank()) return false
        val payload = JSONObject()
            .put("type", "prompt")
            .put("requestId", java.util.UUID.randomUUID().toString())
            .put("projectName", projectName)
            .put("sessionId", sessionId)
            .put("prompt", prompt)
            .toString()
        return sendCommand(payload)
    }

    fun renameDevice(name: String): Boolean {
        if (!mutableState.value.connected || name.isBlank()) return false
        val payload = JSONObject()
            .put("type", "rename-device")
            .put("requestId", java.util.UUID.randomUUID().toString())
            .put("name", name.trim())
            .toString()
        return sendCommand(payload)
    }

    private fun sendCommand(payload: String): Boolean = synchronized(trackingLock) {
        val sender = commandSender ?: return@synchronized false
        mutableState.value = mutableState.value.copy(commandError = null)
        sender(payload)
    }

    fun setPairingRevoked() {
        mutableState.value = mutableState.value.copy(
            connected = false,
            pairingRevoked = true,
            message = "Desktop access was revoked. Pair this phone again to reconnect.",
        )
    }

    fun clearPairingRevoked() {
        mutableState.value = mutableState.value.copy(pairingRevoked = false)
    }

    fun setUpdateMessage(message: String?) {
        mutableState.value = mutableState.value.copy(updateMessage = message)
    }

    fun accept(payload: String): JSONObject? {
        val data = try {
            JSONObject(payload)
        } catch (_: Exception) {
            return null
        }
        when (data.optString("type")) {
            "snapshot" -> synchronized(trackingLock) {
                val projects = sortProjects(parseProjects(data.optJSONArray("projects")))
                val permissions = data.optJSONObject("permissions")
                mutableState.value = mutableState.value.copy(
                    projects = projects,
                    unreadSessionKeys = updateUnreadLocked(projects),
                    connected = true,
                    message = null,
                    canSendPrompts = permissions?.optBoolean("canSendPrompts") == true,
                    deviceName = data.optString("deviceName").takeIf { it.isNotBlank() } ?: mutableState.value.deviceName,
                    commandError = null,
                )
            }
            "event" -> applyEvent(data)
            "command-result" -> {
                if (!data.optBoolean("ok")) {
                    mutableState.value = mutableState.value.copy(
                        commandError = data.optString("error").takeIf { it.isNotBlank() } ?: "The desktop rejected this request.",
                    )
                }
            }
        }
        return data
    }

    private fun applyEvent(event: JSONObject) {
        val projectName = event.optString("projectName")
        val sessionId = event.optString("sessionId")
        if (projectName.isBlank() || sessionId.isBlank()) return
        synchronized(trackingLock) {
            val current = mutableState.value
            val projects = sortProjects(current.projects.map { project ->
                if (project.name != projectName) project else project.copy(
                    sessions = project.sessions.map { session ->
                        if (session.id != sessionId) session else {
                            val messages = session.messages.toMutableList()
                            // Live events carry the OpenCode message id. Bind text/activity to that
                            // exact assistant message; never assume the last one is current.
                            val targetId = event.optString("messageId").takeIf { it.isNotBlank() }
                            var index = if (targetId != null) {
                                messages.indexOfFirst { it.role == "assistant" && it.id == targetId }
                            } else {
                                messages.lastIndex.takeIf { it >= 0 && messages[it].role == "assistant" } ?: -1
                            }
                            if (index < 0) {
                                messages += ChatMessage("assistant", "", "running", null, emptyList(), id = targetId)
                                index = messages.lastIndex
                            }
                            val previous = messages[index]
                            val activities = previous.activities.toMutableList()
                            event.optJSONObject("activity")?.let { raw ->
                                val activity = parseActivity(raw)
                                val activityIndex = activities.indexOfFirst { it.id == activity.id }
                                if (activityIndex < 0) activities += activity else activities[activityIndex] = activity
                            }
                            val status = event.optString("status").takeIf { it.isNotBlank() } ?: previous.status
                            val updatedAt = System.currentTimeMillis()
                            messages[index] = previous.copy(
                                content = previous.content + event.optString("text", ""),
                                status = status,
                                progress = event.optString("progress").takeIf { it.isNotBlank() } ?: previous.progress,
                                activities = activities,
                                durationMs = event.optLong("durationMs").takeIf {
                                    event.has("durationMs") && !event.isNull("durationMs") && it >= 0
                                } ?: previous.durationMs,
                            )
                            val key = sessionKey(projectName, sessionId)
                            if (key == visibleSessionKey && isUnreadResponse(messages[index])) {
                                markSeenLocked(key, updatedAt)
                            }
                            session.copy(
                                title = event.optString("sessionTitle").takeIf { it.isNotBlank() } ?: session.title,
                                updatedAt = updatedAt,
                                messages = messages,
                            )
                        }
                    },
                )
            })
            mutableState.value = current.copy(
                projects = projects,
                unreadSessionKeys = updateUnreadLocked(projects),
            )
        }
    }

    private fun parseProjects(raw: JSONArray?): List<SyncProject> {
        if (raw == null) return emptyList()
        return buildList {
            for (projectIndex in 0 until raw.length()) {
                val project = raw.optJSONObject(projectIndex) ?: continue
                val sessionsJson = project.optJSONArray("sessions") ?: JSONArray()
                val sessions = buildList {
                    for (sessionIndex in 0 until sessionsJson.length()) {
                        val session = sessionsJson.optJSONObject(sessionIndex) ?: continue
                        add(
                            SyncSession(
                                id = session.optString("id"),
                                title = session.optString("title", "Session"),
                                updatedAt = session.optLong("updatedAt"),
                                messages = parseMessages(session.optJSONArray("messages")),
                            ),
                        )
                    }
                }
                add(
                    SyncProject(
                        name = project.optString("name"),
                        activeSessionId = project.optString("activeSessionId"),
                        sessions = sessions.sortedByDescending { it.updatedAt },
                    ),
                )
            }
        }
    }

    private fun sortProjects(projects: List<SyncProject>): List<SyncProject> =
        projects
            .map { it.copy(sessions = it.sessions.sortedByDescending { session -> session.updatedAt }) }
            .sortedByDescending { project -> project.sessions.firstOrNull()?.updatedAt ?: 0L }

    private fun findSession(projects: List<SyncProject>, projectName: String, sessionId: String): SyncSession? =
        projects.firstOrNull { it.name == projectName }?.sessions?.firstOrNull { it.id == sessionId }

    private fun updateUnreadLocked(projects: List<SyncProject>): Set<String> = buildSet {
        for (project in projects) {
            for (session in project.sessions) {
                val key = sessionKey(project.name, session.id)
                if (key == visibleSessionKey) {
                    markSeenLocked(key, session.updatedAt)
                } else if (isUnreadResponse(session.messages.lastOrNull { it.role == "assistant" }) &&
                    session.updatedAt > (lastSeenAt[key] ?: 0L)
                ) {
                    add(key)
                }
            }
        }
    }

    private fun isUnreadResponse(message: ChatMessage?): Boolean =
        message?.status == "completed" ||
            message?.status == "error" ||
            (message?.status == "cancelled" && !message.content.isNullOrBlank())

    private fun markSeenLocked(key: String, updatedAt: Long) {
        if (updatedAt <= (lastSeenAt[key] ?: Long.MIN_VALUE)) return
        lastSeenAt[key] = updatedAt
        preferences?.edit()?.putLong("$READ_STATE_PREFIX$key", updatedAt)?.apply()
    }

    private fun parseMessages(raw: JSONArray?): List<ChatMessage> {
        if (raw == null) return emptyList()
        return buildList {
            for (index in 0 until raw.length()) {
                val message = raw.optJSONObject(index) ?: continue
                val activitiesJson = message.optJSONArray("activities") ?: JSONArray()
                val activities = buildList {
                    for (activityIndex in 0 until activitiesJson.length()) {
                        val activity = activitiesJson.optJSONObject(activityIndex) ?: continue
                        add(parseActivity(activity))
                    }
                }
                add(
                    ChatMessage(
                        role = message.optString("role"),
                        content = message.optString("content"),
                        status = message.optString("status").takeIf { it.isNotBlank() },
                        progress = message.optString("progress").takeIf { it.isNotBlank() },
                        activities = activities,
                        startedAt = message.optLong("startedAt").takeIf {
                            message.has("startedAt") && !message.isNull("startedAt") && it > 0
                        },
                        durationMs = message.optLong("durationMs").takeIf {
                            message.has("durationMs") && !message.isNull("durationMs") && it >= 0
                        },
                        sourceDevice = message.optString("sourceDevice").takeIf { it.isNotBlank() },
                        id = message.optString("id").takeIf { it.isNotBlank() },
                    ),
                )
            }
        }
    }

    private fun parseActivity(raw: JSONObject) = ChatActivity(
        id = raw.optString("id"),
        title = raw.optString("title"),
        detail = raw.optString("detail").takeIf { it.isNotBlank() },
        status = raw.optString("status"),
    )

    private const val READ_STATE_PREFS = "session_read_state"
    private const val READ_STATE_PREFIX = "session:"
}
