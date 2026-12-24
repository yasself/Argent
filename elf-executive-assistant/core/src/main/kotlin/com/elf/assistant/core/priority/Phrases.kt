package com.elf.assistant.core.priority

import com.elf.assistant.core.model.Deadline
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Formulations françaises courtes, partagées par le moteur, le widget et l'application. */
object Phrases {
    private val hm = DateTimeFormatter.ofPattern("HH:mm", Locale.FRENCH)
    private val dayShort = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
    private val dayLong = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)

    fun time(i: Instant, zone: ZoneId): String = i.atZone(zone).format(hm)
    fun longDay(i: Instant, zone: ZoneId): String = i.atZone(zone).format(dayLong).replaceFirstChar { it.uppercase() }

    fun day(i: Instant, now: Instant, zone: ZoneId): String {
        val d = i.atZone(zone).toLocalDate()
        return when (ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), d)) {
            0L -> "aujourd'hui"; 1L -> "demain"; -1L -> "hier"; else -> d.format(dayShort)
        }
    }

    fun shortTime(i: Instant, now: Instant, zone: ZoneId) = "${day(i, now, zone)} ${time(i, zone)}"

    fun deadline(d: Deadline, now: Instant, zone: ZoneId): String {
        val whenText = if (d.timeExplicit) shortTime(d.at, now, zone) else day(d.at, now, zone)
        return if (d.at < now) "En retard ($whenText)" else "Échéance $whenText"
    }

    fun duration(minutes: Int): String = when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${"%02d".format(minutes % 60)}"
    }

    fun silence(last: Instant, now: Instant): String {
        val days = Duration.between(last, now).toDays()
        return if (days < 1) "Demande envoyée il y a moins d'un jour" else "Sans réponse depuis $days jour${if (days > 1) "s" else ""}"
    }

    fun count(n: Int, singular: String, plural: String = singular + "s") = "$n ${if (n > 1) plural else singular}"
}
