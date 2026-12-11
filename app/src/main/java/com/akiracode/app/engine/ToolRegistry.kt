package com.akiracode.app.engine

import com.akiracode.app.data.ArtifactDao
import com.akiracode.app.data.ArtifactEntity
import com.akiracode.app.data.ArtifactType
import com.akiracode.app.data.ProviderStore
import com.akiracode.app.runtime.ElevatedExecutor
import com.akiracode.app.runtime.ShellExecutor
import com.akiracode.app.skills.SkillManager
import com.akiracode.app.tools.BrowserController
import com.akiracode.app.tools.FileTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

class ToolRegistry(
    private val shellExecutor: ShellExecutor,
    private val elevatedExecutor: ElevatedExecutor,
    private val providerStore: ProviderStore,
    private val browserController: BrowserController,
    private val artifactDao: ArtifactDao,
    private val skillManager: SkillManager
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun openAiToolSchemas(): JsonArray = buildJsonArray {
        add(toolSchema("read_file", "Read lines from a file in workspace.", mapOf(
            "path" to "Relative or absolute file path",
            "start_line" to "Optional 1-indexed start line",
            "end_line" to "Optional 1-indexed end line"
        ), listOf("path")))

        add(toolSchema("write_file", "Create or overwrite a file with full content.", mapOf(
            "path" to "File path",
            "content" to "Full text content to write"
        ), listOf("path", "content")))

        add(toolSchema("replace_in_file", "Replace an exact substring in an existing file.", mapOf(
            "path" to "File path",
            "target" to "Exact existing substring",
            "replacement" to "New replacement text"
        ), listOf("path", "target", "replacement")))

        add(toolSchema("list_dir", "List files and directories.", mapOf(
            "path" to "Directory path (default '.')"
        ), emptyList()))

        add(toolSchema("search_files", "Search text across files in workspace.", mapOf(
            "query" to "Search string",
            "path" to "Optional subdirectory (default '.')"
        ), listOf("query")))

        add(toolSchema("run_command", "Execute a shell command inside AkiraCode userspace terminal.", mapOf(
            "command" to "Shell command to run",
            "cwd" to "Optional working directory"
        ), listOf("command")))

        add(toolSchema("browser_navigate", "Open a URL or localhost dev server in Browser QA WebView.", mapOf(
            "url" to "Target URL (e.g. http://127.0.0.1:3000)"
        ), listOf("url")))

        add(toolSchema("browser_eval_js", "Evaluate JavaScript inside Browser QA WebView and return result.", mapOf(
            "script" to "JavaScript expression or IIFE"
        ), listOf("script")))

        add(toolSchema("browser_click", "Click a DOM element by CSS selector in Browser QA WebView.", mapOf(
            "selector" to "CSS selector"
        ), listOf("selector")))

        add(toolSchema("browser_type", "Type text into an input element by CSS selector.", mapOf(
            "selector" to "CSS selector",
            "text" to "Text to enter"
        ), listOf("selector", "text")))

        add(toolSchema("browser_screenshot", "Capture current Browser QA WebView as PNG and save as a SCREENSHOT artifact.", mapOf(
            "title" to "Artifact title for the screenshot"
        ), listOf("title")))

        add(toolSchema("browser_console_logs", "Read recent JS console logs/errors from Browser QA WebView.", emptyMap(), emptyList()))

        add(toolSchema("create_artifact", "Create or update an Artifact (PLAN, DIFF, NOTE) visible to the user for review and inline comments.", mapOf(
            "title" to "Artifact title",
            "type" to "One of PLAN, DIFF, NOTE",
            "content" to "Markdown or diff content",
            "summary" to "Short 1-line summary"
        ), listOf("title", "type", "content")))

        add(toolSchema("read_skill", "Read full SKILL.md instructions for an installed skill by name.", mapOf(
            "name" to "Skill name from active skills catalog"
        ), listOf("name")))

        add(toolSchema("download_file", "Download any URL directly to a local file using Android native DNS/TLS (OkHttp).", mapOf(
            "url" to "HTTP/HTTPS URL to download",
            "dest_path" to "Destination path (relative to workspace or absolute)"
        ), listOf("url", "dest_path")))

        add(toolSchema("run_elevated", "Run an elevated Android command via Shizuku (rish, uid=2000) or Root (su, uid=0). Only works when the user explicitly enabled Shizuku or Root in Settings.", mapOf(
            "mode" to "Either 'shizuku' or 'root'",
            "command" to "Shell command to run with elevated privileges"
        ), listOf("mode", "command")))
    }

    suspend fun execute(
        sessionId: String,
        workspace: String,
        toolName: String,
        argumentsJson: String
    ): String {
        val args: JsonObject = runCatching {
            json.parseToJsonElement(argumentsJson.ifBlank { "{}" }).jsonObject
        }.getOrElse { parseErr ->
            return "Error: Invalid or truncated JSON arguments for '$toolName' (${parseErr.message}). If writing a large file, split it into smaller writes or use replace_in_file."
        }

        fun str(key: String): String = args[key]?.jsonPrimitive?.content.orEmpty()
        fun intOrNull(key: String): Int? = args[key]?.jsonPrimitive?.intOrNull

        return runCatching {
            when (toolName) {
                "read_file" -> {
                    val p = str("path")
                    if (p.isBlank()) "Error: Missing required parameter 'path'"
                    else FileTools.readFile(workspace, p, intOrNull("start_line"), intOrNull("end_line"))
                }
                "write_file" -> {
                    val p = str("path")
                    if (p.isBlank()) "Error: Missing required parameter 'path'"
                    else FileTools.writeFile(workspace, p, str("content"))
                }
                "replace_in_file" -> {
                    val p = str("path")
                    if (p.isBlank()) "Error: Missing required parameter 'path'"
                    else FileTools.replaceInFile(workspace, p, str("target"), str("replacement"))
                }
                "list_dir" -> FileTools.listDir(workspace, str("path").ifBlank { "." })
                "search_files" -> FileTools.searchFiles(workspace, str("query"), str("path").ifBlank { "." })
                "run_command" -> {
                    val cwd = str("cwd").ifBlank { workspace }
                    val res = shellExecutor.run(str("command"), cwd = cwd)
                    "Exit code: ${res.exitCode}\n${res.combinedOutput()}"
                }
                "browser_navigate" -> browserController.navigate(str("url"))
                "browser_eval_js" -> browserController.evalJs(str("script"))
                "browser_click" -> browserController.clickSelector(str("selector"))
                "browser_type" -> browserController.typeSelector(str("selector"), str("text"))
                "browser_console_logs" -> {
                    val logs = browserController.consoleLogs.value
                    if (logs.isEmpty()) "(no console logs)" else logs.joinToString("\n")
                }
                "browser_screenshot" -> {
                    val title = str("title").ifBlank { "Browser QA Screenshot" }
                    val file = browserController.captureScreenshot().getOrThrow()
                    val artId = UUID.randomUUID().toString()
                    artifactDao.upsert(
                        ArtifactEntity(
                            id = artId,
                            sessionId = sessionId,
                            title = title,
                            type = ArtifactType.SCREENSHOT.name,
                            content = file.absolutePath,
                            summary = "Captured from ${browserController.currentUrl.value}"
                        )
                    )
                    "Saved screenshot artifact '$title' ($artId) at ${file.absolutePath}"
                }
                "create_artifact" -> {
                    val artId = UUID.randomUUID().toString()
                    val type = runCatching { ArtifactType.valueOf(str("type").uppercase()) }
                        .getOrDefault(ArtifactType.NOTE)
                    artifactDao.upsert(
                        ArtifactEntity(
                            id = artId,
                            sessionId = sessionId,
                            title = str("title").ifBlank { "Artifact" },
                            type = type.name,
                            content = str("content"),
                            summary = str("summary")
                        )
                    )
                    "Created ${type.name} artifact '${str("title")}' (id=$artId)"
                }
                "read_skill" -> skillManager.readSkillContent(str("name"))
                "download_file" -> {
                    val url = str("url")
                    val dest = str("dest_path")
                    if (url.isBlank() || dest.isBlank()) {
                        "Error: Missing required parameters 'url' or 'dest_path'"
                    } else {
                        withContext(Dispatchers.IO) {
                            val targetFile = FileTools.resolvePath(workspace, dest)
                            targetFile.parentFile?.mkdirs()
                            val req = Request.Builder().url(url).build()
                            downloadClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) {
                                    error("HTTP ${resp.code} downloading $url")
                                }
                                val body = resp.body ?: error("Empty body")
                                body.byteStream().use { input ->
                                    FileOutputStream(targetFile).use { output ->
                                        input.copyTo(output)
                                    }
                                }
                            }
                            "Downloaded $url -> ${targetFile.absolutePath} (${targetFile.length()} bytes)"
                        }
                    }
                }
                "run_elevated" -> {
                    val mode = str("mode").lowercase()
                    val cmd = str("command")
                    if (cmd.isBlank()) {
                        "Error: Missing required parameter 'command'"
                    } else {
                        val profile = providerStore.profile.value
                        val res = when (mode) {
                            "shizuku", "rish" -> elevatedExecutor.runShizuku(profile, cmd)
                            "root", "su" -> elevatedExecutor.runRoot(profile, cmd)
                            else -> return "Error: Invalid mode '$mode'. Use 'shizuku' or 'root'."
                        }
                        "Elevated ($mode) exit code: ${res.exitCode}\n${res.combinedOutput()}"
                    }
                }
                else -> "Error: Unknown tool '$toolName'"
            }
        }.getOrElse { err ->
            "Tool error ($toolName): ${err.message}"
        }
    }

    private fun toolSchema(
        name: String,
        description: String,
        properties: Map<String, String>,
        required: List<String>
    ): JsonObject = buildJsonObject {
        put("type", "function")
        put("function", buildJsonObject {
            put("name", name)
            put("description", description)
            put("parameters", buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    properties.forEach { (k, desc) ->
                        put(k, buildJsonObject {
                            put("type", "string")
                            put("description", desc)
                        })
                    }
                })
                put("required", buildJsonArray {
                    required.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                })
            })
        })
    }
}
