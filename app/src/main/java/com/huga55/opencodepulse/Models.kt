package com.huga55.opencodepulse

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class ChatActivity(
    val id: String,
    val title: String,
    val detail: String?,
    val status: String,
    val kind: String? = null,
    val toolName: String? = null,
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
)

sealed interface ChatBlock {
    val id: String
    val createdAt: Long?

    data class Text(override val id: String, val text: String, override val createdAt: Long?) : ChatBlock
    data class Error(override val id: String, val text: String, override val createdAt: Long?) : ChatBlock
    data class Activity(
        override val id: String,
        val title: String,
        val detail: String?,
        val status: String,
        val kind: String?,
        val toolName: String?,
        override val createdAt: Long?,
        val updatedAt: Long?,
    ) : ChatBlock
}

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
    val blocks: List<ChatBlock> = emptyList(),
)

data class SyncLastTurn(
    val durationMs: Long,
    val outcome: String,
)

data class ChatQuestionField(
    val key: String?,
    val title: String?,
    val type: String?,
    val options: List<String>,
)

data class ChatQuestion(
    val id: String,
    val title: String?,
    val fields: List<ChatQuestionField>,
)

data class ChatPermission(
    val id: String,
    val action: String,
    val resources: List<String>,
    val message: String?,
)

data class SyncContextUsage(
    val used: Long,
    val limit: Long,
    val compactionTrigger: Long? = null,
    val compactionCount: Int? = null,
    val compacted: Boolean? = null,
) {
    val percent: Int?
        get() = if (limit > 0) {
            ((used.toDouble() / limit.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else null
}

data class ChatUsage(
    val input: Long = 0,
    val output: Long = 0,
    val reasoning: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
    val cost: Double? = null,
) {
    val totalTokens: Long
        get() = input + output + reasoning + cacheRead + cacheWrite
    val hasData: Boolean
        get() = totalTokens > 0 || (cost ?: 0.0) > 0.0
}

data class SyncSessionUsage(
    val total: ChatUsage,
    val orchestrator: ChatUsage,
    val subagents: ChatUsage,
)

data class SyncTaskSubagent(
    val sessionId: String,
    val parentSessionId: String? = null,
    val agent: String? = null,
    val title: String? = null,
    val description: String? = null,
    val status: String? = null,
    val usage: ChatUsage = ChatUsage(),
)

data class SyncTaskUsage(
    val id: String,
    val prompt: String? = null,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    val orchestrator: ChatUsage = ChatUsage(),
    val subagents: List<SyncTaskSubagent> = emptyList(),
    val total: ChatUsage = ChatUsage(),
)

data class SyncSubagent(
    val sessionId: String,
    val parentSessionId: String? = null,
    val agent: String? = null,
    val description: String? = null,
    val title: String? = null,
    val status: String,
    val startedAt: Long? = null,
    val updatedAt: Long? = null,
    val completedAt: Long? = null,
    val usage: ChatUsage? = null,
) {
    val isActive: Boolean
        get() = status == "running" || status == "waiting"
}

data class SyncBackgroundJob(
    val id: String,
    val sessionId: String,
    val kind: String,
    val status: String,
    val title: String? = null,
    val command: String? = null,
    val shellId: String? = null,
    val childSessionId: String? = null,
    val agent: String? = null,
    val description: String? = null,
    val path: String? = null,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    val updatedAt: Long? = null,
) {
    val isActive: Boolean
        get() = status == "running"
}

data class SyncSession(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val createdAt: Long? = null,
    val group: String? = null,
    val backend: String? = null,
    val seenAt: Long? = null,
    val historyReady: Boolean = true,
    val historyError: String? = null,
    val status: String? = null,
    val model: String? = null,
    val lastTurn: SyncLastTurn? = null,
    val contextUsage: SyncContextUsage? = null,
    val usage: SyncSessionUsage? = null,
    val tasks: List<SyncTaskUsage> = emptyList(),
    val subagents: List<SyncSubagent> = emptyList(),
    val backgroundJobs: List<SyncBackgroundJob> = emptyList(),
    val pendingQuestions: List<ChatQuestion> = emptyList(),
    val pendingPermissions: List<ChatPermission> = emptyList(),
    val messages: List<ChatMessage>,
)

data class SyncProject(
    val name: String,
    val model: String,
    val runtimeState: String? = null,
    val runtimeMode: String? = null,
    val sandboxMemory: String? = null,
    val sandboxCpus: Int? = null,
    val activeSessionId: String,
    val sessions: List<SyncSession>,
)

data class SyncSessionGroup(
    val name: String,
    val sessions: List<SyncSession>,
)

data class SyncSessionGroups(
    val groups: List<SyncSessionGroup>,
    val ungrouped: List<SyncSession>,
)

fun groupSessions(sessions: List<SyncSession>): SyncSessionGroups {
    val grouped = LinkedHashMap<String, MutableList<SyncSession>>()
    val ungrouped = mutableListOf<SyncSession>()
    for (session in sessions.sortedByDescending { it.updatedAt }) {
        val group = session.group?.trim().orEmpty()
        if (group.isEmpty()) ungrouped.add(session)
        else grouped.getOrPut(group) { mutableListOf() }.add(session)
    }
    return SyncSessionGroups(
        groups = grouped.map { (name, items) -> SyncSessionGroup(name, items) },
        ungrouped = ungrouped,
    )
}

object CollapsePreferences {
    private const val PREFS = "list_collapse_state"
    private const val COLLAPSED_PROJECTS = "collapsed_projects"
    private const val COLLAPSED_GROUPS = "collapsed_session_groups"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun collapsedProjects(context: Context): Set<String> =
        prefs(context).getStringSet(COLLAPSED_PROJECTS, emptySet())?.toSet() ?: emptySet()

    fun saveCollapsedProjects(context: Context, keys: Set<String>) {
        prefs(context).edit().putStringSet(COLLAPSED_PROJECTS, keys.toSet()).apply()
    }

    fun collapsedGroups(context: Context): Set<String> =
        prefs(context).getStringSet(COLLAPSED_GROUPS, emptySet())?.toSet() ?: emptySet()

    fun saveCollapsedGroups(context: Context, keys: Set<String>) {
        prefs(context).edit().putStringSet(COLLAPSED_GROUPS, keys.toSet()).apply()
    }
}

data class CommandResult(
    val ok: Boolean,
    val error: String? = null,
    val data: JSONObject? = null,
)

object DevicePreferences {
    private const val PREFS = "device_prefs"
    private const val NAME = "device_name"

    fun name(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(NAME, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    fun saveName(context: Context, name: String) {
        val trimmed = name.trim().take(40)
        if (trimmed.isBlank()) return
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(NAME, trimmed)
            .apply()
    }
}

object ModelPreferences {
    private const val PREFS = "model_choices"
    private const val FAVORITES = "favorites"
    private const val RECENTS = "recents"
    private const val MAX_RECENTS = 8

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun favorites(context: Context): Set<String> =
        prefs(context).getStringSet(FAVORITES, emptySet())?.toSet() ?: emptySet()

    fun recents(context: Context): List<String> =
        prefs(context).getString(RECENTS, "").orEmpty().split('\n').map(String::trim).filter(String::isNotBlank)

    fun toggleFavorite(context: Context, model: String): Set<String> {
        if (model.isBlank()) return favorites(context)
        val next = favorites(context).toMutableSet()
        if (!next.add(model)) next.remove(model)
        prefs(context).edit().putStringSet(FAVORITES, next).apply()
        return next
    }

    fun addRecent(context: Context, model: String): List<String> {
        if (model.isBlank()) return recents(context)
        val next = (listOf(model) + recents(context).filter { it != model }).take(MAX_RECENTS)
        prefs(context).edit().putString(RECENTS, next.joinToString("\n")).apply()
        return next
    }
}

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
    private val pendingCommands = ConcurrentHashMap<String, CompletableDeferred<CommandResult>>()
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
            sendSeen(projectName, sessionId)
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
            if (sender == null) {
                val disconnected = CommandResult(false, "Desktop connection lost.")
                pendingCommands.values.forEach { it.complete(disconnected) }
                pendingCommands.clear()
            }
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

    suspend fun sendPromptRequest(projectName: String, sessionId: String, prompt: String): CommandResult =
        request("prompt") {
            put("projectName", projectName)
            put("sessionId", sessionId)
            put("prompt", prompt)
        }

    suspend fun createSession(projectName: String): CommandResult =
        request("create-session") { put("projectName", projectName) }

    suspend fun deleteSession(projectName: String, sessionId: String): CommandResult =
        request("delete-session") {
            put("projectName", projectName)
            put("sessionId", sessionId)
        }

    suspend fun renameSession(projectName: String, sessionId: String, title: String): CommandResult =
        request("rename-session") {
            put("projectName", projectName)
            put("sessionId", sessionId)
            put("title", title)
        }

    suspend fun replyQuestion(projectName: String, sessionId: String, questionId: String, answer: Any): CommandResult =
        request("reply-question") {
            put("projectName", projectName)
            put("sessionId", sessionId)
            put("questionId", questionId)
            put("answer", answer)
        }

    suspend fun replyPermission(projectName: String, sessionId: String, requestId: String, decision: String): CommandResult =
        request("reply-permission") {
            put("projectName", projectName)
            put("sessionId", sessionId)
            put("requestId", requestId)
            put("decision", decision)
        }

    suspend fun setModel(projectName: String, model: String): CommandResult =
        request("set-model") {
            put("projectName", projectName)
            put("model", model)
        }

    suspend fun listModels(projectName: String): CommandResult =
        request("list-models") { put("projectName", projectName) }

    suspend fun interrupt(projectName: String, sessionId: String): CommandResult =
        request("interrupt") {
            put("projectName", projectName)
            put("sessionId", sessionId)
        }

    private suspend fun request(type: String, fields: JSONObject.() -> Unit): CommandResult {
        val requestId = java.util.UUID.randomUUID().toString()
        val deferred = CompletableDeferred<CommandResult>()
        pendingCommands[requestId] = deferred
        val payload = JSONObject()
            .put("type", type)
            .put("requestId", requestId)
            .apply(fields)
            .toString()
        if (!sendCommand(payload)) {
            pendingCommands.remove(requestId)
            return CommandResult(false, "The desktop is not connected.")
        }
        val result = withTimeoutOrNull(90_000) { deferred.await() }
        pendingCommands.remove(requestId)
        return result ?: CommandResult(false, "The desktop did not answer.")
    }

    private fun sendCommand(payload: String): Boolean = synchronized(trackingLock) {
        val sender = commandSender ?: return@synchronized false
        mutableState.value = mutableState.value.copy(commandError = null)
        sender(payload)
    }

    fun loadSession(projectName: String, sessionId: String) {
        if (!mutableState.value.connected || sessionId.isBlank()) return
        val payload = JSONObject()
            .put("type", "load-session")
            .put("requestId", java.util.UUID.randomUUID().toString())
            .put("projectName", projectName)
            .put("sessionId", sessionId)
            .toString()
        sendCommand(payload)
    }

    private fun sendSeen(projectName: String, sessionId: String) {
        if (!mutableState.value.connected || sessionId.isBlank()) return
        val payload = JSONObject()
            .put("type", "mark-seen")
            .put("requestId", java.util.UUID.randomUUID().toString())
            .put("projectName", projectName)
            .put("sessionId", sessionId)
            .toString()
        sendCommand(payload)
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
                val projects = mergeSnapshotProjects(
                    mutableState.value.projects,
                    sortProjects(parseProjects(data.optJSONArray("projects"))),
                )
                applySeenMarkers(projects)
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
                val requestId = data.optString("requestId")
                val result = CommandResult(
                    ok = data.optBoolean("ok"),
                    error = data.optString("error").takeIf { it.isNotBlank() },
                    data = data.optJSONObject("data"),
                )
                if (!result.ok) {
                    mutableState.value = mutableState.value.copy(
                        commandError = result.error ?: "The desktop rejected this request.",
                    )
                }
                pendingCommands.remove(requestId)?.complete(result)
            }
        }
        return data
    }

    private fun applyEvent(event: JSONObject) {
        val projectName = event.optString("projectName")
        val sessionId = event.optString("sessionId")
        if (projectName.isBlank()) return
        val runtimeState = event.optString("runtimeState").takeIf { it.isNotBlank() }
        if (runtimeState != null) {
            synchronized(trackingLock) {
                val current = mutableState.value
                mutableState.value = current.copy(projects = current.projects.map { project ->
                    if (project.name != projectName) project else project.copy(
                        runtimeState = runtimeState,
                        runtimeMode = event.optString("runtimeMode").takeIf { it.isNotBlank() } ?: project.runtimeMode,
                    )
                })
            }
            return
        }
        if (sessionId.isBlank()) return
        synchronized(trackingLock) {
            val current = mutableState.value
            val hasContextUsage = event.has("contextUsage")
            val eventContextUsage = if (hasContextUsage) parseContextUsage(event.optJSONObject("contextUsage")) else null
            val hasUsage = event.has("usage") && !event.isNull("usage")
            val eventUsage = if (hasUsage) parseSessionUsage(event.optJSONObject("usage")) else null
            val hasTasks = event.has("tasks") && !event.isNull("tasks")
            val eventTasks = if (hasTasks) parseTasks(event.optJSONArray("tasks")) else null
            val hasSubagents = event.has("subagents") && !event.isNull("subagents")
            val eventSubagents = if (hasSubagents) parseSubagents(event.optJSONArray("subagents")) else null
            val hasBackgroundJobs = event.has("backgroundJobs") && !event.isNull("backgroundJobs")
            val eventBackgroundJobs = if (hasBackgroundJobs) parseBackgroundJobs(event.optJSONArray("backgroundJobs")) else null
            val projects = sortProjects(current.projects.map { project ->
                if (project.name != projectName) project else project.copy(
                    sessions = project.sessions.map sessionLoop@ { session ->
                        if (session.id != sessionId) session else {
                            val targetId = event.optString("messageId").takeIf { it.isNotBlank() }
                            val hasMessageUpdate = targetId != null || event.has("text") || event.has("activity")
                            val eventSessionStatus = event.optString("sessionStatus").takeIf { it.isNotBlank() }
                                ?: if (!hasMessageUpdate) event.optString("status").takeIf { it.isNotBlank() } else null
                            val title = event.optString("sessionTitle").takeIf { it.isNotBlank() } ?: session.title
                            val eventSeenAt = event.optLong("seenAt").takeIf {
                                event.has("seenAt") && !event.isNull("seenAt") && it > 0
                            }
                            if (eventSeenAt != null) {
                                markSeenLocked(sessionKey(projectName, sessionId), eventSeenAt)
                            }
                            val questions = session.pendingQuestions.toMutableList()
                            event.optJSONObject("question")?.let { raw ->
                                val question = parseQuestion(raw)
                                val questionIndex = questions.indexOfFirst { it.id == question.id }
                                if (questionIndex < 0) questions += question else questions[questionIndex] = question
                            }
                            event.optString("questionId").takeIf { it.isNotBlank() }?.let { resolved ->
                                questions.removeAll { it.id == resolved }
                            }
                            val permissions = session.pendingPermissions.toMutableList()
                            event.optJSONObject("permission")?.let { raw ->
                                val permission = parsePermission(raw)
                                val permissionIndex = permissions.indexOfFirst { it.id == permission.id }
                                if (permissionIndex < 0) permissions += permission else permissions[permissionIndex] = permission
                            }
                            event.optString("permissionId").takeIf { it.isNotBlank() }?.let { resolved ->
                                permissions.removeAll { it.id == resolved }
                            }
                            if (!hasMessageUpdate) {
                                return@sessionLoop session.copy(
                                    title = title,
                                    status = eventSessionStatus ?: session.status,
                                    seenAt = eventSeenAt ?: session.seenAt,
                                    contextUsage = if (hasContextUsage) eventContextUsage else session.contextUsage,
                                    usage = if (hasUsage) eventUsage else session.usage,
                                    tasks = if (hasTasks) eventTasks ?: emptyList() else session.tasks,
                                    subagents = if (hasSubagents) eventSubagents ?: emptyList() else session.subagents,
                                    backgroundJobs = if (hasBackgroundJobs) eventBackgroundJobs ?: emptyList() else session.backgroundJobs,
                                    pendingQuestions = questions,
                                    pendingPermissions = permissions,
                                    updatedAt = System.currentTimeMillis(),
                                )
                            }
                            val messages = session.messages.toMutableList()
                            // Live events carry the OpenCode message id. Bind text/activity to that
                            // exact assistant message; never assume the last one is current.
                            var index = if (targetId != null) {
                                messages.indexOfFirst { it.role == "assistant" && it.id == targetId }
                            } else {
                                messages.lastIndex.takeIf { it >= 0 && messages[it].role == "assistant" } ?: -1
                            }
                            val updatedAt = System.currentTimeMillis()
                            val partCreatedAt = event.optLong("createdAt").takeIf {
                                event.has("createdAt") && !event.isNull("createdAt") && it > 0
                            }
                            if (index < 0) {
                                messages += ChatMessage(
                                    "assistant", "", "running", null, emptyList(),
                                    startedAt = partCreatedAt ?: updatedAt,
                                    id = targetId,
                                )
                                index = messages.lastIndex
                            }
                            val previous = messages[index]
                            val activities = previous.activities.toMutableList()
                            event.optJSONObject("activity")?.let { raw ->
                                val activity = parseActivity(raw)
                                val activityIndex = activities.indexOfFirst { it.id == activity.id }
                                if (activityIndex < 0) activities += activity else activities[activityIndex] = activity
                            }
                            val blocks = previous.blocks.toMutableList()
                            val partId = event.optString("partId").takeIf { it.isNotBlank() }
                            val textDelta = event.optString("text", "")
                            if (textDelta.isNotEmpty()) {
                                val blockIndex = if (partId != null) blocks.indexOfFirst { it.id == partId && it is ChatBlock.Text } else -1
                                if (blockIndex >= 0) {
                                    val block = blocks[blockIndex] as ChatBlock.Text
                                    blocks[blockIndex] = block.copy(text = block.text + textDelta)
                                } else {
                                    blocks += ChatBlock.Text(partId ?: "text-$updatedAt", textDelta, partCreatedAt ?: previous.startedAt)
                                }
                            }
                            event.optJSONObject("activity")?.let { raw ->
                                val activity = parseActivity(raw)
                                val block = ChatBlock.Activity(
                                    id = activity.id,
                                    title = activity.title,
                                    detail = activity.detail,
                                    status = activity.status,
                                    kind = activity.kind,
                                    toolName = activity.toolName,
                                    createdAt = activity.createdAt,
                                    updatedAt = activity.updatedAt,
                                )
                                val blockIndex = blocks.indexOfFirst { it.id == activity.id }
                                if (blockIndex < 0) blocks += block else blocks[blockIndex] = block
                            }
                            val content = if (blocks.any { it is ChatBlock.Text }) {
                                blocks.filterIsInstance<ChatBlock.Text>().joinToString("\n") { it.text }
                            } else {
                                previous.content + textDelta
                            }
                            val status = event.optString("status").takeIf { it.isNotBlank() } ?: previous.status
                            messages[index] = previous.copy(
                                content = content,
                                status = status,
                                progress = event.optString("progress").takeIf { it.isNotBlank() } ?: previous.progress,
                                activities = activities,
                                blocks = blocks,
                                durationMs = event.optLong("durationMs").takeIf {
                                    event.has("durationMs") && !event.isNull("durationMs") && it >= 0
                                } ?: previous.durationMs,
                            )
                            val key = sessionKey(projectName, sessionId)
                            val seenNow = key == visibleSessionKey && isUnreadResponse(messages[index])
                            if (seenNow) {
                                markSeenLocked(key, updatedAt)
                                sendSeen(projectName, sessionId)
                            }
                            session.copy(
                                title = title,
                                status = eventSessionStatus ?: session.status,
                                seenAt = eventSeenAt ?: if (seenNow) updatedAt else session.seenAt,
                                usage = if (hasUsage) eventUsage else session.usage,
                                tasks = if (hasTasks) eventTasks ?: emptyList() else session.tasks,
                                subagents = if (hasSubagents) eventSubagents ?: emptyList() else session.subagents,
                                backgroundJobs = if (hasBackgroundJobs) eventBackgroundJobs ?: emptyList() else session.backgroundJobs,
                                pendingQuestions = questions,
                                pendingPermissions = permissions,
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
                                createdAt = session.optLong("createdAt").takeIf {
                                    session.has("createdAt") && !session.isNull("createdAt") && it > 0
                                },
                                group = session.optString("group").takeIf { it.isNotBlank() },
                                backend = session.optString("backend").takeIf { it.isNotBlank() },
                                seenAt = session.optLong("seenAt").takeIf {
                                    session.has("seenAt") && !session.isNull("seenAt") && it > 0
                                },
                                historyReady = if (session.has("historyReady")) session.optBoolean("historyReady", true) else true,
                                historyError = session.optString("historyError").takeIf { it.isNotBlank() },
                                status = session.optString("status").takeIf { it.isNotBlank() },
                                model = parseModelName(session.optJSONObject("model")),
                                lastTurn = parseLastTurn(session.optJSONObject("lastTurn")),
                                contextUsage = parseContextUsage(session.optJSONObject("contextUsage")),
                                usage = parseSessionUsage(session.optJSONObject("usage")),
                                tasks = parseTasks(session.optJSONArray("tasks")),
                                subagents = parseSubagents(session.optJSONArray("subagents")),
                                backgroundJobs = parseBackgroundJobs(session.optJSONArray("backgroundJobs")),
                                pendingQuestions = parseQuestions(session.optJSONArray("pendingQuestions")),
                                pendingPermissions = parsePermissions(session.optJSONArray("pendingPermissions")),
                                messages = parseMessages(session.optJSONArray("messages")),
                            ),
                        )
                    }
                }
                add(
                    SyncProject(
                        name = project.optString("name"),
                        model = project.optString("model"),
                        runtimeState = project.optString("runtimeState").takeIf { it.isNotBlank() },
                        runtimeMode = project.optString("runtimeMode").takeIf { it.isNotBlank() },
                        sandboxMemory = project.optString("sandboxMemory").takeIf { it.isNotBlank() },
                        sandboxCpus = project.optInt("sandboxCpus").takeIf {
                            project.has("sandboxCpus") && !project.isNull("sandboxCpus") && it > 0
                        },
                        activeSessionId = project.optString("activeSessionId"),
                        sessions = sessions.sortedByDescending { it.updatedAt },
                    ),
                )
            }
        }
    }

    /**
     * Fast snapshots intentionally omit remote history that is still warming. Never let such a
     * snapshot erase messages or live state already shown on the phone.
     */
    private fun mergeSnapshotProjects(current: List<SyncProject>, incoming: List<SyncProject>): List<SyncProject> {
        val oldByProject = current.associateBy { it.name }
        return sortProjects(incoming.map projectLoop@ { project ->
            val oldProject = oldByProject[project.name] ?: return@projectLoop project
            val oldBySession = oldProject.sessions.associateBy { it.id }
            project.copy(sessions = project.sessions.map sessionLoop@ { session ->
                val old = oldBySession[session.id] ?: return@sessionLoop session
                if (session.historyReady && session.historyError == null) {
                    session.copy(
                        updatedAt = maxOf(session.updatedAt, old.updatedAt),
                        seenAt = session.seenAt ?: old.seenAt,
                        model = session.model ?: old.model,
                        backend = session.backend ?: old.backend,
                        usage = session.usage ?: old.usage,
                        tasks = session.tasks.ifEmpty { old.tasks },
                    )
                } else {
                    session.copy(
                        updatedAt = maxOf(session.updatedAt, old.updatedAt),
                        seenAt = session.seenAt ?: old.seenAt,
                        status = session.status ?: old.status,
                        model = session.model ?: old.model,
                        backend = session.backend ?: old.backend,
                        lastTurn = session.lastTurn ?: old.lastTurn,
                        contextUsage = session.contextUsage ?: old.contextUsage,
                        usage = session.usage ?: old.usage,
                        tasks = session.tasks.ifEmpty { old.tasks },
                        subagents = session.subagents.ifEmpty { old.subagents },
                        backgroundJobs = session.backgroundJobs.ifEmpty { old.backgroundJobs },
                        pendingQuestions = session.pendingQuestions.ifEmpty { old.pendingQuestions },
                        pendingPermissions = session.pendingPermissions.ifEmpty { old.pendingPermissions },
                        messages = session.messages.ifEmpty { old.messages },
                    )
                }
            })
        })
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
                } else if (
                    session.updatedAt > (lastSeenAt[key] ?: 0L) &&
                    (isUnreadResponse(session.messages.lastOrNull { it.role == "assistant" }) ||
                        session.pendingQuestions.isNotEmpty() ||
                        session.pendingPermissions.isNotEmpty())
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

    private fun applySeenMarkers(projects: List<SyncProject>) {
        for (project in projects) {
            for (session in project.sessions) {
                session.seenAt?.let { markSeenLocked(sessionKey(project.name, session.id), it) }
            }
        }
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
                val content = message.optString("content")
                val startedAt = message.optLong("startedAt").takeIf {
                    message.has("startedAt") && !message.isNull("startedAt") && it > 0
                }
                add(
                    ChatMessage(
                        role = message.optString("role"),
                        content = content,
                        status = message.optString("status").takeIf { it.isNotBlank() },
                        progress = message.optString("progress").takeIf { it.isNotBlank() },
                        activities = activities,
                        startedAt = startedAt,
                        durationMs = message.optLong("durationMs").takeIf {
                            message.has("durationMs") && !message.isNull("durationMs") && it >= 0
                        },
                        sourceDevice = message.optString("sourceDevice").takeIf { it.isNotBlank() },
                        id = message.optString("id").takeIf { it.isNotBlank() },
                        blocks = parseBlocks(message.optJSONArray("blocks"), content, activities, startedAt),
                    ),
                )
            }
        }
    }

    private fun parseBlocks(
        raw: JSONArray?,
        content: String,
        activities: List<ChatActivity>,
        startedAt: Long?,
    ): List<ChatBlock> {
        if (raw != null) {
            return buildList {
                for (index in 0 until raw.length()) {
                    val block = raw.optJSONObject(index) ?: continue
                    when (block.optString("type")) {
                        "text" -> {
                            val text = block.optString("text")
                            if (text.isNotBlank()) {
                                add(ChatBlock.Text(block.optString("id"), text, block.optLong("createdAt").takeIf {
                                    block.has("createdAt") && !block.isNull("createdAt") && it > 0
                                }))
                            }
                        }
                        "error" -> {
                            val text = block.optString("text")
                            if (text.isNotBlank()) {
                                add(ChatBlock.Error(block.optString("id"), text, block.optLong("createdAt").takeIf {
                                    block.has("createdAt") && !block.isNull("createdAt") && it > 0
                                }))
                            }
                        }
                        "activity" -> {
                            val activity = parseActivity(block)
                            add(
                                ChatBlock.Activity(
                                    id = activity.id,
                                    title = activity.title,
                                    detail = activity.detail,
                                    status = activity.status,
                                    kind = activity.kind,
                                    toolName = activity.toolName,
                                    createdAt = activity.createdAt,
                                    updatedAt = activity.updatedAt,
                                ),
                            )
                        }
                    }
                }
            }
        }
        // Older desktops send only content/activities; keep those devices usable.
        return buildList {
            activities.forEach { activity ->
                add(
                    ChatBlock.Activity(
                        id = activity.id,
                        title = activity.title,
                        detail = activity.detail,
                        status = activity.status,
                        kind = activity.kind,
                        toolName = activity.toolName,
                        createdAt = activity.createdAt,
                        updatedAt = activity.updatedAt,
                    ),
                )
            }
            if (content.isNotBlank()) add(ChatBlock.Text("legacy-text", content, startedAt))
        }
    }

    private fun parseActivity(raw: JSONObject) = ChatActivity(
        id = raw.optString("id"),
        title = raw.optString("title"),
        detail = raw.optString("detail").takeIf { it.isNotBlank() },
        status = raw.optString("status"),
        kind = raw.optString("kind").takeIf { it.isNotBlank() },
        toolName = raw.optString("toolName").takeIf { it.isNotBlank() },
        createdAt = raw.optLong("createdAt").takeIf {
            raw.has("createdAt") && !raw.isNull("createdAt") && it > 0
        },
        updatedAt = raw.optLong("updatedAt").takeIf {
            raw.has("updatedAt") && !raw.isNull("updatedAt") && it > 0
        },
    )

    private fun parseQuestions(raw: JSONArray?): List<ChatQuestion> {
        if (raw == null) return emptyList()
        return buildList {
            for (index in 0 until raw.length()) {
                raw.optJSONObject(index)?.let { add(parseQuestion(it)) }
            }
        }
    }

    private fun parseQuestion(raw: JSONObject): ChatQuestion = ChatQuestion(
        id = raw.optString("id"),
        title = raw.optString("title").takeIf { it.isNotBlank() },
        fields = parseQuestionFields(raw.opt("fields")),
    )

    private fun parseQuestionFields(raw: Any?): List<ChatQuestionField> {
        val array = raw as? JSONArray ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val field = array.optJSONObject(index) ?: continue
                val options = field.optJSONArray("options")
                add(
                    ChatQuestionField(
                        key = field.optString("key").takeIf { it.isNotBlank() },
                        title = field.optString("title").takeIf { it.isNotBlank() },
                        type = field.optString("type").takeIf { it.isNotBlank() },
                        options = buildList {
                            if (options != null) {
                                for (optionIndex in 0 until options.length()) {
                                    val option = options.opt(optionIndex)
                                    val label = when (option) {
                                        is JSONObject -> option.optString("value").ifBlank { option.optString("label") }
                                        null -> ""
                                        else -> option.toString()
                                    }
                                    if (label.isNotBlank()) add(label)
                                }
                            }
                        },
                    ),
                )
            }
        }
    }

    private fun parsePermissions(raw: JSONArray?): List<ChatPermission> {
        if (raw == null) return emptyList()
        return buildList {
            for (index in 0 until raw.length()) {
                raw.optJSONObject(index)?.let { add(parsePermission(it)) }
            }
        }
    }

    private fun parsePermission(raw: JSONObject): ChatPermission {
        val resources = raw.optJSONArray("resources")
        return ChatPermission(
            id = raw.optString("id"),
            action = raw.optString("action"),
            resources = buildList {
                if (resources != null) {
                    for (index in 0 until resources.length()) {
                        val value = resources.optString(index)
                        if (value.isNotBlank()) add(value)
                    }
                }
            },
            message = raw.optString("message").takeIf { it.isNotBlank() },
        )
    }

    private fun parseModelName(raw: JSONObject?): String? {
        if (raw == null) return null
        val provider = raw.optString("providerID").takeIf { it.isNotBlank() }
        val id = raw.optString("id").takeIf { it.isNotBlank() } ?: return null
        return if (provider != null) "$provider/$id" else id
    }

    private fun parseLastTurn(raw: JSONObject?): SyncLastTurn? {
        if (raw == null) return null
        val duration = raw.optLong("durationMs").takeIf {
            raw.has("durationMs") && !raw.isNull("durationMs") && it >= 0
        } ?: return null
        return SyncLastTurn(duration, raw.optString("outcome", "completed"))
    }

    private fun parseContextUsage(raw: JSONObject?): SyncContextUsage? {
        if (raw == null) return null
        val limit = raw.optLong("limit")
        if (limit <= 0) return null
        val used = raw.optLong("used").coerceAtLeast(0)
        return SyncContextUsage(
            used = used,
            limit = limit,
            compactionTrigger = raw.optLong("compactionTrigger").takeIf {
                raw.has("compactionTrigger") && !raw.isNull("compactionTrigger") && it > 0
            },
            compactionCount = raw.optInt("compactionCount").takeIf {
                raw.has("compactionCount") && !raw.isNull("compactionCount") && it >= 0
            },
            compacted = if (raw.has("compacted") && !raw.isNull("compacted")) raw.optBoolean("compacted") else null,
        )
    }

    private fun parseBackgroundJobs(raw: JSONArray?): List<SyncBackgroundJob> {
        if (raw == null) return emptyList()
        return buildList {
            for (index in 0 until raw.length()) {
                val item = raw.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val sessionId = item.optString("sessionId").takeIf { it.isNotBlank() } ?: continue
                add(
                    SyncBackgroundJob(
                        id = id,
                        sessionId = sessionId,
                        kind = item.optString("kind").takeIf { it.isNotBlank() } ?: "shell",
                        status = item.optString("status").takeIf { it.isNotBlank() } ?: "running",
                        title = item.optString("title").takeIf { it.isNotBlank() },
                        command = item.optString("command").takeIf { it.isNotBlank() },
                        shellId = item.optString("shellId").takeIf { it.isNotBlank() },
                        childSessionId = item.optString("childSessionId").takeIf { it.isNotBlank() },
                        agent = item.optString("agent").takeIf { it.isNotBlank() },
                        description = item.optString("description").takeIf { it.isNotBlank() },
                        path = item.optString("path").takeIf { it.isNotBlank() },
                        startedAt = item.optLong("startedAt").takeIf {
                            item.has("startedAt") && !item.isNull("startedAt") && it > 0
                        },
                        completedAt = item.optLong("completedAt").takeIf {
                            item.has("completedAt") && !item.isNull("completedAt") && it > 0
                        },
                        updatedAt = item.optLong("updatedAt").takeIf {
                            item.has("updatedAt") && !item.isNull("updatedAt") && it > 0
                        },
                    ),
                )
            }
        }
    }

    private fun parseSubagents(raw: JSONArray?): List<SyncSubagent> {
        if (raw == null) return emptyList()
        return buildList {
            for (index in 0 until raw.length()) {
                val item = raw.optJSONObject(index) ?: continue
                val sessionId = item.optString("sessionId").takeIf { it.isNotBlank() } ?: continue
                add(
                    SyncSubagent(
                        sessionId = sessionId,
                        parentSessionId = item.optString("parentSessionId").takeIf { it.isNotBlank() },
                        agent = item.optString("agent").takeIf { it.isNotBlank() },
                        description = item.optString("description").takeIf { it.isNotBlank() },
                        title = item.optString("title").takeIf { it.isNotBlank() },
                        status = item.optString("status").takeIf { it.isNotBlank() } ?: "running",
                        startedAt = item.optLong("startedAt").takeIf {
                            item.has("startedAt") && !item.isNull("startedAt") && it > 0
                        },
                        updatedAt = item.optLong("updatedAt").takeIf {
                            item.has("updatedAt") && !item.isNull("updatedAt") && it > 0
                        },
                        completedAt = item.optLong("completedAt").takeIf {
                            item.has("completedAt") && !item.isNull("completedAt") && it > 0
                        },
                        usage = parseUsage(item.optJSONObject("usage")),
                    ),
                )
            }
        }
    }

    private fun parseUsage(raw: JSONObject?): ChatUsage? {
        if (raw == null) return null
        val cache = raw.optJSONObject("cache")
        val input = raw.optLong("input").coerceAtLeast(0)
        val output = raw.optLong("output").coerceAtLeast(0)
        val reasoning = raw.optLong("reasoning").coerceAtLeast(0)
        val cacheRead = (if (raw.has("cacheRead")) raw.optLong("cacheRead") else cache?.optLong("read") ?: 0L).coerceAtLeast(0)
        val cacheWrite = (if (raw.has("cacheWrite")) raw.optLong("cacheWrite") else cache?.optLong("write") ?: 0L).coerceAtLeast(0)
        val cost = if (raw.has("cost") && !raw.isNull("cost")) {
            raw.optDouble("cost").takeIf { !it.isNaN() && it.isFinite() }
        } else null
        return ChatUsage(input, output, reasoning, cacheRead, cacheWrite, cost)
    }

    private fun parseSessionUsage(raw: JSONObject?): SyncSessionUsage? {
        if (raw == null) return null
        val total = parseUsage(raw.optJSONObject("total")) ?: return null
        val orchestrator = parseUsage(raw.optJSONObject("orchestrator")) ?: ChatUsage()
        val subagents = parseUsage(raw.optJSONObject("subagents")) ?: ChatUsage()
        return SyncSessionUsage(total = total, orchestrator = orchestrator, subagents = subagents)
    }

    private fun parseTasks(raw: JSONArray?): List<SyncTaskUsage> {
        if (raw == null) return emptyList()
        return buildList {
            for (index in 0 until raw.length()) {
                val item = raw.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val orchestrator = parseUsage(item.optJSONObject("orchestrator")) ?: ChatUsage()
                val subagents = parseTaskSubagents(item.optJSONArray("subagents"))
                val total = parseUsage(item.optJSONObject("total")) ?: orchestrator
                add(
                    SyncTaskUsage(
                        id = id,
                        prompt = item.optString("prompt").takeIf { it.isNotBlank() },
                        startedAt = item.optLong("startedAt").takeIf {
                            item.has("startedAt") && !item.isNull("startedAt") && it > 0
                        },
                        completedAt = item.optLong("completedAt").takeIf {
                            item.has("completedAt") && !item.isNull("completedAt") && it > 0
                        },
                        orchestrator = orchestrator,
                        subagents = subagents,
                        total = total,
                    ),
                )
            }
        }
    }

    private fun parseTaskSubagents(raw: JSONArray?): List<SyncTaskSubagent> {
        if (raw == null) return emptyList()
        return buildList {
            for (index in 0 until raw.length()) {
                val item = raw.optJSONObject(index) ?: continue
                val sessionId = item.optString("sessionId").takeIf { it.isNotBlank() } ?: continue
                add(
                    SyncTaskSubagent(
                        sessionId = sessionId,
                        parentSessionId = item.optString("parentSessionId").takeIf { it.isNotBlank() },
                        agent = item.optString("agent").takeIf { it.isNotBlank() },
                        title = item.optString("title").takeIf { it.isNotBlank() },
                        description = item.optString("description").takeIf { it.isNotBlank() },
                        status = item.optString("status").takeIf { it.isNotBlank() },
                        usage = parseUsage(item.optJSONObject("usage")) ?: ChatUsage(),
                    ),
                )
            }
        }
    }

    private const val READ_STATE_PREFS = "session_read_state"
    private const val READ_STATE_PREFIX = "session:"
}
