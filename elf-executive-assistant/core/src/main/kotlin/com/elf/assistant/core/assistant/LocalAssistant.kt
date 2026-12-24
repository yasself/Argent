package com.elf.assistant.core.assistant

import com.elf.assistant.core.analysis.TextSignals
import com.elf.assistant.core.briefing.BriefingWriter
import com.elf.assistant.core.model.*
import com.elf.assistant.core.priority.Phrases
import java.time.ZoneId

data class Answer(val text: String, val dossierIds: List<String> = emptyList())

/** Répond aux questions courantes à partir du tableau de bord, sans IA ni réseau. */
object LocalAssistant {
    val SUGGESTIONS = listOf(
        "Que dois-je faire maintenant ?", "Organise-moi le reste de ma journée", "Quelles sont mes urgences réelles ?", "Qui attend une réponse de ma part ?",
        "Quels fournisseurs dois-je relancer ?", "Quelles décisions bloquent mes équipes ?", "Qu'est-ce que je peux déléguer ?", "Prépare-moi pour ma prochaine réunion",
        "J'ai 30 minutes disponibles, que dois-je faire ?", "Qu'est-ce qui a changé depuis ce matin ?", "Quels dossiers nécessitent mon arbitrage ?", "Qu'est-ce que j'ai oublié ?", "Fais-moi un bilan de ma journée",
    )

    fun answer(question: String, b: Board): Answer {
        val q = TextSignals.normalize(question)
        val zone = ZoneId.of(b.settings.zoneId)
        fun has(p: String) = Regex(p).containsMatchIn(q)
        fun list(intro: String, items: List<Dossier>, none: String): Answer =
            if (items.isEmpty()) Answer(none) else Answer(intro + "\n" + items.take(6).joinToString("\n") { "• ${it.title}\n   ${it.why} · ≈ ${Phrases.duration(it.estimatedMinutes)}" }, items.take(6).map { it.id })

        val minutes = Regex("(\\d+)\\s*(min|h\\b|heure)").find(q)?.let { it.groupValues[1].toInt() * if (it.groupValues[2].startsWith("min")) 1 else 60 }
        return when {
            minutes != null -> {
                var left: Int = minutes
                val picked = b.top.filter { d -> (d.estimatedMinutes <= left).also { if (it) left -= d.estimatedMinutes } }
                list("En ${Phrases.duration(minutes)}, je vous propose :", picked, "Aucun dossier ne tient dans ce créneau : profitez-en pour un sujet stratégique.")
            }
            has("change|nouveau") -> {
                val sinceMorning = has("matin|aujourd'hui")
                val ch = if (sinceMorning) b.changes.filter { it.at.atZone(zone).toLocalDate() == b.now.atZone(zone).toLocalDate() } else b.unseen
                if (ch.isEmpty()) Answer("Aucun changement significatif.") else Answer(ch.take(8).joinToString("\n") { "• ${Phrases.time(it.at, zone)} — ${it.text}" }, ch.mapNotNull { it.dossierId }.distinct().take(5))
            }
            has("bilan") -> BriefingWriter.write(BriefingKind.EVENING, b).let { Answer(it.headline + "\n" + it.lines.joinToString("\n") { l -> "• $l" }) }
            has("oublie") -> list("À ne pas perdre de vue :", (b.overdue + b.dossiers.filter { it.status == DossierStatus.TO_CONFIRM } + b.reminders + b.active.filter { b.now.epochSecond - it.lastActivity.epochSecond > 4 * 86400 }).distinctBy { it.id }, "Je ne détecte aucun oubli dans les données synchronisées.")
            has("arbitr") -> list("Dossiers nécessitant votre arbitrage ou votre décision :", b.active.filter { it.role == ExecutiveRole.ARBITRATE || it.role == ExecutiveRole.DECIDE }.sortedBy { it.role != ExecutiveRole.ARBITRATE }, "Aucun arbitrage détecté.")
            has("bloqu") -> list("Décisions qui bloquent :", b.active.filter { Criterion.BLOCKING in it.criteria }, "Aucun blocage explicite détecté.")
            has("fournisseur") -> list("Fournisseurs à relancer :", b.supplierReminders, "Aucun fournisseur silencieux depuis plus de deux jours.")
            has("relanc|doit me repondre|doivent me repondre") -> list("En attente de tiers :", b.waiting, "Vous n'attendez aucune réponse identifiée.")
            has("delegu") -> list("Délégable (≈ ${Phrases.duration(b.stats.recoverableMinutes)} récupérables, estimation) :", b.toDelegate, "Aucune tâche délégable identifiée. Complétez la matrice de responsabilités pour affiner.")
            has("attend|repondre|reponse") -> list("Attendent une réponse de votre part :", b.active.filter { it.person != null }, "Personne n'attend de réponse identifiée.")
            has("urgen|critique") -> list("Urgences réelles :", b.top.filter { it.level == PriorityLevel.P0 || it.urgency >= 78 }, "Aucune urgence réelle : ni échéance immédiate ni conséquence grave détectée.")
            has("reunion|meeting") -> meeting(b, zone)
            has("organis|journee|planning|planifi") -> plan(b, zone)
            has("maintenant|priorite|commenc|faire|decision") -> list(BriefingWriter.headline(b), b.top.take(3), "Rien d'urgent : temps disponible pour le stratégique.")
            else -> {
                val words = q.split(Regex("[^a-z0-9]+")).filter { it.length > 3 }
                val hits = b.dossiers.filter { d -> val t = TextSignals.normalize(d.subject + " " + (d.person?.display ?: "") + " " + d.excerpt); words.any { it in t } }
                list("Dossiers correspondants :", hits, "Le moteur local ne sait pas répondre à cette question. Essayez une suggestion, un nom ou un sujet.")
            }
        }
    }

    private fun meeting(b: Board, zone: ZoneId): Answer {
        val p = b.preps.firstOrNull() ?: return Answer("Aucune réunion à venir dans les données synchronisées.")
        val m = p.meeting
        val people = m.attendees.take(6).joinToString { it.display }
        return Answer(buildString {
            append("${m.subject} — ${Phrases.shortTime(m.start, b.now, zone)} à ${Phrases.time(m.end, zone)}")
            m.location?.takeIf { it.isNotBlank() }?.let { append("\nLieu : $it") }
            if (people.isNotEmpty()) append("\nParticipants : $people")
            if (p.dossiers.isEmpty()) append("\nAucun dossier ouvert lié n'a été identifié.")
            else append("\nDossiers liés :\n" + p.dossiers.joinToString("\n") { "• ${it.title}\n   ${it.why}" })
        }, p.dossiers.map { it.id })
    }

    private fun plan(b: Board, zone: ZoneId): Answer {
        val up = b.plan.blocks.filter { it.end > b.now }
        if (up.isEmpty()) return Answer(if (b.plan.workdayOver) "La journée de travail est terminée. ${Phrases.count(b.top.size, "dossier reporté", "dossiers reportés")} au prochain jour ouvré." else "Rien de planifié : temps libre pour le stratégique.")
        val post = b.plan.postponed.take(3)
        return Answer("Proposition (votre calendrier n'est pas modifié) :\n" + up.joinToString("\n") { "${Phrases.time(it.start, zone)}–${Phrases.time(it.end, zone)}  ${it.title}" } +
            if (post.isEmpty()) "" else "\nNe tient pas aujourd'hui :\n" + post.joinToString("\n") { "• ${it.dossier.subject} — ${it.proposal}" }, up.mapNotNull { it.dossierId }.take(5))
    }
}
