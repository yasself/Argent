package com.elf.assistant.core.planning

import com.elf.assistant.core.analysis.TextSignals
import com.elf.assistant.core.model.*
import java.time.Instant

object BoardBuilder {
    fun build(now: Instant, settings: Settings, dossiers: List<Dossier>, meetings: List<Meeting>, changes: List<Change>, meta: SyncMeta): Board {
        val plan = DayPlanner(settings).plan(now, dossiers, meetings)
        val active = dossiers.filter { it.actionable }
        val delegable = active.filter { it.role == ExecutiveRole.DELEGATE }
        val stats = DelegationStats(
            personalDecisions = active.count { it.needsMe },
            delegable = delegable.size,
            toControl = dossiers.count { it.status == DossierStatus.DELEGATED },
            // Hypothèse affichée dans l'interface : 20 min pour traiter soi-même contre 5 min pour confier.
            recoverableMinutes = delegable.size * RECOVERED_PER_TASK,
            strategicMinutes = plan.strategicMinutes,
        )
        val preps = meetings.filter { !it.cancelled && !it.allDay && it.end > now }.sortedBy { it.start }.take(8).map { MeetingPrep(it, related(it, dossiers)) }
        return Board(now, settings, dossiers, meetings, plan, stats, preps, changes.sortedByDescending { it.at }, meta)
    }

    const val RECOVERED_PER_TASK = 15

    private val stop = setOf("reunion", "meeting", "point", "avec", "pour", "comite", "call", "suivi", "projet", "review", "revue", "hebdomadaire", "weekly", "dossier")

    private fun words(s: String) = TextSignals.normalize(s).split(Regex("[^a-z0-9]+")).filter { it.length > 3 && it !in stop }.toSet()

    fun related(m: Meeting, dossiers: List<Dossier>): List<Dossier> {
        val people = (m.attendees + listOfNotNull(m.organizer)).map { it.email.lowercase() }.filter { it.isNotBlank() && it != "" }.toSet()
        val title = words(m.subject)
        return dossiers.filter { it.status.isOpen }.map { d ->
            // Un sujet commun compte davantage qu'un participant commun.
            d to (words(d.subject).count { it in title } * 2 + if (people.size <= 8 && d.participants.any { it in people }) 1 else 0)
        }.filter { it.second > 0 }.sortedWith(compareByDescending<Pair<Dossier, Int>> { it.second }.thenBy { it.first.level.ordinal }).take(4).map { it.first }
    }
}
