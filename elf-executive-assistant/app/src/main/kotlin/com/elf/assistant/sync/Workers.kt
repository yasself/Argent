package com.elf.assistant.sync

import android.content.Context
import androidx.work.*
import com.elf.assistant.core.briefing.BriefingWriter
import com.elf.assistant.core.model.*
import com.elf.assistant.elf
import kotlinx.coroutines.flow.first
import java.time.*
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val reason = inputData.getString(REASON)?.let(SyncReason::valueOf) ?: SyncReason.PERIODIC
        val repo = applicationContext.elf.repository
        if (reason == SyncReason.PERIODIC && !worthIt(repo)) return Result.success()
        return when (val o = repo.sync(reason)) {
            SyncOutcome.Done -> Result.success()
            // La contrainte réseau relance la tâche dès le retour de la connexion.
            SyncOutcome.Offline -> if (runAttemptCount < 4) Result.retry() else Result.success()
            is SyncOutcome.Later -> { Scheduler.syncLater(applicationContext, o.seconds, demo = false); Result.success() }
            is SyncOutcome.Failed -> Result.success() // état affiché ; inutile d'insister sans action de l'utilisateur
        }
    }

    /** Hors horaires de travail, une synchronisation toutes les deux heures suffit et préserve la batterie. */
    private suspend fun worthIt(repo: AssistantRepository): Boolean {
        val b = repo.board.first(); val s = b.settings
        val z = b.now.atZone(ZoneId.of(s.zoneId)); val minute = z.hour * 60 + z.minute
        val active = z.dayOfWeek.value in s.workDays && minute in (s.workStart - 90)..(s.workEnd + 60)
        return active || (b.meta.lastSync?.let { Duration.between(it, b.now).toMinutes() >= 115 } ?: true)
    }

    companion object { const val REASON = "reason" }
}

class BriefingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val kind = BriefingKind.valueOf(inputData.getString(KIND) ?: return Result.success())
        val app = applicationContext.elf
        app.repository.sync(SyncReason.BRIEFING) // en cas d'échec, le briefing signale la date des données
        val board = app.repository.board.first()
        val slot = board.settings.briefings.firstOrNull { it.kind == kind && it.enabled }
        if (slot != null) {
            app.notifier.briefing(kind, BriefingWriter.write(kind, board), board)
            Scheduler.scheduleBriefing(applicationContext, board.settings, slot, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        return Result.success()
    }

    companion object { const val KIND = "kind" }
}

object Scheduler {
    private const val PERIODIC = "elf-periodic"
    const val ONCE = "elf-sync-now"
    private fun network(demo: Boolean) = Constraints.Builder().setRequiredNetworkType(if (demo) NetworkType.NOT_REQUIRED else NetworkType.CONNECTED).build()

    /** 15 minutes est le minimum WorkManager ; Android peut espacer davantage (Doze, économie d'énergie). */
    fun ensure(context: Context, s: Settings, reset: Boolean = false) {
        val wm = WorkManager.getInstance(context)
        val demo = s.mode == AssistantMode.DEMO
        wm.enqueueUniquePeriodicWork(
            PERIODIC, if (reset) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(network(demo)).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build(),
        )
        s.briefings.forEach { if (it.enabled) scheduleBriefing(context, s, it, if (reset) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP) else wm.cancelUniqueWork("briefing-${it.kind}") }
    }

    fun syncNow(context: Context, reason: SyncReason, demo: Boolean) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONCE, if (reason == SyncReason.MANUAL || reason == SyncReason.AI_REQUEST) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(network(demo)).setInputData(workDataOf(SyncWorker.REASON to reason.name))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build(),
        )
    }

    fun syncLater(context: Context, seconds: Long, demo: Boolean) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "elf-sync-later", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(network(demo)).setInitialDelay(seconds, TimeUnit.SECONDS).setInputData(workDataOf(SyncWorker.REASON to SyncReason.BRIEFING.name)).build(),
        )
    }

    fun scheduleBriefing(context: Context, s: Settings, slot: BriefingSlot, policy: ExistingWorkPolicy) {
        val now = ZonedDateTime.now(ZoneId.of(s.zoneId))
        WorkManager.getInstance(context).enqueueUniqueWork(
            "briefing-${slot.kind}", policy,
            OneTimeWorkRequestBuilder<BriefingWorker>().setInitialDelay(Duration.between(now, next(slot, s, now)).toMillis(), TimeUnit.MILLISECONDS).setInputData(workDataOf(BriefingWorker.KIND to slot.kind.name)).build(),
        )
    }

    /** Prochaine occurrence strictement future : dimanche pour la semaine, jours ouvrés pour le reste. */
    fun next(slot: BriefingSlot, s: Settings, now: ZonedDateTime): ZonedDateTime {
        val days = if (slot.kind == BriefingKind.WEEKLY) setOf(7) else s.workDays.ifEmpty { (1..7).toSet() }
        return (0L..7L).map { now.toLocalDate().plusDays(it).atStartOfDay(now.zone).plusMinutes(slot.minuteOfDay.toLong()) }.first { it > now && it.dayOfWeek.value in days }
    }

    fun cancelAll(context: Context) { WorkManager.getInstance(context).cancelAllWork() }
}
