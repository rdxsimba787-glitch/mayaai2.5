package com.mrluma.maya.tools

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.mrluma.maya.R
import com.mrluma.maya.app
import com.mrluma.maya.data.Reminder
import java.util.concurrent.TimeUnit

object Reminders {
    fun schedule(ctx: Context, r: Reminder) {
        val delay = (r.time - System.currentTimeMillis()).coerceAtLeast(0)
        val req = OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).setInputData(workDataOf("id" to r.id)).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("rem_${r.id}", ExistingWorkPolicy.REPLACE, req)
    }
    fun cancel(ctx: Context, id: Long) { WorkManager.getInstance(ctx).cancelUniqueWork("rem_$id") }
}

class ReminderWorker(private val ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val dao = ctx.app.db.dao()
        val r = dao.reminder(inputData.getLong("id", -1)) ?: return Result.success()
        if (!r.enabled) return Result.success()
        val n = NotificationCompat.Builder(ctx, "maya_reminders").setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("MAYA reminder").setContentText(r.title).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).build()
        try { NotificationManagerCompat.from(ctx).notify((r.id % 100000).toInt() + 1000, n) } catch (_: SecurityException) {}
        val step = when (r.repeat) { "DAILY" -> 86_400_000L; "WEEKLY" -> 7 * 86_400_000L; else -> 0L }
        if (step > 0) {
            var next = r.time + step
            while (next <= System.currentTimeMillis()) next += step
            val u = r.copy(time = next); dao.updateReminder(u); Reminders.schedule(ctx, u)
        } else dao.updateReminder(r.copy(enabled = false))
        return Result.success()
    }
}
