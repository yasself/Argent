package com.elf.assistant.ui

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.elf.assistant.auth.AuthRequiredException
import com.elf.assistant.auth.Scopes
import com.elf.assistant.core.model.*
import com.elf.assistant.elf
import com.elf.assistant.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

class ElfViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.elf
    private val repo = c.repository
    val board: StateFlow<Board?> = repo.board.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    /** Réglages réels, y compris en démonstration (dont la matrice est fictive). */
    val settings: StateFlow<Settings?> = c.settingsStore.data.data.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val chat = repo.chat.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val busy = MutableStateFlow(false)
    val thinking = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)

    /** À l'ouverture : synchronisation seulement si les données ont plus de dix minutes. */
    fun onStart() = viewModelScope.launch {
        val b = repo.board.first()
        if (!b.settings.onboarded) return@launch
        if (b.meta.lastSync == null || Duration.between(b.meta.lastSync, Instant.now()).toMinutes() >= 10) sync(SyncReason.APP_START)
    }

    fun sync(reason: SyncReason = SyncReason.MANUAL) = viewModelScope.launch {
        if (busy.value) return@launch
        busy.value = true
        try {
            when (val o = repo.sync(reason)) {
                SyncOutcome.Offline -> message.value = "Hors ligne : les dernières données restent affichées."
                is SyncOutcome.Later -> message.value = "Microsoft limite les requêtes : nouvel essai dans ${o.seconds} s."
                is SyncOutcome.Failed -> message.value = o.message
                SyncOutcome.Done -> if (reason == SyncReason.AI_REQUEST) message.value = when (repo.currentSettings().mode) {
                    AssistantMode.COPILOT -> repo.board.first().meta.aiMessage ?: "Analyse Copilot à jour."
                    else -> "Classement recalculé par le moteur local. Copilot n'est pas activé."
                }
            }
        } finally { busy.value = false }
    }

    fun act(d: Dossier, type: ActionType, delegateTo: String? = null) = viewModelScope.launch { repo.act(d.id, type, delegateTo = delegateTo) }
    fun snoozeHour(d: Dossier) = viewModelScope.launch { repo.snoozeHour(d.id) }
    fun snoozeTomorrow(d: Dossier) = viewModelScope.launch { repo.snoozeTomorrow(d.id) }
    fun seen() = viewModelScope.launch { repo.markSeen() }
    fun clearChat() = viewModelScope.launch { repo.clearChat() }

    fun ask(q: String) = viewModelScope.launch {
        if (q.isBlank() || thinking.value) return@launch
        thinking.value = true
        try { repo.ask(q.trim()) } finally { thinking.value = false }
    }

    fun update(reschedule: Boolean = false, f: (Settings) -> Settings) = viewModelScope.launch {
        repo.updateSettings(f)
        if (reschedule) Scheduler.ensure(getApplication(), repo.rawSettings(), reset = true)
    }

    fun startDemo() = viewModelScope.launch { switch(AssistantMode.DEMO) }

    /** Consentement progressif : lecture des emails, du calendrier et des tâches, puis Copilot séparément. */
    fun connect(activity: Activity, clientId: String, tenant: String) = guarded {
        repo.updateSettings { it.copy(clientId = clientId.trim(), tenantId = tenant.trim()) }
        val a = c.auth.signIn(activity, Scopes.base(repo.rawSettings()))
        repo.updateSettings { it.copy(myName = a.name, myEmail = "") } // l'adresse de messagerie est lue sur /me
        switch(AssistantMode.GRAPH)
    }

    fun enableCopilot(activity: Activity) = guarded { c.auth.signIn(activity, Scopes.COPILOT); switch(AssistantMode.COPILOT); sync(SyncReason.AI_REQUEST) }
    fun useMode(m: AssistantMode) = guarded {
        if (m != AssistantMode.DEMO && c.auth.account() == null) throw AuthRequiredException("Connectez d'abord votre compte Microsoft")
        switch(m)
    }

    fun signOut() = guarded {
        Scheduler.cancelAll(getApplication()); c.auth.signOut(); repo.eraseRealData(); c.notifier.cancelAll()
        Scheduler.ensure(getApplication(), repo.rawSettings(), reset = true); repo.sync(SyncReason.APP_START)
        message.value = "Déconnecté. Les données professionnelles locales ont été effacées."
    }

    private suspend fun switch(m: AssistantMode) {
        repo.updateSettings { it.copy(mode = m, onboarded = true) }
        Scheduler.ensure(getApplication(), repo.rawSettings(), reset = true)
        sync(SyncReason.APP_START).join()
    }

    private fun guarded(f: suspend () -> Unit) = viewModelScope.launch {
        try { f() } catch (e: CancellationException) { throw e } catch (e: Exception) { message.value = e.message ?: "Erreur inattendue" }
    }
}
