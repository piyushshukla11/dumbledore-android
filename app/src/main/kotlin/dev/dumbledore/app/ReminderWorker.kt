package dev.dumbledore.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.dumbledore.core.ApiException
import dev.dumbledore.core.DumbledoreClient
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

const val REMINDER_CHANNEL = "reminders"
private const val WORK_NAME = "due-reminders"

fun createReminderChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val channel = NotificationChannel(
        REMINDER_CHANNEL,
        context.getString(R.string.channel_reminders),
        NotificationManager.IMPORTANCE_DEFAULT,
    )
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}

/** Android allows a check every 15 minutes at best, which is fine for reminders. */
fun scheduleReminderChecks(context: Context) {
    val request = PeriodicWorkRequestBuilder<ReminderWorker>(15, TimeUnit.MINUTES).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
}

fun cancelReminderChecks(context: Context) {
    WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val connection = ConnectionStore(applicationContext).load() ?: return Result.success()
        val due = try {
            DumbledoreClient(connection).dueReminders()
        } catch (e: ApiException) {
            // 401 means this phone was revoked on the computer: stop checking.
            return if (e.status == 401) Result.success() else Result.retry()
        } catch (_: SSLException) {
            return Result.retry() // not the paired computer, or it is offline
        } catch (_: IOException) {
            return Result.retry() // the computer is not reachable right now
        }

        val notified = NotifiedStore(applicationContext)
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        for (reminder in due) {
            if (!notified.firstTime(reminder.id) || !allowed) continue
            val notification = NotificationCompat.Builder(applicationContext, REMINDER_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Reminder")
                .setContentText(reminder.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.text))
                .setAutoCancel(true)
                .build()
            @Suppress("MissingPermission") // checked above
            NotificationManagerCompat.from(applicationContext).notify(reminder.id, notification)
        }

        notifyAboutInbox(DumbledoreClient(connection), allowed)
        return Result.success()
    }

    /** New things the computer's automations found. Older computers have no inbox; that is fine. */
    private suspend fun notifyAboutInbox(client: DumbledoreClient, allowed: Boolean) {
        val items = try {
            client.inbox(unreadOnly = true)
        } catch (_: IOException) {
            return // no inbox on this computer, or it is not reachable right now
        }
        val notified = NotifiedStore(applicationContext, "notified_inbox")
        for (item in items) {
            if (!notified.firstTime(item.id) || !allowed) continue
            val notification = NotificationCompat.Builder(applicationContext, REMINDER_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(item.title)
                .setContentText(item.body.lineSequence().firstOrNull().orEmpty())
                .setAutoCancel(true)
                .build()
            @Suppress("MissingPermission") // checked by the caller
            NotificationManagerCompat.from(applicationContext).notify(100_000 + item.id, notification)
        }
    }
}
