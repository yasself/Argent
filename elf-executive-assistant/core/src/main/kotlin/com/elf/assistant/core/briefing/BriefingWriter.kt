package com.elf.assistant.core.briefing

import com.elf.assistant.core.model.*
import com.elf.assistant.core.priority.Phrases
import java.time.ZoneId

data class Briefing(val title: String, val headline: String, val lines: List<String>)

/** Rédige les briefings à partir du tableau de bord ; aucune information n'est ajoutée. */
object BriefingWriter {
    fun headline(b: Board): String {
        val zone = ZoneId.of(b.settings.zoneId)
        val p0 = b.top.count { it.level == PriorityLevel.P0 }
        val next = b.nextMeeting?.takeIf { it.start > b.now && it.start.atZone(zone).toLocalDate() == b.now.atZone(zone).toLocalDate() }
        val lead = when {
            b.dossiers.isEmpty() && b.meta.lastSync == null -> return "Aucune donnée : lancez une première synchronisation."
            p0 > 0 -> Phrases.count(p0, "urgence réelle", "urgences réelles")
            b.top.isEmpty() -> "Aucune action en attente"
            else -> "Aucune urgence critique"
        }
        val decisions = b.stats.personalDecisions.takeIf { it > 0 }?.let { Phrases.count(it, "décision vous attend", "décisions vous attendent") }
        val meet = next?.let { "réunion à ${Phrases.time(it.start, zone)}" }
        return listOfNotNull(lead, decisions, meet).joinToString(", ") + "."
    }

    fun recommendation(b: Board): String {
        val f = b.first
        return when {
            f == null && b.reminders.isNotEmpty() -> "Profitez-en pour relancer ${b.reminders.first().person?.display ?: "vos contacts"}."
            f == null -> "Temps protégé : consacrez-le à un sujet stratégique."
            b.stats.delegable >= 2 && f.level != PriorityLevel.P0 -> "Commencez par confier ${b.stats.delegable} sujets : environ ${Phrases.duration(b.stats.recoverableMinutes)} récupérables."
            else -> f.recommendation
        }
    }

    fun write(kind: BriefingKind, b: Board): Briefing {
        val zone = ZoneId.of(b.settings.zoneId)
        val today = b.now.atZone(zone).toLocalDate()
        val meetings = b.meetings.filter { !it.cancelled && it.start.atZone(zone).toLocalDate() == today }.sortedBy { it.start }
        val lines = buildList {
            when (kind) {
                BriefingKind.MORNING -> {
                    b.top.take(3).forEachIndexed { i, d -> add("${i + 1}. ${line(d)}") }
                    if (meetings.isNotEmpty()) add("Réunions : " + meetings.joinToString { "${Phrases.time(it.start, zone)} ${it.subject}" })
                    b.preps.filter { it.meeting.start.atZone(zone).toLocalDate() == today && it.dossiers.isNotEmpty() }.forEach { p -> add("À préparer pour « ${p.meeting.subject} » : " + p.dossiers.joinToString { it.subject }) }
                    val quick = b.top.filter { it.estimatedMinutes <= 10 && it.role != ExecutiveRole.DELEGATE }
                    if (quick.isNotEmpty()) add("Actions rapides : " + quick.take(3).joinToString { it.subject })
                    if (b.toDelegate.isNotEmpty()) add("À déléguer : " + b.toDelegate.take(3).joinToString { it.subject })
                    if (b.reminders.isNotEmpty()) add("À relancer : " + b.reminders.take(3).joinToString { it.person?.display ?: it.subject })
                    if (b.overdue.isNotEmpty()) add("En retard : " + b.overdue.take(3).joinToString { it.subject })
                    add("Temps libre estimé : ${Phrases.duration(b.plan.freeMinutes)}, dont ${Phrases.duration(b.stats.strategicMinutes)} pour le stratégique")
                }
                BriefingKind.LATE_MORNING, BriefingKind.MIDDAY, BriefingKind.AFTERNOON -> {
                    b.changes.filter { it.at.atZone(zone).toLocalDate() == today && it.kind != ChangeKind.INFO }.take(3).forEach { add(it.text) }
                    b.top.take(3).forEachIndexed { i, d -> add("${i + 1}. ${line(d)}") }
                    b.plan.postponed.take(2).forEach { add("Difficile aujourd'hui : ${it.dossier.subject} — ${it.proposal}") }
                }
                BriefingKind.EVENING -> {
                    add("${Phrases.count(b.dossiers.count { it.status == DossierStatus.DONE }, "dossier terminé", "dossiers terminés")}, ${Phrases.count(b.delegated.size, "délégué")}, ${b.active.size} à traiter")
                    b.overdue.take(3).forEach { add("En retard : ${it.subject}") }
                    b.top.take(3).forEach { add("Pour demain : ${line(it)}") }
                    b.reminders.take(2).forEach { add("Relance : ${it.person?.display ?: it.subject}") }
                }
                BriefingKind.WEEKLY -> {
                    val week = b.meetings.filter { !it.cancelled && it.start > b.now && it.start < b.now.plusSeconds(7 * 86400L) }
                    add(Phrases.count(week.size, "réunion à venir", "réunions à venir"))
                    b.active.filter { d -> d.deadline?.let { it.at > b.now && it.at < b.now.plusSeconds(7 * 86400L) } == true }.take(4).forEach { add("${Phrases.deadline(it.deadline!!, b.now, zone)} — ${it.subject}") }
                    b.top.take(3).forEach { add(line(it)) }
                    if (b.reminders.isNotEmpty()) add(Phrases.count(b.reminders.size, "relance à prévoir", "relances à prévoir"))
                }
            }
            if (isEmpty()) add("Rien à signaler.")
        }
        return Briefing(kind.title, headline(b), lines.distinct())
    }

    private fun line(d: Dossier) = "${d.title} — ${d.why} (≈ ${Phrases.duration(d.estimatedMinutes)})"
}
