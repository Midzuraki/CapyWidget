package ru.example.mcd3widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val p = Prefs(ctx)

        if (p.autoSync && p.group.isNotBlank() &&
            System.currentTimeMillis() - p.lessonsAt > 1 * 5_000L
        ) {
            withContext(Dispatchers.IO) { runCatching { Schedule.sync(p) } }
        }

        RefreshBus.bump() // чтобы живая сессия виджета тоже перезагрузила данные
        TrainWidget().updateAll(ctx)

        val next = withContext(Dispatchers.IO) { Planner.build(ctx).nextDep }
        if (next != null) {
            val mins = maxOf(1L, Duration.between(OffsetDateTime.now(), next).toMinutes() + 1)
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                "mcd3-next-${next.toEpochSecond()}",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<UpdateWorker>().setInitialDelay(mins, TimeUnit.MINUTES).build()
            )
        }
        // Будильники пересчитываются редко (по подписи расписания), поэтому лишних запросов почти нет.
        // Вечером приложение предлагает уведомлением поставить их в «Часах».
        withContext(Dispatchers.IO) {
            runCatching {
                AlarmPlanner.refresh(ctx)
                AlarmPlanner.offerIfNeeded(ctx)
            }
        }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "mcd3-widget",
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<UpdateWorker>(15, TimeUnit.MINUTES).build()
            )
        }

        fun refreshNow(ctx: Context) {
            WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<UpdateWorker>().build())
        }
    }
}
