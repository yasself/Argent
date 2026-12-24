package com.elf.assistant.core.planning

import com.elf.assistant.core.model.*
import com.elf.assistant.core.priority.Phrases
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Construit une proposition de journée. N'écrit jamais dans le calendrier réel. */
class DayPlanner(private val s: Settings) {
    private val zone = ZoneId.of(s.zoneId)

    private class Slot(var start: Instant, val end: Instant) {
        val minutes get() = Duration.between(start, end).toMinutes().toInt().coerceAtLeast(0)
    }

    fun plan(now: Instant, dossiers: List<Dossier>, meetings: List<Meeting>): DayPlan {
        val today = now.atZone(zone).toLocalDate()
        val isWorkDay = today.dayOfWeek.value in s.workDays
        val dayStart = at(today, s.workStart)
        val dayEnd = at(today, s.workEnd)
        val todayMeetings = meetings.filter { !it.cancelled && !it.allDay && it.start.atZone(zone).toLocalDate() <= today && it.end.atZone(zone).toLocalDate() >= today }.sortedBy { it.start }
        val over = !isWorkDay || now >= dayEnd
        val cursor = ceil5(maxOf(now, dayStart))

        val blocks = todayMeetings.map { PlanBlock(it.start, it.end, BlockKind.MEETING, it.subject, link = it.webLink) }.toMutableList()
        val busy = todayMeetings.filter { it.busy }.map { it.start.minus(Duration.ofMinutes(s.meetingBuffer.toLong())) to it.end.plus(Duration.ofMinutes(s.meetingBuffer.toLong())) }.toMutableList()
        lunch(today, todayMeetings)?.let { (a, b) ->
            if (!over && b > cursor) { blocks += PlanBlock(a, b, BlockKind.LUNCH, "Pause déjeuner"); busy += a to b }
        }
        val slots = if (over) mutableListOf() else freeSlots(cursor, dayEnd, busy.sortedBy { it.first })
        val free = slots.sumOf { it.minutes }
        var budget = free * s.maxLoadPercent / 100

        val postponed = mutableListOf<Postponed>()
        val candidates = dossiers.filter { it.actionable && it.level.ordinal <= PriorityLevel.P3.ordinal }.sortedWith(PLAN_ORDER)
        var used = 0
        for (d in candidates) {
            val need = d.estimatedMinutes.coerceAtLeast(5)
            val dueToday = d.deadline != null && d.deadline.at <= at(today, 1439)
            // Les dossiers P0/P1 et les échéances du jour peuvent entamer la marge ; les autres non.
            val must = d.level.ordinal <= PriorityLevel.P1.ordinal || dueToday
            val before = d.deadline?.at?.takeIf { it > now }
            val slot = if (!must && need > budget) null
            else slots.firstOrNull { it.minutes >= need && (before == null || it.start.plusMinutes(need) <= before) }
                ?: slots.firstOrNull { it.minutes >= need }
            if (slot == null) {
                postponed += Postponed(d, reason(over, isWorkDay, dueToday, need, slots), proposal(d, today, dueToday))
                continue
            }
            val end = slot.start.plusMinutes(need)
            blocks += PlanBlock(
                slot.start, end, if (d.role == ExecutiveRole.DELEGATE) BlockKind.DELEGATION else BlockKind.TASK, d.title, d.id, d.sourceLink,
                afterDeadline = d.deadline != null && end > d.deadline.at,
            )
            slot.start = end
            budget -= need
            used += need
        }
        return DayPlan(blocks.sortedBy { it.start }, postponed, free, (free - used).coerceAtLeast(0), over)
    }

    private fun reason(over: Boolean, workDay: Boolean, dueToday: Boolean, need: Int, slots: List<Slot>) = when {
        !workDay -> "Jour non travaillé"
        over -> "Journée de travail terminée"
        slots.none { it.minutes >= need } -> "Aucune plage libre de ${Phrases.duration(need)} aujourd'hui"
        dueToday -> "Journée saturée malgré une échéance du jour"
        else -> "Marge de direction préservée (${s.maxLoadPercent} % du temps libre au maximum)"
    }

    private fun proposal(d: Dossier, today: LocalDate, dueToday: Boolean): String {
        if (dueToday && d.level.ordinal <= PriorityLevel.P1.ordinal) return "Traiter hors plage, déléguer ou renégocier l'échéance"
        val next = nextWorkDay(today)
        return "Reporter au " + Phrases.longDay(at(next, s.workStart), zone).lowercase()
    }

    fun nextWorkDay(from: LocalDate): LocalDate = (1L..7L).map(from::plusDays).firstOrNull { it.dayOfWeek.value in s.workDays } ?: from.plusDays(1)

    /** Déplace la pause si une réunion occupe le créneau prévu (dans une fenêtre de ± 90 min). */
    private fun lunch(today: LocalDate, meetings: List<Meeting>): Pair<Instant, Instant>? {
        if (s.lunchMinutes <= 0) return null
        return listOf(0, 30, -30, 60, -60, 90).map { at(today, (s.lunchStart + it).coerceIn(0, 1439)) }.map { it to it.plusMinutes(s.lunchMinutes) }
            .firstOrNull { (a, b) -> meetings.none { it.busy && it.start < b && it.end > a } }
    }

    private fun freeSlots(from: Instant, to: Instant, busy: List<Pair<Instant, Instant>>): MutableList<Slot> {
        val out = mutableListOf<Slot>()
        var c = from
        for ((a, b) in busy) {
            if (a > c && c < to) out += Slot(ceil5(c), minOf(a, to))
            c = maxOf(c, b)
        }
        if (c < to) out += Slot(ceil5(c), to)
        return out.filter { it.minutes >= 5 }.toMutableList()
    }

    private fun at(d: LocalDate, minute: Int): Instant = d.atStartOfDay().plusMinutes(minute.toLong()).atZone(zone).toInstant()
    private fun Instant.plusMinutes(m: Int): Instant = plus(Duration.ofMinutes(m.toLong()))
    private fun ceil5(i: Instant): Instant = Instant.ofEpochSecond((i.epochSecond + 299) / 300 * 300)

    private companion object {
        /** Une délégation prend 5 min et libère du temps : elle passe avant les dossiers « à planifier ». */
        val PLAN_ORDER = compareBy<Dossier> { when (it.level) { PriorityLevel.P0 -> 0; PriorityLevel.P1 -> 1; PriorityLevel.P3 -> 2; else -> 3 } }.then(Dossier.ORDER)
    }
}
