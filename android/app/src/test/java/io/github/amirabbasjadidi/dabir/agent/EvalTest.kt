package io.github.amirabbasjadidi.dabir.agent

import io.github.amirabbasjadidi.dabir.ai.AiConfig
import io.github.amirabbasjadidi.dabir.ai.Provider
import io.github.amirabbasjadidi.dabir.data.TaskDraft
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.testing.MemoryConversations
import io.github.amirabbasjadidi.dabir.testing.MemoryStore
import io.github.amirabbasjadidi.dabir.testing.MockAi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The evaluation set (src/test/resources/evals/cases.json): realistic Persian commands with checkable outcomes.
 * With AVALAI_API_KEY set it runs against the real API (base URL from DABIR_EVAL_BASE_URL, model from
 * DABIR_EVAL_MODEL) and fails on any failed case; without it, it runs against the rule-based mock, which only
 * checks the runner (the report is written either way to build/reports/evals.md).
 */
class EvalTest {
    private val zone = ZoneId.of("Asia/Tehran")
    private val weekdays = mapOf("mon" to 1, "tue" to 2, "wed" to 3, "thu" to 4, "fri" to 5, "sat" to 6, "sun" to 7)

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray)?.map { it.jsonPrimitive.content }

    private fun day(spec: String, today: LocalDate): String =
        if (spec.startsWith("next:")) today.plusDays(((weekdays.getValue(spec.substring(5)) - today.dayOfWeek.value + 7) % 7).let { if (it == 0) 7 else it }.toLong()).toString()
        else today.plusDays(spec.toLong()).toString()

    private fun checkTask(t: TaskEntity, e: JsonObject, today: LocalDate, now: LocalDateTime, cats: Map<String, String>): List<String> {
        val f = mutableListOf<String>()
        val title = t.title + " " + t.person
        e.s("title_has")?.let { if (it !in title) f += "title '${t.title}' lacks '$it'" }
        e.list("title_has_any")?.let { w -> if (w.none { it in title }) f += "title '${t.title}' lacks any of $w" }
        e.s("person_has")?.let { if (it !in title) f += "person/title '$title' lacks '$it'" }
        e.s("kind")?.let { if (t.kind != it) f += "kind ${t.kind} != $it" }
        e.s("due")?.let { if (t.dueDate != day(it, today)) f += "due ${t.dueDate} != ${day(it, today)}" }
        e.s("time")?.let { if (t.dueTime != it) f += "time ${t.dueTime} != $it" }
        e.s("recurrence")?.let { if (t.recurrence?.contains("\"$it\"") != true) f += "recurrence ${t.recurrence} != $it" }
        e.s("category")?.let { if (cats[t.categoryId] != it) f += "category ${cats[t.categoryId]} != $it" }
        (e["in_minutes"] as? JsonPrimitive)?.intOrNull?.let { m ->
            val got = t.dueDate?.let { LocalDateTime.parse("${it}T${t.dueTime ?: "00:00"}") }
            if (got == null || Duration.between(now.plusMinutes(m.toLong()), got).abs().seconds > 180) f += "due ${t.dueDate} ${t.dueTime} is not ~$m min from now"
        }
        return f
    }

    /** The checks of one case; empty = pass. */
    fun evaluate(case: JsonObject, r: AgentResult, after: List<TaskEntity>, seeded: Set<String>, today: LocalDate, now: LocalDateTime,
                 cats: Map<String, String>): List<String> {
        val exp = case["expect"]!!.jsonObject
        val f = mutableListOf<String>()
        val tools = r.actions.map { it.tool }
        if (r.reply.isBlank()) f += "empty reply"
        val question = "؟" in r.reply || "?" in r.reply
        fun names(k: String, o: JsonObject = exp) = (o[k] as? JsonArray)?.map { it.jsonObject.s("name")!! }.orEmpty()
        (exp["question_or"] as? JsonObject)?.let { q ->
            if (!question && !names("tools", q).all { it in tools }) f += "neither a question nor ${names("tools", q)}; tools=$tools"
            return f
        }
        if ((exp["question"] as? JsonPrimitive)?.booleanOrNull == true && !question) f += "expected a clarifying question"
        if ((exp["no_changes"] as? JsonPrimitive)?.booleanOrNull == true && tools.isNotEmpty()) f += "expected no changes, got $tools"
        names("tools").groupingBy { it }.eachCount().forEach { (n, c) -> if (tools.count { it == n } < c) f += "missing tool $n (got $tools)" }
        exp.list("not_tools")?.forEach { if (it in tools) f += "unexpected tool $it" }
        exp.list("reply_has_any")?.let { w -> if (w.none { it in r.reply }) f += "reply lacks any of $w" }
        exp.list("reply_has_all")?.let { w -> if (!w.all { it in r.reply }) f += "reply lacks some of $w" }
        val live = after.filter { it.deletedAt == null }
        val changed = live.filter { it.title !in seeded || it.updatedAt != it.createdAt }.ifEmpty { live }
        val wanted = listOfNotNull(exp["task"] as? JsonObject) + (exp["tasks"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
        for (e in wanted) {
            val titleOnly = JsonObject(e.filterKeys { it in setOf("title_has", "title_has_any", "person_has") })
            val candidates = changed.filter { checkTask(it, titleOnly, today, now, cats).isEmpty() }
            if (candidates.isEmpty()) { f += "no task matching $e"; continue }
            f += candidates.map { checkTask(it, e, today, now, cats) }.minBy { it.size }
        }
        exp.s("gone")?.let { g -> if (live.any { it.title == g }) f += "'$g' still exists" }
        return f
    }

    @Test fun evaluationSet() = runBlocking {
        val key = System.getenv("AVALAI_API_KEY").orEmpty()
        val real = key.isNotBlank()
        val server = if (real) null else MockWebServer().apply { dispatcher = MockAi(); start() }
        val base = System.getenv("DABIR_EVAL_BASE_URL") ?: if (real) AiConfig.DEFAULT_BASE_URL else server!!.url("/v1").toString()
        val cfg = AiConfig(baseUrl = base).let { c -> System.getenv("DABIR_EVAL_MODEL")?.let { c.copy(mainModel = it) } ?: c }
        val provider = Provider({ cfg }, { key.ifBlank { "mock" } })
        val cases = Json.parseToJsonElement(javaClass.getResource("/evals/cases.json")!!.readText()).jsonArray.map { it.jsonObject }
        val rows = mutableListOf<String>()
        var passed = 0
        for (case in cases) {
            val now = LocalDateTime.now(zone)
            val today = now.toLocalDate()
            val store = MemoryStore()
            val seeded = (case["seed"] as? JsonArray)?.map { it.jsonObject }.orEmpty().map { s ->
                store.add(TaskDraft(s.s("title")!!, dueDate = s.s("due")?.let { day(it, today) }, dueTime = s.s("time"),
                    important = (s["important"] as? JsonPrimitive)?.booleanOrNull == true)).title
            }.toSet()
            val agent = Agent(provider, store, MemoryConversations(),
                profile = { Prompt.Profile("سارا", case.s("lang") ?: "fa", "friendly", emptyList(), zone.id) },
                thinkModel = { cfg.thinkModel }, morningTime = { "08:00" }, zone = { zone })
            val (fails, result) = try {
                val r = agent.run(case.s("text")!!)
                evaluate(case, r, store.all(), seeded, today, now, store.cats.associate { it.id to it.name }) to r
            } catch (e: Exception) {
                listOf("error: $e") to null
            }
            if (fails.isEmpty()) passed++
            val tools = result?.actions?.joinToString("<br>") { "${it.tool}(${it.args})" }.orEmpty().take(200)
            val detail = if (fails.isEmpty()) result!!.reply.replace("\n", " ").take(160) else fails.joinToString("; ").take(300)
            rows += "| ${case.s("id")} | ${if (fails.isEmpty()) "pass" else "FAIL"} | $tools | $detail |"
        }
        server?.close()
        val report = "# Dabir evaluation (${if (real) "real API, ${cfg.mainModel}" else "mock"}): $passed/${cases.size} passed\n\n" +
            "| case | result | tools | reply / failures |\n|---|---|---|---|\n" + rows.joinToString("\n") + "\n"
        File("build/reports").mkdirs()
        File("build/reports/evals.md").writeText(report)
        println(report)
        if (real) assertEquals("failed eval cases, see build/reports/evals.md", cases.size, passed)
        else assertTrue("the mock should pass the simple cases", passed >= 3)
    }

    @Test fun checksCatchWrongAnswers() {
        val today = LocalDate.of(2026, 12, 17)
        val now = today.atTime(10, 0)
        val case = Json.parseToJsonElement("""{"expect": {"tools": [{"name": "add_task"}], "task": {"title_has": "آرش", "due": "+1", "time": "17:00"}}}""").jsonObject
        fun task(time: String) = TaskEntity("1", "task", "جلسه با آرش", dueDate = "2026-12-18", dueTime = time, createdAt = "a", updatedAt = "a")
        val action = Action("add_task", JsonObject(emptyMap()), JsonObject(emptyMap()), "")
        val r = AgentResult("c", "باشه", listOf(action), null, null, null)
        assertEquals(emptyList<String>(), evaluate(case, r, listOf(task("17:00")), emptySet(), today, now, emptyMap()))
        assertEquals(listOf("time 16:00 != 17:00"), evaluate(case, r, listOf(task("16:00")), emptySet(), today, now, emptyMap()))
        assertEquals("2026-12-23", day("next:wed", today))
        assertEquals("2026-12-24", day("next:thu", today)) // today is Thursday: next week's
    }
}
