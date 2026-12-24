package com.elf.assistant

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.elf.assistant.core.model.*
import com.elf.assistant.data.*
import com.elf.assistant.sync.SyncOutcome
import com.elf.assistant.sync.SyncReason
import com.elf.assistant.widget.ExecutiveWidgetReceiver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Vérifie sur un Android réel ce que la JVM ne couvre pas : Keystore, SQLCipher, hébergement du widget. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = inst.targetContext

    @Test fun coffreKeystore() {
        val v = KeystoreVault(); val secret = "donnée confidentielle".encodeToByteArray(); val sealed = v.seal(secret)
        assertFalse(sealed.decodeToString().contains("confidentielle")); assertArrayEquals(secret, KeystoreVault().open(sealed))
        sealed[sealed.size - 1] = (sealed.last() + 1).toByte()
        assertThrows(Exception::class.java) { v.open(sealed) }
    }

    @Test fun baseChiffreeSurDisque() = runBlocking {
        val app = ctx.elf.repository
        app.updateSettings { it.copy(mode = AssistantMode.DEMO, onboarded = true) }
        assertEquals(SyncOutcome.Done, app.sync(SyncReason.APP_START))
        assertTrue(app.board.first().dossiers.isNotEmpty())
        val header = ctx.getDatabasePath(Databases.DEMO).inputStream().use { it.readNBytes(16) }.decodeToString()
        assertFalse("base en clair", header.startsWith("SQLite format 3"))
        assertFalse(java.io.File(ctx.filesDir, "settings.bin").readBytes().decodeToString().contains("DEMO"))
    }

    private fun texts(v: View?): List<String> = when (v) { is TextView -> listOf(v.text.toString()); is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }; else -> emptyList() }

    /** Nécessite : adb shell appwidget grantbind --package com.elf.assistant --user 0 */
    @Test fun widgetHebergeEtActionLocale() {
        val repo = ctx.elf.repository
        runBlocking { repo.updateSettings { it.copy(mode = AssistantMode.DEMO, onboarded = true, widgetPrivacy = false) }; repo.sync(SyncReason.APP_START) }
        val m = AppWidgetManager.getInstance(ctx); val host = AppWidgetHost(ctx, 77); val id = host.allocateAppWidgetId()
        val opts = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 360); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 360)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 566); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 566)
        }
        assertTrue("liaison refusée", m.bindAppWidgetIdIfAllowed(id, ComponentName(ctx, ExecutiveWidgetReceiver::class.java), opts))
        try {
            lateinit var view: View
            inst.runOnMainSync { host.startListening(); view = host.createView(ctx, id, m.getAppWidgetInfo(id)) }
            fun waitFor(what: String, ok: (List<String>) -> Boolean): List<String> {
                var seen = emptyList<String>()
                repeat(240) { inst.runOnMainSync { seen = texts(view) }; if (ok(seen)) return seen; Thread.sleep(1000) }
                throw AssertionError("$what : $seen")
            }
            val first = runBlocking { repo.board.first().first!! }
            waitFor("contenu initial") { first.title in it }
            runBlocking { repo.act(first.id, ActionType.DONE) }
            waitFor("mise à jour après action") { it.isNotEmpty() && "ELF" in it && first.title !in it }
        } finally { host.deleteAppWidgetId(id) }
    }
}
