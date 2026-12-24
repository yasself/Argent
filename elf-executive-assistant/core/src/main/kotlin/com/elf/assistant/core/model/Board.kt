package com.elf.assistant.core.model

import kotlinx.serialization.Serializable
import java.time.Instant

enum class BlockKind { MEETING, TASK, DELEGATION, LUNCH }

data class PlanBlock(
    val start: Instant,
    val end: Instant,
    val kind: BlockKind,
    val title: String,
    val dossierId: String? = null,
    val link: String? = null,
    val afterDeadline: Boolean = false,
)

data class Postponed(val dossier: Dossier, val reason: String, val proposal: String)

data class DayPlan(
    val blocks: List<PlanBlock>,
    val postponed: List<Postponed>,
    val freeMinutes: Int,
    val strategicMinutes: Int,
    val workdayOver: Boolean,
)

/** Indicateurs du filtre exécutif de délégation. */
data class DelegationStats(
    val personalDecisions: Int,
    val delegable: Int,
    val toControl: Int,
    val recoverableMinutes: Int,
    val strategicMinutes: Int,
)

data class MeetingPrep(val meeting: Meeting, val dossiers: List<Dossier>)

enum class Connection(val label: String) {
    OK("Connecté"), OFFLINE("Hors ligne"), AUTH_REQUIRED("Reconnexion requise"), THROTTLED("Limité par Microsoft"),
    ERROR("Erreur de synchronisation"), NEVER("Jamais synchronisé"), DEMO("Données fictives"),
}

@Serializable
data class SyncMeta(
    val lastSync: Time? = null,
    val lastAi: Time? = null,
    val lastAttempt: Time? = null,
    val connection: Connection = Connection.NEVER,
    val message: String? = null,
    val aiMessage: String? = null,
    val aiCallsToday: Int = 0,
    val aiDay: String = "",
    val notBefore: Time? = null,
) {
    /** Les données sont signalées comme potentiellement obsolètes au-delà de 45 minutes. */
    fun isStale(now: Instant) = lastSync == null || now.epochSecond - lastSync.epochSecond > 45 * 60
}

/** Tout ce que l'application et le widget affichent, calculé à un instant donné. */
data class Board(
    val now: Instant,
    val settings: Settings,
    val dossiers: List<Dossier>,
    val meetings: List<Meeting>,
    val plan: DayPlan,
    val stats: DelegationStats,
    val preps: List<MeetingPrep>,
    val changes: List<Change>,
    val meta: SyncMeta,
) {
    val active: List<Dossier> = dossiers.filter { it.actionable }.sortedWith(Dossier.ORDER)
    /** Ce qui mérite l'attention maintenant : actions à mener, information exclue. */
    val top: List<Dossier> = active.filter { it.level.ordinal <= PriorityLevel.P3.ordinal }
    val first: Dossier? get() = top.firstOrNull()
    val decisions get() = active.filter { it.role in setOf(ExecutiveRole.DECIDE, ExecutiveRole.ARBITRATE, ExecutiveRole.VALIDATE) }
    val toDelegate get() = active.filter { it.role == ExecutiveRole.DELEGATE }
    val waiting get() = dossiers.filter { it.status == DossierStatus.WAITING }.sortedBy { it.lastActivity }
    val delegated get() = dossiers.filter { it.status == DossierStatus.DELEGATED }
    /** Tiers silencieux depuis au moins deux jours. */
    val reminders get() = waiting.filter { it.urgency >= 40 }
    val supplierReminders get() = reminders.filter { it.isSupplier }
    val nextMeeting: Meeting? get() = meetings.filter { !it.cancelled && !it.allDay && it.end > now }.minByOrNull { it.start }
    val overdue get() = active.filter { d -> d.deadline?.let { it.at < now } == true }
    val unseen: List<Change> get() = changes.filter { it.at.toEpochMilli() > settings.lastSeenAt }
    val aiEngine: Engine get() = when (settings.mode) {
        AssistantMode.DEMO -> Engine.DEMO
        AssistantMode.COPILOT -> Engine.COPILOT
        AssistantMode.GRAPH -> Engine.LOCAL
    }
}
