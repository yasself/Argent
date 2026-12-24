package com.elf.assistant.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.ActionCallback
import com.elf.assistant.core.model.ActionType
import com.elf.assistant.core.model.AssistantMode
import com.elf.assistant.elf
import com.elf.assistant.sync.Scheduler
import com.elf.assistant.sync.SyncReason
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Un seul contenu adaptatif : la mise en page dépend des dimensions réelles accordées par le lanceur Samsung. */
class ElfWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val board = context.elf.repository.board
        val initial = board.first()
        provideContent { val b by board.collectAsState(initial); WidgetContent(b) }
    }
}

abstract class ElfWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ElfWidget()
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        val c = context.elf
        c.scope.launch { Scheduler.syncNow(context, SyncReason.WIDGET_ADDED, c.repository.rawSettings().mode == AssistantMode.DEMO) }
    }
}
class StandardWidgetReceiver : ElfWidgetReceiver()
class CompactWidgetReceiver : ElfWidgetReceiver()
class ExecutiveWidgetReceiver : ElfWidgetReceiver()

suspend fun refreshWidgets(context: Context) { ElfWidget().updateAll(context) }

object Params {
    val ID = ActionParameters.Key<String>("id")
    val OP = ActionParameters.Key<String>("op")
}
enum class Op { DONE, HOUR, TOMORROW, DELEGATED }

class DossierAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[Params.ID] ?: return
        val repo = context.elf.repository
        when (Op.valueOf(parameters[Params.OP] ?: return)) {
            Op.DONE -> repo.act(id, ActionType.DONE)
            Op.HOUR -> repo.snoozeHour(id)
            Op.TOMORROW -> repo.snoozeTomorrow(id)
            Op.DELEGATED -> repo.act(id, ActionType.DELEGATED)
        }
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        Scheduler.syncNow(context, SyncReason.MANUAL, context.elf.repository.rawSettings().mode == AssistantMode.DEMO)
}

class AiAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        Scheduler.syncNow(context, SyncReason.AI_REQUEST, context.elf.repository.rawSettings().mode == AssistantMode.DEMO)
}

class PrivacyAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        context.elf.repository.updateSettings { it.copy(widgetPrivacy = !it.widgetPrivacy) }
}

/** Ouvre le message dans Outlook (application si elle prend le lien en charge, sinon navigateur). */
fun mailIntent(link: String?): Intent? = link?.takeIf { it.startsWith("https://") }?.let { Intent(Intent.ACTION_VIEW, android.net.Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
