package com.elf.assistant.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.color.ColorProvider
import androidx.glance.layout.*
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.elf.assistant.R
import com.elf.assistant.core.briefing.BriefingWriter
import com.elf.assistant.core.model.*
import com.elf.assistant.core.priority.Phrases
import com.elf.assistant.ui.MainActivity
import java.time.ZoneId

class WidgetColors(private val theme: ThemeChoice, opacity: Int) {
    private fun c(light: Long, dark: Long, alpha: Float = 1f): ColorProvider = when (theme) {
        ThemeChoice.DARK -> ColorProvider(Color(dark).copy(alpha = alpha)); ThemeChoice.LIGHT -> ColorProvider(Color(light).copy(alpha = alpha))
        ThemeChoice.SYSTEM -> ColorProvider(day = Color(light).copy(alpha = alpha), night = Color(dark).copy(alpha = alpha))
    }
    private val a = opacity.coerceIn(30, 100) / 100f
    val background = c(0xFFF7F8FC, 0xFF07080C, a)
    val card = c(0xFFFFFFFF, 0xFF141823, a)
    val hero = c(0xFFE9EEFF, 0xFF182040, a)
    val text = c(0xFF10131B, 0xFFF3F5FB)
    val soft = c(0xFF596275, 0xFF9DA7BC)
    val blue = c(0xFF2F5BEA, 0xFF6E95FF)
    val violet = c(0xFF6B45E0, 0xFFA88BFF)
    val red = c(0xFFC93545, 0xFFFF7A80)
    val orange = c(0xFFB25E00, 0xFFFFB65C)
    val green = c(0xFF13805A, 0xFF55D6A2)
    fun level(l: PriorityLevel) = when (l) {
        PriorityLevel.P0 -> red; PriorityLevel.P1 -> orange; PriorityLevel.P2 -> blue; PriorityLevel.P3 -> violet; else -> soft
    }
}

/** Une section n'est affichée que si sa hauteur estimée tient dans l'espace restant : jamais de texte coupé. */
private class Section(val height: Dp, val content: @Composable () -> Unit)

@Composable
fun WidgetContent(b: Board) {
    val size = LocalSize.current
    val c = WidgetColors(b.settings.theme, b.settings.widgetOpacity)
    val zone = ZoneId.of(b.settings.zoneId)
        val compact = size.height < 235.dp
    val pad = if (compact) 12.dp else 16.dp
    // L'échelle de police du système agrandit les textes : l'estimation en tient compte.
    val scale = LocalContext.current.resources.configuration.fontScale.coerceIn(1f, 1.6f)
    val v = View(b, c, zone, b.settings.widgetPrivacy, size.width >= 300.dp, scale)
    var left = size.height - pad * 2 - 30.dp * scale

    val sections = mutableListOf<Section>()
    fun add(s: Section?): Boolean {
        s ?: return false
        val h = s.height * scale
        if (h > left) return false
        left -= h; sections += s
        return true
    }

    val first = b.first
    if (compact) {
        add(if (first == null) v.empty() else v.hero(first, actions = false, compact = true))
        val meeting = v.meetingLine(19.dp)
        val reserve = if (meeting != null && left > 19.dp * scale) 19.dp * scale else 0.dp
        left -= reserve
        b.top.drop(1).take(2).forEach { add(v.line(it)) }
        left += reserve
        add(meeting)
    } else {
        if (size.height >= 340.dp) add(v.headline())
        add(if (first == null) v.empty() else v.hero(first, actions = true, compact = false))
        val executive = size.height >= 430.dp
        // Emplacements réservés pour que les priorités n'évincent pas la réunion et les compteurs.
        add(v.priorities(b.top.drop(1).take(2)))
        add(v.meetingCard())
        add(v.counters())
        if (executive) { add(v.changes()); add(v.planning(4) ?: v.planning(2)); add(v.decisions()) }
        add(v.recommendation())
        if (executive) add(v.followUps())
    }

    // Marge de sécurité : Glance refuse plus de dix enfants directs par conteneur.
    Column(GlanceModifier.fillMaxSize().appWidgetBackground().background(c.background).cornerRadius(26.dp).padding(pad)) {
        v.Header()
        Column(GlanceModifier.fillMaxWidth().defaultWeight()) { sections.take(10).forEach { it.content() } }
    }
}

private class View(val b: Board, val c: WidgetColors, val zone: ZoneId, val hide: Boolean, val wide: Boolean, val scale: Float) {

    private fun title(d: Dossier) = if (hide) "${d.role.label} · ${d.department ?: "dossier confidentiel"}" else d.title
    private fun why(d: Dossier) = if (hide) d.deadline?.let { Phrases.deadline(it, b.now, zone) } ?: d.level.label else d.reasons.filterNot { it.startsWith("Échéance ") || it.startsWith("En retard") }.take(2).joinToString(" · ").ifEmpty { d.level.hint }
    private fun due(d: Dossier) = d.deadline?.let { if (it.at < b.now) "en retard" else if (it.timeExplicit) moment(it.at) else Phrases.day(it.at, b.now, zone) }
    private fun moment(i: java.time.Instant) = if (Phrases.day(i, b.now, zone) == "aujourd'hui") Phrases.time(i, zone) else Phrases.shortTime(i, b.now, zone)
    private fun facts(d: Dossier) = listOfNotNull(due(d), "≈ ${Phrases.duration(d.estimatedMinutes)}").joinToString(" · ")

    @Composable
    private fun T(s: String, color: ColorProvider = c.text, size: TextUnit = 13.sp, bold: Boolean = false, lines: Int = 1, modifier: GlanceModifier = GlanceModifier) =
        Text(s, modifier, TextStyle(color = color, fontSize = size, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal), maxLines = lines)

    @Composable
    private fun IconButton(@DrawableRes icon: Int, label: String, action: Action, tint: ColorProvider = c.soft, box: Dp = 34.dp) =
        Box(GlanceModifier.size(box).cornerRadius(12.dp).clickable(action).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Image(ImageProvider(icon), null, GlanceModifier.size(18.dp), colorFilter = ColorFilter.tint(tint))
        }

    private fun open(ctx: Context, route: String): Action = actionStartActivity(
        Intent(ctx, MainActivity::class.java).putExtra(MainActivity.ROUTE, route).setData(Uri.parse("elf://open/$route")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
    private fun detail(ctx: Context, d: Dossier) = open(ctx, "dossier/" + Uri.encode(d.id))
    private fun op(d: Dossier, o: Op) = actionRunCallback<DossierAction>(actionParametersOf(Params.ID to d.id, Params.OP to o.name))

    @Composable
    fun Header() {
        val ctx = LocalContext.current
        val stale = b.meta.isStale(b.now)
        val (dot, status) = when {
            b.settings.mode == AssistantMode.DEMO -> c.violet to "Démo"
            b.meta.connection == Connection.OK && !stale -> c.green to if (b.settings.mode == AssistantMode.COPILOT && b.meta.aiMessage == null && b.meta.lastAi != null) "Copilot" else "Local"
            b.meta.connection == Connection.OK -> c.orange to "Ancien"
            else -> c.red to b.meta.connection.label
        }
        Row(GlanceModifier.fillMaxWidth().height(30.dp * scale), verticalAlignment = Alignment.CenterVertically) {
            Row(GlanceModifier.defaultWeight().fillMaxHeight().clickable(open(ctx, "today")), verticalAlignment = Alignment.CenterVertically) {
                T("ELF", c.blue, 14.sp, bold = true)
                Spacer(GlanceModifier.width(8.dp))
                Box(GlanceModifier.size(6.dp).background(dot).cornerRadius(3.dp)) {}
                Spacer(GlanceModifier.width(5.dp))
                T(status + (b.meta.lastSync?.let { " · sync " + moment(it) } ?: ""), c.soft, 11.sp)
            }
            if (wide) IconButton(R.drawable.ic_spark, "Demander une nouvelle analyse", actionRunCallback<AiAction>(), c.violet, 30.dp)
            IconButton(if (hide) R.drawable.ic_eye_off else R.drawable.ic_eye, if (hide) "Afficher les informations" else "Masquer les informations confidentielles", actionRunCallback<PrivacyAction>(), box = 30.dp)
            IconButton(R.drawable.ic_refresh, "Actualiser", actionRunCallback<RefreshAction>(), c.blue, 30.dp)
        }
    }

    fun headline() = Section(20.dp) {
        val p0 = b.top.count { it.level == PriorityLevel.P0 }
        val lead = if (p0 > 0) Phrases.count(p0, "urgence réelle", "urgences réelles") else "Aucune urgence critique"
        T(listOf(lead, Phrases.count(b.stats.personalDecisions, "décision")).joinToString(", ") + ", ${Phrases.duration(b.stats.strategicMinutes)} de temps libre", c.text, 13.sp, modifier = GlanceModifier.fillMaxWidth())
    }

    fun empty() = Section(62.dp) {
        Column(GlanceModifier.fillMaxWidth().background(c.hero).cornerRadius(18.dp).padding(12.dp)) {
            T(if (b.meta.lastSync == null) "Première synchronisation à lancer" else "Rien ne requiert votre intervention", bold = true, size = 15.sp)
            T(if (b.meta.lastSync == null) "Touchez Actualiser, ou ouvrez l'application." else "Temps disponible pour vos sujets stratégiques.", c.soft, 12.sp)
        }
    }

    fun hero(d: Dossier, actions: Boolean, compact: Boolean): Section = Section(if (actions) 130.dp else 62.dp) {
        val ctx = LocalContext.current
        Column(GlanceModifier.fillMaxWidth().background(c.hero).cornerRadius(18.dp).padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 8.dp)) {
            Column(GlanceModifier.fillMaxWidth().clickable(detail(ctx, d))) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T("${d.level.code} ${d.level.label.uppercase()}", c.level(d.level), 11.sp, bold = true)
                    Spacer(GlanceModifier.defaultWeight())
                    T(facts(d), c.soft, 11.sp)
                }
                T(title(d), size = if (compact) 14.sp else 16.sp, bold = true, lines = if (compact) 1 else 2)
                T(why(d), c.soft, 12.sp)
            }
            if (actions) {
                Spacer(GlanceModifier.height(4.dp))
                Row(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val each = GlanceModifier.defaultWeight()
                    Box(each, Alignment.Center) { IconButton(R.drawable.ic_check, "Marquer comme terminé", op(d, Op.DONE), c.green) }
                    Box(each, Alignment.Center) { IconButton(R.drawable.ic_snooze, "Reporter d'une heure", op(d, Op.HOUR), c.text) }
                    Box(each, Alignment.Center) { IconButton(R.drawable.ic_tomorrow, "Reporter à demain", op(d, Op.TOMORROW), c.text) }
                    Box(each, Alignment.Center) { IconButton(R.drawable.ic_delegate, "Marquer comme délégué", op(d, Op.DELEGATED), c.violet) }
                    mailIntent(d.sourceLink)?.let { Box(each, Alignment.Center) { IconButton(R.drawable.ic_mail, "Ouvrir le mail dans Outlook", actionStartActivity(it), c.blue) } }
                }
            }
        }
    }

    fun line(d: Dossier) = Section(19.dp) {
        Row(GlanceModifier.fillMaxWidth().height(19.dp * scale).padding(horizontal = 4.dp).clickable(detail(LocalContext.current, d)), verticalAlignment = Alignment.CenterVertically) {
            T(d.level.code, c.level(d.level), 11.sp, bold = true, modifier = GlanceModifier.width(24.dp * scale))
            T(title(d), size = 12.sp, modifier = GlanceModifier.defaultWeight())
            due(d)?.let { T(it, c.soft, 11.sp, modifier = GlanceModifier.padding(start = 6.dp)) }
        }
    }

    fun priorities(items: List<Dossier>): Section? = if (items.isEmpty()) null else Section(38.dp * items.size + 4.dp) {
        val ctx = LocalContext.current
        Column(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
            items.forEach { d ->
                Row(GlanceModifier.fillMaxWidth().height(38.dp * scale).clickable(detail(ctx, d)), verticalAlignment = Alignment.CenterVertically) {
                    Box(GlanceModifier.width(3.dp).height(30.dp).background(c.level(d.level)).cornerRadius(2.dp)) {}
                    Column(GlanceModifier.defaultWeight().padding(start = 10.dp)) {
                        T(title(d), bold = true, size = 13.sp)
                        T("${d.level.code} · ${facts(d)} · ${why(d)}", c.soft, 11.sp)
                    }
                    IconButton(R.drawable.ic_check, "Terminé : ${title(d)}", op(d, Op.DONE), c.soft)
                }
            }
        }
    }

    private fun meetingText(m: Meeting): String {
        val title = if (hide) "Réunion" else m.subject
        return if (m.start <= b.now) "En cours jusqu'à ${Phrases.time(m.end, zone)} · $title" else {
            val mins = ((m.start.epochSecond - b.now.epochSecond) / 60).toInt()
            val whenText = if (mins <= 90) "dans ${Phrases.duration(maxOf(mins, 1))}" else moment(m.start)
            "$whenText · $title"
        }
    }

    fun meetingLine(h: Dp): Section? = b.nextMeeting?.let { m ->
        Section(h) {
            Row(GlanceModifier.fillMaxWidth().height(h * scale).padding(horizontal = 4.dp).clickable(open(LocalContext.current, "today")), verticalAlignment = Alignment.CenterVertically) {
                Image(ImageProvider(R.drawable.ic_today), "Prochaine réunion", GlanceModifier.size(14.dp), colorFilter = ColorFilter.tint(c.blue))
                T(meetingText(m), c.blue, 12.sp, modifier = GlanceModifier.padding(start = 10.dp))
            }
        }
    }

    fun meetingCard(): Section? = meetingLine(24.dp)

    fun counters() = Section(50.dp) {
        val ctx = LocalContext.current
        Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
            val cells = listOf(
                Triple(b.stats.personalDecisions, "décisions", c.orange), Triple(b.toDelegate.size, "à déléguer", c.violet),
                Triple(b.reminders.size, "relances", c.blue), Triple(b.unseen.size, "nouveautés", c.green),
            )
            cells.forEachIndexed { i, (n, label, color) ->
                if (i > 0) Spacer(GlanceModifier.width(6.dp))
                Column(
                    GlanceModifier.defaultWeight().height(45.dp * scale).background(c.card).cornerRadius(14.dp).clickable(open(ctx, if (i == 3) "changes" else "dossiers")).semantics { contentDescription = "$n $label" },
                    verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally,
                ) { T("$n", color, 16.sp, bold = true); T(label, c.soft, 10.sp) }
            }
        }
    }

    @Composable private fun Caption(s: String) = T(s, c.soft, 11.sp, bold = true, modifier = GlanceModifier.padding(top = 8.dp, bottom = 2.dp))

    fun changes(): Section? {
        val items = b.unseen.filter { it.kind != ChangeKind.INFO }.take(2)
        if (items.isEmpty()) return null
        return Section(24.dp + 18.dp * items.size) {
            Column(GlanceModifier.fillMaxWidth().clickable(open(LocalContext.current, "changes"))) {
                Caption("Ce qui a changé")
                if (hide) T("${b.unseen.size} évolution(s)", size = 12.sp) else items.forEach { T("${Phrases.time(it.at, zone)}  ${it.text}", size = 12.sp) }
            }
        }
    }

    fun planning(max: Int): Section? {
        val blocks = b.plan.blocks.filter { it.end > b.now }.take(max)
        if (blocks.isEmpty()) return null
        return Section(24.dp + 20.dp * blocks.size) {
            Column(GlanceModifier.fillMaxWidth().clickable(open(LocalContext.current, "today"))) {
                Caption("Proposition de planning")
                blocks.forEach { p ->
                    Row(GlanceModifier.fillMaxWidth().height(20.dp * scale), verticalAlignment = Alignment.CenterVertically) {
                        T(Phrases.time(p.start, zone), if (p.kind == BlockKind.MEETING) c.blue else c.soft, 12.sp, bold = p.kind == BlockKind.MEETING, modifier = GlanceModifier.width(46.dp * scale))
                        T(if (!hide || p.kind == BlockKind.LUNCH) p.title else if (p.kind == BlockKind.MEETING) "Réunion" else "Dossier", if (p.afterDeadline) c.red else c.text, 12.sp)
                    }
                }
            }
        }
    }

    fun decisions(): Section? {
        val shown = b.top.take(3).map { it.id }.toSet()
        val items = b.decisions.filter { it.id !in shown }.take(2)
        if (items.isEmpty()) return null
        return Section(24.dp + 20.dp * items.size) { Column(GlanceModifier.fillMaxWidth()) { Caption("Décisions en attente"); items.forEach { line(it).content() } } }
    }

    fun followUps(): Section? {
        val r = b.supplierReminders.ifEmpty { b.reminders }.firstOrNull()
        val d = b.delegated.firstOrNull()
        if (r == null && d == null) return null
        return Section(24.dp + 20.dp * listOfNotNull(r, d).size) { Column(GlanceModifier.fillMaxWidth()) { Caption("Relances et suivi"); listOfNotNull(r, d).forEach { line(it).content() } } }
    }

    fun recommendation(): Section? = if (hide) null else Section(46.dp) {
        Row(GlanceModifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Top) {
            Image(ImageProvider(R.drawable.ic_spark), "Recommandation", GlanceModifier.size(16.dp), colorFilter = ColorFilter.tint(c.violet))
            T(BriefingWriter.recommendation(b), c.text, 12.sp, lines = 2, modifier = GlanceModifier.padding(start = 8.dp))
        }
    }
}
