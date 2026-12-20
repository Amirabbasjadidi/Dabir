package io.github.amirabbasjadidi.dabir.voice

import io.github.amirabbasjadidi.dabir.ai.ProviderException
import io.github.amirabbasjadidi.dabir.ai.UrlRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * The user's own HTTP text-to-speech service ("Custom" under Iranian services): where to send, how to put the key,
 * a body template with {text} and {voice}, and where the audio is in the answer.
 */
@Serializable
data class HttpTtsConfig(
    val url: String = "",
    val method: String = "POST",
    val authHeader: String = "Authorization",
    /** How the key is written in [authHeader]; {key} is replaced. */
    val authFormat: String = "Bearer {key}",
    val body: String = """{"text": "{text}", "voice": "{voice}"}""",
    /** "audio" (the answer is the sound), "base64" (a JSON field holds it) or "url" (a JSON field links to it). */
    val response: String = "audio",
    /** Dotted path to the JSON field, e.g. "data.audio" or "result.0.url". */
    val path: String = "",
    /** Comma-separated voice ids offered in the voice list. */
    val voices: String = "",
) {
    fun voiceList() = voices.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decode(s: String) = runCatching { json.decodeFromString(serializer(), s) }.getOrDefault(HttpTtsConfig())
        fun encode(c: HttpTtsConfig) = json.encodeToString(serializer(), c)
    }
}

/**
 * Iranian text-to-speech services, each through its own adapter. Iranian TTS integrations verified against official
 * docs as of 2026-12-20:
 * - Avasho (Part AI, on Vira / iSahab): https://api.ivira.ai/partai/avasho
 * - Ariana (Asr Gooyesh Pardaz): https://farsireader.com/connection/
 * - Talkbot: https://talkbot.ir/TTS-v2-api
 * Each needs its own API key (kept in the Keystore-encrypted store under "tts_<id>") and is billed in rials.
 */
class IranTts(
    private val key: (String) -> String?,
    private val custom: () -> HttpTtsConfig,
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(120, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build(),
    private val bases: Map<String, String> = BASES,
) {
    data class Service(val id: String, val name: String, val nameFa: String, val docs: String, val voices: List<TtsVoice>)

    companion object {
        const val AVASHO = "avasho"
        const val ARIANA = "ariana"
        const val TALKBOT = "talkbot"
        const val CUSTOM = "custom"
        const val VERIFIED = "2026-12-20"
        val BASES = mapOf(AVASHO to "https://partai.gw.isahab.ir/avasho/v2/avasho", ARIANA to "https://api.farsireader.com/ArianaCloudService",
            TALKBOT to "https://api.talkbot.ir/v2/media/text-to-speech")

        val SERVICES = listOf(
            Service(AVASHO, "Avasho (Part AI)", "آواشو (پارت)", "https://api.ivira.ai/partai/avasho", listOf(
                "shahrzad" to "شهرزاد", "sara" to "سارا", "pune" to "پونه", "bahar" to "بهار", "sheyda" to "شیدا", "shirin" to "شیرین",
                "kiani" to "کیانی", "nourai" to "نورایی", "dara" to "دارا", "parviz" to "پرویز", "bahman" to "بهمن", "farhad" to "فرهاد",
                "shahriyar" to "شهریار", "ariya" to "آریا").map { (id, fa) -> TtsVoice(id, id.replaceFirstChar(Char::uppercase), fa) }),
            Service(ARIANA, "Ariana (Asr Gooyesh)", "آریانا (عصر گویش)", "https://farsireader.com/connection/", listOf(
                TtsVoice("Female1", "Female 1", "زن ۱"), TtsVoice("Male1", "Male 1", "مرد ۱"), TtsVoice("Male2", "Male 2", "مرد ۲"))),
            Service(TALKBOT, "Talkbot", "تاک‌بات", "https://talkbot.ir/TTS-v2-api", listOf(
                TtsVoice("nooshin", "Nooshin", "نوشین"), TtsVoice("maryam", "Maryam", "مریم"), TtsVoice("parsa", "Parsa", "پارسا"),
                TtsVoice("pirooz", "Pirooz", "پیروز"))),
        )
        fun service(id: String) = SERVICES.firstOrNull { it.id == id }
        fun secretName(id: String) = "tts_$id"

        private val json = Json { ignoreUnknownKeys = true }

        /** "a.b.0.c" in a JSON document; null when any step is missing. */
        fun at(root: JsonElement, path: String): JsonElement? = path.split('.').filter { it.isNotEmpty() }.fold(root as JsonElement?) { e, step ->
            when (e) {
                is JsonObject -> e[step]
                is JsonArray -> step.toIntOrNull()?.let { e.getOrNull(it) }
                else -> null
            }
        }

        /** A JSON string's inside: quotes, backslashes and control characters escaped (the template supplies the quotes). */
        fun jsonInside(s: String) = JsonPrimitive(s).toString().let { it.substring(1, it.length - 1) }

        /** Pieces of at most [max] characters, cut at a sentence end or space where possible. */
        fun pieces(text: String, max: Int): List<String> {
            val out = mutableListOf<String>()
            var rest = text.trim()
            while (rest.length > max) {
                val window = rest.substring(0, max)
                val cut = listOf('.', '!', '?', '؟', '\n').maxOf { window.lastIndexOf(it) }.takeIf { it > max / 3 }?.plus(1)
                    ?: window.lastIndexOf(' ').takeIf { it > max / 3 } ?: max
                out += rest.substring(0, cut).trim(); rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) out += rest
            return out
        }
    }

    fun endpoint(service: String) = if (service == CUSTOM) custom().url else bases[service].orEmpty()

    suspend fun synthesize(service: String, text: String, voice: String): ByteArray = withContext(Dispatchers.IO) {
        val k = key(secretName(service))?.takeIf { it.isNotBlank() } ?: throw ProviderException(ProviderException.Kind.NOT_CONFIGURED)
        try {
            when (service) {
                AVASHO -> concat(pieces(text, 990).map { avasho(k, it, voice) })
                ARIANA -> ariana(k, text, voice)
                TALKBOT -> talkbot(k, text.take(5000), voice)
                CUSTOM -> custom(k, text, voice)
                else -> throw ProviderException(ProviderException.Kind.NOT_CONFIGURED)
            }
        } catch (e: SocketTimeoutException) {
            throw ProviderException(ProviderException.Kind.TIMEOUT)
        } catch (e: IOException) {
            throw ProviderException(ProviderException.Kind.NETWORK, 0, e.javaClass.simpleName, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** MP3 pieces play back to back when simply joined. */
    private fun concat(parts: List<ByteArray>) = ByteArrayOutputStream().apply { parts.forEach { write(it) } }.toByteArray()

    /** Cancelling the coroutine cancels the request (a stopped reply pays for nothing more). */
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) { cont.resume(response) }
        })
    }

    private suspend fun call(req: Request): ByteArray = http.newCall(req).await().use { r ->
        val bytes = r.body.bytes()
        when {
            r.code == 401 || r.code == 403 -> throw ProviderException(ProviderException.Kind.BAD_KEY, r.code, body = bytes.decodeToString())
            !r.isSuccessful -> bytes.decodeToString().let { throw ProviderException(ProviderException.Kind.HTTP, r.code, it.take(200), it) }
            else -> bytes
        }
    }

    private fun parse(bytes: ByteArray): JsonElement = runCatching { json.parseToJsonElement(bytes.decodeToString()) }.getOrNull()
        ?: throw ProviderException(ProviderException.Kind.BAD_ANSWER, body = bytes.decodeToString().take(2000))

    private fun str(root: JsonElement, path: String, raw: ByteArray) = (at(root, path) as? JsonPrimitive)?.contentOrNull
        ?: throw ProviderException(ProviderException.Kind.BAD_ANSWER, body = raw.decodeToString().take(2000))

    private suspend fun get(url: String, headers: Map<String, String> = emptyMap()): ByteArray =
        call(Request.Builder().url(url).apply { headers.forEach { (n, v) -> header(n, v) } }.build())

    /** Avasho: a JSON request answers with a request id (HTTP 201), then the MP3 is downloaded by that id. */
    private suspend fun avasho(k: String, text: String, voice: String): ByteArray {
        val base = bases.getValue(AVASHO)
        val body = buildJsonObject { put("text", text); put("speaker", voice); put("speed", 1); put("timestamp", false) }
        val raw = call(Request.Builder().url("$base/request").header("gateway-token", k).header("accept", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build())
        val id = str(parse(raw), "data.data.id", raw)
        return get("$base/download/$id", mapOf("gateway-token" to k))
    }

    /** Ariana: the key is a body field and the answer is the sound itself; a wrong key answers 200 with nothing. */
    private suspend fun ariana(k: String, text: String, voice: String): ByteArray {
        val body = buildJsonObject {
            put("Text", text); put("Speaker", voice); put("Format", "mp3"); put("Quality", "normal")
            for (f in listOf("SpeechSpeedLevel", "PitchLevel", "ToneLevel", "GainLevel", "PunctuationLevel", "BeginningSilence", "EndingSilence", "Base64Encode")) put(f, "0")
            put("APIKey", k)
        }
        // The trailing slash matters: without it the server redirects to plain http.
        val audio = call(Request.Builder().url(bases.getValue(ARIANA) + "/ReadText/").post(body.toString().toRequestBody("application/json".toMediaType())).build())
        if (audio.isEmpty()) throw ProviderException(ProviderException.Kind.BAD_KEY, 200, body = "empty answer (Ariana answers this way to a wrong key)")
        return audio
    }

    /** Talkbot v2: a form request answers with a link to a WAV, kept for 24 hours. */
    private suspend fun talkbot(k: String, text: String, voice: String): ByteArray {
        val raw = call(Request.Builder().url(bases.getValue(TALKBOT) + "/REQ").header("Authorization", "Bearer $k")
            .post(FormBody.Builder().add("text", text).add("voice_id", voice).build()).build())
        val doc = parse(raw)
        (at(doc, "error") as? JsonObject)?.let { e ->
            val code = (at(e, "code") as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
            throw ProviderException(if (code == 401 || code == 403) ProviderException.Kind.BAD_KEY else ProviderException.Kind.HTTP, code, body = raw.decodeToString())
        }
        return get(str(doc, "response.download", raw))
    }

    private suspend fun custom(k: String, text: String, voice: String): ByteArray {
        val c = custom()
        val getMethod = c.method.equals("GET", ignoreCase = true)
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
        val url = c.url.replace("{text}", enc(text)).replace("{voice}", enc(voice))
        // UrlRules only decides https-or-home-network; the query (a GET template) is kept from the URL itself.
        val checked = url.toHttpUrlOrNull()?.takeIf { UrlRules.baseUrl(url) is UrlRules.Address.Ok }
            ?: throw ProviderException(ProviderException.Kind.INSECURE_URL)
        val req = Request.Builder().url(checked).apply {
            if (c.authHeader.isNotBlank()) header(c.authHeader.trim(), c.authFormat.replace("{key}", k))
            if (!getMethod) {
                val body = c.body.replace("{text}", jsonInside(text)).replace("{voice}", jsonInside(voice))
                post(body.toRequestBody((if (body.trimStart().startsWith("{") || body.trimStart().startsWith("[")) "application/json" else "application/x-www-form-urlencoded").toMediaType()))
            }
        }.build()
        val raw = call(req)
        return when (c.response) {
            "base64" -> runCatching { Base64.getDecoder().decode(str(parse(raw), c.path, raw).substringAfter("base64,")) }
                .getOrElse { if (it is ProviderException) throw it else throw ProviderException(ProviderException.Kind.BAD_ANSWER, body = raw.decodeToString().take(2000)) }
            "url" -> get(str(parse(raw), c.path, raw))
            else -> raw
        }
    }
}
