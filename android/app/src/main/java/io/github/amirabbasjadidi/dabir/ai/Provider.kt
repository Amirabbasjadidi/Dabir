package io.github.amirabbasjadidi.dabir.ai

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Why a call failed, so the UI can say it in the user's language. */
class ProviderException(val kind: Kind, val status: Int = 0, detail: String = "", val body: String = "") : Exception("$kind $status $detail".trim()) {
    /** Out of credit or over the request limit (AvalAI answers 429 for both). */
    val limited get() = status == 429

    /** UNSUPPORTED_MODEL: the speech-to-text endpoint does not take the chosen model (400 "not supported by the … endpoint"). */
    enum class Kind { NOT_CONFIGURED, NO_VISION_MODEL, INSECURE_URL, BAD_KEY, NETWORK, TIMEOUT, HTTP, BAD_ANSWER, UNSUPPORTED_MODEL }
}

/** One AI call, for the local usage log. */
data class Usage(val kind: String, val model: String, val ok: Boolean, val ms: Long, val promptTokens: Int = 0,
                 val completionTokens: Int = 0, val error: String? = null)

fun interface UsageSink {
    suspend fun record(u: Usage)
}

private val json = Json { ignoreUnknownKeys = true }

/**
 * Any OpenAI-compatible API, called straight from the phone (docs/DECISIONS.md 42–43).
 * The main model gets [AiConfig.fallbackAfterSec]; on an error or timeout the fallback model is asked once with the
 * full timeout (never after 401/403). Tool calls are only taken from the answer that is returned, so an abandoned
 * main-model answer can never apply anything.
 */
class Provider(
    private val config: () -> AiConfig,
    private val apiKey: () -> String?,
    private val usage: UsageSink = UsageSink {},
    private val debug: DebugSink = DebugSink {},
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(0, TimeUnit.SECONDS).readTimeout(300, TimeUnit.SECONDS).build(),
) {
    val configured get() = !apiKey().isNullOrBlank()

    private fun base(): Pair<AiConfig, String> {
        val cfg = config()
        val key = apiKey()?.takeIf { it.isNotBlank() } ?: throw ProviderException(ProviderException.Kind.NOT_CONFIGURED)
        return when (val a = UrlRules.baseUrl(cfg.baseUrl)) {
            is UrlRules.Address.Ok -> cfg to key
            UrlRules.Address.HttpsRequired -> throw ProviderException(ProviderException.Kind.INSECURE_URL)
            UrlRules.Address.Invalid -> throw ProviderException(ProviderException.Kind.NOT_CONFIGURED)
        }
    }

    private fun url(cfg: AiConfig, path: String) = cfg.baseUrl.trim().trimEnd('/') + path

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) { cont.resume(response) }
        })
    }

    /** POST/GET with the key, inside [timeoutSec]; returns the body text of a 2xx answer. */
    private suspend fun send(cfg: AiConfig, key: String, path: String, body: RequestBody?, timeoutSec: Int): String =
        sendBytes(cfg, key, path, body, timeoutSec).decodeToString()

    private suspend fun sendBytes(cfg: AiConfig, key: String, path: String, body: RequestBody?, timeoutSec: Int): ByteArray {
        val req = Request.Builder().url(url(cfg, path)).header("Authorization", "Bearer $key")
            .apply { if (body != null) post(body) }.build()
        try {
            return withTimeout(timeoutSec * 1000L) {
                http.newCall(req).await().use { r ->
                    val bytes = r.body.bytes()
                    when {
                        r.code == 401 || r.code == 403 -> throw ProviderException(ProviderException.Kind.BAD_KEY, r.code, body = bytes.decodeToString())
                        !r.isSuccessful -> bytes.decodeToString().let { throw ProviderException(ProviderException.Kind.HTTP, r.code, it.take(200), it) }
                        else -> bytes
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            throw ProviderException(ProviderException.Kind.TIMEOUT)
        } catch (e: IOException) {
            throw ProviderException(ProviderException.Kind.NETWORK, 0, e.javaClass.simpleName, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private suspend fun <T> logged(kind: String, model: String, endpoint: String, chars: Int, block: suspend () -> Pair<T, JsonObject?>): T {
        val started = System.currentTimeMillis()
        val debugKind = if (kind in setOf("stt", "tts", "vision")) kind else "chat"
        try {
            val (value, u) = block()
            val ms = System.currentTimeMillis() - started
            usage.record(Usage(kind, model, true, ms,
                u?.get("prompt_tokens")?.jsonPrimitive?.intOrNull ?: 0, u?.get("completion_tokens")?.jsonPrimitive?.intOrNull ?: 0))
            debug.record(DebugEntry(started, debugKind, "provider", model, endpoint, 200, true, ms = ms, chars = chars))
            return value
        } catch (e: ProviderException) {
            val ms = System.currentTimeMillis() - started
            usage.record(Usage(kind, model, false, ms, error = e.message?.take(300)))
            debug.record(DebugEntry(started, debugKind, "provider", model, endpoint, e.status, false, "${e.kind}: ${e.body}".trimEnd(' ', ':'), ms, chars))
            throw e
        }
    }

    private suspend fun chatOnce(cfg: AiConfig, key: String, model: String, messages: List<JsonObject>, tools: JsonArray?,
                                 timeoutSec: Int, kind: String): JsonObject =
        logged(kind, model, "/chat/completions", messages.sumOf { (it["content"] as? JsonPrimitive)?.contentOrNull?.length ?: 0 }) {
        val body = buildJsonObject {
            put("model", model)
            put("messages", JsonArray(messages))
            if (tools != null) { put("tools", tools); put("tool_choice", "auto") }
        }.toString().toRequestBody("application/json".toMediaType())
        val text = send(cfg, key, "/chat/completions", body, timeoutSec)
        val data = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
        val msg = data?.get("choices")?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
            ?: throw ProviderException(ProviderException.Kind.BAD_ANSWER, body = text.take(2000))
        msg to (data["usage"] as? JsonObject)
    }

    /** One completion with fallback. Returns (assistant message, model used). */
    suspend fun chat(messages: List<JsonObject>, tools: JsonArray? = null, kind: String = "agent", model: String? = null): Pair<JsonObject, String> {
        val (cfg, key) = base()
        val main = model?.takeIf { it.isNotBlank() } ?: cfg.mainModel
        return try {
            chatOnce(cfg, key, main, messages, tools, cfg.fallbackAfterSec, kind) to main
        } catch (e: ProviderException) {
            val fb = cfg.fallbackModel
            if (fb.isBlank() || fb == main || e.kind == ProviderException.Kind.BAD_KEY) throw e
            chatOnce(cfg, key, fb, messages, tools, cfg.timeoutSec, kind) to fb
        }
    }

    /** Speech to text. [prompt] carries the user's vocabulary (names and brands). */
    suspend fun transcribe(audio: ByteArray, fileName: String, mime: String, language: String, prompt: String = ""): String {
        val (cfg, key) = base()
        return try { logged("stt", cfg.sttModel, "/audio/transcriptions", 0) {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("model", cfg.sttModel).addFormDataPart("response_format", "json")
                .addFormDataPart("language", language)
                .apply { if (prompt.isNotBlank()) addFormDataPart("prompt", prompt.take(800)) }
                .addFormDataPart("file", fileName, audio.toRequestBody(mime.toMediaType())).build()
            val text = send(cfg, key, "/audio/transcriptions", body, cfg.timeoutSec)
            val t = runCatching { json.parseToJsonElement(text).jsonObject["text"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                ?: throw ProviderException(ProviderException.Kind.BAD_ANSWER, body = text.take(2000))
            t.trim() to null
        } } catch (e: ProviderException) {
            throw if (e.status == 400 && UNSUPPORTED.containsMatchIn(e.body)) ProviderException(ProviderException.Kind.UNSUPPORTED_MODEL, 400, body = e.body) else e
        }
    }

    /**
     * Text to speech: an MP3 of [text] in [voice]. ElevenLabs voices go through POST /audio/speech; OpenAI voices
     * (marin, cedar) through an audio chat completion, since AvalAI's /audio/speech rejects gpt-audio (checked 2026-12-19).
     */
    suspend fun speech(text: String, model: String, voice: String, eleven: Boolean): ByteArray {
        val (cfg, key) = base()
        val input = text.take(4000)
        return logged("tts", model, if (eleven) "/audio/speech" else "/chat/completions", input.length) {
            if (eleven) {
                val body = buildJsonObject { put("model", model); put("voice", voice); put("input", input); put("response_format", "mp3") }
                val audio = sendBytes(cfg, key, "/audio/speech", body.toString().toRequestBody("application/json".toMediaType()), cfg.timeoutSec)
                // An error page with a 200 status would otherwise be played as noise.
                if (audio.size < 256 || audio[0] == '{'.code.toByte()) throw ProviderException(ProviderException.Kind.BAD_ANSWER, body = audio.decodeToString().take(2000))
                audio to null
            } else {
                val body = buildJsonObject {
                    put("model", model)
                    put("modalities", buildJsonArray { add(JsonPrimitive("text")); add(JsonPrimitive("audio")) })
                    put("audio", buildJsonObject { put("voice", voice); put("format", "mp3") })
                    put("messages", buildJsonArray {
                        add(message("system", "Read the user's text aloud exactly as written, in its language, naturally. Say nothing else."))
                        add(message("user", input))
                    })
                }
                val text2 = send(cfg, key, "/chat/completions", body.toString().toRequestBody("application/json".toMediaType()), cfg.timeoutSec)
                val data = runCatching { json.parseToJsonElement(text2).jsonObject }.getOrNull()
                val b64 = data?.get("choices")?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                    ?.get("audio")?.jsonObject?.get("data")?.jsonPrimitive?.contentOrNull ?: throw ProviderException(ProviderException.Kind.BAD_ANSWER, body = text2.take(2000))
                Base64.getDecoder().decode(b64) to (data["usage"] as? JsonObject)
            }
        }
    }

    /**
     * Gemini text to speech through the provider's POST /audio/speech (AvalAI, checked 2026-12-20): the voice is an object
     * with a prebuilt voice name and a language code. The answer is audio bytes; WAV or bare PCM is turned into WAV.
     */
    suspend fun geminiSpeech(text: String, model: String, voice: String, lang: String): ByteArray {
        val (cfg, key) = base()
        val input = text.take(4000)
        return logged("tts", model, "/audio/speech", input.length) {
            val body = buildJsonObject {
                put("model", model); put("input", input); put("response_format", "mp3")
                put("voice", buildJsonObject { put("name", voice); put("languageCode", if (lang == "fa") "fa-IR" else "en-US") })
            }
            val audio = sendBytes(cfg, key, "/audio/speech", body.toString().toRequestBody("application/json".toMediaType()), cfg.timeoutSec)
            if (audio.size < 256 || audio[0] == '{'.code.toByte()) throw ProviderException(ProviderException.Kind.BAD_ANSWER, body = audio.decodeToString().take(2000))
            io.github.amirabbasjadidi.dabir.voice.Audio.ensureContainer(audio) to null
        }
    }

    /** A notebook page photo → its lines (the vision model only reads; the agent plans afterwards). */
    suspend fun readImage(jpeg: ByteArray, lang: String, mime: String = "image/jpeg"): String {
        val (cfg, key) = base()
        if (cfg.visionModel.isBlank()) throw ProviderException(ProviderException.Kind.NO_VISION_MODEL)
        val msg = chatOnce(cfg, key, cfg.visionModel, listOf(imageMessage(READ_PROMPT[lang] ?: READ_PROMPT.getValue("en"), jpeg, mime)),
            null, cfg.timeoutSec, "vision")
        return msg["content"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
    }

    suspend fun listModels(): List<String> {
        val (cfg, key) = base()
        val text = send(cfg, key, "/models", null, minOf(cfg.timeoutSec, 20))
        return runCatching {
            json.parseToJsonElement(text).jsonObject["data"]!!.jsonArray.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }.sorted()
        }.getOrElse { throw ProviderException(ProviderException.Kind.BAD_ANSWER) }
    }

    /** Settings' "Test connection": the main model answers one word. Returns the reply. */
    suspend fun test(): String {
        val (cfg, key) = base()
        val msg = chatOnce(cfg, key, cfg.mainModel, listOf(message("user", "Reply with the single word OK.")), null, cfg.timeoutSec, "test")
        return msg["content"]?.jsonPrimitive?.contentOrNull.orEmpty().take(100)
    }

    /** Settings' "Test vision": checks that [model] accepts an image (a 64×64 red PNG; providers reject 1×1 images). */
    suspend fun testVision(model: String): String {
        val (cfg, key) = base()
        val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAIAAAAlC+aJAAAAb0lEQVR4nO3PAQkAAAyEwO9feoshgnABdLep8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3IPanc8OLDQitxAAAAAElFTkSuQmCC")
        val msg = chatOnce(cfg, key, model, listOf(imageMessage("What colour is this image? One word.", png, "image/png")), null, cfg.timeoutSec, "test")
        return msg["content"]?.jsonPrimitive?.contentOrNull.orEmpty().take(100)
    }

    companion object {
        /** AvalAI's answer to a model the endpoint does not take: "… is not supported by the /v1/audio/transcriptions endpoint". */
        private val UNSUPPORTED = Regex("not supported by the .*endpoint", RegexOption.IGNORE_CASE)

        val READ_PROMPT = mapOf(
            "fa" to "این عکس یک صفحه از دفترچه یا یادداشت است. هر کار یا یادداشت را دقیقاً همان‌طور که نوشته شده، هر کدام در یک خط، " +
                "بنویس. چیزی اضافه یا تفسیر نکن. اگر متنی خوانا نیست، هیچ چیز ننویس.",
            "en" to "This photo is a notebook or note page. Write each task or note exactly as written, one per line. " +
                "Add or interpret nothing. If no text is readable, write nothing.",
        )

        fun message(role: String, content: String?) = buildJsonObject { put("role", role); put("content", content?.let(::JsonPrimitive) ?: JsonNull) }

        fun imageMessage(text: String, image: ByteArray, mime: String) = buildJsonObject {
            put("role", "user")
            put("content", buildJsonArray {
                add(buildJsonObject { put("type", "text"); put("text", text) })
                add(buildJsonObject {
                    put("type", "image_url")
                    put("image_url", buildJsonObject { put("url", "data:$mime;base64," + Base64.getEncoder().encodeToString(image)) })
                })
            })
        }

        /** (call id, name, arguments) from an assistant message; bad JSON arguments become {}. */
        fun toolCalls(msg: JsonObject): List<Triple<String, String, JsonObject>> =
            (msg["tool_calls"] as? JsonArray).orEmpty().map { tc ->
                val o = tc.jsonObject
                val fn = o["function"]?.jsonObject
                val args = runCatching { json.parseToJsonElement(fn?.get("arguments")?.jsonPrimitive?.contentOrNull ?: "{}") as? JsonObject }
                    .getOrNull() ?: JsonObject(emptyMap())
                Triple(o["id"]?.jsonPrimitive?.contentOrNull.orEmpty(), fn?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty(), args)
            }
    }
}
