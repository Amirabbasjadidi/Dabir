package io.github.amirabbasjadidi.dabir.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import io.github.amirabbasjadidi.dabir.data.Alert
import io.github.amirabbasjadidi.dabir.data.remindAtFor
import java.time.ZoneId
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
 * Reminders live on the device: exact alarms (AlarmManager), so they fire with no network. Rescheduled after a
 * reboot, an app update and a clock or time-zone change. A task has a main reminder (at its time, or a set moment)
 * and optional extra ones before its time ([TaskEntity.alertsBefore]); each is a notification or a ringing alarm.
 * Persistent reminders repeat every [REPEAT_MINUTES] until done.
 */
class Reminders(private val context: Context) : ReminderSink {
    companion object {
        const val CHANNEL = "reminders"
        const val CHANNEL_PERSISTENT = "persistent"
        const val CHANNEL_BRIEF = "briefs"
        const val EXTRA_ID = "task_id"
        const val EXTRA_KEY = "slot"
        const val EXTRA_ALARM = "alarm"
        const val EXTRA_MINUTES = "minutes"
        const val ACTION_FIRE = "io.github.amirabbasjadidi.dabir.FIRE"
        const val ACTION_DONE = "io.github.amirabbasjadidi.dabir.DONE"
        const val ACTION_SNOOZE = "io.github.amirabbasjadidi.dabir.SNOOZE"
        const val ACTION_DISMISS = "io.github.amirabbasjadidi.dabir.DISMISS"
        /** An alarm that rang this long unanswered stops and leaves a normal reminder. */
        const val ACTION_STOP = "io.github.amirabbasjadidi.dabir.STOP"
        const val SNOOZE_MINUTES = 10L
        const val REPEAT_MINUTES = 10L
        const val RING_MINUTES = 5L
        /** Snoozing uses this slot key. */
        const val SNOOZED = "z"
        /** A main reminder missed while the phone was off still shows if it is at most this old. */
        const val MISSED_WINDOW_MS = 12 * 60 * 60 * 1000L
        /** Extra "before" reminders are only worth showing this late. */
        const val MISSED_BEFORE_MS = 5 * 60 * 1000L
    }

    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val fired = context.getSharedPreferences("fired", Context.MODE_PRIVATE)
    /** Slot keys scheduled per task, so removed ones can be cancelled. */
    private val known = context.getSharedPreferences("slots", Context.MODE_PRIVATE)

    fun createChannels() {
        val c = context.localized()
        nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_PERSISTENT, c.getString(R.string.channel_persistent), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_BRIEF, c.getString(R.string.channel_briefs), NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** The alarm channel for the chosen sound (a channel's sound is fixed, so a new sound means a new channel). */
    private fun alarmChannel(): String {
        val sound = alarmSound(context)
        val id = "alarm-" + sound.toString().hashCode().toUInt().toString(16)
        nm.notificationChannels.filter { it.id.startsWith("alarm-") && it.id != id }.forEach { nm.deleteNotificationChannel(it.id) }
        if (nm.getNotificationChannel(id) == null) nm.createNotificationChannel(
            NotificationChannel(id, context.localized().getString(R.string.channel_alarms), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 600, 800)
                setBypassDnd(true) // honoured only with Do Not Disturb access; alarm-category sound passes DND anyway
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
        return id
    }

    fun canExact(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    fun canFullScreen(): Boolean = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()

    internal fun pending(action: String, id: String, key: String = "", alarm: Boolean = false, minutes: Long = SNOOZE_MINUTES,
                         flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id).putExtra(EXTRA_KEY, key)
            .putExtra(EXTRA_ALARM, alarm).putExtra(EXTRA_MINUTES, minutes)
        return PendingIntent.getBroadcast(context, (action + id + key + if (action == ACTION_SNOOZE) "$minutes" else "").hashCode(),
            intent, flags or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun notificationId(id: String, key: String) = (id + key).hashCode()

    fun schedule(id: String, s: Slot) {
        val pi = pending(ACTION_FIRE, id, s.key, s.alarm)!!
        if (canExact() && s.alarm) {
            val show = PendingIntent.getActivity(context, id.hashCode(), Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(s.at, show), pi)
        } else if (canExact()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.at, pi)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.at, pi) // shortcut: inexact when exact alarms are denied
    }

    private fun cancelSlot(id: String, key: String) {
        pending(ACTION_FIRE, id, key, flags = PendingIntent.FLAG_NO_CREATE)?.let(alarms::cancel)
        pending(ACTION_STOP, id, key, flags = PendingIntent.FLAG_NO_CREATE)?.let(alarms::cancel)
        NotificationManagerCompat.from(context).cancel(notificationId(id, key))
    }

    /** Every reminder of [id]: alarms, rings and notifications. */
    fun cancel(id: String) {
        (known.getStringSet(id, emptySet())!! + "" + SNOOZED).forEach { cancelSlot(id, it) }
        known.edit().remove(id).apply()
    }

    /** Stops what is showing or ringing now for [id], keeping later reminders. */
    fun silence(id: String) {
        (known.getStringSet(id, emptySet())!! + "" + SNOOZED).forEach { key ->
            pending(ACTION_STOP, id, key, flags = PendingIntent.FLAG_NO_CREATE)?.let(alarms::cancel)
            NotificationManagerCompat.from(context).cancel(notificationId(id, key))
        }
    }

    override fun onTaskChanged(task: TaskEntity) {
        if (task.deletedAt != null || task.doneAt != null) { cancel(task.id); return }
        val now = System.currentTimeMillis()
        val all = slots(task)
        val keys = all.map { it.key }.toSet()
        (known.getStringSet(task.id, emptySet())!! + "" - keys).forEach { cancelSlot(task.id, it) }
        for (s in all) when (val d = decide(s, task, now, wasFired(task, s))) {
            is Decision.Schedule -> schedule(task.id, s.copy(at = d.at))
            Decision.FireNow -> fire(task, s.key, s.alarm)
            Decision.Cancel -> cancelSlot(task.id, s.key)
            Decision.Nothing -> {}
        }
        known.edit().putStringSet(task.id, keys).apply()
    }

    sealed interface Decision {
        data class Schedule(val at: Long) : Decision
        data object FireNow : Decision
        data object Cancel : Decision
        data object Nothing : Decision
    }

    private fun firedKey(t: TaskEntity, s: Slot) = "${t.id}${s.key}@${s.at}".let { if (s.key == "") "${t.id}@${t.remindAt}" else it }
    private fun wasFired(t: TaskEntity, s: Slot) = fired.getBoolean(firedKey(t, s), false)

    /** Shows (or rings) one reminder of [task] now. */
    fun fire(task: TaskEntity, key: String, alarm: Boolean) {
        slots(task).firstOrNull { it.key == key }?.let { fired.edit().putBoolean(firedKey(task, it), true).apply() }
        if (alarm) ring(task, key) else notify(task, key)
        if (key == "" && task.persistent) schedule(task.id, Slot("", System.currentTimeMillis() + REPEAT_MINUTES * 60_000, alarm, true))
    }

    fun rescheduleAll(tasks: List<TaskEntity>) = tasks.forEach(::onTaskChanged)

    private fun allowed() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun body(task: TaskEntity): String {
        val persian = DabirApp.get(context).prefs.state.value.persian
        return buildString {
            if (task.person.isNotBlank()) append(task.person).append(": ")
            append(task.title)
            task.dueTime?.let { append(" · ").append(Dates.time(LocalTime.parse(it), persian)) }
        }
    }

    private fun base(task: TaskEntity, key: String, channel: String, alarm: Boolean): NotificationCompat.Builder {
        val c = context.localized()
        val open = PendingIntent.getActivity(context, task.id.hashCode(), Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_ID, task.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val title = if (task.kind == "followup") c.getString(R.string.followup_title) else c.getString(R.string.reminder_title)
        val b = body(task)
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(b)
            .setStyle(NotificationCompat.BigTextStyle().bigText(b))
            .setContentIntent(open)
            .addAction(0, c.getString(R.string.action_done), pending(ACTION_DONE, task.id, key))
            .addAction(0, c.getString(R.string.action_snooze), pending(ACTION_SNOOZE, task.id, key, alarm))
    }

    fun notify(task: TaskEntity, key: String = "") {
        if (!allowed()) return
        val n = base(task, key, if (task.persistent) CHANNEL_PERSISTENT else CHANNEL, false)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (task.important) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setOngoing(task.persistent)
            .setAutoCancel(!task.persistent)
            .build()
        NotificationManagerCompat.from(context).notify(notificationId(task.id, key), n)
    }

    /** An alarm: full screen ([AlarmActivity]), the alarm sound looping, through Do Not Disturb (alarms are allowed by default). */
    fun ring(task: TaskEntity, key: String = "") {
        if (!allowed()) return
        val screen = PendingIntent.getActivity(context, (task.id + key + "ring").hashCode(), Intent(context, AlarmActivity::class.java)
            .putExtra(EXTRA_ID, task.id).putExtra(EXTRA_KEY, key).putExtra(AlarmActivity.EXTRA_TITLE, body(task))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = base(task, key, alarmChannel(), true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .setOngoing(true)
            .setAutoCancel(false)
            .build().apply { flags = flags or Notification.FLAG_INSISTENT } // the sound loops until answered
        NotificationManagerCompat.from(context).notify(notificationId(task.id, key), n)
        alarms.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + RING_MINUTES * 60_000, pending(ACTION_STOP, task.id, key)!!)
    }
}

/** One reminder of a task: key "" is the main one, "-60" is one hour before, [Reminders.SNOOZED] a snooze. */
data class Slot(val key: String, val at: Long, val alarm: Boolean, val repeat: Boolean)

/** The reminders a task should have. */
fun slots(t: TaskEntity, zone: ZoneId = ZoneId.systemDefault()): List<Slot> {
    val main = t.remindAt?.let { runCatching { parseStamp(it).toEpochMilli() }.getOrNull() }
    val due = remindAtFor(t.dueDate, t.dueTime, zone)?.let { parseStamp(it).toEpochMilli() }
    return listOfNotNull(main?.let { Slot("", it, t.alarm, t.persistent) }) +
        if (due == null) emptyList() else Alert.parse(t.alertsBefore).map { Slot("-${it.minutes}", due - it.minutes * 60_000L, it.alarm, false) }
}

/** Pure scheduling rule for one reminder. */
fun decide(s: Slot, task: TaskEntity, now: Long, alreadyFired: Boolean): Reminders.Decision {
    if (task.deletedAt != null || task.doneAt != null) return Reminders.Decision.Cancel
    if (s.at > now) return Reminders.Decision.Schedule(s.at)
    val window = if (s.key == "") Reminders.MISSED_WINDOW_MS else Reminders.MISSED_BEFORE_MS
    if (!alreadyFired && now - s.at <= window) return Reminders.Decision.FireNow
    if (s.repeat) return Reminders.Decision.Schedule(now + Reminders.REPEAT_MINUTES * 60_000) // keeps nagging until done
    return Reminders.Decision.Nothing
}

/** The main reminder's rule (kept for its tests). */
fun decide(task: TaskEntity, now: Long, alreadyFired: Boolean): Reminders.Decision =
    slots(task).firstOrNull { it.key == "" }?.let { decide(it, task, now, alreadyFired) } ?: Reminders.Decision.Cancel

/** The alarm sound the user picked, or the phone's default alarm. */
fun alarmSound(context: Context): Uri =
    DabirApp.get(context).prefs.state.value.alarmSound.takeIf { it.isNotEmpty() }?.let(Uri::parse)
        ?: RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** A reminder is due, or a notification or alarm-screen button was pressed. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(Reminders.EXTRA_ID) ?: return
        val key = intent.getStringExtra(Reminders.EXTRA_KEY) ?: ""
        val alarm = intent.getBooleanExtra(Reminders.EXTRA_ALARM, false)
        val app = DabirApp.get(context)
        val result = goAsync()
        scope.launch {
            try {
                val task = app.repo.get(id)
                val open = task != null && task.doneAt == null && task.deletedAt == null
                when (intent.action) {
                    Reminders.ACTION_FIRE -> if (open) app.reminders.fire(task!!, key, alarm)
                    Reminders.ACTION_DONE -> {
                        app.reminders.cancel(id)
                        app.repo.complete(id)
                    }
                    Reminders.ACTION_SNOOZE -> {
                        app.reminders.silence(id)
                        val minutes = intent.getLongExtra(Reminders.EXTRA_MINUTES, Reminders.SNOOZE_MINUTES)
                        app.reminders.schedule(id, Slot(Reminders.SNOOZED, System.currentTimeMillis() + minutes * 60_000, alarm, false))
                    }
                    Reminders.ACTION_DISMISS -> app.reminders.silence(id)
                    Reminders.ACTION_STOP -> {
                        app.reminders.silence(id)
                        if (open) app.reminders.notify(task!!, key) // unanswered: stop ringing, keep a quiet reminder
                    }
                }
                AlarmActivity.close(context)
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
