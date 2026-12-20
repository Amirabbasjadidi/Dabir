package io.github.amirabbasjadidi.dabir.voice

import io.github.amirabbasjadidi.dabir.ai.DebugEntry
import io.github.amirabbasjadidi.dabir.ai.DebugSink
import io.github.amirabbasjadidi.dabir.ai.Provider
import io.github.amirabbasjadidi.dabir.ai.ProviderException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * A voice of one engine. Foreign voices (Gemini, OpenAI, ElevenLabs, Edge) keep their own name in both languages with
 * a short description [about] in the app's language ("Marin, female, warm" / "Marin، زن، گرم"); [nameFa] is for
 * voices with a Persian name of their own (Iranian services, tiny-ava).
 */
data class TtsVoice(val id: String, val name: String, val nameFa: String? = null, val about: About? = null) {
    fun label(lang: String) = when {
        about != null -> if (lang == "fa") "$name، ${about.fa}" else "$name, ${about.en}"
        lang == "fa" -> nameFa ?: name
        else -> name
    }
}

/** A voice's description in both languages: gender ('f', 'm' or 'n' for neutral), then a trait from [TRAITS]. */
class About(gender: Char, trait: String? = null) {
    val en = listOfNotNull(GENDER.getValue(gender).first, trait).joinToString(", ")
    val fa = listOfNotNull(GENDER.getValue(gender).second, trait?.let { TRAITS.getValue(it) }).joinToString("، ")

    companion object {
        private val GENDER = mapOf('f' to ("female" to "زن"), 'm' to ("male" to "مرد"), 'n' to ("neutral" to "خنثی"))
        val TRAITS = mapOf("bright" to "روشن", "upbeat" to "سرزنده", "informative" to "اطلاع‌رسان", "firm" to "محکم",
            "excitable" to "پرشور", "youthful" to "جوان", "breezy" to "سبک", "easy-going" to "راحت", "breathy" to "نفس‌دار",
            "clear" to "واضح", "smooth" to "نرم", "gravelly" to "خش‌دار", "soft" to "ملایم", "even" to "متعادل", "mature" to "پخته",
            "forward" to "رک", "friendly" to "دوستانه", "casual" to "خودمانی", "gentle" to "آرام", "lively" to "سرحال",
            "knowledgeable" to "دانا", "warm" to "گرم", "deep" to "بم", "calm" to "آرام", "storyteller" to "قصه‌گو",
            "expressive" to "پرحس", "balanced" to "متعادل", "cheerful" to "شاد", "confident" to "مطمئن", "Persian" to "فارسی",
            "studio" to "استودیویی")
    }
}

/**
 * The text-to-speech engines in AI settings, default first. Network engines return audio bytes (MP3 or WAV) that are
 * cached and played; [TINYAVA] runs on the phone but goes the same way (WAV). [PIPER] is the on-device voice that the
 * speaker plays itself; when an engine fails, the speaker falls back to Piper or tiny-ava (AI settings). Iranian
 * services are "iran.<service>" (see [IranTts]).
 */
object Engines {
    const val GEMINI = "gemini"
    const val OPENAI = "openai"
    const val ELEVEN = "eleven"
    const val EDGE = "edge"
    const val IRAN = "iran"
    const val TINYAVA = "tinyava"
    const val PIPER = "piper"
    val ALL = listOf(GEMINI, OPENAI, ELEVEN, EDGE, IRAN, TINYAVA, PIPER)
    /** The on-device engines, which a failed reply falls back to. */
    val OFFLINE = listOf(PIPER, TINYAVA)
    /** Engines that go through the AI provider's key (the others need none, or their own). */
    val PROVIDER = setOf(GEMINI, OPENAI, ELEVEN)
    /** Engines that cost nothing: no price field in the usage screen. The others (provider, Iranian, custom) are paid. */
    val FREE = setOf(PIPER, TINYAVA, EDGE)

    /**
     * The on-device engines to try, in order, once [engine] failed or had nothing to say: Piper chosen reads with Piper
     * (tiny-ava if Piper is missing), tiny-ava chosen falls back to Piper, any other engine to [fallback] first.
     */
    fun fallbacks(engine: String, fallback: String): List<String> = when (engine) {
        PIPER -> listOf(PIPER, TINYAVA)
        TINYAVA -> listOf(PIPER)
        else -> if (fallback == TINYAVA) listOf(TINYAVA, PIPER) else listOf(PIPER, TINYAVA)
    }

    fun models(engine: String): List<String> = when (engine) {
        GEMINI -> listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts")
        OPENAI -> listOf("gpt-audio-1.5")
        ELEVEN -> listOf("eleven_v4", "eleven_v4_turbo", "eleven_v3", "eleven_multilingual_v2", "eleven_flash_v2_5")
        else -> emptyList()
    }

    /** Gemini's 30 prebuilt voices, each with Google's one-word description; each speaks both languages. */
    private val GEMINI_VOICES = listOf("Kore" to "f firm", "Zephyr" to "f bright", "Puck" to "m upbeat", "Charon" to "m informative",
        "Fenrir" to "m excitable", "Leda" to "f youthful", "Orus" to "m firm", "Aoede" to "f breezy", "Callirrhoe" to "f easy-going",
        "Autonoe" to "f bright", "Enceladus" to "m breathy", "Iapetus" to "m clear", "Umbriel" to "m easy-going", "Algieba" to "m smooth",
        "Despina" to "f smooth", "Erinome" to "f clear", "Algenib" to "m gravelly", "Rasalgethi" to "m informative", "Laomedeia" to "f upbeat",
        "Achernar" to "f soft", "Alnilam" to "m firm", "Schedar" to "m even", "Gacrux" to "f mature", "Pulcherrima" to "f forward",
        "Achird" to "m friendly", "Zubenelgenubi" to "m casual", "Vindemiatrix" to "f gentle", "Sadachbia" to "m lively",
        "Sadaltager" to "m knowledgeable", "Sulafat" to "f warm").map { (n, d) -> TtsVoice(n, n, about = about(d)) }
    private val OPENAI_VOICES = listOf("marin" to "f warm", "cedar" to "m deep", "alloy" to "n balanced", "ash" to "m clear", "ballad" to "m soft",
        "coral" to "f warm", "echo" to "m calm", "fable" to "m storyteller", "nova" to "f bright", "onyx" to "m deep", "sage" to "f calm",
        "shimmer" to "f soft", "verse" to "m expressive").map { (id, d) -> TtsVoice(id, id.replaceFirstChar(Char::uppercase), about = about(d)) }
    private val EDGE_VOICES = mapOf(
        "fa" to listOf(TtsVoice("fa-IR-DilaraNeural", "Dilara", about = About('f', "Persian")), TtsVoice("fa-IR-FaridNeural", "Farid", about = About('m', "Persian"))),
        "en" to listOf(Triple("Emma", "EmmaMultilingual", "f cheerful"), Triple("Andrew", "AndrewMultilingual", "m warm"),
            Triple("Ava", "AvaMultilingual", "f expressive"), Triple("Brian", "BrianMultilingual", "m casual"), Triple("Aria", "Aria", "f confident"),
            Triple("Jenny", "Jenny", "f friendly"), Triple("Guy", "Guy", "m clear")).map { (n, id, d) -> TtsVoice("en-US-${id}Neural", n, about = about(d)) },
    )

    /** "f warm" → female, warm. */
    private fun about(d: String) = About(d[0], d.substringAfter(' ', "").ifEmpty { null })
    private val PIPER_VOICE = listOf(TtsVoice("default", "Piper", "پایپر"))
    private val TINYAVA_VOICES = mapOf(
        "fa" to listOf(TtsVoice("parisa", "Parisa", "پریسا"), TtsVoice("mana", "Mana", "مانا")),
        "en" to listOf(TtsVoice("maya", "Maya", "مایا")),
    )

    fun voices(engine: String, lang: String, custom: List<Voice> = emptyList(), httpVoices: List<String> = emptyList()): List<TtsVoice> {
        val l = if (lang == "fa") "fa" else "en"
        return when {
            engine == GEMINI -> GEMINI_VOICES
            engine == OPENAI -> OPENAI_VOICES
            engine == ELEVEN -> Voices.forLang(l, custom).filter { it.eleven }.map { TtsVoice(it.id, it.name, about = it.about) }
            engine == EDGE -> EDGE_VOICES.getValue(l)
            engine == TINYAVA -> TINYAVA_VOICES.getValue(l)
            engine == "$IRAN.${IranTts.CUSTOM}" -> httpVoices.ifEmpty { listOf("") }.map { TtsVoice(it, it.ifEmpty { "—" }) }
            engine.startsWith("$IRAN.") -> IranTts.service(engine.removePrefix("$IRAN."))?.voices ?: emptyList()
            else -> PIPER_VOICE
        }
    }
}

/** What to say a reply with. [engine] is resolved ("iran.avasho", not "iran"). */
data class TtsChoice(val engine: String, val model: String, val voice: String, val lang: String)

/** One spoken reply in the usage log; [chars] and [audioMs] are what was paid for unless [cached]. */
data class TtsUsage(val engine: String, val model: String, val chars: Int, val audioMs: Long, val cached: Boolean, val ok: Boolean)

fun interface TtsUsageSink {
    suspend fun record(u: TtsUsage)
}

/** An on-device engine that makes WAV like the network ones (tiny-ava). */
fun interface LocalTts {
    suspend fun wav(text: String, voice: String, lang: String): ByteArray
}

/**
 * Audio for the network engines, through an on-disk cache. Every call is logged to [usage]; failures of the engines
 * that do not go through [Provider] (which logs its own) also go to [debug]. Throws [ProviderException].
 */
class Tts(
    private val provider: Provider,
    private val edge: EdgeTts,
    private val iran: IranTts,
    private val cache: AudioCache,
    private val usage: TtsUsageSink,
    private val debug: DebugSink,
    private val timeoutMs: Long = 45_000,
    private val tinyAva: LocalTts = LocalTts { _, _, _ -> throw ProviderException(ProviderException.Kind.NOT_CONFIGURED) },
    /** Whether an engine's audio goes through [cache] (the cache switch and its exceptions in AI settings). */
    private val caching: (engine: String) -> Boolean = { true },
) {
    suspend fun audio(text: String, c: TtsChoice): ByteArray {
        val key = AudioCache.key(text, c.engine, c.model, c.voice)
        val cached = caching(c.engine)
        if (cached) cache.get(key)?.let { usage.record(TtsUsage(c.engine, c.model, text.length, Audio.durationMs(it), cached = true, ok = true)); return it }
        val started = System.currentTimeMillis()
        try {
            val bytes = withTimeoutOrNull(timeoutMs) { synthesize(text, c) } ?: throw ProviderException(ProviderException.Kind.TIMEOUT)
            if (!Audio.playable(bytes)) throw ProviderException(ProviderException.Kind.BAD_ANSWER, body = bytes.decodeToString().take(2000))
            if (cached) cache.put(key, bytes)
            usage.record(TtsUsage(c.engine, c.model, text.length, Audio.durationMs(bytes), cached = false, ok = true))
            return bytes
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val p = e as? ProviderException ?: ProviderException(ProviderException.Kind.NETWORK, 0, e.javaClass.simpleName, "${e.javaClass.simpleName}: ${e.message}")
            usage.record(TtsUsage(c.engine, c.model, text.length, 0, cached = false, ok = false))
            if (c.engine !in Engines.PROVIDER) debug.record(DebugEntry(started, "tts", c.engine, c.model.ifEmpty { c.voice }, endpointOf(c), p.status, false,
                "${p.kind}: ${p.body}".trimEnd(' ', ':'), System.currentTimeMillis() - started, text.length))
            throw p
        }
    }

    private fun endpointOf(c: TtsChoice) = when (c.engine) {
        Engines.EDGE -> EdgeTts.WSS_URL
        Engines.TINYAVA -> "on-device"
        else -> iran.endpoint(c.engine.substringAfter('.'))
    }

    private suspend fun synthesize(text: String, c: TtsChoice): ByteArray = when {
        c.engine == Engines.GEMINI -> provider.geminiSpeech(text, c.model, c.voice, c.lang)
        c.engine == Engines.OPENAI -> provider.speech(text, c.model, c.voice, eleven = false)
        c.engine == Engines.ELEVEN -> provider.speech(text, c.model, c.voice, eleven = true)
        c.engine == Engines.EDGE -> try { edge.synthesize(text, c.voice) } catch (e: IOException) {
            throw ProviderException(ProviderException.Kind.NETWORK, 0, "edge", e.message.orEmpty())
        }
        c.engine == Engines.TINYAVA -> tinyAva.wav(text, c.voice, c.lang)
        c.engine.startsWith("${Engines.IRAN}.") -> iran.synthesize(c.engine.substringAfter('.'), text, c.voice)
        else -> throw ProviderException(ProviderException.Kind.NOT_CONFIGURED)
    }
}

/**
 * Spoken replies on disk, least recently used first out once over [maxBytes]. The key is a hash of the normalised
 * text, engine, model and voice, so a change of any of them makes new audio; nothing is generated ahead of time.
 */
class AudioCache(private val dir: File, private val maxBytes: () -> Long, private val now: () -> Long = System::currentTimeMillis) {
    companion object {
        fun normalize(text: String) = text.trim().replace(Regex("\\s+"), " ")
        fun key(text: String, engine: String, model: String, voice: String): String =
            MessageDigest.getInstance("SHA-256").digest("${normalize(text)}\u0000$engine\u0000$model\u0000$voice".toByteArray())
                .joinToString("") { "%02x".format(it) }
    }

    private fun files() = dir.listFiles { f -> f.isFile && f.name.endsWith(".audio") }.orEmpty().toList()

    @Synchronized
    fun get(key: String): ByteArray? {
        val f = File(dir, "$key.audio").takeIf { it.isFile } ?: return null
        f.setLastModified(now()) // the "recently used" of LRU
        return runCatching { f.readBytes() }.getOrNull()
    }

    @Synchronized
    fun put(key: String, bytes: ByteArray) {
        if (bytes.size > maxBytes()) return
        dir.mkdirs()
        val tmp = File(dir, "$key.tmp").apply { writeBytes(bytes) }
        val f = File(dir, "$key.audio")
        if (!tmp.renameTo(f)) { tmp.delete(); return }
        f.setLastModified(now())
        trim()
    }

    @Synchronized
    fun trim() {
        var total = size()
        for (f in files().sortedBy { it.lastModified() }) {
            if (total <= maxBytes()) break
            total -= f.length(); f.delete()
        }
    }

    fun size(): Long = files().sumOf { it.length() }

    @Synchronized
    fun clear() { files().forEach { it.delete() } }
}

/** What kind of audio bytes are, and how long they last, without decoding (WAV header; MP3 first-frame bitrate). */
object Audio {
    fun isWav(b: ByteArray) = b.size > 44 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WAVE"
    fun isMp3(b: ByteArray) = b.size > 4 && (String(b, 0, 3, Charsets.ISO_8859_1) == "ID3" || mp3Frame(b) != null)
    fun isOgg(b: ByteArray) = b.size > 4 && String(b, 0, 4, Charsets.US_ASCII) == "OggS"
    fun playable(b: ByteArray) = b.size >= 256 && (isWav(b) || isMp3(b) || isOgg(b))

    /** Gemini may send bare 16-bit PCM at 24 kHz; anything that is not a known container is wrapped as WAV. */
    fun ensureContainer(b: ByteArray, pcmRate: Int = 24_000) = if (isWav(b) || isMp3(b) || isOgg(b) || b.isEmpty() || b[0] == '{'.code.toByte()) b else wav(b, pcmRate)

    private fun le(b: ByteArray, at: Int, n: Int): Long { var v = 0L; for (i in n - 1 downTo 0) v = (v shl 8) or (b[at + i].toLong() and 0xFF); return v }

    private fun id3Size(b: ByteArray): Int = if (b.size > 10 && String(b, 0, 3, Charsets.ISO_8859_1) == "ID3")
        10 + ((b[6].toInt() and 0x7F) shl 21 or ((b[7].toInt() and 0x7F) shl 14) or ((b[8].toInt() and 0x7F) shl 7) or (b[9].toInt() and 0x7F)) else 0

    /** The first MPEG audio frame's bitrate in bit/s, or null. */
    private fun mp3Frame(b: ByteArray): Int? {
        var i = id3Size(b)
        val end = minOf(b.size - 4, i + 8192)
        while (i < end) {
            if ((b[i].toInt() and 0xFF) == 0xFF && (b[i + 1].toInt() and 0xE0) == 0xE0) {
                val version = (b[i + 1].toInt() shr 3) and 3 // 3 = MPEG1, 2 = MPEG2, 0 = MPEG2.5
                val layer = (b[i + 1].toInt() shr 1) and 3   // 1 = Layer III
                val index = (b[i + 2].toInt() shr 4) and 0xF
                if (layer == 1 && version != 1 && index in 1..14) {
                    val v1 = intArrayOf(32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
                    val v2 = intArrayOf(8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
                    return (if (version == 3) v1 else v2)[index - 1] * 1000
                }
            }
            i++
        }
        return null
    }

    fun durationMs(b: ByteArray): Long = when {
        isWav(b) -> {
            val byteRate = le(b, 28, 4)
            // The data chunk usually starts at 36; a size of 0 or -1 (streamed WAV) means "to the end".
            if (byteRate > 0) (b.size - 44L) * 1000 / byteRate else 0
        }
        else -> mp3Frame(b)?.let { (b.size - id3Size(b)).toLong() * 8000 / it } ?: 0
    }
}
