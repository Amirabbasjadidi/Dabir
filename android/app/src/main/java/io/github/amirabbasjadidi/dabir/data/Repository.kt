package io.github.amirabbasjadidi.dabir.data

import io.github.amirabbasjadidi.dabir.core.Recurrence
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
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

/** What the editor produces. */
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
)

/** Server field names ↔ entity. */
private fun TaskEntity.fields(): Map<String, JsonElement> = mapOf(
    "kind" to JsonPrimitive(kind), "title" to JsonPrimitive(title), "notes" to JsonPrimitive(notes),
    "person" to JsonPrimitive(person), "category_id" to (categoryId?.let(::JsonPrimitive) ?: JsonNull),
    "due_date" to (dueDate?.let(::JsonPrimitive) ?: JsonNull), "due_time" to (dueTime?.let(::JsonPrimitive) ?: JsonNull),
    "remind_at" to (remindAt?.let(::JsonPrimitive) ?: JsonNull), "important" to JsonPrimitive(important),
    "persistent" to JsonPrimitive(persistent),
    "recurrence" to (recurrence?.let { json.parseToJsonElement(it) } ?: JsonNull),
    "done_at" to (doneAt?.let(::JsonPrimitive) ?: JsonNull),
)

private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

fun taskFromServer(o: JsonObject) = TaskEntity(
    id = o.str("id")!!, kind = o.str("kind") ?: "task", title = o.str("title") ?: "", notes = o.str("notes") ?: "",
    person = o.str("person") ?: "", categoryId = o.str("category_id"), dueDate = o.str("due_date"), dueTime = o.str("due_time"),
    remindAt = o.str("remind_at"), important = o["important"]?.jsonPrimitive?.booleanOrNull ?: false,
    persistent = o["persistent"]?.jsonPrimitive?.booleanOrNull ?: false,
    recurrence = o["recurrence"]?.takeIf { it !is JsonNull }?.toString(), doneAt = o.str("done_at"),
    createdAt = o.str("created_at") ?: nowStamp(), updatedAt = o.str("updated_at") ?: nowStamp(),
    deletedAt = o.str("deleted_at"), rev = o["rev"]?.jsonPrimitive?.longOrNull ?: 0,
)

fun categoryFromServer(o: JsonObject) = CategoryEntity(
    id = o.str("id")!!, name = o.str("name") ?: "", color = o.str("color") ?: "",
    position = o.str("position")?.toIntOrNull() ?: 0, updatedAt = o.str("updated_at") ?: nowStamp(),
    deletedAt = o.str("deleted_at"), rev = o["rev"]?.jsonPrimitive?.longOrNull ?: 0,
)

/** Callback so the repository can (re)schedule reminders without depending on Android classes. */
fun interface ReminderSink {
    fun onTaskChanged(task: TaskEntity)
}

/**
 * Local-first task store: every change is written to Room at once, queued in the outbox for sync, and passed to
 * the reminder scheduler. Works with the server off.
 */
class Repository(private val db: AppDatabase, private val reminders: ReminderSink) {
    private val dao = db.tasks()
    val tasks: Flow<List<TaskEntity>> = dao.observeAll()
    val categories: Flow<List<CategoryEntity>> = dao.observeCategories()
    val pending: Flow<Int> = dao.observeOutboxCount()

    suspend fun get(id: String) = dao.get(id)

    private suspend fun save(before: TaskEntity?, after: TaskEntity, op: String = "upsert") {
        dao.upsert(after)
        val patch = if (before == null || op == "delete") after.fields() else after.fields().filter { (k, v) -> before.fields()[k] != v }
        dao.enqueue(OutboxEntity(UUID.randomUUID().toString(), "task", after.id, op, JsonObject(patch).toString(),
            before?.rev?.takeIf { it > 0 }, after.updatedAt))
        reminders.onTaskChanged(after)
    }

    suspend fun add(d: TaskDraft): TaskEntity {
        val now = nowStamp()
        val t = TaskEntity(
            id = UUID.randomUUID().toString(), kind = d.kind, title = d.title.trim(), notes = d.notes, person = d.person,
            categoryId = d.categoryId, dueDate = d.dueDate, dueTime = d.dueTime,
            remindAt = if (d.remind) remindAtFor(d.dueDate, d.dueTime) else null, important = d.important, persistent = d.persistent,
            recurrence = d.recurrence?.let { json.encodeToString(Recurrence.serializer(), it) }, createdAt = now, updatedAt = now,
        )
        save(null, t)
        return t
    }

    suspend fun edit(id: String, d: TaskDraft): TaskEntity? {
        val before = dao.get(id) ?: return null
        val after = before.copy(
            title = d.title.trim(), kind = d.kind, notes = d.notes, person = d.person, categoryId = d.categoryId,
            dueDate = d.dueDate, dueTime = d.dueTime, remindAt = if (d.remind) remindAtFor(d.dueDate, d.dueTime) else null,
            important = d.important, persistent = d.persistent,
            recurrence = d.recurrence?.let { json.encodeToString(Recurrence.serializer(), it) }, updatedAt = nowStamp(),
        )
        save(before, after)
        return after
    }

    /** Marks done. A recurring task gets its next occurrence here (so reminders keep working offline). */
    suspend fun complete(id: String, today: LocalDate = LocalDate.now()): Undo? {
        val before = dao.get(id) ?: return null
        if (before.doneAt != null) return null
        val now = nowStamp()
        val after = before.copy(doneAt = now, updatedAt = now)
        val rec = before.recurrence?.let { json.decodeFromString(Recurrence.serializer(), it) }
        if (rec == null) {
            save(before, after)
            return Undo(listOf(before), emptyList())
        }
        dao.upsert(after)
        val patch = JsonObject(mapOf("done_at" to JsonPrimitive(now), "_next_created" to JsonPrimitive(true)))
        dao.enqueue(OutboxEntity(UUID.randomUUID().toString(), "task", id, "upsert", patch.toString(), before.rev.takeIf { it > 0 }, now))
        reminders.onTaskChanged(after)
        val nextDate = rec.nextAfter(before.dueDate?.let(LocalDate::parse) ?: today, today).toString()
        val next = add(TaskDraft(before.title, before.kind, before.notes, before.person, before.categoryId, nextDate, before.dueTime,
            before.remindAt != null, before.important, before.persistent, rec))
        return Undo(listOf(before), listOf(next.id))
    }

    /** Moves open tasks to [date], keeping their time and reminder (evening review). One undo for all. */
    suspend fun moveTo(ids: List<String>, date: LocalDate): Undo {
        val before = ids.mapNotNull { dao.get(it) }.filter { it.doneAt == null && it.deletedAt == null }
        for (t in before) {
            val d = date.toString()
            save(t, t.copy(dueDate = d, remindAt = if (t.remindAt != null) remindAtFor(d, t.dueTime) ?: t.remindAt else null, updatedAt = nowStamp()))
        }
        return Undo(before, emptyList())
    }

    suspend fun uncomplete(id: String) {
        val before = dao.get(id) ?: return
        save(before, before.copy(doneAt = null, updatedAt = nowStamp()))
    }

    suspend fun delete(id: String): Undo? {
        val before = dao.get(id) ?: return null
        val now = nowStamp()
        save(before, before.copy(deletedAt = now, updatedAt = now), op = "delete")
        return Undo(listOf(before), emptyList())
    }

    /** Snapshot-based undo of a local action: restore the old rows, delete rows the action created. */
    data class Undo(val restore: List<TaskEntity>, val created: List<String>)

    suspend fun undo(u: Undo) {
        u.created.forEach { delete(it) }
        for (old in u.restore) {
            val current = dao.get(old.id) ?: continue
            if (current.deletedAt != null) {
                // Deletes win on the server, so an undone delete comes back as a new task with the same content.
                add(TaskDraft(old.title, old.kind, old.notes, old.person, old.categoryId, old.dueDate, old.dueTime, old.remindAt != null,
                    old.important, old.persistent, old.recurrence?.let { json.decodeFromString(Recurrence.serializer(), it) }))
            } else {
                save(current, old.copy(updatedAt = nowStamp(), rev = current.rev))
            }
        }
    }

    /** Applies the server's rows (sync answer, agent results). Local rows with queued changes keep their local state. */
    suspend fun applyServer(tasks: List<JsonObject>, categories: List<JsonObject>) {
        val pendingIds = dao.outbox().map { it.entityId }.toSet()
        val rows = tasks.map(::taskFromServer)
        for (r in rows) {
            val local = dao.get(r.id)
            if (r.id in pendingIds && local != null) {
                dao.upsert(local.copy(rev = maxOf(local.rev, r.rev)))
            } else {
                dao.upsert(r)
                reminders.onTaskChanged(r)
            }
        }
        dao.upsertCategories(categories.map(::categoryFromServer))
    }

    suspend fun outbox() = dao.outbox()
    suspend fun ack(ids: List<String>) = dao.ack(ids)
    suspend fun allOpen() = dao.all().filter { it.doneAt == null }

    suspend fun wipe() {
        dao.clearOutbox(); dao.clearTasks(); dao.clearCategories()
    }

    companion object {
        fun parseObjects(arr: List<JsonElement>) = arr.map { it.jsonObject }
    }
}
