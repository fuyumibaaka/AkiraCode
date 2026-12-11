package com.akiracode.app.engine

import android.content.Context
import com.akiracode.app.data.AgentSessionDao
import com.akiracode.app.data.AgentSessionEntity
import com.akiracode.app.data.AgentStatus
import com.akiracode.app.data.ArtifactCommentDao
import com.akiracode.app.data.ArtifactCommentEntity
import com.akiracode.app.data.ArtifactDao
import com.akiracode.app.data.ChatMessageDao
import com.akiracode.app.data.ChatMessageEntity
import com.akiracode.app.data.FileAttachment
import com.akiracode.app.data.ProviderStore
import com.akiracode.app.data.ToolCallRecord
import com.akiracode.app.runtime.AkiraAgentService
import com.akiracode.app.skills.SkillManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class AgentActivityPhase {
    THINKING,
    WORKING,
    TOOL
}

data class AgentActivityState(
    val phase: AgentActivityPhase,
    val label: String,
    val reasoningText: String = "",
    val startedAtMs: Long = System.currentTimeMillis()
)

class AgentSupervisor(
    private val context: Context,
    private val sessionDao: AgentSessionDao,
    private val messageDao: ChatMessageDao,
    private val artifactDao: ArtifactDao,
    private val artifactCommentDao: ArtifactCommentDao,
    private val providerStore: ProviderStore,
    private val llmClient: OpenAICompatClient,
    private val toolRegistry: ToolRegistry,
    private val skillManager: SkillManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val runningJobs = ConcurrentHashMap<String, Job>()

    private val _streamingBuffers = MutableStateFlow<Map<String, String>>(emptyMap())
    val streamingBuffers: StateFlow<Map<String, String>> = _streamingBuffers.asStateFlow()

    private val _agentActivity = MutableStateFlow<Map<String, AgentActivityState>>(emptyMap())
    val agentActivity: StateFlow<Map<String, AgentActivityState>> = _agentActivity.asStateFlow()

    suspend fun createSession(
        title: String,
        workspacePath: String,
        modelOverride: String? = null
    ): AgentSessionEntity {
        val entity = AgentSessionEntity(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { "Agent ${System.currentTimeMillis() % 1000}" },
            workspacePath = workspacePath,
            modelOverride = modelOverride?.takeIf { it.isNotBlank() }
        )
        sessionDao.upsert(entity)
        return entity
    }

    fun sendUserMessage(
        sessionId: String,
        text: String,
        attachments: List<FileAttachment> = emptyList()
    ) {
        if (text.isBlank() && attachments.isEmpty()) return

        runningJobs[sessionId]?.cancel()
        val job = scope.launch {
            val session = sessionDao.getById(sessionId) ?: return@launch
            val attachmentsJson = if (attachments.isNotEmpty()) json.encodeToString(attachments) else null

            messageDao.insert(
                ChatMessageEntity(
                    sessionId = sessionId,
                    role = "user",
                    content = text,
                    attachmentsJson = attachmentsJson
                )
            )

            runAgentLoop(session, hasImage = attachments.any { it.isImage }, promptHint = text)
        }
        runningJobs[sessionId] = job
    }

    fun submitArtifactComment(artifactId: String, commentText: String) {
        if (commentText.isBlank()) return
        scope.launch {
            val artifact = artifactDao.getById(artifactId) ?: return@launch
            artifactCommentDao.insert(
                ArtifactCommentEntity(
                    artifactId = artifactId,
                    sessionId = artifact.sessionId,
                    comment = commentText
                )
            )
            val revisionPrompt = buildString {
                appendLine("[Artifact Review Comment]")
                appendLine("Artifact: ${artifact.title} (${artifact.type})")
                appendLine("Komentar pengguna: $commentText")
                appendLine("Lakukan revisi sesuai komentar tersebut lalu perbarui kode atau artifact terkait.")
            }
            sendUserMessage(artifact.sessionId, revisionPrompt)
        }
    }

    fun stopAgent(sessionId: String) {
        runningJobs.remove(sessionId)?.cancel()
        scope.launch {
            sessionDao.updateStatus(sessionId, AgentStatus.IDLE.name, "Dihentikan pengguna")
            clearStream(sessionId)
            clearActivity(sessionId)
            syncForegroundService()
        }
    }

    private suspend fun runAgentLoop(
        session: AgentSessionEntity,
        hasImage: Boolean,
        promptHint: String
    ) {
        val profile = providerStore.profile.value
        val role = ModelRouter.inferRoleFromPrompt(promptHint, hasImage)
        val model = ModelRouter.resolveModel(profile, role, session.modelOverride)

        if (profile.baseUrl.isBlank() || model.isBlank()) {
            sessionDao.updateStatus(session.id, AgentStatus.ERROR.name, "Atur Base URL, API Key, dan Model di Settings")
            messageDao.insert(
                ChatMessageEntity(
                    sessionId = session.id,
                    role = "assistant",
                    content = "Provider belum siap. Buka **Settings**, isi Base URL & API Key lalu tekan **Load Models**."
                )
            )
            return
        }

        skillManager.reload(session.workspacePath)
        sessionDao.updateStatus(session.id, AgentStatus.RUNNING.name, "Model: $model")
        setActivity(session.id, AgentActivityPhase.THINKING, "Thinking")
        syncForegroundService()

        try {
            val maxSteps = 12
            val toolsSchema = toolRegistry.openAiToolSchemas()

            for (step in 1..maxSteps) {
                val history = messageDao.getBySession(session.id)
                val apiMessages = buildApiMessages(session, history)
                clearStream(session.id)
                setActivity(session.id, AgentActivityPhase.THINKING, "Thinking")

                val result = llmClient.streamChatCompletion(
                    profile = profile,
                    model = model,
                    messages = apiMessages,
                    tools = toolsSchema,
                    onDelta = { delta ->
                        setActivity(session.id, AgentActivityPhase.WORKING, "Working", preserveStart = true)
                        appendStream(session.id, delta)
                    },
                    onReasoningDelta = { rDelta ->
                        appendReasoning(session.id, rDelta)
                    }
                )

                val response = result.getOrElse { err ->
                    sessionDao.updateStatus(session.id, AgentStatus.ERROR.name, err.message ?: "LLM error")
                    messageDao.insert(
                        ChatMessageEntity(
                            sessionId = session.id,
                            role = "assistant",
                            content = "Error ($model): ${err.message}",
                            modelUsed = model
                        )
                    )
                    return
                }

                clearStream(session.id)

                if (response.toolCalls.isEmpty()) {
                    messageDao.insert(
                        ChatMessageEntity(
                            sessionId = session.id,
                            role = "assistant",
                            content = response.content.ifBlank { "(selesai)" },
                            modelUsed = model
                        )
                    )
                    sessionDao.updateStatus(session.id, AgentStatus.IDLE.name, "Selesai ($model)")
                    return
                }

                // Execute all requested tool calls and persist both assistant tool_calls + tool results
                val executedCalls = mutableListOf<ToolCallRecord>()
                for (tc in response.toolCalls) {
                    sessionDao.updateStatus(session.id, AgentStatus.RUNNING.name, "Menjalankan ${tc.name}...")
                    setActivity(session.id, AgentActivityPhase.TOOL, "Running ${tc.name}", preserveStart = true)
                    val output = toolRegistry.execute(
                        sessionId = session.id,
                        workspace = session.workspacePath,
                        toolName = tc.name,
                        argumentsJson = tc.argumentsJson
                    )
                    executedCalls.add(tc.copy(result = output, isError = output.startsWith("Error:") || output.startsWith("Tool error")))
                }

                messageDao.insert(
                    ChatMessageEntity(
                        sessionId = session.id,
                        role = "assistant",
                        content = response.content,
                        toolCallsJson = json.encodeToString(executedCalls),
                        modelUsed = model
                    )
                )

                for (tc in executedCalls) {
                    messageDao.insert(
                        ChatMessageEntity(
                            sessionId = session.id,
                            role = "tool",
                            content = tc.result,
                            toolCallId = tc.id,
                            toolName = tc.name
                        )
                    )
                }
            }

            sessionDao.updateStatus(session.id, AgentStatus.IDLE.name, "Batas langkah agent tercapai")
        } finally {
            runningJobs.remove(session.id)
            clearStream(session.id)
            clearActivity(session.id)
            syncForegroundService()
        }
    }

    private fun buildApiMessages(session: AgentSessionEntity, history: List<ChatMessageEntity>): JsonArray {
        val profile = providerStore.profile.value
        val systemPrompt = buildString {
            appendLine("You are AkiraCode, an autonomous AI coding agent running natively on Android.")
            appendLine("Active workspace: ${session.workspacePath}")
            appendLine("Use your tools (read_file, write_file, replace_in_file, list_dir, search_files, run_command, download_file, browser_*, create_artifact, read_skill) to plan, edit code, run terminal commands, and verify work.")
            if (profile.allowShizuku || profile.allowRoot) {
                val modes = buildList {
                    if (profile.allowShizuku) add("shizuku")
                    if (profile.allowRoot) add("root")
                }.joinToString(", ")
                appendLine("Elevated execution enabled by user: $modes (use `run_elevated` tool).")
            }
            appendLine("Create concise PLAN/DIFF/SCREENSHOT artifacts for substantial tasks so the user can review and comment.")
            val skillsCatalog = skillManager.buildPromptCatalog()
            if (skillsCatalog.isNotBlank()) {
                appendLine()
                appendLine(skillsCatalog)
            }
        }

        return buildJsonArray {
            add(buildJsonObject {
                put("role", "system")
                put("content", systemPrompt)
            })

            history.takeLast(40).forEach { msg ->
                when (msg.role) {
                    "user" -> {
                        val attachments = msg.attachmentsJson?.let {
                            runCatching { json.decodeFromString<List<FileAttachment>>(it) }.getOrNull()
                        }.orEmpty()

                        if (attachments.any { it.isImage && !it.base64Data.isNullOrBlank() }) {
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", buildJsonArray {
                                    val combinedText = buildString {
                                        append(msg.content)
                                        attachments.filter { !it.isImage && !it.textContent.isNullOrBlank() }.forEach { f ->
                                            appendLine("\n\n--- Attached File: ${f.name} (${f.path}) ---")
                                            appendLine(f.textContent?.take(12000))
                                        }
                                    }
                                    add(buildJsonObject {
                                        put("type", "text")
                                        put("text", combinedText)
                                    })
                                    attachments.filter { it.isImage && !it.base64Data.isNullOrBlank() }.forEach { img ->
                                        add(buildJsonObject {
                                            put("type", "image_url")
                                            put("image_url", buildJsonObject {
                                                put("url", "data:${img.mimeType};base64,${img.base64Data}")
                                            })
                                        })
                                    }
                                })
                            })
                        } else {
                            val combinedText = buildString {
                                append(msg.content)
                                attachments.forEach { f ->
                                    if (!f.textContent.isNullOrBlank()) {
                                        appendLine("\n\n--- Attached File: ${f.name} (${f.path}) ---")
                                        appendLine(f.textContent.take(12000))
                                    } else {
                                        appendLine("\n[Attached File: ${f.name} at ${f.path}]")
                                    }
                                }
                            }
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", combinedText)
                            })
                        }
                    }

                    "assistant" -> {
                        val calls = msg.toolCallsJson?.let {
                            runCatching { json.decodeFromString<List<ToolCallRecord>>(it) }.getOrNull()
                        }.orEmpty()

                        add(buildJsonObject {
                            put("role", "assistant")
                            put("content", msg.content)
                            if (calls.isNotEmpty()) {
                                put("tool_calls", buildJsonArray {
                                    calls.forEach { tc ->
                                        add(buildJsonObject {
                                            put("id", tc.id)
                                            put("type", "function")
                                            put("function", buildJsonObject {
                                                put("name", tc.name)
                                                put("arguments", tc.argumentsJson)
                                            })
                                        })
                                    }
                                })
                            }
                        })
                    }

                    "tool" -> {
                        add(buildJsonObject {
                            put("role", "tool")
                            put("tool_call_id", msg.toolCallId ?: "call_unknown")
                            put("content", msg.content.take(10000))
                        })
                    }
                }
            }
        }
    }

    private fun appendStream(sessionId: String, delta: String) {
        val current = _streamingBuffers.value.toMutableMap()
        current[sessionId] = (current[sessionId] ?: "") + delta
        _streamingBuffers.value = current
    }

    private fun clearStream(sessionId: String) {
        if (_streamingBuffers.value.containsKey(sessionId)) {
            val current = _streamingBuffers.value.toMutableMap()
            current.remove(sessionId)
            _streamingBuffers.value = current
        }
    }

    private fun setActivity(
        sessionId: String,
        phase: AgentActivityPhase,
        label: String,
        preserveStart: Boolean = false
    ) {
        val current = _agentActivity.value.toMutableMap()
        val existing = current[sessionId]
        current[sessionId] = AgentActivityState(
            phase = phase,
            label = label,
            reasoningText = existing?.reasoningText.orEmpty(),
            startedAtMs = if (preserveStart && existing != null) existing.startedAtMs else System.currentTimeMillis()
        )
        _agentActivity.value = current
    }

    private fun appendReasoning(sessionId: String, delta: String) {
        val current = _agentActivity.value.toMutableMap()
        val existing = current[sessionId] ?: AgentActivityState(AgentActivityPhase.THINKING, "Thinking")
        current[sessionId] = existing.copy(
            phase = AgentActivityPhase.THINKING,
            label = "Thinking",
            reasoningText = (existing.reasoningText + delta).takeLast(4000)
        )
        _agentActivity.value = current
    }

    private fun clearActivity(sessionId: String) {
        if (_agentActivity.value.containsKey(sessionId)) {
            val current = _agentActivity.value.toMutableMap()
            current.remove(sessionId)
            _agentActivity.value = current
        }
    }

    private fun syncForegroundService() {
        val activeCount = runningJobs.size
        if (activeCount > 0) {
            AkiraAgentService.start(context, "$activeCount agen aktif berjalan")
        } else {
            AkiraAgentService.stop(context)
        }
    }
}
