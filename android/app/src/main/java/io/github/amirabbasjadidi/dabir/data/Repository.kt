package io.github.amirabbasjadidi.dabir.data

import io.github.amirabbasjadidi.dabir.core.Recurrence
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

val json = Json { ignoreUnknownKeys = true; explicitNulls = true; encodeDefaults = true }

fun nowStamp(): String = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC).format(Instant.now())
fun stamp(i: Instant): String = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC).format(i)
fun parseStamp(s: String): Instant = Instant.parse(s)

/** Reminder time for a local date + time on this device. */
fun remindAtFor(date: String?, time: String?, zone: ZoneId = ZoneId.systemDefault()): String? =
    if (date == null || time == null) null else stamp(LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(time)).atZone(zone).toInstant())

/** What the editor (or the agent) produces. [remindAtOverride] replaces the default "at the due time" reminder. */
data class TaskDraft(
    val title: String,
    val kind: String = "task",
    val notes: String = "",
    val person: String = "",
    val categoryId: String? = null,
    val dueDate: String? = null,
    val dueTime: String? = null,
    val remind: Boolean = true,
    val important: Boolean = false,
    val persistent: Boolean = false,
    val recurrence: Recurrence? = null,
    val remindAtOverride: String? = null,
    /** The main reminder rings as an alarm. */
    val alarm: Boolean = false,
    /** Extra reminders before the due time. */
    val alerts: List<Alert> = emptyList(),
)

/** An extra reminder [minutes] before the due time; [alarm] rings, otherwise a notification. */
data class Alert(val minutes: Int, val alarm: Boolean) {
    companion object {
        fun parse(s: String) = s.split(',').mapNotNull { Regex("""(\d+)([an])""").matchEntire(it.trim()) }
            .map { Alert(it.groupValues[1].toInt(), it.groupValues[2] == "a") }
        fun encode(l: List<Alert>) = l.filter { it.minutes > 0 }.distinctBy { it.minutes }.sortedByDescending { it.minutes }
            .joinToString(",") { "${it.minutes}${if (it.alarm) "a" else "n"}" }
    }
}

/** [history] with [date] appended when it differs from the last one. */
fun withDue(history: String, date: String?): String {
    val l = history.split(',').filter { it.isNotBlank() }
    return if (date == null || l.lastOrNull() == date) history else (l + date).joinToString(",")
}

fun TaskEntity.toDraft() = TaskDraft(title, kind, notes, person, categoryId, dueDate, dueTime, remindAt != null, important, persistent,
    recurrence?.let { json.decodeFromString(Recurrence.serializer(), it) },
    remindAtOverride = remindAt?.takeIf { it != remindAtFor(dueDate, dueTime) }, alarm = alarm, alerts = Alert.parse(alertsBefore))

/** Callback so the repository can (re)schedule reminders without depending on Android classes. */
fun interface ReminderSink {
    fun onTaskChanged(task: TaskEntity)
}

/** Snapshot-based undo of a local action: restore the old rows, delete rows the action created. */
data class Undo(val restore: List<TaskEntity> = emptyList(), val created: List<String> = emptyList(),
                val createdCategories: List<String> = emptyList()) {
    /** Two undos in one: the first snapshot of a row wins (it is the state before both). */
    operator fun plus(o: Undo) = Undo(restore + o.restore.filter { r -> restore.none { it.id == r.id } }, created + o.created,
        createdCategories + o.createdCategories)
    val isEmpty get() = restore.isEmpty() && created.isEmpty() && createdCategories.isEmpty()
}

/** What the agent needs from the task store (the Room repository on the phone, a fake in JVM tests). */
interface TaskStore {
    suspend fun all(): List<TaskEntity>
    suspend fun get(id: String): TaskEntity?
    suspend fun categories(): List<CategoryEntity>
    suspend fun add(d: TaskDraft): TaskEntity
    suspend fun edit(id: String, d: TaskDraft): TaskEntity?
    suspend fun complete(id: String, today: LocalDate = LocalDate.now()): Undo?
    suspend fun delete(id: String): Undo?
    suspend fun addCategory(name: String): CategoryEntity
    suspend fun undo(u: Undo)
}

/** The task store: every change goes to Room at once and to the reminder scheduler. Fully offline. */
class Repository(private val db: AppDatabase, private val reminders: ReminderSink) : TaskStore {
    private val dao = db.tasks()
    val tasks: Flow<List<TaskEntity>> = dao.observeAll()
    val categories: Flow<List<CategoryEntity>> = dao.observeCategories()

    override suspend fun get(id: String) = dao.get(id)
    override suspend fun all() = dao.all()
    override suspend fun categories() = dao.categories()
    suspend fun allOpen() = dao.all().filter { it.doneAt == null }

    private suspend fun save(t: TaskEntity) {
        val after = t.copy(dueHistory = withDue(t.dueHistory.ifEmpty { dao.get(t.id)?.dueHistory.orEmpty() }, t.dueDate))
        dao.upsert(after)
        reminders.onTaskChanged(after)
    }

    /** Bulk changes from the task list's selection: one Undo for all. */
    suspend fun bulk(ids: Collection<String>, change: (TaskEntity) -> TaskEntity?): Undo {
        val before = ids.mapNotNull { dao.get(it) }.filter { it.deletedAt == null }
        val changed = before.mapNotNull { b -> change(b)?.takeIf { it != b }?.also { save(it.copy(updatedAt = nowStamp())) }?.let { b } }
        return Undo(changed)
    }

    private fun entity(d: TaskDraft, id: String, createdAt: String) = TaskEntity(
        id = id, kind = d.kind, title = d.title.trim(), notes = d.notes, person = d.person, categoryId = d.categoryId,
        dueDate = d.dueDate, dueTime = d.dueTime,
        remindAt = d.remindAtOverride ?: if (d.remind) remindAtFor(d.dueDate, d.dueTime) else null,
        important = d.important, persistent = d.persistent, alarm = d.alarm, alertsBefore = Alert.encode(d.alerts),
        recurrence = d.recurrence?.let { json.encodeToString(Recurrence.serializer(), it) }, createdAt = createdAt, updatedAt = nowStamp(),
    )

    override suspend fun add(d: TaskDraft): TaskEntity = entity(d, UUID.randomUUID().toString(), nowStamp()).also { save(it) }

    override suspend fun edit(id: String, d: TaskDraft): TaskEntity? {
        val before = dao.get(id) ?: return null
        return entity(d, id, before.createdAt).copy(doneAt = before.doneAt).also { save(it) }
    }

    /** Marks done. A recurring task gets its next occurrence. */
    override suspend fun complete(id: String, today: LocalDate): Undo? {
        val before = dao.get(id) ?: return null
        if (before.doneAt != null) return null
        val now = nowStamp()
        save(before.copy(doneAt = now, updatedAt = now))
        val rec = before.recurrence?.let { json.decodeFromString(Recurrence.serializer(), it) } ?: return Undo(listOf(before))
        val nextDate = rec.nextAfter(before.dueDate?.let(LocalDate::parse) ?: today, today).toString()
        val next = add(before.toDraft().copy(dueDate = nextDate, remindAtOverride = null))
        return Undo(listOf(before), listOf(next.id))
    }

    /** Moves open tasks to [date], keeping their time and reminder (evening review). One undo for all. */
    suspend fun moveTo(ids: List<String>, date: LocalDate): Undo {
        val before = ids.mapNotNull { dao.get(it) }.filter { it.doneAt == null && it.deletedAt == null }
        for (t in before) {
            val d = date.toString()
            save(t.copy(dueDate = d, remindAt = if (t.remindAt != null) remindAtFor(d, t.dueTime) ?: t.remindAt else null, updatedAt = nowStamp()))
        }
        return Undo(before)
    }

    suspend fun uncomplete(id: String) {
        val before = dao.get(id) ?: return
        save(before.copy(doneAt = null, updatedAt = nowStamp()))
    }

    override suspend fun delete(id: String): Undo? {
        val before = dao.get(id) ?: return null
        val now = nowStamp()
        save(before.copy(deletedAt = now, updatedAt = now))
        return Undo(listOf(before))
    }

    override suspend fun addCategory(name: String): CategoryEntity {
        val c = CategoryEntity(UUID.randomUUID().toString(), name.trim().take(64), position = dao.categories().size, updatedAt = nowStamp())
        dao.upsertCategories(listOf(c))
        return c
    }

    suspend fun renameCategory(id: String, name: String) {
        dao.categories().firstOrNull { it.id == id }?.let { dao.upsertCategories(listOf(it.copy(name = name.trim().take(64), updatedAt = nowStamp()))) }
    }

    suspend fun deleteCategory(id: String) {
        dao.categories().firstOrNull { it.id == id }?.let { dao.upsertCategories(listOf(it.copy(deletedAt = nowStamp()))) }
    }

    /** First run: the default categories in the app's language. */
    suspend fun seedCategories(lang: String) {
        if (dao.anyCategory() == 0) DEFAULT_CATEGORIES.getValue(lang).forEach { addCategory(it) }
    }

    /** After a language change: default categories the user has not renamed follow the new language. */
    suspend fun translateCategories(lang: String) {
        val to = DEFAULT_CATEGORIES.getValue(lang)
        val names = dao.categories().map { it.name }.toSet()
        dao.categories().forEach { c ->
            DEFAULT_CATEGORIES.values.firstNotNullOfOrNull { l -> l.indexOf(c.name).takeIf { it >= 0 } }
                ?.let { i -> if (to[i] != c.name && to[i] !in names) renameCategory(c.id, to[i]) }
        }
    }

    override suspend fun undo(u: Undo) {
        u.created.forEach { delete(it) }
        u.createdCategories.forEach { deleteCategory(it) }
        u.restore.forEach { save(it.copy(updatedAt = nowStamp())) } // also brings back a deleted row
    }

    /** Everything, for a backup (done and deleted rows too). */
    suspend fun everything() = dao.everything() to dao.everyCategory()

    /** Replaces every task and category with a backup's, and reminders with theirs. */
    suspend fun restore(tasks: List<TaskEntity>, categories: List<CategoryEntity>) {
        dao.everything().forEach { reminders.onTaskChanged(it.copy(deletedAt = it.deletedAt ?: nowStamp())) } // cancels its reminders
        dao.clearTasks(); dao.clearCategories()
        dao.upsertCategories(categories)
        dao.upsertAll(tasks)
        tasks.forEach(reminders::onTaskChanged)
    }

    suspend fun wipe() {
        dao.clearTasks(); dao.clearCategories()
    }
}

/** Default categories per language, index-aligned so a language change can translate them. */
val DEFAULT_CATEGORIES = mapOf("fa" to listOf("کار", "شخصی"), "en" to listOf("Work", "Personal"))
