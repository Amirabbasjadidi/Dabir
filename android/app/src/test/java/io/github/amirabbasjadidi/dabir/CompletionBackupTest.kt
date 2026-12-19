package io.github.amirabbasjadidi.dabir

import io.github.amirabbasjadidi.dabir.data.Backup
import io.github.amirabbasjadidi.dabir.data.CategoryEntity
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.data.completion
import io.github.amirabbasjadidi.dabir.data.withDue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CompletionBackupTest {
    private val utc = ZoneId.of("UTC")
    private val today = LocalDate.parse("2026-12-19")
    private fun t(id: String, history: String, done: String? = null, kind: String = "task") = TaskEntity(id, kind, "t$id",
        dueDate = history.split(',').last(), doneAt = done, dueHistory = history, createdAt = "", updatedAt = "")

    @Test fun dueHistoryAppendsOnlyChanges() {
        assertEquals("2026-12-18", withDue("", "2026-12-18"))
        assertEquals("2026-12-18", withDue("2026-12-18", "2026-12-18"))
        assertEquals("2026-12-18,2026-12-19", withDue("2026-12-18", "2026-12-19"))
        assertEquals("2026-12-18", withDue("2026-12-18", null))
    }

    @Test fun doneMovedMissed() {
        val tasks = listOf(
            t("a", "2026-12-18", done = "2026-12-18T15:00:00Z"),          // done on the day
            t("b", "2026-12-17,2026-12-18", done = "2026-12-18T09:00:00Z"), // moved once (17th), then done on the 18th
            t("c", "2026-12-18", done = "2026-12-19T08:00:00Z"),          // done a day late
            t("d", "2026-12-17"),                                          // never done
            t("e", "2026-12-19"),                                          // due today, still open: not counted yet
            t("f", "2026-12-18", kind = "idea"),                           // ideas never count
        )
        assertEquals(io.github.amirabbasjadidi.dabir.data.Completion(done = 2, moved = 2, missed = 1),
            completion(tasks, today.minusDays(6), today, today, utc))
        val day = completion(tasks, LocalDate.parse("2026-12-18"), LocalDate.parse("2026-12-18"), today, utc)
        assertEquals(io.github.amirabbasjadidi.dabir.data.Completion(done = 2, moved = 1, missed = 0), day)
        assertEquals(67, day.percent(day.done))
    }

    @Test fun backupRoundTripAndRejectsOtherFiles() {
        val tasks = listOf(t("a", "2026-12-18", done = "2026-12-18T15:00:00Z").copy(alarm = true, alertsBefore = "60a"))
        val cats = listOf(CategoryEntity("c", "کار", updatedAt = ""))
        val prefs = mapOf("dabir" to JsonObject(mapOf("lang" to JsonObject(mapOf("s" to JsonPrimitive("fa"))))))
        val text = Backup.encode(Backup.Snapshot(tasks, cats, prefs), "1.6.0", "2026-12-19T10:00:00Z")
        val back = Backup.decode(text)
        assertEquals(tasks, back.tasks)
        assertEquals(cats, back.categories)
        assertEquals(prefs, back.prefs)
        assertThrows(IllegalArgumentException::class.java) { Backup.decode("{\"format\":\"other\"}") }
        assertThrows(IllegalArgumentException::class.java) { Backup.decode(text.replace("\"version\":1", "\"version\":99")) }
        assertThrows(IllegalArgumentException::class.java) { Backup.decode("not json") }
        // the secure file (the AI key) is never read from a backup, even if someone puts it there
        assertEquals(emptySet<String>(), Backup.decode(text.replace("\"prefs\":{", "\"prefs\":{\"secure\":{},")).prefs.keys - setOf("dabir"))
    }
}
