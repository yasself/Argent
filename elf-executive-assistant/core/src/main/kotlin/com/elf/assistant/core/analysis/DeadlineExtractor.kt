package com.elf.assistant.core.analysis

import com.elf.assistant.core.model.Deadline
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Extrait les échéances EXPLICITES (FR/EN). Une date sans marqueur d'échéance
 * (« réunion du 15 mars ») est ignorée ; toute échéance conserve son extrait d'origine.
 */
class DeadlineExtractor(private val zone: ZoneId, private val endOfDay: LocalTime = LocalTime.of(18, 0)) {

    fun extract(text: String, reference: Instant): Deadline? {
        val n = TextSignals.normalize(text)
        val ref = reference.atZone(zone)
        return CUE.findAll(n).mapNotNull { cue ->
            val from = cue.range.last + 1
            val window = n.substring(from, minOf(n.length, from + 48))
            val hit = parseDate(window, ref.toLocalDate())
            val time = findTime(window, hit)
            val date = hit?.date ?: when {
                time == null -> return@mapNotNull null
                // « avant midi » reçu l'après-midi vise le lendemain.
                time.first > ref.toLocalTime() -> ref.toLocalDate()
                else -> ref.toLocalDate().plusDays(1)
            }
            val end = from + maxOf(hit?.end ?: 0, time?.second ?: 0)
            Deadline(
                at = date.atTime(time?.first ?: hit?.time ?: endOfDay).atZone(zone).toInstant(),
                timeExplicit = time != null || hit?.time != null,
                evidence = text.substring(cue.range.first, minOf(end, text.length)).replace(Regex("\\s+"), " ").trim(),
            )
        }.minByOrNull { it.at }
    }

    private class Hit(val date: LocalDate, val start: Int, val end: Int, val time: LocalTime? = null)

    private fun findTime(w: String, hit: Hit?): Pair<LocalTime, Int>? {
        val zoneText = if (hit == null) w.take(26) else w
        return TIME.findAll(zoneText).firstNotNullOfOrNull { m ->
            // L'heure doit être accolée à la date (« demain à 14h », « 14h demain ») ou au marqueur.
            val near = if (hit == null) m.range.first <= 14 else m.range.first in (hit.start - 14)..(hit.end + 12)
            val g = m.groupValues
            val t = when {
                g[1].isNotEmpty() -> time(g[1].toInt(), g[2].ifEmpty { "0" }.toInt())
                g[3].isNotEmpty() -> time(g[3].toInt() % 12 + if (g[5] == "pm") 12 else 0, g[4].ifEmpty { "0" }.toInt())
                else -> LocalTime.NOON
            }
            if (near && t != null) t to m.range.last + 1 else null
        }
    }

    private fun time(h: Int, m: Int) = if (h in 0..23 && m in 0..59) LocalTime.of(h, m) else null

    private fun parseDate(w: String, today: LocalDate): Hit? {
        val hits = mutableListOf<Hit>()
        fun add(m: MatchResult?, time: LocalTime? = null, f: (MatchResult) -> LocalDate?) {
            m?.let { r -> runCatching { f(r) }.getOrNull()?.let { hits += Hit(it, r.range.first, r.range.last + 1, time) } }
        }
        add(ISO.find(w)) { LocalDate.of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }
        add(NUMERIC.find(w)) { // Convention jour/mois, y compris pour les emails en anglais.
            val y = it.groupValues[3]
            dated(it.groupValues[1].toInt(), it.groupValues[2].toInt(), if (y.isEmpty()) null else if (y.length == 2) 2000 + y.toInt() else y.toInt(), today)
        }
        add(DAY_MONTH.find(w)) { dated(it.groupValues[1].toInt(), month(it.groupValues[2]), it.groupValues[3].toIntOrNull(), today) }
        add(MONTH_DAY.find(w)) { dated(it.groupValues[2].toInt(), month(it.groupValues[1]), it.groupValues[3].toIntOrNull(), today) }
        add(WEEKDAY.find(w)) { today.with(TemporalAdjusters.nextOrSame(DAYS.getValue(it.groupValues[1]))) }
        add(Regex("\\b(apres-demain|day after tomorrow)\\b").find(w)) { today.plusDays(2) }
        add(Regex("(?<!apres-)(?<!after )\\b(demain|tomorrow)\\b").find(w)) { today.plusDays(1) }
        add(Regex("\\b(aujourd'hui|today|ce jour|fin de journee|end of day|eod|cob|ce soir|tonight)\\b").find(w)) { today }
        add(Regex("\\b(fin de (la )?semaine|end of (the )?week|eow)\\b").find(w)) { today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY)) }
        add(Regex("\\b(fin (du|de) mois|end of (the )?month|eom)\\b").find(w)) { today.with(TemporalAdjusters.lastDayOfMonth()) }
        return hits.minByOrNull { it.start }?.takeIf { it.start <= 28 }
    }

    /** Sans année : la prochaine occurrence, sauf si la date vient juste de passer. */
    private fun dated(day: Int, month: Int, year: Int?, today: LocalDate): LocalDate {
        if (year != null) return LocalDate.of(year, month, day)
        val d = LocalDate.of(today.year, month, day)
        return if (d < today.minusDays(60)) d.plusYears(1) else d
    }

    private fun month(name: String) = MONTHS.entries.first { name.startsWith(it.key) }.value

    private companion object {
        val CUE = Regex(
            "\\b(avant|d'ici( a| au)?|au plus tard|deadline( is)?|echeance|date limite|dernier delai|by|before|due|no later than|jusqu'(au|a)|until|" +
                "expire(s|ra)?|cloture|reponse (souhaitee|attendue)|(attendue?s?|requise?s?|needed|required) (pour|by|for)|pour (?=le \\d|la fin|demain|ce soir|midi|lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche|aujourd)|" +
                "(?=aujourd'hui (avant|a) )|(?=today (by|before) ))",
        )
        val TIME = Regex("(?<![\\d/.-])(\\d{1,2})\\s?(?:h|:)\\s?(\\d{2})?(?!\\d|\\s?(?:am|pm))|(?<!\\d)(\\d{1,2})(?::(\\d{2}))?\\s?(am|pm)\\b|\\b(?:midi|noon)\\b")
        val ISO = Regex("\\b(20\\d{2})-(\\d{2})-(\\d{2})\\b")
        val NUMERIC = Regex("(?<![\\d/])(\\d{1,2})[/.](\\d{1,2})(?:[/.](\\d{4}|\\d{2}))?(?![\\d/%])")
        const val M = "(janv\\w*|jan\\w*|fev\\w*|feb\\w*|mars|march|avr\\w*|apr\\w*|mai|may|juin|june?|juil\\w*|july?|aout|aug\\w*|sept?\\w*|oct\\w*|nov\\w*|dec\\w*)"
        val DAY_MONTH = Regex("\\b(\\d{1,2})(?:er|st|nd|rd|th)?\\s+(?:of\\s+)?$M\\b\\.?(?:\\s+(20\\d{2}))?")
        val MONTH_DAY = Regex("\\b$M\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b(?:,?\\s+(20\\d{2}))?")
        val MONTHS = linkedMapOf(
            "jan" to 1, "fev" to 2, "feb" to 2, "mar" to 3, "avr" to 4, "apr" to 4, "mai" to 5, "may" to 5, "juin" to 6, "jun" to 6,
            "juil" to 7, "jul" to 7, "aou" to 8, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
        )
        val DAYS = mapOf(
            "lundi" to DayOfWeek.MONDAY, "mardi" to DayOfWeek.TUESDAY, "mercredi" to DayOfWeek.WEDNESDAY, "jeudi" to DayOfWeek.THURSDAY,
            "vendredi" to DayOfWeek.FRIDAY, "samedi" to DayOfWeek.SATURDAY, "dimanche" to DayOfWeek.SUNDAY,
            "monday" to DayOfWeek.MONDAY, "tuesday" to DayOfWeek.TUESDAY, "wednesday" to DayOfWeek.WEDNESDAY, "thursday" to DayOfWeek.THURSDAY,
            "friday" to DayOfWeek.FRIDAY, "saturday" to DayOfWeek.SATURDAY, "sunday" to DayOfWeek.SUNDAY,
        )
        val WEEKDAY = Regex("\\b(${DAYS.keys.joinToString("|")})\\b")
    }
}
