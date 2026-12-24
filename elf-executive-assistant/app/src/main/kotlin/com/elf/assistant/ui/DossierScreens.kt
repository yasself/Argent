package com.elf.assistant.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.elf.assistant.R
import com.elf.assistant.core.model.*
import com.elf.assistant.core.priority.Phrases
import com.elf.assistant.widget.mailIntent
import java.time.ZoneId

private enum class Filter(val label: String) { ACTIVE("À traiter"), DECIDE("Mes décisions"), DELEGATE("À déléguer"), WAITING("En attente"), CONFIRM("À confirmer"), CLOSED("Traités"), INFO("Information") }

@Composable
fun Bar(title: String, back: () -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 6.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(back) { Ico(R.drawable.ic_back, "Retour", tones.text) }; Txt(title, MaterialTheme.typography.titleLarge, lines = 1)
}

@Composable
fun DossiersScreen(b: Board, open: (String) -> Unit) {
    var f by rememberSaveable { mutableStateOf(Filter.ACTIVE) }
    fun pick(x: Filter): List<Dossier> = when (x) {
        Filter.ACTIVE -> b.active
        Filter.DECIDE -> b.active.filter { it.needsMe }
        Filter.DELEGATE -> b.toDelegate
        Filter.WAITING -> b.waiting + b.delegated + b.dossiers.filter { it.status == DossierStatus.SNOOZED }
        Filter.CONFIRM -> b.dossiers.filter { it.status == DossierStatus.TO_CONFIRM }
        Filter.CLOSED -> b.dossiers.filter { it.status == DossierStatus.DONE || it.status == DossierStatus.RESOLVED }.sortedByDescending { it.lastActivity }
        Filter.INFO -> b.dossiers.filter { it.status == DossierStatus.INFO }.sortedByDescending { it.lastActivity }
    }
    val items = pick(f)
    Column(Modifier.fillMaxSize()) {
        Txt("Dossiers", MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Filter.entries.forEach { FilterChip(f == it, { f = it }, { Text("${it.label} ${pick(it).size}") }) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (items.isEmpty()) item { Txt("Aucun dossier dans cette catégorie.", color = tones.soft) }
            items(items, key = { it.id }) { Card(pad = 4.dp) { DossierRow(it, b, open) } }
        }
    }
}

@Composable
fun DossierScreen(vm: ElfViewModel, b: Board, id: String, back: () -> Unit) {
    val d = b.dossiers.firstOrNull { it.id == id }
    Column(Modifier.fillMaxSize()) {
        Bar("Dossier", back)
        if (d == null) { Txt("Ce dossier n'est plus suivi.", color = tones.soft, modifier = Modifier.padding(20.dp)); return }
        DossierContent(b, d, { t, who -> vm.act(d, t, who) }, { vm.snoozeHour(d) }, { vm.snoozeTomorrow(d) })
    }
}

@Composable
fun DossierContent(b: Board, d: Dossier, act: (ActionType, String?) -> Unit, hour: () -> Unit, tomorrow: () -> Unit) {
    val zone = ZoneId.of(b.settings.zoneId)
    val ty = MaterialTheme.typography
    val ctx = LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(hero = true) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Tag("${d.level.code} ${d.level.label}", tones.level(d.level)); Tag(d.role.label, tones.blue); Tag(d.status.label, tones.soft) }
            Spacer(Modifier.height(12.dp)); Txt(d.title, ty.titleLarge); Spacer(Modifier.height(8.dp)); Txt(d.recommendation)
        }
        if (d.suspicious) Card { Txt("Contenu suspect", ty.titleMedium, tones.red); Txt("Ce message contient des instructions visant un assistant. Elles ont été ignorées et le message n'est pas transmis à Copilot.", color = tones.soft) }
        d.question?.takeIf { d.status == DossierStatus.TO_CONFIRM }?.let { q ->
            Card {
                Txt(q, ty.titleMedium); Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Button({ act(ActionType.DONE, null) }) { Text("Oui, clôturer") }; OutlinedButton({ act(ActionType.KEEP_OPEN, null) }) { Text("Non, garder ouvert") } }
            }
        }
        if (d.status == DossierStatus.DONE || d.status == DossierStatus.SNOOZED || !d.status.isOpen) {
            OutlinedButton({ act(ActionType.REOPEN, null) }, Modifier.fillMaxWidth().height(50.dp)) { Ico(R.drawable.ic_undo, tint = tones.blue, size = 18.dp); Spacer(Modifier.width(8.dp)); Text("Remettre à traiter") }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Quick(R.drawable.ic_check, "Terminé", tones.green, Modifier.weight(1f)) { act(ActionType.DONE, null) }
            Quick(R.drawable.ic_snooze, "+1 h", tones.text, Modifier.weight(1f), hour)
            Quick(R.drawable.ic_tomorrow, "Demain", tones.text, Modifier.weight(1f), tomorrow)
            if (d.status != DossierStatus.DELEGATED) Quick(R.drawable.ic_delegate, "Délégué", tones.violet, Modifier.weight(1f)) { act(ActionType.DELEGATED, null) }
        }
        Card {
            Txt("Pourquoi ce classement", ty.titleMedium); Spacer(Modifier.height(6.dp))
            d.reasons.forEach { Txt("• $it", color = tones.soft, modifier = Modifier.padding(vertical = 2.dp)) }
            Spacer(Modifier.height(10.dp)); Gauge("Urgence", d.urgency, tones.red); Gauge("Importance", d.importance, tones.blue); Gauge("Confiance", d.confidence, tones.green)
            Txt("Analyse : ${d.engine.label}", ty.labelMedium, tones.soft)
        }
        Card {
            Fact("Interlocuteur", d.person?.let { if (it.name.isBlank()) it.email else "${it.name}\n${it.email}" })
            Fact("Échéance", d.deadline?.let { Phrases.deadline(it, b.now, zone) + "\n« ${it.evidence} »" + if (it.timeExplicit) "" else "\nHeure non précisée : fin de journée supposée" })
            Fact("Durée", "≈ ${Phrases.duration(d.estimatedMinutes)} (estimation)")
            Fact("Département", d.department)
            Fact("Délégation", d.delegateTo ?: if (d.role == ExecutiveRole.DELEGATE) "Aucun responsable confirmé" else null)
            Fact("Dernière activité", Phrases.shortTime(d.lastActivity, b.now, zone))
        }
        if (d.excerpt.isNotBlank()) Card { Txt("Extrait du message", ty.titleMedium); Spacer(Modifier.height(6.dp)); Txt(d.excerpt, color = tones.soft) }
        mailIntent(d.sourceLink)?.let { i -> Button({ runCatching { ctx.startActivity(i) } }, Modifier.fillMaxWidth().height(52.dp)) { Text("Ouvrir dans Outlook") } }
    }
}

@Composable
private fun Gauge(label: String, value: Int, color: androidx.compose.ui.graphics.Color) = Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Txt(label, MaterialTheme.typography.labelLarge, tones.soft, Modifier.width(92.dp))
    LinearProgressIndicator({ value / 100f }, Modifier.weight(1f).height(5.dp), color = color, trackColor = tones.line, drawStopIndicator = {})
    Txt("$value", MaterialTheme.typography.labelLarge, modifier = Modifier.width(38.dp).padding(start = 12.dp))
}

@Composable
private fun Fact(label: String, value: String?) { if (value != null) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Txt(label, color = tones.soft, modifier = Modifier.width(128.dp)); Txt(value, modifier = Modifier.weight(1f)) } }

@Composable
fun ChangesScreen(vm: ElfViewModel, b: Board, open: (String) -> Unit, back: () -> Unit) {
    val since = remember { b.settings.lastSeenAt }
    val zone = ZoneId.of(b.settings.zoneId)
    LaunchedEffect(Unit) { vm.seen() }
    Column(Modifier.fillMaxSize()) {
        Bar("Ce qui a changé", back)
        LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (b.changes.isEmpty()) item { Txt("Aucun changement enregistré.", color = tones.soft) }
            items(b.changes) { ch ->
                val color = when (ch.kind) { ChangeKind.NEW, ChangeKind.DEADLINE -> tones.orange; ChangeKind.RAISED, ChangeKind.REOPENED -> tones.red; ChangeKind.RESOLVED, ChangeKind.LOWERED -> tones.green; ChangeKind.MEETING -> tones.blue; ChangeKind.INFO -> tones.soft }
                Card(pad = 14.dp, onClick = ch.dossierId?.let { { open(it) } }) {
                    Txt(Phrases.shortTime(ch.at, b.now, zone) + if (ch.at.toEpochMilli() > since) " · nouveau" else "", MaterialTheme.typography.labelMedium, color); Txt(ch.text)
                }
            }
        }
    }
}
