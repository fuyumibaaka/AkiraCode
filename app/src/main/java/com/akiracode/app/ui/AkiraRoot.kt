package com.akiracode.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.akiracode.app.AkiraApp
import com.akiracode.app.ui.screens.AgentManagerScreen
import com.akiracode.app.ui.screens.ArtifactsScreen
import com.akiracode.app.ui.screens.BrowserQaScreen
import com.akiracode.app.ui.screens.ChatScreen
import com.akiracode.app.ui.screens.EditorScreen
import com.akiracode.app.ui.screens.SettingsScreen
import com.akiracode.app.ui.screens.SkillsScreen
import com.akiracode.app.ui.screens.TerminalScreen
import com.akiracode.app.ui.theme.AkiraBg
import com.akiracode.app.ui.theme.AkiraSurface
import kotlinx.coroutines.launch

enum class AkiraTab(val label: String, val icon: ImageVector) {
    AGENTS("Agents", Icons.Default.AutoAwesome),
    EDITOR("Editor", Icons.Default.Code),
    ARTIFACTS("Artifacts", Icons.Default.Description),
    TERMINAL("Terminal", Icons.Default.Terminal),
    BROWSER("QA Web", Icons.Default.Public)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AkiraRoot(
    app: AkiraApp,
    onRequestAllFilesAccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sessions by app.database.sessionDao().observeAll().collectAsState(initial = emptyList())

    var activeTab by remember { mutableStateOf(AkiraTab.AGENTS) }
    var activeSessionId by remember { mutableStateOf<String?>(null) }
    var showSkillsSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val defaultWorkspace = remember { app.providerStore.getDefaultWorkspace(context) }

    // Ensure at least one starter session exists
    LaunchedEffect(sessions) {
        if (sessions.isEmpty()) {
            val created = app.agentSupervisor.createSession("Main Agent", defaultWorkspace)
            activeSessionId = created.id
        } else if (activeSessionId != null && sessions.none { it.id == activeSessionId }) {
            activeSessionId = sessions.first().id
        }
    }

    val activeSession = sessions.firstOrNull { it.id == activeSessionId }
    val currentWorkspace = activeSession?.workspacePath ?: defaultWorkspace

    Scaffold(
        containerColor = AkiraBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AkiraSurface),
                title = {
                    val subtitle = when {
                        showSettingsSheet -> "Settings"
                        showSkillsSheet -> "Skills"
                        activeTab == AkiraTab.AGENTS && activeSession != null -> activeSession.title
                        else -> activeTab.label
                    }
                    Text(
                        text = "AkiraCode · $subtitle",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    IconButton(onClick = {
                        showSettingsSheet = false
                        showSkillsSheet = !showSkillsSheet
                    }) {
                        Icon(Icons.Default.Extension, contentDescription = "Skills")
                    }
                    IconButton(onClick = {
                        showSkillsSheet = false
                        showSettingsSheet = !showSettingsSheet
                    }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = AkiraSurface) {
                AkiraTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = !showSkillsSheet && !showSettingsSheet && activeTab == tab,
                        onClick = {
                            showSkillsSheet = false
                            showSettingsSheet = false
                            if (tab == AkiraTab.AGENTS && activeTab == AkiraTab.AGENTS) {
                                // Tap Agents again to return to Agent Manager list
                                activeSessionId = null
                            }
                            activeTab = tab
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when {
                showSettingsSheet -> SettingsScreen(
                    app = app,
                    onRequestAllFilesAccess = onRequestAllFilesAccess
                )

                showSkillsSheet -> SkillsScreen(
                    skillManager = app.skillManager,
                    workspacePath = currentWorkspace
                )

                activeTab == AkiraTab.AGENTS -> {
                    if (activeSession != null) {
                        ChatScreen(
                            app = app,
                            session = activeSession,
                            onBackToManager = { activeSessionId = null }
                        )
                    } else {
                        AgentManagerScreen(
                            app = app,
                            sessions = sessions,
                            defaultWorkspace = defaultWorkspace,
                            onOpenSession = { activeSessionId = it },
                            onCreateSession = { title, ws, modelOverride ->
                                scope.launch {
                                    val s = app.agentSupervisor.createSession(title, ws, modelOverride)
                                    activeSessionId = s.id
                                }
                            }
                        )
                    }
                }

                activeTab == AkiraTab.EDITOR -> EditorScreen(
                    workspacePath = currentWorkspace,
                    onSendFileToAgent = { filePath, content ->
                        val targetId = activeSessionId ?: sessions.firstOrNull()?.id
                        if (targetId != null) {
                            app.agentSupervisor.sendUserMessage(
                                sessionId = targetId,
                                text = "Tinjau file berikut: `$filePath`\n\n```\n${content.take(8000)}\n```"
                            )
                            activeSessionId = targetId
                            activeTab = AkiraTab.AGENTS
                        }
                    }
                )

                activeTab == AkiraTab.ARTIFACTS -> ArtifactsScreen(
                    app = app,
                    sessionIdFilter = activeSessionId
                )

                activeTab == AkiraTab.TERMINAL -> TerminalScreen(
                    shellExecutor = app.shellExecutor,
                    bootstrapManager = app.bootstrapManager,
                    workspacePath = currentWorkspace
                )

                activeTab == AkiraTab.BROWSER -> BrowserQaScreen(
                    browserController = app.browserController
                )
            }
        }
    }
}
