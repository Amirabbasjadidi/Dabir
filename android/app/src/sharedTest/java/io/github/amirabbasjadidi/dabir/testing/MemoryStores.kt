package io.github.amirabbasjadidi.dabir.testing

import io.github.amirabbasjadidi.dabir.agent.ConversationStore
import io.github.amirabbasjadidi.dabir.core.Recurrence
import io.github.amirabbasjadidi.dabir.data.Alert
import io.github.amirabbasjadidi.dabir.data.CategoryEntity
import io.github.amirabbasjadidi.dabir.data.TaskDraft
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.data.TaskStore
import io.github.amirabbasjadidi.dabir.data.Undo
import io.github.amirabbasjadidi.dabir.data.json
import io.github.amirabbasjadidi.dabir.data.nowStamp
import io.github.amirabbasjadidi.dabir.data.remindAtFor
import io.github.amirabbasjadidi.dabir.data.toDraft
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.util.UUID

/** An in-memory task store with the same rules as the Room repository (for JVM tests). */
class MemoryStore(categories: List<String> = listOf("کارخونه", "ماهگون", "شخصی")) : TaskStore {
    val tasks = linkedMapOf<String, TaskEntity>()
    val cats = categories.mapIndexed { i, n -> CategoryEntity("c$i", n, position = i, updatedAt = "") }.toMutableList()

    override suspend fun all() = tasks.values.toList()
    override suspend fun get(id: String) = tasks[id]
    override suspend fun categories() = cats.filter { it.deletedAt == null }

    private fun entity(d: TaskDraft, id: String, created: String) = TaskEntity(id, d.kind, d.title, d.notes, d.person, d.categoryId, d.dueDate, d.dueTime,
        d.remindAtOverride ?: if (d.remind) remindAtFor(d.dueDate, d.dueTime) else null, d.important, d.persistent,
        d.recurrence?.let { json.encodeToString(Recurrence.serializer(), it) }, createdAt = created, updatedAt = nowStamp(),
        alarm = d.alarm, alertsBefore = Alert.encode(d.alerts))

    override suspend fun add(d: TaskDraft) = entity(d, UUID.randomUUID().toString(), nowStamp()).also { tasks[it.id] = it }
    override suspend fun edit(id: String, d: TaskDraft) = tasks[id]?.let { b -> entity(d, id, b.createdAt).copy(doneAt = b.doneAt).also { tasks[id] = it } }

    override suspend fun complete(id: String, today: LocalDate): Undo? {
        val b = tasks[id]?.takeIf { it.doneAt == null } ?: return null
        tasks[id] = b.copy(doneAt = nowStamp())
        val rec = b.recurrence?.let { json.decodeFromString(Recurrence.serializer(), it) } ?: return Undo(listOf(b))
        val next = add(b.toDraft().copy(dueDate = rec.nextAfter(b.dueDate?.let(LocalDate::parse) ?: today, today).toString(), remindAtOverride = null))
        return Undo(listOf(b), listOf(next.id))
    }

    override suspend fun delete(id: String): Undo? {
        val b = tasks[id] ?: return null
        tasks[id] = b.copy(deletedAt = nowStamp())
        return Undo(listOf(b))
    }

    override suspend fun addCategory(name: String) = CategoryEntity(UUID.randomUUID().toString(), name, position = cats.size, updatedAt = "").also { cats += it }

    override suspend fun undo(u: Undo) {
        u.created.forEach { delete(it) }
        u.createdCategories.forEach { id -> cats.replaceAll { if (it.id == id) it.copy(deletedAt = nowStamp()) else it } }
        u.restore.forEach { tasks[it.id] = it }
    }

    fun live() = tasks.values.filter { it.deletedAt == null }
}

class MemoryConversations : ConversationStore {
    val saved = mutableMapOf<String, List<JsonObject>>()
    override suspend fun load(id: String, maxIdleMs: Long) = saved[id]
    override suspend fun save(id: String, mode: String, messages: List<JsonObject>) { saved[id] = messages }
}
