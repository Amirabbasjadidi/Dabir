package io.github.amirabbasjadidi.dabir.agent

import io.github.amirabbasjadidi.dabir.core.Recurrence
import io.github.amirabbasjadidi.dabir.data.Alert
import io.github.amirabbasjadidi.dabir.data.CategoryEntity
import io.github.amirabbasjadidi.dabir.data.TaskDraft
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.data.TaskStore
import io.github.amirabbasjadidi.dabir.data.Undo
import io.github.amirabbasjadidi.dabir.data.toDraft
import io.github.amirabbasjadidi.dabir.data.parseStamp
import io.github.amirabbasjadidi.dabir.data.remindAtFor
import io.github.amirabbasjadidi.dabir.data.stamp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

class ToolError(message: String) : Exception(message)

/** The agent's tools (OpenAI function schema) and how they run on the local task store. Ported from the server. */
object Tools {
    val WEEKDAYS = mapOf("mon" to 0, "tue" to 1, "wed" to 2, "thu" to 3, "fri" to 4, "sat" to 5, "sun" to 6)
    val MUTATING = setOf("add_task", "complete_task", "reschedule_task", "update_task", "delete_task", "add_followup", "add_idea", "add_category")

    private fun str(desc: String) = buildJsonObject { put("type", "string"); put("description", desc) }
    private fun plain(type: String) = buildJsonObject { put("type", type) }
    private val WHEN = mapOf(
        "date" to str("YYYY-MM-DD (Gregorian, from the table)"),
        "time" to str("HH:MM, 24-hour"),
        "in_minutes" to buildJsonObject { put("type", "integer"); put("description", "Relative time from now in minutes (e.g. 15 for 'in a quarter of an hour')") },
    )
    private val RECUR = buildJsonObject {
        put("type", "object"); put("description", "Repeat rule")
        putJsonObject("properties") {
            putJsonObject("freq") { put("type", "string"); putJsonArray("enum") { listOf("daily", "weekly", "monthly", "yearly").forEach { add(JsonPrimitive(it)) } } }
            put("interval", plain("integer"))
            putJsonObject("weekdays") { put("type", "array"); putJsonObject("items") { put("type", "string"); putJsonArray("enum") { WEEKDAYS.keys.forEach { add(JsonPrimitive(it)) } } } }
        }
        putJsonArray("required") { add(JsonPrimitive("freq")) }
    }

    private fun fn(name: String, desc: String, props: Map<String, JsonElement>, required: List<String> = emptyList()) = buildJsonObject {
        put("type", "function")
        putJsonObject("function") {
            put("name", name); put("description", desc)
            putJsonObject("parameters") {
                put("type", "object"); put("properties", JsonObject(props))
                putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
                put("additionalProperties", false)
            }
        }
    }

    private val ALARM = buildJsonObject { put("type", "boolean"); put("description", "The reminder rings like an alarm clock (full screen, alarm sound, also in Do Not Disturb) instead of a notification") }
    private val EXTRA = buildJsonObject {
        put("type", "array"); put("description", "More reminders before the time, e.g. an hour and 15 minutes before a meeting (replaces the existing extra ones)")
        putJsonObject("items") {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("minutes_before") { put("type", "integer") }
                putJsonObject("alarm") { put("type", "boolean") }
            }
            putJsonArray("required") { add(JsonPrimitive("minutes_before")) }
        }
    }

    /** The extra_reminders argument. */
    fun extras(v: JsonElement?): List<Alert> = (v as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val m = (o["minutes_before"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 1..10080 } ?: return@mapNotNull null
        Alert(m, (o["alarm"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    val SCHEMA: JsonArray = buildJsonArray {
        add(fn("add_task", "Add a task (optionally with a time, reminder and repetition).", mapOf(
            "title" to plain("string")) + WHEN + mapOf(
            "category" to str("Category name"), "important" to plain("boolean"),
            "persistent" to buildJsonObject { put("type", "boolean"); put("description", "Keep reminding until done") },
            "remind_before_minutes" to buildJsonObject { put("type", "integer"); put("description", "Remind this many minutes before the time (default 0)") },
            "alarm" to ALARM, "extra_reminders" to EXTRA,
            "no_reminder" to plain("boolean"), "recurrence" to RECUR, "notes" to plain("string")), listOf("title")))
        add(fn("find_tasks", "Find the user's tasks by words in the title and/or a view. Returns ids.", mapOf(
            "query" to plain("string"),
            "view" to buildJsonObject { put("type", "string"); putJsonArray("enum") {
                listOf("today", "tomorrow", "overdue", "upcoming", "someday", "ideas", "followups", "done", "open").forEach { add(JsonPrimitive(it)) } } })))
        add(fn("complete_task", "Mark a task done.", mapOf("task_id" to plain("string")), listOf("task_id")))
        add(fn("reschedule_task", "Move a task to another day and/or time. Without date/time/in_minutes it becomes 'someday'.",
            mapOf("task_id" to plain("string")) + WHEN, listOf("task_id")))
        add(fn("update_task", "Change a task's title, category, importance, repetition or notes.", mapOf(
            "task_id" to plain("string"), "title" to plain("string"), "category" to plain("string"), "important" to plain("boolean"),
            "persistent" to plain("boolean"), "alarm" to ALARM, "extra_reminders" to EXTRA, "recurrence" to RECUR, "notes" to plain("string")), listOf("task_id")))
        add(fn("delete_task", "Delete a task.", mapOf("task_id" to plain("string")), listOf("task_id")))
        add(fn("add_followup", "Track a promise someone else made, to check on the due day.",
            mapOf("person" to plain("string"), "what" to plain("string")) + WHEN, listOf("person", "what")))
        add(fn("add_idea", "Save an idea to the idea inbox.", mapOf("text" to plain("string")), listOf("text")))
        add(fn("add_category", "Create a category.", mapOf("name" to plain("string")), listOf("name")))
        add(fn("weekly_report", "What the user got done in the last 7 days and what is still open.", emptyMap()))
    }

    fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
    fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toInt() }
}

/**
 * Runs tool calls for one agent turn. In dry-run (plan) mode changes are validated, not saved; the confirmed plan is
 * applied later with dryRun = false. [undo] collects everything this runner changed, for one Undo.
 */
class ToolRunner(
    private val store: TaskStore,
    private val zone: ZoneId,
    private val morningTime: String,
    private val now: () -> LocalDateTime = { LocalDateTime.now(zone) },
) {
    var undo = Undo()
        private set

    private fun today() = now().toLocalDate()

    private fun whenOf(a: JsonObject): Pair<String?, String?> = with(Tools) {
        a.i("in_minutes")?.let { m -> val at = now().plusMinutes(m.toLong()); return at.toLocalDate().toString() to "%02d:%02d".format(at.hour, at.minute) }
        var d = a.s("date")
        val t = a.s("time")
        if (d != null) {
            val day = try { LocalDate.parse(d) } catch (e: DateTimeParseException) { throw ToolError("bad date '$d'; use YYYY-MM-DD") }
            // A Jalali date passed as Gregorian (1405-09-27) parses fine; reject years far from now.
            if (day.year !in today().year - 1..today().year + 10) throw ToolError("bad date '$d'; use the Gregorian date from the table")
        }
        if (t != null && !Regex("([01]\\d|2[0-3]):[0-5]\\d").matches(t)) throw ToolError("bad time '$t'; use HH:MM")
        if (t != null && d == null) d = if (LocalTime.parse(t) <= now().toLocalTime()) today().plusDays(1).toString() else today().toString() // "at 9" said at 10 = tomorrow
        d to t
    }

    private fun recurrence(r: JsonElement?): Recurrence? = with(Tools) {
        val o = r as? JsonObject ?: return null
        val freq = o.s("freq")?.takeIf { it in setOf("daily", "weekly", "monthly", "yearly") } ?: return null
        val days = (o["weekdays"] as? JsonArray)?.mapNotNull { WEEKDAYS[(it as? JsonPrimitive)?.contentOrNull] }?.takeIf { it.isNotEmpty() }
        Recurrence(freq, o.i("interval")?.coerceAtLeast(1) ?: 1, days)
    }

    private suspend fun categoryId(name: String?): String? {
        if (name.isNullOrBlank()) return null
        return store.categories().firstOrNull { it.name == name.trim() }?.id ?: throw ToolError("no category named '$name'")
    }

    private fun short(t: TaskEntity) = buildJsonObject {
        put("id", t.id); put("title", t.title); put("kind", t.kind)
        if (t.person.isNotBlank()) put("person", t.person)
        t.dueDate?.let { put("due_date", it); put("due_jalali", Prompt.jalali(LocalDate.parse(it), "fa")) }
        t.dueTime?.let { put("due_time", it) }
        if (t.important) put("important", true)
        t.doneAt?.let { put("done_at", it) }
    }

    private suspend fun owned(id: String?): TaskEntity =
        id?.let { store.get(it) }?.takeIf { it.deletedAt == null } ?: throw ToolError("no task with that id; use find_tasks first")

    private suspend fun draft(a: JsonObject, kind: String): TaskDraft = with(Tools) {
        val (d, t) = whenOf(a)
        val title = a.s("title") ?: a.s("what") ?: a.s("text") ?: throw ToolError(if (kind == "task") "title is required" else "text is required")
        var remindAt: String? = null
        var remind = false
        if (d != null && t != null && !a.b("no_reminder")) {
            remind = true
            val before = a.i("remind_before_minutes") ?: 0
            if (before > 0) remindAt = stamp(parseStamp(remindAtFor(d, t, zone)!!).minusSeconds(before * 60L))
        } else if (kind == "followup" && d != null) {
            remind = true
            remindAt = remindAtFor(d, morningTime, zone) // follow-ups prompt on the due day's morning
        }
        TaskDraft(title.trim(), kind, a.s("notes").orEmpty(), a.s("person").orEmpty(), if (kind == "task") categoryId(a.s("category")) else null,
            d, t, remind, a.b("important"), a.b("persistent"), recurrence(a["recurrence"]), remindAt,
            alarm = a.b("alarm"), alerts = if (d != null && t != null) extras(a["extra_reminders"]) else emptyList())
    }

    private fun preview(d: TaskDraft, id: String = "new") = short(TaskEntity(id, d.kind, d.title, person = d.person, dueDate = d.dueDate,
        dueTime = d.dueTime, important = d.important, createdAt = "", updatedAt = ""))

    private fun pending(task: JsonObject? = null) = buildJsonObject { put("status", "pending_confirmation"); task?.let { put("task", it) } }

    private fun list(view: String, all: List<TaskEntity>): List<TaskEntity> {
        val t = today().toString(); val tm = today().plusDays(1).toString()
        val open = all.filter { it.doneAt == null && it.kind != "idea" }
        return when (view) {
            "today" -> open.filter { it.dueDate == t }
            "tomorrow" -> open.filter { it.dueDate == tm }
            "overdue" -> open.filter { it.dueDate != null && it.dueDate < t }
            "upcoming" -> open.filter { it.dueDate != null && it.dueDate > t }
            "someday" -> open.filter { it.dueDate == null }
            "ideas" -> all.filter { it.kind == "idea" && it.doneAt == null }
            "followups" -> all.filter { it.kind == "followup" && it.doneAt == null }
            "done" -> all.filter { it.doneAt != null }.sortedByDescending { it.doneAt }
            else -> all.filter { it.doneAt == null }
        }
    }

    suspend fun run(name: String, a: JsonObject, dryRun: Boolean): JsonObject = with(Tools) {
        when (name) {
            "find_tasks" -> {
                var rows = list(a.s("view") ?: "open", store.all().filter { it.deletedAt == null })
                a.s("query")?.trim()?.let { q ->
                    val words = q.split(Regex("\\s+")).filter { it.length > 1 }
                    rows = rows.filter { r -> words.any { it in r.title || it in r.person } }.ifEmpty { rows.filter { q in it.title } }
                }
                buildJsonObject { put("tasks", JsonArray(rows.take(30).map(::short))); put("count", rows.size) }
            }
            "weekly_report" -> {
                val since = Instant.now().minusSeconds(7 * 86400L)
                val all = store.all().filter { it.deletedAt == null }
                val done = all.filter { it.doneAt != null && parseStamp(it.doneAt) >= since }
                buildJsonObject {
                    put("done_count", done.size)
                    putJsonArray("done") { done.take(40).forEach { add(JsonPrimitive(it.title)) } }
                    put("open_today_or_overdue", list("today", all).size + list("overdue", all).size)
                }
            }
            "add_task", "add_followup", "add_idea" -> {
                val d = draft(a, when (name) { "add_followup" -> "followup"; "add_idea" -> "idea"; else -> "task" })
                if (dryRun) return pending(preview(d))
                val t = store.add(d)
                undo += Undo(created = listOf(t.id))
                buildJsonObject { put("status", "added"); put("task", short(t)) }
            }
            "add_category" -> {
                val n = a.s("name")?.trim()?.take(64) ?: throw ToolError("name is required")
                if (dryRun) return pending()
                if (store.categories().any { it.name == n }) return buildJsonObject { put("status", "exists") }
                val c: CategoryEntity = store.addCategory(n)
                undo += Undo(createdCategories = listOf(c.id))
                buildJsonObject { put("status", "added") }
            }
            "complete_task" -> {
                val t = owned(a.s("task_id"))
                if (t.doneAt != null) return buildJsonObject { put("status", "already_done"); put("task", short(t)) }
                if (dryRun) return pending(short(t))
                store.complete(t.id, today())?.let { undo += it }
                buildJsonObject { put("status", "done"); put("task", short(store.get(t.id)!!)) }
            }
            "delete_task" -> {
                val t = owned(a.s("task_id"))
                if (dryRun) return pending(short(t))
                store.delete(t.id)?.let { undo += it }
                buildJsonObject { put("status", "deleted"); put("task", short(t)) }
            }
            "reschedule_task", "update_task" -> {
                val t = owned(a.s("task_id"))
                var d = t.toDraft()
                if (name == "reschedule_task") {
                    val (day, time) = whenOf(a)
                    d = d.copy(dueDate = day, dueTime = time, remind = day != null && time != null, remindAtOverride = null)
                } else {
                    a.s("title")?.let { d = d.copy(title = it) }
                    if ("important" in a) d = d.copy(important = a.b("important"))
                    if ("persistent" in a) d = d.copy(persistent = a.b("persistent"))
                    if ("alarm" in a) d = d.copy(alarm = a.b("alarm"))
                    if ("extra_reminders" in a) d = d.copy(alerts = extras(a["extra_reminders"]))
                    if ("notes" in a) d = d.copy(notes = a.s("notes").orEmpty())
                    if ("category" in a) d = d.copy(categoryId = categoryId(a.s("category")))
                    if ("recurrence" in a) d = d.copy(recurrence = recurrence(a["recurrence"]))
                }
                if (dryRun) return pending(preview(d, t.id))
                undo += Undo(restore = listOf(t))
                buildJsonObject { put("status", "updated"); put("task", short(store.edit(t.id, d)!!)) }
            }
            else -> throw ToolError("unknown tool $name")
        }
    }
}
