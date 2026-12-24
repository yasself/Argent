package com.elf.assistant

import android.app.Application
import android.content.Context
import com.elf.assistant.auth.MsalAuth
import com.elf.assistant.copilot.CopilotChat
import com.elf.assistant.data.*
import com.elf.assistant.graph.GraphApi
import com.elf.assistant.graph.GraphHttp
import com.elf.assistant.notify.Notifier
import com.elf.assistant.sync.*
import com.elf.assistant.widget.refreshWidgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Injection de dépendances explicite : un seul conteneur, remplaçable dans les tests. */
class AppContainer(
    val context: Context,
    vault: Vault = KeystoreVault(),
    databases: ((String) -> ElfDatabase)? = null,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val key = DatabaseKey(context, vault)
    private val open = databases ?: { name -> Databases.encrypted(context, name, key) }
    private val real by lazy { Workspace(open(Databases.REAL)) }
    private val demo by lazy { Workspace(open(Databases.DEMO)) }

    val settingsStore = SettingsStore(context, vault, scope)
    val auth = MsalAuth(context) { settingsStore.data.data.first() }
    private val http = GraphHttp(auth)
    val notifier = Notifier(context)
    val repository = AssistantRepository(
        settingsStore, { if (it) demo else real }, GraphApi(http), CopilotChat(http),
        onBoardChanged = { refreshWidgets(context) }, onCritical = notifier::critical,
    )
}

open class ElfApp : Application() {
    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        if (!::container.isInitialized) container = AppContainer(this)
        container.notifier.createChannels()
        container.scope.launch { Scheduler.ensure(this@ElfApp, container.settingsStore.data.data.first()) }
    }
}

val Context.elf: AppContainer get() = (applicationContext as ElfApp).container
