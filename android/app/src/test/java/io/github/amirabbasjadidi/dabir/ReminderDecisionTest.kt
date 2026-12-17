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
}
