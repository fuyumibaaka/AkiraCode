package com.akiracode.app

import com.akiracode.app.data.ProviderProfile
import com.akiracode.app.data.RoutingMode
import com.akiracode.app.data.TaskRole
import com.akiracode.app.engine.ModelRouter
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelRouterTest {

    @Test
    fun fixedModeAlwaysUsesDefaultUnlessOverridden() {
        val profile = ProviderProfile(
            defaultModel = "gemini-3-pro",
            cachedModels = listOf("gemini-3-pro", "gemini-3-flash"),
            routingMode = RoutingMode.FIXED
        )
        assertEquals("gemini-3-pro", ModelRouter.resolveModel(profile, TaskRole.FAST))
        assertEquals("custom-override", ModelRouter.resolveModel(profile, TaskRole.FAST, "custom-override"))
    }

    @Test
    fun autoRoutePicksHeuristicModelsByRole() {
        val profile = ProviderProfile(
            defaultModel = "general-model",
            cachedModels = listOf("qwen-coder-32b", "gemini-3-flash-lite", "gpt-4o-vision"),
            routingMode = RoutingMode.AUTO_ROUTE
        )
        assertEquals("qwen-coder-32b", ModelRouter.resolveModel(profile, TaskRole.CODING))
        assertEquals("gemini-3-flash-lite", ModelRouter.resolveModel(profile, TaskRole.FAST))
        assertEquals("gpt-4o-vision", ModelRouter.resolveModel(profile, TaskRole.VISION))
    }
}
