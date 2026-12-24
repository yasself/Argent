package com.elf.assistant.notify

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.elf.assistant.R
import com.elf.assistant.core.briefing.Briefing
import com.elf.assistant.core.model.*
import com.elf.assistant.core.priority.Phrases
import com.elf.assistant.ui.MainActivity
import java.time.ZoneId

class Notifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        manager.createNotificationChannel(NotificationChannel(BRIEFING, "Briefings", NotificationManager.IMPORTANCE_LOW).apply { description = "Discrets, sans son" })
        manager.createNotificationChannel(NotificationChannel(CRITICAL, "Alertes critiques", NotificationManager.IMPORTANCE_HIGH).apply { description = "Uniquement les nouveaux dossiers P0" })
    }

    private fun allowed() = android.os.Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun open(route: String?, code: Int) = PendingIntent.getActivity(
        context, code, Intent(context, MainActivity::class.java).putExtra(MainActivity.ROUTE, route).setAction("open:$route"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Sur l'écran verrouillé, seule la version sans contenu professionnel est visible. */
    private fun base(channel: String, title: String, text: String, public: String) = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_elf).setContentTitle(title).setContentText(text)
        .setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setPublicVersion(NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_elf).setContentTitle("ELF Assistant").setContentText(public).build())

    @android.annotation.SuppressLint("MissingPermission")
    fun briefing(kind: BriefingKind, b: Briefing, board: Board) {
        if (!allowed()) return
        val stale = if (board.meta.isStale(board.now)) "\nDonnées du " + (board.meta.lastSync?.let { Phrases.shortTime(it, board.now, ZoneId.of(board.settings.zoneId)) } ?: "— jamais synchronisées") else ""
        val demo = if (board.settings.mode == AssistantMode.DEMO) " (démo)" else ""
        manager.notify(100 + kind.ordinal, base(BRIEFING, b.title + demo, b.headline, kind.label).setSilent(true).setStyle(NotificationCompat.BigTextStyle().bigText(b.headline + "\n" + b.lines.joinToString("\n") + stale)).setContentIntent(open(null, 1)).build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun critical(items: List<Dossier>) {
        if (!allowed()) return
        items.take(3).forEach { d ->
            manager.notify(d.id.hashCode(), base(CRITICAL, d.title, d.why, "Un dossier critique requiert votre attention").setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setStyle(NotificationCompat.BigTextStyle().bigText(d.why + "\n" + d.recommendation)).setContentIntent(open("dossier/" + android.net.Uri.encode(d.id), d.id.hashCode())).build())
        }
    }

    fun cancelAll() = manager.cancelAll()

    private companion object { const val BRIEFING = "briefing"; const val CRITICAL = "critical" }
}
