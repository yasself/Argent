package com.elf.assistant.core.planning

import com.elf.assistant.core.model.*
import com.elf.assistant.core.priority.Phrases
import java.time.Instant
import java.time.ZoneId

/** Explique brièvement ce qui a changé entre deux synchronisations. */
object ChangeDetector {
    fun detect(before: List<Dossier>, after: List<Dossier>, oldMeetings: List<Meeting>, newMeetings: List<Meeting>, now: Instant, zone: ZoneId, first: Boolean): List<Change> {
        if (first) {
            val n = after.count { it.actionable }
            return listOf(Change(now, ChangeKind.INFO, "Première analyse : ${Phrases.count(n, "dossier à traiter", "dossiers à traiter")}"))
        }
        val old = before.associateBy { it.id }
        val out = mutableListOf<Change>()
        for (d in after) {
            val p = old[d.id]
            fun add(k: ChangeKind, t: String) { out += Change(now, k, t, d.id) }
            when {
                p == null -> if (d.actionable && d.level.ordinal <= PriorityLevel.P3.ordinal) add(ChangeKind.NEW, "Nouveau ${d.level.code} — ${d.subject}${why(d)}")
                p.status == DossierStatus.DONE && d.actionable -> add(ChangeKind.REOPENED, "Rouvert — ${d.subject} : nouvel élément reçu")
                p.actionable && d.status == DossierStatus.RESOLVED -> add(ChangeKind.RESOLVED, "Résolu — ${d.subject}")
                p.status == DossierStatus.WAITING && d.actionable -> add(ChangeKind.NEW, "Réponse reçue — ${d.subject}")
                p.status == DossierStatus.SNOOZED && d.actionable -> add(ChangeKind.INFO, "Fin de report — ${d.subject}")
                p.actionable && d.actionable && d.level < p.level -> add(ChangeKind.RAISED, "${p.level.code} → ${d.level.code} — ${d.subject}${why(d)}")
                p.actionable && d.actionable && d.level > p.level -> add(ChangeKind.LOWERED, "${p.level.code} → ${d.level.code} — ${d.subject}")
                d.actionable && d.deadline != null && p.deadline?.at != d.deadline.at -> add(ChangeKind.DEADLINE, "${Phrases.deadline(d.deadline, now, zone)} — ${d.subject}")
            }
        }
        val prior = oldMeetings.associateBy { it.id }
        for (m in newMeetings.filter { it.end > now }) {
            val p = prior[m.id]
            when {
                p == null && !m.cancelled -> out += Change(now, ChangeKind.MEETING, "Nouvelle réunion ${Phrases.shortTime(m.start, now, zone)} — ${m.subject}")
                p != null && !p.cancelled && m.cancelled -> out += Change(now, ChangeKind.MEETING, "Réunion annulée — ${m.subject}")
                p != null && p.start != m.start && !m.cancelled -> out += Change(now, ChangeKind.MEETING, "Réunion déplacée ${Phrases.shortTime(m.start, now, zone)} — ${m.subject}")
            }
        }
        val ids = newMeetings.map { it.id }.toSet()
        oldMeetings.filter { it.id !in ids && it.start > now && !it.cancelled }.forEach { out += Change(now, ChangeKind.MEETING, "Réunion supprimée — ${it.subject}") }
        return out
    }

    private fun why(d: Dossier) = d.reasons.firstOrNull()?.let { " : ${it.replaceFirstChar(Char::lowercase)}" }.orEmpty()
}
