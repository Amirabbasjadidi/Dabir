package io.github.amirabbasjadidi.dabir.agent

import io.github.amirabbasjadidi.dabir.agent.Tools.s
import io.github.amirabbasjadidi.dabir.ai.Provider
import io.github.amirabbasjadidi.dabir.core.Diacritics
import io.github.amirabbasjadidi.dabir.ai.ProviderException
import io.github.amirabbasjadidi.dabir.data.TaskStore
import io.github.amirabbasjadidi.dabir.data.Undo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/** Where conversations live (Room on the phone, a map in JVM tests). */
interface ConversationStore {
    /** Messages of [id], or null if unknown or older than [maxIdleMs] (0 = no limit). */
    suspend fun load(id: String, maxIdleMs: Long): List<JsonObject>?
    suspend fun save(id: String, mode: String, messages: List<JsonObject>)
}

data class Action(val tool: String, val args: JsonObject, val result: JsonObject, val summary: String)

data class AgentResult(
    val conversationId: String,
    /** What is shown: [speech] without short-vowel marks. */
    val reply: String,
    val actions: List<Action>,
    /** Everything this turn changed, for one Undo (apply/think modes); null when nothing changed. */
    val undo: Undo?,
    /** Plan mode: confirm with [Agent.apply]. */
    val planId: String?,
    val model: String?,
    /** What is read aloud: the reply as written, with the short-vowel marks tiny-ava uses ([Prompt.DIACRITICS_NOTE]). */
    val speech: String = reply,
)

/**
 * The assistant agent on the phone: system prompt, tools, a real tool loop, plans for voice/photo, and Undo.
 * Ported from the old server (docs/AGENT.md). mode: "apply" (text), "plan" (confirm card), "talk" (voice mode: asks, then
 * applies), "chat" (photo chat: written, asks, then applies), "think".
 */
class Agent(
    private val provider: Provider,
    private val store: TaskStore,
    private val conversations: ConversationStore,
    private val profile: () -> Prompt.Profile,
    private val thinkModel: () -> String,
    private val morningTime: () -> String,
    /** The model for turns that carry a photo (blank = the main model). */
    private val visionModel: () -> String = { "" },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val now: () -> LocalDateTime = { LocalDateTime.now(zone()) },
) {
    companion object {
        const val MAX_ROUNDS = 8
        const val MAX_HISTORY = 40
        const val PLAN_TTL_MS = 30 * 60 * 1000L
        /** The command bar's conversation ends after this much quiet; think-with-me keeps its own. */
        const val COMMAND_IDLE_MS = 30 * 60 * 1000L
        private val json = Json { ignoreUnknownKeys = true }
    }

    private class Plan(val actions: List<Action>, val at: Long)
    private val plans = mutableMapOf<String, Plan>()

    private fun runner() = ToolRunner(store, zone(), morningTime(), now)

    /**
     * The visible turns of [conversationId] (what the user said and the assistant's replies, without tool calls), so a
     * conversation started in the command bar continues in the full-screen chat with its history. Empty once it expired.
     */
    suspend fun transcript(conversationId: String, mode: String = "apply"): List<Pair<Boolean, String>> {
        val marks = profile().diacritics
        return conversations.load(conversationId, if (mode == "think") 0 else COMMAND_IDLE_MS).orEmpty().mapNotNull { m ->
            val role = (m["role"] as? JsonPrimitive)?.contentOrNull
            val text = (m["content"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if ((role == "user" || role == "assistant") && text.isNotEmpty()) (role == "user") to (if (role == "assistant" && marks) Diacritics.strip(text) else text) else null
        }
    }

    /** [image]: a photo the conversation is about. It is sent with every turn (the model sees it each time) but never stored. */
    suspend fun run(text: String, mode: String = "apply", conversationId: String? = null, image: ByteArray? = null): AgentResult {
        val p = profile()
        val lang = if (p.lang == "fa") "fa" else "en"
        val history = conversationId?.let { conversations.load(it, if (mode == "think") 0 else COMMAND_IDLE_MS) }
        val convId = if (history != null) conversationId else UUID.randomUUID().toString()
        val cats = store.categories().map { it.name }
        val messages = mutableListOf(Provider.message("system", Prompt.system(p, now(), cats, mode)))
        if (image != null) messages += Provider.imageMessage(Prompt.PHOTO_NOTE.getValue(lang), image, "image/jpeg")
        val kept = messages.size
        messages += history.orEmpty()
        messages += Provider.message("user", text)
        val tools = runner()
        val actions = mutableListOf<Action>()
        val seen = mutableSetOf<String>()
        var reply = ""
        var nudged = false
        var model: String? = null
        val chosen = if (mode == "think") thinkModel() else if (image != null) visionModel().ifBlank { null } else null
        for (round in 0 until MAX_ROUNDS) {
            val msg = try {
                provider.chat(messages, Tools.SCHEMA, mode, chosen).also { model = it.second }.first
            } catch (e: ProviderException) {
                if (actions.isNotEmpty()) break // partial work was done; report it instead of failing silently
                throw e
            }
            val calls = Provider.toolCalls(msg)
            messages += buildJsonObject {
                put("role", "assistant")
                put("content", msg["content"] ?: JsonNull)
                msg["tool_calls"]?.let { put("tool_calls", it) }
            }
            if (calls.isEmpty()) {
                reply = (msg["content"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
                if (reply.isNotEmpty() || nudged) break
                nudged = true
                messages += Provider.message("system", if (lang == "en") "Now reply to the user in one or two short spoken sentences."
                    else "حالا در یک یا دو جملهٔ کوتاه و گفتاری به کاربر جواب بده.")
                continue
            }
            for ((callId, name, raw) in calls) {
                val args = if (p.diacritics) Diacritics.strip(raw) else raw // task titles are stored as shown
                val key = "$name:${JsonObject(args.toSortedMap())}"
                val result = if (name in Tools.MUTATING && key in seen) {
                    buildJsonObject { put("status", "skipped_duplicate") } // never apply the same action twice
                } else {
                    seen += key
                    try {
                        tools.run(name, args, dryRun = mode == "plan")
                    } catch (e: ToolError) {
                        buildJsonObject { put("error", e.message) }
                    }
                }
                val status = (result["status"] as? JsonPrimitive)?.contentOrNull
                if (name in Tools.MUTATING && "error" !in result && status != "already_done" && status != "skipped_duplicate") {
                    actions += Action(name, args, result, summarize(name, args, result, lang))
                }
                messages += buildJsonObject { put("role", "tool"); put("tool_call_id", callId); put("content", result.toString()) }
            }
        }
        if (reply.isEmpty()) reply = actions.joinToString(if (lang == "fa") "؛ " else "; ") { it.summary }
            .ifEmpty { if (lang == "fa") "انجام شد." else "Done." }
        conversations.save(convId!!, mode, trim(messages.drop(kept)))
        var planId: String? = null
        if (mode == "plan") {
            val t = System.currentTimeMillis()
            plans.entries.removeAll { it.value.at < t - PLAN_TTL_MS }
            planId = UUID.randomUUID().toString()
            plans[planId] = Plan(actions.toList(), t)
        }
        return AgentResult(convId, if (p.diacritics) Diacritics.strip(reply) else reply, actions, tools.undo.takeUnless { it.isEmpty || mode == "plan" }, planId, model, speech = reply)
    }

    /** Applies a confirmed plan (all actions, or the [selected] indexes). Returns what was applied and one Undo. */
    suspend fun apply(planId: String, selected: Set<Int>? = null): Pair<List<Action>, Undo?> {
        val plan = plans.remove(planId) ?: return emptyList<Action>() to null
        val lang = if (profile().lang == "fa") "fa" else "en"
        val tools = runner()
        val applied = plan.actions.filterIndexed { i, _ -> selected == null || i in selected }.mapNotNull { a ->
            runCatching { tools.run(a.tool, a.args, dryRun = false) }.getOrNull()?.let { r -> a.copy(result = r, summary = summarize(a.tool, a.args, r, lang)) }
        }
        return applied to tools.undo.takeUnless { it.isEmpty }
    }

    /** Keep the tail, starting at a user message so no tool result is orphaned. */
    private fun trim(messages: List<JsonObject>): List<JsonObject> {
        if (messages.size <= MAX_HISTORY) return messages
        return messages.takeLast(MAX_HISTORY).dropWhile { (it["role"] as? JsonPrimitive)?.contentOrNull != "user" }
    }

    /** A one-line human description of an action, for confirmation cards and fallback replies. */
    fun summarize(tool: String, a: JsonObject, r: JsonObject, lang: String): String {
        val t = (r["task"] as? JsonObject) ?: JsonObject(emptyMap())
        val title = t.s("title") ?: a.s("title") ?: a.s("what") ?: a.s("text") ?: a.s("name") ?: ""
        val day = t.s("due_date")
        val shown = if (day != null && lang == "fa") Prompt.jalali(LocalDate.parse(day), "fa") else day
        val time = listOfNotNull(shown, t.s("due_time")).joinToString(" ")
        val verbs = if (lang == "fa") mapOf("add_task" to "افزودن", "add_followup" to "پیگیری", "add_idea" to "ایده", "add_category" to "دستهٔ جدید",
            "complete_task" to "انجام‌شده", "reschedule_task" to "جابه‌جایی", "update_task" to "ویرایش", "delete_task" to "حذف")
        else mapOf("add_task" to "Add", "add_followup" to "Follow up", "add_idea" to "Idea", "add_category" to "New category",
            "complete_task" to "Done", "reschedule_task" to "Move", "update_task" to "Edit", "delete_task" to "Delete")
        val who = a.s("person")?.let { "$it: " }.orEmpty()
        return "${verbs[tool] ?: tool}: $who$title" + if (time.isNotEmpty()) " — $time" else ""
    }

}
