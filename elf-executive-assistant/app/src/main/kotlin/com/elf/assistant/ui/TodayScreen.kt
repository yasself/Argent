package com.elf.assistant.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elf.assistant.R
import com.elf.assistant.core.briefing.BriefingWriter
import com.elf.assistant.core.model.*
import com.elf.assistant.core.planning.BoardBuilder
import com.elf.assistant.core.priority.Phrases
import com.elf.assistant.sync.SyncReason
import com.elf.assistant.widget.mailIntent
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(vm: ElfViewModel, b: Board, open: (String) -> Unit, changes: () -> Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    PullToRefreshBox(busy, { vm.sync() }) {
        TodayContent(b, open, changes, { vm.sync(SyncReason.AI_REQUEST) }, { d, t -> vm.act(d, t) }, { vm.snoozeHour(it) }, { vm.snoozeTomorrow(it) })
    }
}

@Composable
fun TodayContent(b: Board, open: (String) -> Unit, changes: () -> Unit, analyze: () -> Unit, act: (Dossier, ActionType) -> Unit, hour: (Dossier) -> Unit, tomorrow: (Dossier) -> Unit) {
    val zone = ZoneId.of(b.settings.zoneId)
    val ty = MaterialTheme.typography
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column {
                Txt(Phrases.longDay(b.now, zone), ty.labelLarge, tones.soft)
                Spacer(Modifier.height(4.dp))
                Txt(BriefingWriter.headline(b), ty.headlineMedium)
                Spacer(Modifier.height(10.dp))
                StatusLine(b)
            }
        }
        val first = b.first
        item {
            if (first == null) Card(hero = true) {
                Txt("Rien ne requiert votre intervention", ty.titleLarge); Spacer(Modifier.height(4.dp))
                Txt(BriefingWriter.recommendation(b), color = tones.soft)
            } else NowCard(b, first, zone, open, act, hour, tomorrow)
        }
        if (b.unseen.any { it.kind != ChangeKind.INFO }) item {
            Card(onClick = changes, pad = 16.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Ico(R.drawable.ic_history, tint = tones.green); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Txt(Phrases.count(b.unseen.size, "évolution") + " depuis votre dernière consultation", ty.titleMedium)
                        Txt(b.unseen.first().text, color = tones.soft, lines = 2)
                    }
                }
            }
        }
        item { DelegationCard(b) }
        if (b.top.size > 1) {
            item { SectionTitle("Ensuite") }
            item { Card(pad = 6.dp) { b.top.drop(1).take(4).forEach { DossierRow(it, b, open) } } }
        }
        item { SectionTitle("Votre journée, proposition") }
        item { Timeline(b, zone, open) }
        if (b.plan.postponed.isNotEmpty()) {
            item { SectionTitle("Ne tiendra pas aujourd'hui") }
            item {
                Card {
                    b.plan.postponed.take(6).forEachIndexed { i, p ->
                        if (i > 0) Spacer(Modifier.height(14.dp))
                        Column(Modifier.fillMaxWidth().clickable { open(p.dossier.id) }) {
                            Txt(p.dossier.title, ty.titleMedium, lines = 2)
                            Txt(p.reason, color = tones.soft); Txt(p.proposal, color = tones.blue)
                        }
                    }
                }
            }
        }
        val preps = b.preps.filter { Phrases.day(it.meeting.start, b.now, zone) == "aujourd'hui" && it.dossiers.isNotEmpty() }
        if (preps.isNotEmpty()) {
            item { SectionTitle("À préparer avant vos réunions") }
            items(preps) { p ->
                Card {
                    Txt("${Phrases.time(p.meeting.start, zone)}  ${p.meeting.subject}", ty.titleMedium)
                    p.dossiers.forEach { d -> Txt("• ${d.title}", color = tones.soft, modifier = Modifier.fillMaxWidth().clickable { open(d.id) }.padding(vertical = 4.dp)) }
                }
            }
        }
        item {
            OutlinedButton(analyze, Modifier.fillMaxWidth().height(52.dp)) {
                Ico(R.drawable.ic_spark, tint = tones.violet, size = 18.dp); Spacer(Modifier.width(8.dp))
                Text(if (b.settings.mode == AssistantMode.COPILOT) "Nouvelle analyse Copilot" else "Recalculer les priorités")
            }
        }
    }
}

@Composable
fun StatusLine(b: Board) {
    val zone = ZoneId.of(b.settings.zoneId)
    val stale = b.meta.isStale(b.now)
    val color = when { b.settings.mode == AssistantMode.DEMO -> tones.violet; b.meta.connection == Connection.OK && !stale -> tones.green; b.meta.connection == Connection.OK -> tones.orange; else -> tones.red }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(8.dp))
            Txt("${b.settings.mode.label} · " + (b.meta.lastSync?.let { "sync ${Phrases.shortTime(it, b.now, zone)}" } ?: "jamais synchronisé"), MaterialTheme.typography.labelLarge, tones.soft)
        }
        val notes = listOfNotNull(
            b.meta.connection.label.takeIf { b.meta.connection !in setOf(Connection.OK, Connection.DEMO) },
            "Données potentiellement obsolètes".takeIf { stale && b.meta.lastSync != null }, b.meta.message,
            if (b.settings.mode == AssistantMode.COPILOT) b.meta.aiMessage ?: "Dernière analyse Copilot : ${b.meta.lastAi?.let { Phrases.shortTime(it, b.now, zone) } ?: "aucune"}" else null,
        )
        notes.distinct().forEach { Txt(it, MaterialTheme.typography.labelMedium, if (it.startsWith("Dernière")) tones.soft else tones.orange, Modifier.padding(top = 3.dp, start = 16.dp)) }
    }
}

@Composable
private fun NowCard(b: Board, d: Dossier, zone: ZoneId, open: (String) -> Unit, act: (Dossier, ActionType) -> Unit, hour: (Dossier) -> Unit, tomorrow: (Dossier) -> Unit) {
    val ctx = LocalContext.current
    Card(hero = true, onClick = { open(d.id) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tag("${d.level.code} ${d.level.label}", tones.level(d.level)); Spacer(Modifier.weight(1f))
            Txt("≈ ${Phrases.duration(d.estimatedMinutes)}", MaterialTheme.typography.labelLarge, tones.soft)
        }
        Spacer(Modifier.height(12.dp))
        Txt("À faire maintenant", MaterialTheme.typography.labelLarge, tones.soft)
        Txt(d.title, MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Txt(d.why, color = tones.soft)
        Spacer(Modifier.height(10.dp))
        Txt(d.recommendation)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Quick(R.drawable.ic_check, "Terminé", tones.green, Modifier.weight(1f)) { act(d, ActionType.DONE) }
            Quick(R.drawable.ic_snooze, "+1 h", tones.text, Modifier.weight(1f)) { hour(d) }
            Quick(R.drawable.ic_tomorrow, "Demain", tones.text, Modifier.weight(1f)) { tomorrow(d) }
            Quick(R.drawable.ic_delegate, "Délégué", tones.violet, Modifier.weight(1f)) { act(d, ActionType.DELEGATED) }
            mailIntent(d.sourceLink)?.let { i -> Quick(R.drawable.ic_mail, "Mail", tones.blue, Modifier.weight(1f)) { runCatching { ctx.startActivity(i) } } }
        }
    }
}

@Composable
fun Quick(icon: Int, label: String, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(tones.text.copy(alpha = .07f)).clickable(onClick = onClick).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ico(icon, tint = tint, size = 20.dp); Spacer(Modifier.height(4.dp)); Txt(label, MaterialTheme.typography.labelSmall, tones.soft, lines = 1)
    }

@Composable
private fun DelegationCard(b: Board) = Card {
    val s = b.stats
    val ty = MaterialTheme.typography
    Txt("Filtre exécutif", ty.titleMedium); Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth()) {
        listOf(Triple(s.personalDecisions, "décisions personnelles", tones.orange), Triple(s.delegable, "tâches délégables", tones.violet), Triple(s.toControl, "dossiers à contrôler", tones.blue)).forEach { (n, l, c) ->
            Column(Modifier.weight(1f).padding(end = 8.dp)) { Txt("$n", ty.headlineMedium, c); Txt(l, ty.labelMedium, tones.soft) }
        }
    }
    Spacer(Modifier.height(14.dp))
    val free = b.plan.freeMinutes.coerceAtLeast(1)
    val share by animateFloatAsState(if (b.plan.freeMinutes == 0) 0f else s.strategicMinutes / free.toFloat(), label = "stratégique")
    LinearProgressIndicator({ share }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = tones.green, trackColor = tones.line, drawStopIndicator = {})
    Spacer(Modifier.height(8.dp))
    Txt("${Phrases.duration(s.strategicMinutes)} disponibles pour le stratégique, ${Phrases.duration(s.recoverableMinutes)} récupérables en déléguant")
    Txt("Estimation : ${BoardBuilder.RECOVERED_PER_TASK} min gagnées par tâche confiée.", ty.labelMedium, tones.soft)
}

@Composable
fun DossierRow(d: Dossier, b: Board, open: (String) -> Unit) {
    val zone = ZoneId.of(b.settings.zoneId)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { open(d.id) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(40.dp).clip(CircleShape).background(tones.level(d.level))); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(d.title, MaterialTheme.typography.titleMedium, lines = 2)
            Txt(if (d.status == DossierStatus.SNOOZED && d.snoozedUntil != null) "Reporté à ${Phrases.shortTime(d.snoozedUntil!!, b.now, zone)}" else d.why, color = tones.soft, lines = 2)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Txt(d.level.code, MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), tones.level(d.level))
            Txt("≈ ${Phrases.duration(d.estimatedMinutes)}", MaterialTheme.typography.labelMedium, tones.soft)
        }
    }
}

@Composable
private fun Timeline(b: Board, zone: ZoneId, open: (String) -> Unit) = Card {
    val blocks = b.plan.blocks.filter { it.end > b.now }
    if (blocks.isEmpty()) Txt(if (b.plan.workdayOver) "La journée de travail est terminée." else "Aucun créneau planifié.", color = tones.soft)
    blocks.forEach { p ->
        val color = when (p.kind) { BlockKind.MEETING -> tones.blue; BlockKind.DELEGATION -> tones.violet; BlockKind.LUNCH -> tones.line; BlockKind.TASK -> tones.orange }
        Row(Modifier.fillMaxWidth().then(p.dossierId?.let { id -> Modifier.clickable { open(id) } } ?: Modifier).height(IntrinsicSize.Min).padding(vertical = 5.dp)) {
            Txt(Phrases.time(p.start, zone), MaterialTheme.typography.labelLarge, tones.soft, Modifier.width(50.dp))
            Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(color)); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Txt(p.title, if (p.kind == BlockKind.MEETING) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, if (p.kind == BlockKind.LUNCH) tones.soft else tones.text, lines = 2)
                Txt("jusqu'à ${Phrases.time(p.end, zone)}" + if (p.afterDeadline) " · après l'échéance" else "", MaterialTheme.typography.labelMedium, if (p.afterDeadline) tones.red else tones.soft)
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Txt("Votre calendrier Outlook n'est jamais modifié.", MaterialTheme.typography.labelMedium, tones.soft)
}
