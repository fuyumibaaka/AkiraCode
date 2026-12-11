package com.akiracode.app.data

import kotlinx.serialization.Serializable

@Serializable
enum class RoutingMode {
    FIXED,
    AUTO_ROUTE
}

@Serializable
enum class TaskRole {
    CODING,
    PLANNING,
    FAST,
    VISION
}

@Serializable
data class ProviderProfile(
    val id: String = "default",
    val name: String = "Custom Provider",
    val baseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val defaultModel: String = "",
    val cachedModels: List<String> = emptyList(),
    val routingMode: RoutingMode = RoutingMode.FIXED,
    val codingModel: String = "",
    val planningModel: String = "",
    val fastModel: String = "",
    val visionModel: String = "",
    val temperature: Float = 0.2f,
    val maxTokens: Int = 0, // 0 = unlimited (omit max_tokens, use full model limit)
    val allowShizuku: Boolean = false,
    val allowRoot: Boolean = false,
    val rishPath: String = ""
)

@Serializable
data class FileAttachment(
    val name: String,
    val path: String,
    val mimeType: String,
    val isImage: Boolean = false,
    val textContent: String? = null,
    val base64Data: String? = null
)

@Serializable
data class ToolCallRecord(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val result: String = "",
    val isError: Boolean = false
)

enum class AgentStatus {
    IDLE,
    RUNNING,
    WAITING,
    ERROR
}

enum class ArtifactType {
    PLAN,
    DIFF,
    SCREENSHOT,
    NOTE
}
