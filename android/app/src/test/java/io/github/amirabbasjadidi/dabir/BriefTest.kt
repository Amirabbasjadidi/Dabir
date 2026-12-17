package io.github.amirabbasjadidi.dabir

import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.reminders.briefContent
import io.github.amirabbasjadidi.dabir.reminders.nextAt
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class BriefTest {
    private fun t(id: String, due: String?, kind: String = "task", done: String? = null, time: String? = null) =
        TaskEntity(id = id, title = id, kind = kind, dueDate = due, dueTime = time, doneAt = done, createdAt = "", updatedAt = "")

    @Test fun contentSplitsTodayAndOverdueAndSkipsTheRest() {
        val c = briefContent(listOf(
            t("late", "2026-12-15"), t("b", "2026-12-17", time = "15:00"), t("a", "2026-12-17", time = "09:00"),
            t("tomorrow", "2026-12-18"), t("someday", null), t("idea", "2026-12-17", kind = "idea"), t("done", "2026-12-17", done = "x"),
        ), LocalDate.parse("2026-12-17"))
        assertEquals(listOf("a", "b"), c.today.map { it.id })
        assertEquals(listOf("late"), c.overdue.map { it.id })
    }

    @Test fun nextAtIsTodayIfAheadElseTomorrow() {
        val now = LocalDateTime.parse("2026-12-17T08:30")
        assertEquals(LocalDateTime.parse("2026-12-17T21:00"), nextAt("21:00", now))
        assertEquals(LocalDateTime.parse("2026-12-18T08:00"), nextAt("08:00", now))
        assertEquals(LocalDateTime.parse("2026-12-18T08:30"), nextAt("08:30", now))
    }
}
