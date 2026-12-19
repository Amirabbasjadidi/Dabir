package io.github.amirabbasjadidi.dabir.reminders

import android.Manifest
import android.app.AlarmManager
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
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.localized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** What a brief is about: open tasks due today and overdue ones (ideas excluded). Pure, unit-tested. */
data class BriefContent(val today: List<TaskEntity>, val overdue: List<TaskEntity>) {
    val left get() = today + overdue
}

fun briefContent(tasks: List<TaskEntity>, today: LocalDate): BriefContent {
    val open = tasks.filter { it.doneAt == null && it.deletedAt == null && it.kind != "idea" && it.dueDate != null }
    val t = today.toString()
    return BriefContent(open.filter { it.dueDate == t }.sortedBy { it.dueTime ?: "99" }, open.filter { it.dueDate!! < t })
}

/** Next time [hhmm] happens after [now] (today if still ahead, else tomorrow), in the phone's zone. */
fun nextAt(hhmm: String, now: LocalDateTime): LocalDateTime {
    val at = now.toLocalDate().atTime(LocalTime.parse(hhmm))
    return if (at.isAfter(now)) at else at.plusDays(1)
}

/**
 * Morning brief and evening review on the phone: local alarms from the local copy, so they work with the server
 * off. The evening notification moves what is left to tomorrow in one tap (undoable in the app).
 */
class Briefs(private val context: Context) {
    companion object {
        const val ACTION_BRIEF = "io.github.amirabbasjadidi.dabir.BRIEF"
        const val ACTION_MOVE = "io.github.amirabbasjadidi.dabir.MOVE_TOMORROW"
        const val EXTRA_KIND = "kind"
        const val NOTIFICATION_ID = 0x0B1EF
    }

    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val app get() = DabirApp.get(context)

    private fun pending(action: String, kind: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? =
        PendingIntent.getBroadcast(context, (action + kind).hashCode(),
            Intent(context, BriefReceiver::class.java).setAction(action).putExtra(EXTRA_KIND, kind), flags or PendingIntent.FLAG_IMMUTABLE)

    fun schedule(now: LocalDateTime = LocalDateTime.now()) {
        val p = app.prefs.state.value
        for ((kind, at) in listOf("morning" to p.morning, "evening" to p.evening)) {
            pending(ACTION_BRIEF, kind, PendingIntent.FLAG_NO_CREATE)?.let(alarms::cancel)
            if (!p.briefs) continue
            val ms = nextAt(at, now).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val pi = pending(ACTION_BRIEF, kind)!!
            if (app.reminders.canExact()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        }
    }

    suspend fun show(kind: String) {
        val content = briefContent(app.repo.allOpen(), LocalDate.now())
        if (kind == "evening" && content.left.isEmpty()) return // nothing to review
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val c = context.localized()
        val p = app.prefs.state.value
        fun n(i: Int) = Dates.digits(i.toString(), p.persian)
        fun names(l: List<TaskEntity>) = l.take(5).joinToString(if (p.persian) "، " else ", ") { it.title } +
            if (l.size > 5) c.getString(R.string.brief_more, n(l.size - 5)) else ""
        val title: String
        val body: String
        if (kind == "morning") {
            title = c.getString(R.string.brief_morning_title)
            body = when {
                content.left.isEmpty() -> c.getString(R.string.brief_nothing)
                else -> (if (content.today.isNotEmpty()) c.getString(R.string.brief_today, n(content.today.size), names(content.today)) else "") +
                    (if (content.overdue.isNotEmpty()) " " + c.getString(R.string.brief_overdue, n(content.overdue.size)) else "")
            }.trim()
        } else {
            title = c.getString(R.string.evening_review)
            body = c.getString(R.string.brief_evening, n(content.left.size), names(content.left))
        }
        val open = PendingIntent.getActivity(context, kind.hashCode(), Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_KIND, kind).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(context, Reminders.CHANNEL_BRIEF)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true)
        if (kind == "evening") b.addAction(0, c.getString(R.string.move_to_tomorrow), pending(ACTION_MOVE, kind))
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, b.build())
    }

    suspend fun moveLeftToTomorrow() = app.repo.moveTo(briefContent(app.repo.allOpen(), LocalDate.now()).left.map { it.id }, LocalDate.now().plusDays(1))
}

private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class BriefReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = DabirApp.get(context)
        val result = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    Briefs.ACTION_BRIEF -> {
                        app.briefs.show(intent.getStringExtra(Briefs.EXTRA_KIND) ?: "morning")
                        app.briefs.schedule() // the next one
                        io.github.amirabbasjadidi.dabir.update.Updates.check(context) // also when the app is not opened
                    }
                    Briefs.ACTION_MOVE -> {
                        NotificationManagerCompat.from(context).cancel(Briefs.NOTIFICATION_ID)
                        app.briefs.moveLeftToTomorrow()
                    }
                }
            } finally {
                result.finish()
            }
        }
    }
}
