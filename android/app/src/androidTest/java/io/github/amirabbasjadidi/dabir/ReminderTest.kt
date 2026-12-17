package io.github.amirabbasjadidi.dabir

import android.Manifest
import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.amirabbasjadidi.dabir.data.TaskDraft
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/** On a device or emulator: a reminder set offline fires through AlarmManager and its notification works. */
@RunWith(AndroidJUnit4::class)
class ReminderTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val context = instr.targetContext
    private val app = DabirApp.get(context)
    private val nm = context.getSystemService(NotificationManager::class.java)

    @Before fun setUp() {
        instr.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        nm.cancelAll()
    }

    private fun waitFor(timeoutMs: Long, check: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (check()) return true; Thread.sleep(250) }
        return check()
    }

    @Test fun reminderFiresAndDoneCompletes() = runBlocking {
        // Whole minutes only, so aim at the next minute (+ at most 60 s wait).
        val at = LocalDateTime.now().plusMinutes(1).withSecond(0).withNano(0)
        val task = app.repo.add(TaskDraft("Reminder test ${System.nanoTime()}", dueDate = at.toLocalDate().toString(), dueTime = at.toLocalTime().toString()))
        assertNotNull(task.remindAt)
        assertTrue("notification posted", waitFor(90_000) { nm.activeNotifications.any { it.id == task.id.hashCode() } })
        app.repo.complete(task.id)
        app.reminders.onTaskChanged(app.repo.get(task.id)!!)
        assertTrue("notification removed", waitFor(5_000) { nm.activeNotifications.none { it.id == task.id.hashCode() } })
        assertNotNull(app.repo.get(task.id)!!.doneAt)
    }

    @Test fun missedReminderShowsOnReschedule() = runBlocking {
        val past = LocalDateTime.now().minusMinutes(5)
        val task = app.repo.add(TaskDraft("Missed ${System.nanoTime()}", dueDate = past.toLocalDate().toString(), dueTime = past.toLocalTime().withSecond(0).withNano(0).toString()))
        // Adding a past reminder fires it once (as after a reboot); rescheduling again must not repeat it.
        assertTrue(waitFor(5_000) { nm.activeNotifications.any { it.id == task.id.hashCode() } })
        nm.cancel(task.id.hashCode())
        app.reminders.rescheduleAll(app.repo.allOpen())
        Thread.sleep(1000)
        assertEquals(0, nm.activeNotifications.count { it.id == task.id.hashCode() })
    }

    @Test fun eveningReviewNotifiesAndMovesLeftToTomorrow() = runBlocking {
        val today = java.time.LocalDate.now()
        val task = app.repo.add(TaskDraft("Evening ${System.nanoTime()}", dueDate = today.toString()))
        app.briefs.show("evening")
        assertTrue("brief posted", waitFor(5_000) { nm.activeNotifications.any { it.id == io.github.amirabbasjadidi.dabir.reminders.Briefs.NOTIFICATION_ID } })
        // The notification's "Move to tomorrow" button.
        context.sendBroadcast(android.content.Intent(context, io.github.amirabbasjadidi.dabir.reminders.BriefReceiver::class.java)
            .setAction(io.github.amirabbasjadidi.dabir.reminders.Briefs.ACTION_MOVE))
        assertTrue("moved", waitFor(5_000) { runBlocking { app.repo.get(task.id)!!.dueDate } == today.plusDays(1).toString() })
    }
}
