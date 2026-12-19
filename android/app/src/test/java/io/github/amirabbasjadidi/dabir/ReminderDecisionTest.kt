package io.github.amirabbasjadidi.dabir

import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.reminders.Reminders
import io.github.amirabbasjadidi.dabir.reminders.decide
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class ReminderDecisionTest {
    private val now = Instant.parse("2026-12-17T10:00:00Z").toEpochMilli()
    private fun task(remind: String?, done: String? = null, persistent: Boolean = false) =
        TaskEntity(id = "t", title = "x", remindAt = remind, doneAt = done, persistent = persistent, createdAt = "", updatedAt = "")

    @Test fun futureIsScheduled() =
        assertEquals(Reminders.Decision.Schedule(Instant.parse("2026-12-17T12:30:00Z").toEpochMilli()), decide(task("2026-12-17T12:30:00Z"), now, false))

    @Test fun missedRecentlyFiresOnce() {
        assertEquals(Reminders.Decision.FireNow, decide(task("2026-12-17T09:00:00Z"), now, false))
        assertEquals(Reminders.Decision.Nothing, decide(task("2026-12-17T09:00:00Z"), now, true))
    }

    @Test fun tooOldIsSkipped() = assertEquals(Reminders.Decision.Nothing, decide(task("2026-12-16T08:00:00Z"), now, false))

    @Test fun persistentKeepsNagging() =
        assertEquals(Reminders.Decision.Schedule(now + 10 * 60_000), decide(task("2026-12-16T08:00:00Z", persistent = true), now, true))

    @Test fun doneOrNoReminderCancels() {
        assertEquals(Reminders.Decision.Cancel, decide(task("2026-12-17T12:30:00Z", done = "2026-12-17T09:00:00Z"), now, false))
        assertEquals(Reminders.Decision.Cancel, decide(task(null), now, false))
    }

    @Test fun extraRemindersBeforeTheTime() {
        val zone = java.time.ZoneId.of("UTC")
        val t = TaskEntity(id = "m", title = "جلسه", dueDate = "2026-12-17", dueTime = "14:00", remindAt = "2026-12-17T14:00:00Z",
            alertsBefore = "60a,15n", createdAt = "", updatedAt = "")
        val s = io.github.amirabbasjadidi.dabir.reminders.slots(t, zone)
        assertEquals(listOf("", "-60", "-15"), s.map { it.key })
        assertEquals(listOf(false, true, false), s.map { it.alarm })
        assertEquals(Instant.parse("2026-12-17T13:00:00Z").toEpochMilli(), s[1].at)
        // an "hour before" reminder missed by more than a few minutes is not shown late
        val late = Instant.parse("2026-12-17T13:30:00Z").toEpochMilli()
        assertEquals(Reminders.Decision.Nothing, decide(s[1], t, late, false))
        assertEquals(Reminders.Decision.Schedule(s[2].at), decide(s[2], t, late, false))
    }

    @Test fun alertsRoundTrip() {
        val l = io.github.amirabbasjadidi.dabir.data.Alert.parse("15n, 60a,bad,0n")
        assertEquals(listOf(io.github.amirabbasjadidi.dabir.data.Alert(15, false), io.github.amirabbasjadidi.dabir.data.Alert(60, true),
            io.github.amirabbasjadidi.dabir.data.Alert(0, false)), l)
        assertEquals("60a,15n", io.github.amirabbasjadidi.dabir.data.Alert.encode(l)) // sorted, the 0 dropped
    }
}
