package com.elf.assistant.ui

import android.Manifest
import android.content.ClipData
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elf.assistant.auth.MsalAuth
import com.elf.assistant.auth.Scopes
import com.elf.assistant.core.model.*
import com.elf.assistant.core.model.Settings
import com.elf.assistant.core.priority.Phrases
import java.time.ZoneId
import kotlin.math.roundToInt

private val SECTIONS = listOf(
    Triple("account", "Compte et moteur", "Connexion Microsoft, mode IA, état"), Triple("prompt", "Mon prompt Copilot", "Guide les analyses automatiques"),
    Triple("matrix", "Matrice de responsabilités", "Collaborateurs, départements, Direction Générale"), Triple("weights", "Critères de priorité", "Pondérations du classement"),
    Triple("day", "Journée et planning", "Horaires, marges, fenêtre d'analyse"), Triple("briefings", "Briefings et alertes", "Horaires et notifications"),
    Triple("look", "Apparence et widget", "Thème, transparence, confidentialité"),
)

@Composable
fun SettingsHome(vm: ElfViewModel, b: Board, go: (String) -> Unit) = Page("Réglages", null) {
    StatusLine(b)
    SECTIONS.forEach { (id, title, sub) -> Card(onClick = { go(id) }, pad = 16.dp) { Txt(title, MaterialTheme.typography.titleMedium); Txt(sub, color = tones.soft) } }
    if (b.settings.mode == AssistantMode.DEMO) Txt("Mode démonstration : tous les noms, sociétés et messages affichés sont fictifs.", color = tones.soft)
}

@Composable
private fun Page(title: String, back: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().imePadding()) {
    if (back != null) Bar(title, back) else Txt(title, MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 14.dp))
    Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
fun SettingsSection(vm: ElfViewModel, b: Board, id: String, back: () -> Unit) {
    val s = vm.settings.collectAsStateWithLifecycle().value ?: return
    Page(SECTIONS.firstOrNull { it.first == id }?.second.orEmpty(), back) {
        when (id) {
            "account" -> Account(vm, s, b); "prompt" -> Prompt(vm, s); "matrix" -> Matrix(vm, s); "weights" -> Weights(vm, s)
            "day" -> DaySettings(vm, s); "briefings" -> Briefings(vm, s); "look" -> Look(vm, s)
        }
    }
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier, lines: Int = 1, error: Boolean = false, on: (String) -> Unit) =
    OutlinedTextField(value, on, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines == 1, minLines = lines, isError = error)

@Composable
private fun Toggle(label: String, sub: String?, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Txt(label); sub?.let { Txt(it, MaterialTheme.typography.labelMedium, tones.soft) } }; Spacer(Modifier.width(12.dp)); Switch(on, set)
}

@Composable
private fun Range(label: String, value: Int, range: IntRange, step: Int, show: (Int) -> String, set: (Int) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val snapped = ((v - range.first) / step).roundToInt() * step + range.first
    Column {
        Row { Txt(label, modifier = Modifier.weight(1f)); Txt(show(snapped), color = tones.blue) }
        Slider(v, { v = it }, valueRange = range.first.toFloat()..range.last.toFloat(), onValueChangeFinished = { set(snapped) })
    }
}

private fun clock(m: Int) = "%02d:%02d".format(m / 60, m % 60)

@Composable
fun ConnectForm(vm: ElfViewModel, s: Settings) {
    val ctx = LocalContext.current; val activity = LocalActivity.current
    var client by rememberSaveable { mutableStateOf(s.clientId) }; var tenant by rememberSaveable { mutableStateOf(s.tenantId) }
    val redirect = remember { MsalAuth.redirectUri(ctx) }
    Card {
        Txt("Connexion Microsoft 365", MaterialTheme.typography.titleMedium)
        Txt("Une inscription d'application Entra ID est nécessaire. Le guide de connexion décrit chaque étape. Aucun mot de passe n'est saisi ni conservé ici.", color = tones.soft)
        Spacer(Modifier.height(10.dp))
        Field("ID d'application (client)", client, error = client.isNotBlank() && !MsalAuth.validClientId(client)) { client = it }
        Field("ID de l'annuaire (tenant)", tenant, error = tenant.isNotBlank() && !MsalAuth.validTenant(tenant)) { tenant = it }
        Spacer(Modifier.height(10.dp))
        Txt("URI de redirection à déclarer", MaterialTheme.typography.labelLarge, tones.soft); Txt(redirect)
        TextButton({ ctx.getSystemService<android.content.ClipboardManager>()?.setPrimaryClip(ClipData.newPlainText("URI", redirect)) }) { Text("Copier l'URI") }
        Txt("Autorisations demandées : ${Scopes.base(s).joinToString()} (lecture seule).", MaterialTheme.typography.labelMedium, tones.soft)
        Spacer(Modifier.height(10.dp))
        Button({ activity?.let { vm.connect(it, client, tenant) } }, Modifier.fillMaxWidth().height(50.dp), enabled = MsalAuth.validClientId(client) && MsalAuth.validTenant(tenant)) { Text("Se connecter avec Microsoft") }
    }
}

@Composable
private fun Account(vm: ElfViewModel, s: Settings, b: Board) {
    val activity = LocalActivity.current; val zone = ZoneId.of(s.zoneId)
    var confirm by remember { mutableStateOf(false) }
    Card {
        Txt("Moteur actif", MaterialTheme.typography.titleMedium)
        AssistantMode.entries.forEach { m ->
            Row(Modifier.fillMaxWidth().clickable { if (m == AssistantMode.COPILOT && s.mode != m) activity?.let(vm::enableCopilot) else vm.useMode(m) }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(s.mode == m, null, Modifier.padding(12.dp)); Column { Txt(m.label); Txt(m.code, MaterialTheme.typography.labelMedium, tones.soft) }
            }
        }
        Txt("Le mode A utilise l'API Copilot Chat, en préversion chez Microsoft. Il exige une licence Microsoft 365 Copilot et l'accord d'un administrateur.", MaterialTheme.typography.labelMedium, tones.soft)
    }
    Card {
        Txt("État", MaterialTheme.typography.titleMedium); Spacer(Modifier.height(6.dp))
        val rows = listOf(
            "Compte" to s.myEmail.ifBlank { "Non connecté" }, "Connexion" to b.meta.connection.label, "Dernière synchronisation réussie" to (b.meta.lastSync?.let { Phrases.shortTime(it, b.now, zone) } ?: "aucune"),
            "Dernière analyse Copilot réussie" to (b.meta.lastAi?.let { Phrases.shortTime(it, b.now, zone) } ?: "aucune"), "Requêtes Copilot aujourd'hui" to "${b.meta.aiCallsToday} / ${s.aiMaxPerDay}",
        )
        rows.forEach { (k, v) -> Row(Modifier.padding(vertical = 3.dp)) { Txt(k, color = tones.soft, modifier = Modifier.weight(1f)); Txt(v) } }
        Range("Intervalle minimal entre analyses Copilot", s.aiMinIntervalMinutes, 15..240, 15, Phrases::duration) { v -> vm.update { it.copy(aiMinIntervalMinutes = v) } }
        Range("Requêtes Copilot automatiques par jour", s.aiMaxPerDay, 2..40, 2, Int::toString) { v -> vm.update { it.copy(aiMaxPerDay = v) } }
    }
    ConnectForm(vm, s)
    OutlinedButton({ confirm = true }, Modifier.fillMaxWidth().height(50.dp)) { Text("Se déconnecter et effacer les données", color = tones.red) }
    if (confirm) AlertDialog({ confirm = false }, { TextButton({ confirm = false; vm.signOut() }) { Text("Effacer") } }, dismissButton = { TextButton({ confirm = false }) { Text("Annuler") } },
        title = { Text("Effacer les données locales ?") }, text = { Text("Emails, dossiers, actions locales, matrice et prompt seront supprimés de ce téléphone. Rien n'est modifié dans Microsoft 365.") })
}

@Composable
private fun Prompt(vm: ElfViewModel, s: Settings) {
    var text by rememberSaveable { mutableStateOf(s.copilotPrompt) }
    Txt("Collez ici votre prompt habituel. Il accompagne chaque demande à Copilot en mode A. Le moteur local ne l'interprète pas : ajustez plutôt les critères de priorité.", color = tones.soft)
    Field("Prompt habituel", text, lines = 8) { text = it }
    Button({ vm.update { it.copy(copilotPrompt = text.trim()) }; vm.message.value = "Prompt enregistré." }, enabled = text.isNotBlank() && text.trim() != s.copilotPrompt) { Text("Enregistrer") }
    TextButton({ text = Settings.DEFAULT_PROMPT }) { Text("Reprendre le texte par défaut") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Matrix(vm: ElfViewModel, s: Settings) {
    if (s.mode == AssistantMode.DEMO) Txt("La démonstration utilise une matrice fictive. Celle-ci s'appliquera à vos données réelles.", color = tones.violet)
    var dg by rememberSaveable { mutableStateOf(s.directionEmails.joinToString("\n")) }
    Card {
        Txt("Direction Générale", MaterialTheme.typography.titleMedium); Field("Adresses, une par ligne", dg, lines = 2) { dg = it }
        TextButton({ vm.update { it.copy(directionEmails = dg.lines().map(String::trim).filter { e -> '@' in e }) }; vm.message.value = "Adresses enregistrées." }) { Text("Enregistrer") }
    }
    s.collaborators.forEach { col ->
        fun edit(f: (Collaborator) -> Collaborator) { vm.update { st -> st.copy(collaborators = st.collaborators.map { if (it.email == col.email && it.departmentId == col.departmentId) f(it) else it }) } }
        Card {
            Txt(col.name, MaterialTheme.typography.titleMedium); Txt("${s.departments.firstOrNull { it.id == col.departmentId }?.name} · ${col.email}", color = tones.soft)
            Txt("Peut assumer à ma place", MaterialTheme.typography.labelLarge, tones.soft, Modifier.padding(top = 10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ExecutiveRole.DELEGATE to "Exécuter", ExecutiveRole.VALIDATE to "Valider", ExecutiveRole.NEGOTIATE to "Négocier", ExecutiveRole.DECIDE to "Décider").forEach { (r, l) ->
                    FilterChip(r in col.canHandle, { edit { it.copy(canHandle = if (r in it.canHandle) it.canHandle - r else it.canHandle + r) } }, { Text(l) })
                }
            }
            Toggle("Responsabilité confirmée", "Sans confirmation, ce nom n'est jamais proposé", col.confirmed) { v -> edit { it.copy(confirmed = v) } }
            TextButton({ vm.update { st -> st.copy(collaborators = st.collaborators.filterNot { it.email == col.email && it.departmentId == col.departmentId }) } }) { Text("Retirer", color = tones.red) }
        }
    }
    var name by rememberSaveable { mutableStateOf("") }; var mail by rememberSaveable { mutableStateOf("") }; var dep by rememberSaveable { mutableStateOf(s.departments.first().id) }
    Card {
        Txt("Ajouter un collaborateur", MaterialTheme.typography.titleMedium); Field("Nom", name) { name = it }; Field("Adresse email", mail) { mail = it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { s.departments.forEach { d -> FilterChip(dep == d.id, { dep = d.id }, { Text(d.name) }) } }
        Button({ vm.update { it.copy(collaborators = it.collaborators.filterNot { c -> c.email == mail.trim() && c.departmentId == dep } + Collaborator(name.trim(), mail.trim(), dep)) }; name = ""; mail = "" }, enabled = name.isNotBlank() && '@' in mail) { Text("Ajouter") }
    }
    Card {
        Txt("Mots-clés des départements", MaterialTheme.typography.titleMedium)
        s.departments.forEach { d ->
            var k by rememberSaveable(d.id) { mutableStateOf(d.keywords.joinToString(", ")) }
            Field(d.name, k, lines = 2) { k = it }
            if (k != d.keywords.joinToString(", ")) TextButton({ vm.update { st -> st.copy(departments = st.departments.map { if (it.id == d.id) it.copy(keywords = k.split(",").map(String::trim).filter(String::isNotEmpty)) else it }) } }) { Text("Enregistrer") }
        }
    }
}

@Composable
private fun Weights(vm: ElfViewModel, s: Settings) {
    Txt("De 0 (ignoré) à 10 (déterminant). Le classement est recalculé immédiatement.", color = tones.soft)
    Card { Criterion.entries.forEach { c -> Range(c.label, s.weight(c), 0..10, 1, Int::toString) { v -> vm.update { it.copy(weights = it.weights + (c to v)) } } } }
    TextButton({ vm.update { it.copy(weights = Criterion.entries.associateWith { c -> c.default }) } }) { Text("Rétablir les valeurs par défaut") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DaySettings(vm: ElfViewModel, s: Settings) {
    Card {
        Range("Début de journée", s.workStart, 360..720, 15, ::clock) { v -> vm.update { it.copy(workStart = v) } }
        Range("Fin de journée", s.workEnd, 900..1320, 15, ::clock) { v -> vm.update { it.copy(workEnd = v) } }
        Range("Déjeuner", s.lunchStart, 690..870, 15, ::clock) { v -> vm.update { it.copy(lunchStart = v) } }
        Range("Durée du déjeuner", s.lunchMinutes, 0..120, 15, Phrases::duration) { v -> vm.update { it.copy(lunchMinutes = v) } }
        Range("Marge autour des réunions", s.meetingBuffer, 0..30, 5, Phrases::duration) { v -> vm.update { it.copy(meetingBuffer = v) } }
        Range("Temps libre occupé au maximum", s.maxLoadPercent, 30..100, 5, { "$it %" }) { v -> vm.update { it.copy(maxLoadPercent = v) } }
        Txt("Jours travaillés")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim").forEachIndexed { i, l -> FilterChip(i + 1 in s.workDays, { vm.update(true) { it.copy(workDays = if (i + 1 in it.workDays) it.workDays - (i + 1) else it.workDays + (i + 1)) } }, { Text(l) }) } }
    }
    Card {
        Range("Fenêtre d'analyse", s.windowDays, 7..60, 1, { "$it jours" }) { v -> vm.update { it.copy(windowDays = v) } }
        Txt("Les dossiers ouverts plus anciens restent suivis.", MaterialTheme.typography.labelMedium, tones.soft)
        Toggle("Analyser les sous-dossiers de la boîte de réception", null, s.includeSubfolders) { v -> vm.update { it.copy(includeSubfolders = v) } }
        Toggle("Inclure Microsoft To Do", null, s.includeTodo) { v -> vm.update { it.copy(includeTodo = v) } }
        Txt("Fuseau horaire : ${s.zoneId}", color = tones.soft)
    }
}

@Composable
private fun Briefings(vm: ElfViewModel, s: Settings) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (!granted) Card(hero = true) {
        Txt("Les notifications sont désactivées", MaterialTheme.typography.titleMedium); Spacer(Modifier.height(8.dp))
        Button({ if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Autoriser") }
    }
    Card { Toggle("Alertes critiques", "Uniquement pour un nouveau dossier P0", s.criticalAlerts) { v -> vm.update { it.copy(criticalAlerts = v) } } }
    s.briefings.forEach { slot ->
        fun edit(f: (BriefingSlot) -> BriefingSlot) { vm.update(true) { st -> st.copy(briefings = st.briefings.map { if (it.kind == slot.kind) f(it) else it }) } }
        Card { Toggle(slot.kind.label, null, slot.enabled) { v -> edit { it.copy(enabled = v) } }; if (slot.enabled) Range("Heure", slot.minuteOfDay, 300..1380, 15, ::clock) { v -> edit { it.copy(minuteOfDay = v) } } }
    }
    Txt("Android peut décaler ces horaires pour économiser la batterie.", MaterialTheme.typography.labelMedium, tones.soft)
}

@Composable
private fun Look(vm: ElfViewModel, s: Settings) {
    Card {
        Txt("Thème", MaterialTheme.typography.titleMedium)
        ThemeChoice.entries.forEach { t -> Row(Modifier.fillMaxWidth().clickable { vm.update { it.copy(theme = t) } }, verticalAlignment = Alignment.CenterVertically) { RadioButton(s.theme == t, null, Modifier.padding(12.dp)); Txt(t.label) } }
    }
    Card {
        Range("Opacité du widget", s.widgetOpacity, 30..100, 5, { "$it %" }) { v -> vm.update { it.copy(widgetOpacity = v) } }
        Toggle("Masquer les informations confidentielles", "Objets, noms et réunions disparaissent du widget", s.widgetPrivacy) { v -> vm.update { it.copy(widgetPrivacy = v) } }
    }
}

@Composable
fun Onboarding(vm: ElfViewModel) {
    val s = vm.settings.collectAsStateWithLifecycle().value ?: return
    val msg by vm.message.collectAsStateWithLifecycle()
    var form by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(tones.bg).systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(48.dp))
        Txt("ELF", MaterialTheme.typography.titleLarge, tones.blue)
        Txt("Savoir quoi faire maintenant, et pourquoi.", MaterialTheme.typography.headlineMedium)
        Txt("ELF lit vos emails, votre calendrier et vos tâches, puis ne garde que ce qui mérite votre intervention. Lecture seule : rien n'est envoyé ni modifié dans Microsoft 365.", color = tones.soft)
        msg?.let { Txt(it, color = tones.orange) }
        if (form) ConnectForm(vm, s) else Button({ form = true }, Modifier.fillMaxWidth().height(54.dp)) { Text("Connecter Microsoft 365") }
        OutlinedButton({ vm.startDemo() }, Modifier.fillMaxWidth().height(54.dp)) { Text("Découvrir avec des données fictives") }
    }
}
