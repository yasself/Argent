package com.elf.assistant.sync

import com.elf.assistant.auth.*
import com.elf.assistant.copilot.AiEngine
import com.elf.assistant.core.assistant.LocalAssistant
import com.elf.assistant.core.copilot.CopilotProtocol
import com.elf.assistant.core.demo.DemoData
import com.elf.assistant.core.model.*
import com.elf.assistant.core.planning.BoardBuilder
import com.elf.assistant.core.planning.ChangeDetector
import com.elf.assistant.core.priority.PriorityEngine
import com.elf.assistant.data.*
import com.elf.assistant.graph.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.*

enum class SyncReason { PERIODIC, MANUAL, APP_START, WIDGET_ADDED, AI_REQUEST, BRIEFING }

sealed interface SyncOutcome {
    data object Done : SyncOutcome
    data object Offline : SyncOutcome
    data class Later(val seconds: Long) : SyncOutcome
    data class Failed(val message: String) : SyncOutcome
}

/** Orchestration : collecte, analyse, persistance, actions locales. Seul point d'écriture des données. */
@OptIn(ExperimentalCoroutinesApi::class)
class AssistantRepository(
    private val settingsStore: SettingsStore,
    private val open: (demo: Boolean) -> Workspace,
    private val graph: GraphApi,
    private val ai: AiEngine,
    private val clock: () -> Instant = Instant::now,
    private val onBoardChanged: suspend () -> Unit = {},
    private val onCritical: suspend (List<Dossier>) -> Unit = {},
) {
    private val mutex = Mutex()
    /** Distinct du verrou de synchronisation : une action de l'utilisateur n'attend jamais le réseau. */
    private val analysis = Mutex()
    /** L'analyse ne s'exécute jamais sur le thread d'affichage. */
    private suspend fun <T> exclusive(f: suspend () -> T): T = withContext(Dispatchers.Default) { mutex.withLock { f() } }

    /** En démonstration, la matrice et l'identité sont fictives ; les vrais réglages ne sont pas modifiés. */
    val settings: Flow<Settings> = settingsStore.data.data.map(::effective)
    private fun effective(s: Settings) = if (s.mode == AssistantMode.DEMO) DemoData.settings(s) else s
    suspend fun currentSettings() = settings.first()
    suspend fun rawSettings() = settingsStore.data.data.first()
    private fun workspace(s: Settings) = open(s.mode == AssistantMode.DEMO)

    private val ticker = flow { while (true) { emit(Unit); delay(60_000) } }

    val board: Flow<Board> = settings.distinctUntilChanged().flatMapLatest { s ->
        val w = workspace(s)
        combine(w.watchDossiers(), w.watchMeetings(), w.watchChanges(), w.watchMeta(), ticker) { d, m, c, meta, _ -> BoardBuilder.build(clock(), s, d, m, c, meta) }
    }.conflate().flowOn(Dispatchers.Default)

    val chat: Flow<List<ChatRow>> = settings.map { it.mode == AssistantMode.DEMO }.distinctUntilChanged().flatMapLatest { open(it).dao.watchChat() }

    // --- Synchronisation -------------------------------------------------------------------------

    suspend fun sync(reason: SyncReason): SyncOutcome = exclusive {
        val s = currentSettings()
        val w = workspace(s)
        if (s.mode == AssistantMode.DEMO) return@exclusive demo(w, s, reason)
        val now = clock()
        val meta = w.meta()
        // Respect du Retry-After, y compris pour une demande manuelle.
        meta.notBefore?.takeIf { it > now }?.let { return@exclusive SyncOutcome.Later(Duration.between(now, it).seconds + 1) }
        val outcome = try {
            val warning = collect(w, s, now)
            w.setMeta(w.meta().copy(lastSync = clock(), lastAttempt = now, connection = Connection.OK, message = warning, notBefore = null))
            SyncOutcome.Done
        } catch (e: CancellationException) { throw e } catch (e: Exception) { failure(w, e, now) }
        // Même hors ligne, les échéances avancent : le classement est toujours recalculé localement.
        // Les réglages sont relus : l'adresse du compte n'est connue qu'après la première collecte.
        analyze(w, currentSettings(), announce = outcome == SyncOutcome.Done)
        if (outcome == SyncOutcome.Done && s.mode == AssistantMode.COPILOT) runAi(w, s, force = reason == SyncReason.AI_REQUEST)
        onBoardChanged()
        outcome
    }

    private suspend fun failure(w: Workspace, e: Exception, now: Instant): SyncOutcome {
        val (connection, outcome) = when (e) {
            is AuthRequiredException -> Connection.AUTH_REQUIRED to SyncOutcome.Failed(e.message.orEmpty())
            is ThrottledException -> Connection.THROTTLED to SyncOutcome.Later(e.retryAfterSeconds)
            is IOException -> Connection.OFFLINE to SyncOutcome.Offline
            else -> Connection.ERROR to SyncOutcome.Failed(if (e is GraphException) e.message.orEmpty() else "Erreur inattendue (${e.javaClass.simpleName})")
        }
        w.setMeta(w.meta().copy(lastAttempt = now, connection = connection, message = e.message.takeIf { e !is IOException }, notBefore = (outcome as? SyncOutcome.Later)?.let { now.plusSeconds(it.seconds) }))
        return outcome
    }

    /** Retourne un avertissement si une source secondaire (tâches, sous-dossiers) est indisponible. */
    private suspend fun collect(w: Workspace, s: Settings, now: Instant): String? {
        val me = s.myEmail.ifBlank { graph.me().also { a -> settingsStore.update { it.copy(myEmail = a.email, myName = a.name) } }.email }
        val zone = ZoneId.of(s.zoneId)
        val since = now.minus(Duration.ofDays(s.windowDays.toLong()))
        var warning: String? = null

        val folders = buildList {
            add("inbox"); add("sentitems")
            if (s.includeSubfolders) try { addAll(graph.inboxChildren()) } catch (e: GraphException) { warning = "Sous-dossiers inaccessibles" }
        }
        for (f in folders) delta(w, f, since, me)
        completeThreads(w, me, now)
        fetchBodies(w)

        val dayStart = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
        w.replaceMeetings(graph.meetings(dayStart, dayStart.plus(Duration.ofDays(15))))
        if (s.includeTodo) try {
            w.replaceTodos(graph.todos(zone, LocalTime.MIN.plusMinutes(s.workEnd.toLong())))
        } catch (e: GraphException) { warning = "Microsoft To Do indisponible (${e.status})" } catch (e: AuthRequiredException) { warning = "Microsoft To Do : autorisation manquante" }
        else w.replaceTodos(emptyList())

        val open = w.dossiers().filter { it.status.isOpen }.map { it.id.removePrefix("mail:") }.toSet()
        w.purge(since, open)
        return warning
    }

    private suspend fun delta(w: Workspace, folder: String, since: Instant, me: String) {
        val key = "delta:$folder"
        val page = try { graph.delta(folder, w.dao.kv(key), since, me, w::mail) } catch (e: ResyncRequiredException) { w.dao.deleteKv(key); graph.delta(folder, null, since, me, w::mail) }
        w.putMails(page.mails)
        for (id in page.removed.filter { w.mail(it)?.folder == folder }) {
            // Classer un message ne signifie pas l'avoir traité : seule une suppression le retire du suivi.
            val parent = if (page.removed.size <= 40) graph.parentFolder(id) else null
            if (parent == null || parent == trash(w)) w.dao.delete(Workspace.MAIL, id) else w.mail(id)?.let { w.putMails(listOf(it.copy(folder = "archive"))) }
        }
        // Le jeton n'avance qu'après écriture : une interruption provoque une relecture, jamais une perte.
        w.dao.setKv(KvRow(key, page.deltaLink))
    }

    private suspend fun trash(w: Workspace): String? = w.dao.kv("folder:trash") ?: graph.folderId("deleteditems")?.also { w.dao.setKv(KvRow("folder:trash", it)) }

    /** Une conversation dont le début précède la fenêtre est complétée une seule fois. */
    private suspend fun completeThreads(w: Workspace, me: String, now: Instant) {
        val reply = Regex("^\\s*(re|tr|fw|fwd|rép)\\s*:", RegexOption.IGNORE_CASE)
        w.mails().groupBy { it.conversationId }.filter { (_, m) -> reply.containsMatchIn(m.minBy { it.at }.subject) && m.maxOf { it.at } > now.minus(Duration.ofDays(7)) }
            .entries.sortedByDescending { (_, m) -> m.maxOf { it.at } }.filter { w.dao.kv("thread:${it.key}") == null }.take(8).forEach { (conv, known) ->
                val ids = known.map { it.id }.toSet()
                w.putMails(graph.conversation(conv, me).filter { it.id !in ids })
                w.dao.setKv(KvRow("thread:$conv", "1"))
            }
    }

    /** Corps chargés uniquement pour les deux derniers messages des conversations récentes, hors envois automatiques. */
    private suspend fun fetchBodies(w: Workspace) {
        val automated = com.elf.assistant.core.analysis.TextSignals.automated
        w.mails().groupBy { it.conversationId }.values.flatMap { it.sortedByDescending { m -> m.at }.take(2) }
            .filter { !it.bodyComplete && !automated.containsMatchIn(it.from.email.lowercase()) }.sortedByDescending { it.at }.take(40)
            .forEach { m ->
                val text = try { graph.body(m.id) } catch (e: GraphException) { if (e.status == 404) return@forEach else throw e }
                w.putMails(listOf(m.copy(body = text.ifBlank { m.body }, bodyComplete = true)))
            }
    }

    // --- Analyse -----------------------------------------------------------------------------------

    private suspend fun analyze(w: Workspace, s: Settings, announce: Boolean): Unit = analysis.withLock {
        val now = clock()
        val before = w.dossiers()
        val after = PriorityEngine(s, now).analyze(w.mails(), w.todos(), w.actions(), w.assessments())
        w.replaceDossiers(after)
        if (!announce) return@withLock
        val first = w.dao.kv("analyzed") == null
        val oldMeetings = w.dao.kv("meetings")?.let { runCatching { AppJson.decodeFromString<List<Meeting>>(it) }.getOrNull() }.orEmpty()
        val meetings = w.meetings()
        // La fenêtre du calendrier avance chaque jour : les réunions qui y entrent par la fin ne sont pas des nouveautés.
        val horizon = oldMeetings.maxOfOrNull { it.start }
        val comparable = meetings.filter { horizon == null || it.start <= horizon || oldMeetings.any { o -> o.id == it.id } }
        w.addChanges(ChangeDetector.detect(before, after, oldMeetings, comparable, now, ZoneId.of(s.zoneId), first))
        w.dao.setKv(KvRow("meetings", AppJson.encodeToString(meetings)))
        w.dao.setKv(KvRow("analyzed", "1"))
        if (s.criticalAlerts) {
            val fresh = after.filter { it.actionable && it.level == PriorityLevel.P0 && w.dao.kv("alert:${it.id}") != it.fingerprint }
            fresh.forEach { w.dao.setKv(KvRow("alert:${it.id}", it.fingerprint)) }
            if (!first && fresh.isNotEmpty()) onCritical(fresh)
        }
    }

    /** Copilot n'est sollicité que pour des dossiers nouveaux ou modifiés, dans les limites fixées par l'utilisateur. */
    private suspend fun runAi(w: Workspace, s: Settings, force: Boolean) {
        val now = clock()
        val today = now.atZone(ZoneId.of(s.zoneId)).toLocalDate().toString()
        var meta = w.meta().let { if (it.aiDay == today) it else it.copy(aiDay = today, aiCallsToday = 0) }
        val hash = s.copilotPrompt.hashCode()
        val stale = CopilotProtocol.stale(w.dossiers(), if (force) emptyList() else w.assessments(), hash)
        if (stale.isEmpty()) return
        val sinceLast = meta.lastAi?.let { Duration.between(it, now).toMinutes() } ?: Long.MAX_VALUE
        val minGap = if (stale.any { it.level == PriorityLevel.P0 }) 15 else s.aiMinIntervalMinutes
        if (!force && (sinceLast < minGap || meta.aiCallsToday >= s.aiMaxPerDay)) return
        try {
            for (batch in stale.chunked(CopilotProtocol.BATCH).take(2)) {
                val request = CopilotProtocol.analysis(batch, s, now)
                meta = meta.copy(aiCallsToday = meta.aiCallsToday + 1); w.setMeta(meta)
                val parsed = CopilotProtocol.parse(ai.ask(ai.open(), request.message, request.context, s.zoneId), request, hash, now)
                if (parsed.isEmpty()) throw GraphException(200, "réponse Copilot inexploitable")
                w.putAssessments(parsed)
            }
            w.setMeta(meta.copy(lastAi = clock(), aiMessage = null))
            analyze(w, s, announce = false)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { w.setMeta(meta.copy(aiMessage = aiError(e))) }
    }

    private fun aiError(e: Exception) = "Copilot indisponible, moteur local utilisé — " + when {
        e is AuthRequiredException -> e.message
        e is ThrottledException -> "limitation Microsoft"
        e is IOException -> "réseau ou délai dépassé"
        e is GraphException && e.status == 403 -> "licence Copilot ou consentement administrateur manquant (403)"
        else -> e.message
    }

    private suspend fun demo(w: Workspace, s: Settings, reason: SyncReason): SyncOutcome {
        val now = clock(); val zone = ZoneId.of(s.zoneId)
        var anchor = w.dao.kv("demo:anchor")?.toLongOrNull()?.let(Instant::ofEpochMilli)
        if (anchor == null || anchor.atZone(zone).toLocalDate() != now.atZone(zone).toLocalDate()) {
            w.wipe(); anchor = now
            w.dao.setKv(KvRow("demo:anchor", now.toEpochMilli().toString()))
        }
        val step = (w.dao.kv("demo:step")?.toIntOrNull() ?: -1).let { if (it < 0) 0 else if (reason == SyncReason.MANUAL) minOf(it + 1, 3) else it }
        w.dao.setKv(KvRow("demo:step", step.toString()))
        w.replaceMails(DemoData.mails(anchor, step, zone)); w.replaceTodos(DemoData.todos(anchor)); w.replaceMeetings(DemoData.meetings(now, zone))
        analyze(w, s, announce = true)
        w.setMeta(SyncMeta(lastSync = now, lastAttempt = now, connection = Connection.DEMO))
        onBoardChanged()
        return SyncOutcome.Done
    }

    // --- Actions locales (jamais transmises à Microsoft 365) ------------------------------------------

    suspend fun act(id: String, type: ActionType, until: Instant? = null, delegateTo: String? = null) = withContext(Dispatchers.Default) {
        val s = currentSettings(); val w = workspace(s)
        val d = w.dossiers().firstOrNull { it.id == id } ?: return@withContext
        w.putAction(UserAction(id, type, clock(), until, d.fingerprint, delegateTo ?: d.delegateTo.takeIf { type == ActionType.DELEGATED }))
        analyze(w, s, announce = false)
        onBoardChanged()
    }

    suspend fun snoozeHour(id: String) = act(id, ActionType.SNOOZE, clock().plusSeconds(3600))
    suspend fun snoozeTomorrow(id: String) {
        val s = currentSettings(); val zone = ZoneId.of(s.zoneId)
        act(id, ActionType.SNOOZE, clock().atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).plusMinutes(s.workStart.toLong()).toInstant())
    }

    suspend fun updateSettings(f: (Settings) -> Settings) {
        val old = rawSettings()
        settingsStore.update(f)
        val new = rawSettings()
        // Une fenêtre élargie impose une relecture complète.
        if (new.windowDays != old.windowDays || new.includeSubfolders != old.includeSubfolders) open(false).dao.deleteKv("delta:")
        withContext(Dispatchers.Default) { val s = currentSettings(); analyze(workspace(s), s, announce = false) }
        onBoardChanged()
    }

    suspend fun markSeen() { settingsStore.update { it.copy(lastSeenAt = clock().toEpochMilli()) } }

    suspend fun ask(question: String) {
        val s = currentSettings(); val w = workspace(s)
        w.dao.addChat(ChatRow(at = clock().toEpochMilli(), fromMe = true, text = question, engine = ""))
        val b = board.first()
        val local = LocalAssistant.answer(question, b)
        var text = local.text; var engine = if (s.mode == AssistantMode.DEMO) Engine.DEMO else Engine.LOCAL
        if (s.mode == AssistantMode.COPILOT) try {
            val (message, context) = CopilotProtocol.question(question, b)
            val conversation = w.dao.kv("copilot:chat") ?: ai.open().also { w.dao.setKv(KvRow("copilot:chat", it)) }
            text = ai.ask(conversation, message, context, s.zoneId); engine = Engine.COPILOT
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            w.dao.deleteKv("copilot:chat")
            text = aiError(e) + ".\n\n" + local.text
        }
        w.dao.addChat(ChatRow(at = clock().toEpochMilli(), fromMe = false, text = text, engine = engine.label, dossierIds = local.dossierIds.joinToString("\n")))
    }

    suspend fun clearChat() { val w = workspace(currentSettings()); w.dao.clearChat(); w.dao.deleteKv("copilot:chat") }

    /** Déconnexion : toutes les données professionnelles locales sont effacées. */
    suspend fun eraseRealData() = exclusive {
        open(false).wipe()
        settingsStore.update { it.copy(mode = AssistantMode.DEMO, myEmail = "", myName = "", directionEmails = emptyList(), collaborators = emptyList(), copilotPrompt = Settings.DEFAULT_PROMPT) }
        onBoardChanged()
    }
}
