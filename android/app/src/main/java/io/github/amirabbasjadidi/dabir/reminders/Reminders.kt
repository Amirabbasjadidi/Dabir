package io.github.amirabbasjadidi.dabir.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.MainActivity
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.data.ReminderSink
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.data.parseStamp
import io.github.amirabbasjadidi.dabir.localized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * Reminders live on the device: exact alarms (AlarmManager), so they fire with the server off. Rescheduled after a
 * reboot, an app update and a clock or time-zone change. Persistent reminders repeat every [REPEAT_MINUTES] until done.
 */
class Reminders(private val context: Context) : ReminderSink {
    companion object {
        const val CHANNEL = "reminders"
        const val CHANNEL_PERSISTENT = "persistent"
        const val CHANNEL_BRIEF = "briefs"
        const val EXTRA_ID = "task_id"
        const val ACTION_FIRE = "io.github.amirabbasjadidi.dabir.FIRE"
        const val ACTION_DONE = "io.github.amirabbasjadidi.dabir.DONE"
        const val ACTION_SNOOZE = "io.github.amirabbasjadidi.dabir.SNOOZE"
        const val SNOOZE_MINUTES = 10L
        const val REPEAT_MINUTES = 10L
        /** A reminder missed while the phone was off still shows if it is at most this old. */
        const val MISSED_WINDOW_MS = 12 * 60 * 60 * 1000L
    }

    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val fired = context.getSharedPreferences("fired", Context.MODE_PRIVATE)

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        val c = context.localized()
        nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_PERSISTENT, c.getString(R.string.channel_persistent), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_BRIEF, c.getString(R.string.channel_briefs), NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun canExact(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    private fun pending(action: String, id: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(context, (action + id).hashCode(), intent, flags or PendingIntent.FLAG_IMMUTABLE)
    }

    fun scheduleAt(id: String, atMillis: Long) {
        val pi = pending(ACTION_FIRE, id)!!
        if (canExact()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi) // shortcut: inexact when exact alarms are denied
    }

    fun cancel(id: String) {
        pending(ACTION_FIRE, id, PendingIntent.FLAG_NO_CREATE)?.let(alarms::cancel)
        NotificationManagerCompat.from(context).cancel(id.hashCode())
    }

    /** Decides what to do for one task; pure enough to unit-test via [decide]. */
    override fun onTaskChanged(task: TaskEntity) {
        when (val d = decide(task, System.currentTimeMillis(), wasFired(task))) {
            is Decision.Schedule -> scheduleAt(task.id, d.at)
            Decision.FireNow -> fire(task)
            Decision.Cancel -> cancel(task.id)
            Decision.Nothing -> {}
        }
    }

    sealed interface Decision {
        data class Schedule(val at: Long) : Decision
        data object FireNow : Decision
        data object Cancel : Decision
        data object Nothing : Decision
    }

    private fun firedKey(t: TaskEntity) = "${t.id}@${t.remindAt}"
    private fun wasFired(t: TaskEntity) = fired.getBoolean(firedKey(t), false)

    fun fire(task: TaskEntity) {
        fired.edit().putBoolean(firedKey(task), true).apply()
        notify(task)
        if (task.persistent) scheduleAt(task.id, System.currentTimeMillis() + REPEAT_MINUTES * 60_000)
    }

    fun rescheduleAll(tasks: List<TaskEntity>) = tasks.forEach(::onTaskChanged)

    fun notify(task: TaskEntity) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            Build.VERSION.SDK_INT >= 33) return
        val c = context.localized()
        val persian = DabirApp.get(context).prefs.state.value.persian
        val open = PendingIntent.getActivity(context, task.id.hashCode(), Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_ID, task.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val title = if (task.kind == "followup") c.getString(R.string.followup_title) else c.getString(R.string.reminder_title)
        val body = buildString {
            if (task.person.isNotBlank()) append(task.person).append(": ")
            append(task.title)
            task.dueTime?.let { append(" · ").append(Dates.time(LocalTime.parse(it), persian)) }
        }
        val n = NotificationCompat.Builder(context, if (task.persistent) CHANNEL_PERSISTENT else CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (task.important) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setOngoing(task.persistent)
            .setAutoCancel(!task.persistent)
            .addAction(0, c.getString(R.string.action_done), pending(ACTION_DONE, task.id))
            .addAction(0, c.getString(R.string.action_snooze), pending(ACTION_SNOOZE, task.id))
            .build()
        NotificationManagerCompat.from(context).notify(task.id.hashCode(), n)
    }
}

/** Pure scheduling rule. */
fun decide(task: TaskEntity, now: Long, alreadyFired: Boolean): Reminders.Decision {
    val at = task.remindAt?.let { runCatching { parseStamp(it).toEpochMilli() }.getOrNull() }
    if (task.deletedAt != null || task.doneAt != null || at == null) return Reminders.Decision.Cancel
    if (at > now) return Reminders.Decision.Schedule(at)
    if (!alreadyFired && now - at <= Reminders.MISSED_WINDOW_MS) return Reminders.Decision.FireNow
    if (task.persistent) return Reminders.Decision.Schedule(now + Reminders.REPEAT_MINUTES * 60_000) // keeps nagging until done
    return Reminders.Decision.Nothing
}

private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Alarm fired, or a notification action was tapped. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(Reminders.EXTRA_ID) ?: return
        val app = DabirApp.get(context)
        val result = goAsync()
        scope.launch {
            try {
                val task = app.repo.get(id)
                when (intent.action) {
                    Reminders.ACTION_FIRE -> if (task != null && task.doneAt == null && task.deletedAt == null) {
                        app.reminders.notify(task)
                        if (task.persistent) app.reminders.scheduleAt(id, System.currentTimeMillis() + Reminders.REPEAT_MINUTES * 60_000)
                    }
                    Reminders.ACTION_DONE -> {
                        app.reminders.cancel(id)
                        app.repo.complete(id)
                        app.syncSoon()
                    }
                    Reminders.ACTION_SNOOZE -> {
                        NotificationManagerCompat.from(context).cancel(id.hashCode())
                        app.reminders.scheduleAt(id, System.currentTimeMillis() + Reminders.SNOOZE_MINUTES * 60_000)
                    }
                }
            } finally {
                result.finish()
            }
        }
    }
}

/** Reboot, app update, clock or time-zone change: alarms are gone or wrong, so schedule them again. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = DabirApp.get(context)
        val result = goAsync()
        scope.launch {
            try {
                app.reminders.rescheduleAll(app.repo.allOpen())
                app.briefs.schedule()
            } finally {
                result.finish()
            }
        }
    }
}
