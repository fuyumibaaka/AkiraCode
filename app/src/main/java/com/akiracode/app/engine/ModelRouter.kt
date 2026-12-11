package com.akiracode.app.engine

import com.akiracode.app.data.ProviderProfile
import com.akiracode.app.data.RoutingMode
import com.akiracode.app.data.TaskRole

/**
 * Resolves which model to use based on:
 * 1. Per-agent override (highest priority)
 * 2. Provider routing mode: FIXED (uses defaultModel) or AUTO_ROUTE (uses explicit role mapping or heuristic from cachedModels)
 */
object ModelRouter {

    fun resolveModel(
        profile: ProviderProfile,
        role: TaskRole,
        agentModelOverride: String? = null
    ): String {
        if (!agentModelOverride.isNullOrBlank()) return agentModelOverride
        if (profile.routingMode == RoutingMode.FIXED) {
            return profile.defaultModel.ifBlank { profile.cachedModels.firstOrNull().orEmpty() }
        }

        val explicit = when (role) {
            TaskRole.CODING -> profile.codingModel
            TaskRole.PLANNING -> profile.planningModel
            TaskRole.FAST -> profile.fastModel
            TaskRole.VISION -> profile.visionModel
        }
        if (explicit.isNotBlank()) return explicit

        return pickHeuristic(profile.cachedModels, role)
            ?: profile.defaultModel.ifBlank { profile.cachedModels.firstOrNull().orEmpty() }
    }

    fun inferRoleFromPrompt(prompt: String, hasImageAttachment: Boolean): TaskRole {
        if (hasImageAttachment) return TaskRole.VISION
        val lower = prompt.lowercase()
        return when {
            listOf("plan", "arsitektur", "design", "rencana", "spec").any { it in lower } -> TaskRole.PLANNING
            listOf("ringkas", "summarize", "cari", "cek singkat", "search").any { it in lower } -> TaskRole.FAST
            else -> TaskRole.CODING
        }
    }

    private fun pickHeuristic(models: List<String>, role: TaskRole): String? {
        if (models.isEmpty()) return null
        val keywords = when (role) {
            TaskRole.CODING -> listOf("coder", "codex", "sonnet", "opus", "pro", "deepseek-r1", "deepseek-chat", "o3", "gpt-5", "gpt-4.1", "gemini-2.5-pro", "gemini-3")
            TaskRole.PLANNING -> listOf("pro", "opus", "o3", "o1", "r1", "reasoner", "thinking", "sonnet", "gpt-5", "gemini-3")
            TaskRole.FAST -> listOf("flash", "mini", "haiku", "nano", "lite", "small", "fast", "turbo")
            TaskRole.VISION -> listOf("vision", "vl", "gpt-4o", "gpt-5", "gemini", "claude-3", "claude-4", "sonnet", "pro")
        }
        for (kw in keywords) {
            val match = models.firstOrNull { it.lowercase().contains(kw) }
            if (match != null) return match
        }
        return null
    }
}
