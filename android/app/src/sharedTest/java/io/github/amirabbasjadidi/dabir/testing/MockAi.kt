package io.github.amirabbasjadidi.dabir.testing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * A small OpenAI-compatible mock (MockWebServer dispatcher), ported from the old Python mock provider.
 * A scripted queue wins; otherwise simple rules understand "add …", "what's left?" and "I did …" in Persian and
 * English. A model name containing "slow" answers after 30 s, one containing "broken" returns HTTP 500, and the key
 * "bad-key" gets 401. Audio carries its transcript after "DABIR-TRANSCRIPT:".
 */
class MockAi : Dispatcher() {
    val script = ConcurrentLinkedQueue<JsonObject>()
    /** Every chat call: {"model": …, "messages": […]}; STT calls: {"path": "stt", "prompt": …}. */
    val requests = CopyOnWriteArrayList<JsonObject>()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        const val NOTEBOOK_DEFAULT = "خرید شیر\nزنگ به کیان فردا ساعت ۱۰"
        const val TRANSCRIPT_MARKER = "DABIR-TRANSCRIPT:"
        /** The models AvalAI's /audio/transcriptions takes; any other gets its 400 "not supported by the … endpoint". */
        val STT_ACCEPTED = setOf("gpt-4o-mini-transcribe", "gpt-4o-transcribe", "gpt-4o-transcribe-diarize", "whisper-1",
            "groq.whisper-large-v3", "groq.whisper-large-v3-turbo", "scribe_v1", "scribe_v2")
        /** MPEG-1 Layer III frames at 128 kbit/s: 4 × 418 bytes ≈ 104 ms. */
        val SILENT_MP3: ByteArray = ByteArray(418 * 4).also { b -> for (f in 0 until 4) { b[f * 418] = 0xFF.toByte(); b[f * 418 + 1] = 0xFB.toByte(); b[f * 418 + 2] = 0x90.toByte(); b[f * 418 + 3] = 0x64 } }

        fun call(name: String, args: JsonObject): JsonObject = buildJsonObject {
            put("role", "assistant"); put("content", JsonNull)
            putJsonArray("tool_calls") {
                add(buildJsonObject {
                    put("id", "call_" + UUID.randomUUID().toString().take(8)); put("type", "function")
                    putJsonObject("function") { put("name", name); put("arguments", args.toString()) }
                })
            }
        }

        fun calls(vararg c: Pair<String, JsonObject>): JsonObject = buildJsonObject {
            put("role", "assistant"); put("content", JsonNull)
            put("tool_calls", JsonArray(c.map { (name, args) ->
                buildJsonObject {
                    put("id", "call_" + UUID.randomUUID().toString().take(8)); put("type", "function")
                    putJsonObject("function") { put("name", name); put("arguments", args.toString()) }
                }
            }))
        }

        fun say(text: String): JsonObject = buildJsonObject { put("role", "assistant"); put("content", text) }

        private fun digits(s: String) = s.map { c ->
            when (c) { in '۰'..'۹' -> '0' + (c - '۰'); in '٠'..'٩' -> '0' + (c - '٠'); else -> c }
        }.joinToString("")

        private fun tableDate(system: String, offset: Int) =
            Regex("\\| \\+$offset \\| [^|]+ \\| (\\d{4}-\\d{2}-\\d{2}) \\|").find(system)?.groupValues?.get(1)

        private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

        /** The rule-based stand-in for a model. */
        fun rules(messages: List<JsonObject>): JsonObject {
            val system = messages.firstOrNull()?.takeIf { it.str("role") == "system" }?.str("content").orEmpty()
            val fa = "دبیر" in system && "You are" !in system
            val lastUserMsg = messages.lastOrNull { it.str("role") == "user" }
            val lastUser = lastUserMsg?.str("content") ?: (lastUserMsg?.get("content") as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.str("text") }?.joinToString(" ").orEmpty()
            val text = digits(lastUser)
            val last = messages.last()
            if (last.str("role") == "tool") {
                val result = json.parseToJsonElement(last.str("content")!!).jsonObject
                val callMsg = messages.last { it.str("role") == "assistant" && it["tool_calls"] is JsonArray }
                val name = callMsg["tool_calls"]!!.jsonArray[0].jsonObject["function"]!!.jsonObject.str("name")
                val tasks = (result["tasks"] as? JsonArray).orEmpty().map { it.jsonObject }
                val did = Regex("انجام دادم|I did", RegexOption.IGNORE_CASE).containsMatchIn(text)
                if (name == "find_tasks" && did) {
                    return if (tasks.isNotEmpty()) call("complete_task", buildJsonObject { put("task_id", tasks[0].str("id")) })
                    else say(if (fa) "چنین کاری پیدا نکردم. اضافه‌اش کنم؟" else "I couldn't find that task. Shall I add it?")
                }
                if (name == "find_tasks") {
                    val titles = tasks.mapNotNull { it.str("title") }
                    if (titles.isEmpty()) return say(if (fa) "امروز کاری نمونده." else "Nothing left for today.")
                    return say(if (fa) "امروز ${titles.size} کار مونده: ${titles.joinToString("، ")}." else "${titles.size} left today: ${titles.joinToString(", ")}.")
                }
                result.str("error")?.let { return say(if (fa) "نشد: $it" else "That failed: $it") }
                val title = (result["task"] as? JsonObject)?.str("title").orEmpty()
                if (name == "complete_task") return say(if (fa) "«$title» تیک خورد." else "Marked “$title” as done.")
                return say(if (fa) "باشه، «$title» ثبت شد." else "OK, added “$title”.")
            }
            if (Regex("چی مونده|چه کاری مونده|what'?s left|what is left", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                return call("find_tasks", buildJsonObject { put("view", "today") })
            }
            Regex("(.+?)\\s*(?:رو\\s*)?انجام دادم|I did (.+)", RegexOption.IGNORE_CASE).find(text)?.let { m ->
                val q = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim(' ', '.')
                return call("find_tasks", buildJsonObject { put("query", q) })
            }
            val args = buildJsonObject {
                when {
                    Regex("فردا|tomorrow", RegexOption.IGNORE_CASE).containsMatchIn(text) -> tableDate(system, 1)?.let { put("date", it) }
                    Regex("امروز|today", RegexOption.IGNORE_CASE).containsMatchIn(text) -> tableDate(system, 0)?.let { put("date", it) }
                }
                Regex("(?:ساعت|at)\\s*(\\d{1,2})(?::(\\d{2}))?", RegexOption.IGNORE_CASE).find(text)?.let { t ->
                    var h = t.groupValues[1].toInt()
                    if (h < 8) h += 12
                    put("time", "%02d:%s".format(h, t.groupValues[2].ifEmpty { "00" }))
                }
            }
            var title = lastUser.trim().replace(Regex("^(add|اضافه کن|یادم بنداز|یادم باشه)\\s*", RegexOption.IGNORE_CASE), "")
            title = title.replace(Regex("\\s*(فردا|امروز|tomorrow|today)\\s*", RegexOption.IGNORE_CASE), " ")
            title = title.replace(Regex("\\s*(ساعت|at)\\s*[\\d۰-۹]{1,2}(:[\\d۰-۹]{2})?\\s*", RegexOption.IGNORE_CASE), " ").trim(' ', '.')
            return call("add_task", JsonObject(mapOf("title" to JsonPrimitive(title.ifEmpty { lastUser })) + args))
        }

        /** Vision stand-in: a notebook prompt reads [NOTEBOOK_DEFAULT]; any other image question gets "white". */
        fun vision(messages: List<JsonObject>): JsonObject? {
            val parts = messages.lastOrNull()?.get("content") as? JsonArray ?: return null
            if (parts.none { (it as? JsonObject)?.str("type") == "image_url" }) return null
            val prompt = parts.mapNotNull { (it as? JsonObject)?.str("text") }.joinToString(" ")
            return if ("notebook" in prompt || "دفترچه" in prompt) say(NOTEBOOK_DEFAULT) else say("white")
        }
    }

    private fun ok(body: String) = MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val auth = request.headers["Authorization"].orEmpty()
        if (auth == "" || auth == "Bearer " || auth == "Bearer bad-key") {
            return MockResponse.Builder().code(401).body("""{"error":{"message":"invalid api key"}}""").build()
        }
        if (auth == "Bearer limited-key") { // AvalAI's answer when the credit is used up (docs.avalai.ir, error handling)
            return MockResponse.Builder().code(429).body("""{"error":{"message":"You have insufficient credit to complete this request.","code":"insufficient_quota"}}""").build()
        }
        val path = request.url.encodedPath
        return when {
            path.endsWith("/models") -> ok(buildJsonObject {
                put("object", "list")
                put("data", buildJsonArray {
                    listOf("gpt-6-luna", "gpt-6.1-sol", "gpt-4o-mini-transcribe", "mock-vision").forEach { add(buildJsonObject { put("id", it) }) }
                })
            }.toString())
            path.endsWith("/audio/speech") -> { // text to speech: records the request, answers a short silent MP3
                val body = runCatching { json.parseToJsonElement(request.body?.utf8().orEmpty()) as JsonObject }.getOrNull() ?: JsonObject(emptyMap())
                requests += JsonObject(body + ("path" to JsonPrimitive("tts")))
                MockResponse.Builder().code(200).addHeader("Content-Type", "audio/mpeg").body(okio.Buffer().write(SILENT_MP3)).build()
            }
            path.endsWith("/audio/transcriptions") -> {
                val body = request.body?.utf8().orEmpty()
                val prompt = Regex("name=\"prompt\"\r\n\r\n([^\r]*)").find(body)?.groupValues?.get(1).orEmpty()
                val field = { name: String -> Regex("name=\"$name\"\r\n(?:[^\r]*\r\n)?\r\n([^\r]*)").find(body)?.groupValues?.get(1) }
                requests += buildJsonObject { put("path", "stt"); put("prompt", prompt); put("model", field("model")); put("language", field("language")) }
                if (field("model") !in STT_ACCEPTED) return MockResponse.Builder().code(400)
                    .body("""{"error":{"message":"The model `${field("model")}` is not supported by the /v1/audio/transcriptions endpoint.","code":"bad_request"}}""").build()
                val text = body.substringAfter(TRANSCRIPT_MARKER, "").substringBefore("\r\n--").trim().ifEmpty { "فردا ساعت ده جلسه با کیان" }
                ok(buildJsonObject { put("text", text) }.toString())
            }
            path.endsWith("/chat/completions") -> {
                val body = json.parseToJsonElement(request.body!!.utf8()).jsonObject
                val model = body["model"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val messages = body["messages"]!!.jsonArray.map { it.jsonObject }
                requests += buildJsonObject { put("model", model); put("messages", JsonArray(messages)) }
                if ("broken" in model) return MockResponse.Builder().code(500).body("""{"error":{"message":"boom"}}""").build()
                val msg = script.poll() ?: vision(messages) ?: rules(messages)
                val answer = buildJsonObject {
                    put("id", "mock"); put("object", "chat.completion"); put("model", model)
                    putJsonArray("choices") { add(buildJsonObject { put("index", 0); put("message", msg) }) }
                    putJsonObject("usage") { put("prompt_tokens", 100); put("completion_tokens", 20) }
                }.toString()
                if ("slow" in model) MockResponse.Builder().code(200).body(answer).headersDelay(30, TimeUnit.SECONDS).build() else ok(answer)
            }
            else -> MockResponse.Builder().code(404).build()
        }
    }

    fun chatModels() = requests.mapNotNull { it["model"]?.jsonPrimitive?.contentOrNull }
}
