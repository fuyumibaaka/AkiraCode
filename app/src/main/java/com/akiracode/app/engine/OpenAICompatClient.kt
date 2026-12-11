package com.akiracode.app.engine

import com.akiracode.app.data.ProviderProfile
import com.akiracode.app.data.ToolCallRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.util.concurrent.TimeUnit

data class LlmResponse(
    val content: String,
    val toolCalls: List<ToolCallRecord>
)

class OpenAICompatClient {

    private val json = Json { ignoreUnknownKeys = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun normalizeBaseUrl(baseUrl: String): String {
        return baseUrl.trim().trimEnd('/')
    }

    suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${normalizeBaseUrl(baseUrl)}/models"
            val req = Request.Builder()
                .url(url)
                .get()
                .apply {
                    if (apiKey.isNotBlank()) addHeader("Authorization", "Bearer ${apiKey.trim()}")
                }
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}: ${raw.take(240)}")
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val data = root["data"]?.jsonArray ?: JsonArray(emptyList())
                data.mapNotNull { el ->
                    el.jsonObject["id"]?.jsonPrimitive?.content
                }.distinct().sorted()
            }
        }
    }

    suspend fun streamChatCompletion(
        profile: ProviderProfile,
        model: String,
        messages: JsonArray,
        tools: JsonArray,
        onDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit = {}
    ): Result<LlmResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${normalizeBaseUrl(profile.baseUrl)}/chat/completions"
            val payload = buildJsonObject {
                put("model", model)
                put("messages", messages)
                put("stream", true)
                put("temperature", profile.temperature)
                if (profile.maxTokens > 0) {
                    put("max_tokens", profile.maxTokens)
                }
                if (tools.isNotEmpty()) {
                    put("tools", tools)
                    put("tool_choice", "auto")
                }
            }

            val req = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .addHeader("Accept", "text/event-stream")
                .apply {
                    if (profile.apiKey.isNotBlank()) {
                        addHeader("Authorization", "Bearer ${profile.apiKey.trim()}")
                    }
                }
                .build()

            val textBuilder = StringBuilder()
            val toolAccumulators = linkedMapOf<Int, MutableToolAccumulator>()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    error("HTTP ${resp.code}: ${errBody.take(400)}")
                }

                val contentType = resp.header("Content-Type").orEmpty()
                val body = resp.body ?: error("Empty response body")

                if (contentType.contains("application/json") && !contentType.contains("event-stream")) {
                    // Fallback for providers that ignore stream=true
                    return@runCatching parseNonStreamingJson(body.string(), onDelta)
                }

                BufferedReader(body.charStream()).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val dataStr = line.removePrefix("data:").trim()
                        if (dataStr == "[DONE]" || dataStr.isBlank()) continue

                        val chunk = runCatching { json.parseToJsonElement(dataStr).jsonObject }.getOrNull()
                            ?: continue
                        val choices = chunk["choices"]?.jsonArray ?: continue
                        val first = choices.firstOrNull()?.jsonObject ?: continue
                        val delta = first["delta"]?.jsonObject ?: continue

                        val reasoningEl = delta["reasoning_content"] ?: delta["reasoning"]
                        reasoningEl?.let { r ->
                            if (r is JsonPrimitive && r.isString && r.content.isNotEmpty()) {
                                onReasoningDelta(r.content)
                            }
                        }

                        delta["content"]?.let { c ->
                            if (c is JsonPrimitive && c.isString) {
                                textBuilder.append(c.content)
                                onDelta(c.content)
                            }
                        }

                        delta["tool_calls"]?.jsonArray?.forEach { tcEl ->
                            val tcObj = tcEl.jsonObject
                            val idx = tcObj["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                            val acc = toolAccumulators.getOrPut(idx) { MutableToolAccumulator() }
                            tcObj["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let { acc.id = it }
                            val fn = tcObj["function"]?.jsonObject
                            fn?.get("name")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let { acc.name += it }
                            fn?.get("arguments")?.jsonPrimitive?.content?.let { acc.args.append(it) }
                        }
                    }
                }
            }

            val parsedCalls = toolAccumulators.entries.mapIndexed { i, (_, acc) ->
                ToolCallRecord(
                    id = acc.id.ifBlank { "call_${System.currentTimeMillis()}_$i" },
                    name = acc.name,
                    argumentsJson = acc.args.toString().ifBlank { "{}" }
                )
            }
            LlmResponse(content = textBuilder.toString(), toolCalls = parsedCalls)
        }
    }

    private fun parseNonStreamingJson(raw: String, onDelta: (String) -> Unit): LlmResponse {
        val root = json.parseToJsonElement(raw).jsonObject
        val msg = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
            ?: return LlmResponse("", emptyList())
        val content = msg["content"]?.let { if (it is JsonPrimitive && it.isString) it.content else "" } ?: ""
        if (content.isNotBlank()) onDelta(content)
        val calls = msg["tool_calls"]?.jsonArray?.mapIndexed { idx, el ->
            val obj = el.jsonObject
            val fn = obj["function"]?.jsonObject
            ToolCallRecord(
                id = obj["id"]?.jsonPrimitive?.content ?: "call_$idx",
                name = fn?.get("name")?.jsonPrimitive?.content.orEmpty(),
                argumentsJson = fn?.get("arguments")?.jsonPrimitive?.content ?: "{}"
            )
        } ?: emptyList()
        return LlmResponse(content, calls)
    }

    private class MutableToolAccumulator {
        var id: String = ""
        var name: String = ""
        val args = StringBuilder()
    }
}
