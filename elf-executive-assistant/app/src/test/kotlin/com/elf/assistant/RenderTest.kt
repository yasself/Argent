package com.elf.assistant

import android.content.Context
import android.app.Activity
import android.os.Looper
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.elf.assistant.core.demo.DemoData
import com.elf.assistant.core.model.*
import com.elf.assistant.core.planning.*
import com.elf.assistant.core.priority.PriorityEngine
import com.elf.assistant.data.ChatRow
import com.elf.assistant.ui.*
import com.elf.assistant.widget.WidgetContent
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

fun demoBoard(step: Int = 1, edit: (Settings) -> Settings = { it }): Board {
    val now = at("2026-03-04T09:20")
    val s = edit(DemoData.settings(Settings(onboarded = true)))
    fun ds(n: Int) = PriorityEngine(s, now).analyze(DemoData.mails(now, n, ZONE), DemoData.todos(now))
    val m = DemoData.meetings(now, ZONE)
    val changes = if (step > 0) ChangeDetector.detect(ds(step - 1), ds(step), m, m, now, ZONE, false) else emptyList()
    return BoardBuilder.build(now, s, ds(step), m, changes, SyncMeta(lastSync = now, connection = Connection.DEMO))
}

/** Rendu réel des RemoteViews (mêmes vues que le lanceur) et des écrans Compose, sur la JVM. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h1000dp-xhdpi")
class RenderTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun widget(name: String, w: Int, h: Int, b: Board): View = runBlocking {
        val views = GlanceRemoteViews().compose(ctx, DpSize(w.dp, h.dp)) { WidgetContent(b) }.remoteViews
        val d = ctx.resources.displayMetrics.density
        val host = FrameLayout(ctx)
        val v = views.apply(ctx, host); host.addView(v, ViewGroup.LayoutParams(-1, -1))
        host.measure(View.MeasureSpec.makeMeasureSpec((w * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((h * d).toInt(), View.MeasureSpec.EXACTLY))
        host.layout(0, 0, host.measuredWidth, host.measuredHeight)
        noOverflow(host, name)
        if (!name.startsWith("tmp")) {
            // Dans une activité réelle, l'accélération matérielle applique les coins arrondis.
            val a = Robolectric.buildActivity(Activity::class.java).setup().get()
            a.setContentView(host, ViewGroup.LayoutParams((w * d).toInt(), (h * d).toInt())); shadowOf(Looper.getMainLooper()).idle()
            host.captureRoboImage(File(OUT, "$name.png").path)
        }
        host
    }

    private fun texts(v: View): List<TextView> = when (v) { is TextView -> listOf(v); is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }; else -> emptyList() }
    private fun say(v: View) = texts(v).joinToString("\n") { it.text }

    /** Aucun texte ne doit dépasser du widget ni être coupé verticalement. */
    private fun noOverflow(host: View, name: String) = texts(host).filter { it.isShown || it.text.isNotEmpty() }.forEach { t ->
        var y = 0; var v: View = t
        while (v !== host) { y += v.top; v = v.parent as View }
        assertTrue("$name : « ${t.text} » dépasse (${y + t.height} > ${host.height})", y + t.height <= host.height)
        t.layout?.let { l -> assertTrue("$name : « ${t.text} » coupé", l.getLineBottom(minOf(t.maxLines, l.lineCount) - 1) <= t.height - t.paddingTop - t.paddingBottom + 2) }
    }

    @Test fun widgetTroisFormats() {
        val b = demoBoard()
        val small = say(widget("widget-4x2", 360, 176, b))
        assertTrue(small, "Appel d'offres" in small && "P0" in small && "Comité" in small && "Contrat" in small && "Projet" in small && "sync 09:20" in small)
        val std = say(widget("widget-4x4", 360, 372, b)); assertTrue(std, "relances" in std && "décisions" in std)
        val exec = say(widget("widget-4x6", 360, 566, b)); assertTrue(exec, "Proposition de planning" in exec && "Ce qui a changé" in exec)
    }

    @Test fun widgetVariantes() {
        widget("widget-4x4-clair", 360, 372, demoBoard { it.copy(theme = ThemeChoice.LIGHT) })
        val hidden = say(widget("widget-4x4-confidentiel", 360, 372, demoBoard { it.copy(widgetPrivacy = true) }))
        listOf("Comité", "Salma", "cautionnement", "hôpitaux", "Chen").forEach { assertFalse("$it visible", it in hidden) }
        val empty = BoardBuilder.build(at("2026-03-04T09:20"), Settings(mode = AssistantMode.GRAPH), emptyList(), emptyList(), emptyList(), SyncMeta())
        assertTrue("Première synchronisation" in say(widget("widget-vide", 360, 176, empty)))
    }

    @Test fun widgetToutesDimensions() {
        val b = demoBoard()
        for (w in listOf(180, 250, 330, 420)) for (h in listOf(100, 130, 176, 210, 240, 300, 372, 440, 520, 640, 760)) widget("tmp", w, h, b)
    }

    @Test @Config(qualifiers = "w412dp-h1000dp-xhdpi", fontScale = 1.3f)
    fun widgetGrandePolice() { for (h in listOf(110, 176, 372, 566)) widget("tmp-font", 360, h, demoBoard()) }

    private fun screen(name: String, theme: ThemeChoice = ThemeChoice.DARK, c: @Composable () -> Unit) {
        compose.setContent { ElfTheme(theme) { Box(Modifier.fillMaxSize().background(tones.bg)) { c() } } }
        compose.onRoot().captureRoboImage(File(OUT, "$name.png").path)
    }

    @Test fun ecranJournee() = screen("app-journee") { TodayContent(demoBoard(), {}, {}, {}, { _, _ -> }, {}, {}) }
    @Test @Config(qualifiers = "w412dp-h2400dp-xhdpi") fun ecranJourneeComplet() = screen("app-journee-complete") { TodayContent(demoBoard(), {}, {}, {}, { _, _ -> }, {}, {}) }
    @Test fun ecranJourneeClair() = screen("app-journee-clair", ThemeChoice.LIGHT) { TodayContent(demoBoard(), {}, {}, {}, { _, _ -> }, {}, {}) }
    @Test fun ecranDossiers() = screen("app-dossiers") { DossiersScreen(demoBoard()) {} }
    @Test fun ecranDossier() = screen("app-dossier") { val b = demoBoard(); DossierContent(b, b.first!!, { _, _ -> }, {}, {}) }
    @Test fun ecranAssistant() = screen("app-assistant") {
        val b = demoBoard(); val q = "J'ai 30 minutes disponibles, que dois-je faire ?"; val a = com.elf.assistant.core.assistant.LocalAssistant.answer(q, b)
        AssistantContent(b, listOf(ChatRow(1, 0, true, q, ""), ChatRow(2, 0, false, a.text, Engine.DEMO.label, a.dossierIds.joinToString("\n"))), false, {}, {}, {}, {})
    }

    companion object { val OUT = File("../docs/captures") }
}
