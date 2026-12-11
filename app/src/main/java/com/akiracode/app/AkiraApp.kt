package com.akiracode.app

import android.app.Application
import com.akiracode.app.data.AkiraDatabase
import com.akiracode.app.data.ProviderStore
import com.akiracode.app.engine.AgentSupervisor
import com.akiracode.app.engine.OpenAICompatClient
import com.akiracode.app.engine.ToolRegistry
import com.akiracode.app.runtime.BootstrapManager
import com.akiracode.app.runtime.ElevatedExecutor
import com.akiracode.app.runtime.ShellExecutor
import com.akiracode.app.skills.SkillManager
import com.akiracode.app.tools.BrowserController

class AkiraApp : Application() {

    lateinit var database: AkiraDatabase
        private set
    lateinit var providerStore: ProviderStore
        private set
    lateinit var shellExecutor: ShellExecutor
        private set
    lateinit var elevatedExecutor: ElevatedExecutor
        private set
    lateinit var bootstrapManager: BootstrapManager
        private set
    lateinit var browserController: BrowserController
        private set
    lateinit var skillManager: SkillManager
        private set
    lateinit var llmClient: OpenAICompatClient
        private set
    lateinit var toolRegistry: ToolRegistry
        private set
    lateinit var agentSupervisor: AgentSupervisor
        private set

    override fun onCreate() {
        super.onCreate()
        database = AkiraDatabase.build(this)
        providerStore = ProviderStore(this)
        shellExecutor = ShellExecutor(this)
        elevatedExecutor = ElevatedExecutor(this, shellExecutor)
        bootstrapManager = BootstrapManager(this)
        bootstrapManager.repairIfInstalled()
        browserController = BrowserController(this)
        skillManager = SkillManager(this)
        llmClient = OpenAICompatClient()
        toolRegistry = ToolRegistry(
            shellExecutor = shellExecutor,
            elevatedExecutor = elevatedExecutor,
            providerStore = providerStore,
            browserController = browserController,
            artifactDao = database.artifactDao(),
            skillManager = skillManager
        )
        agentSupervisor = AgentSupervisor(
            context = this,
            sessionDao = database.sessionDao(),
            messageDao = database.messageDao(),
            artifactDao = database.artifactDao(),
            artifactCommentDao = database.artifactCommentDao(),
            providerStore = providerStore,
            llmClient = llmClient,
            toolRegistry = toolRegistry,
            skillManager = skillManager
        )
    }
}
