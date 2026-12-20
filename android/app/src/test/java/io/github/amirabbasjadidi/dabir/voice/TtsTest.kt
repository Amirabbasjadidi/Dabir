package io.github.amirabbasjadidi.dabir.voice

import io.github.amirabbasjadidi.dabir.ai.AiConfig
import io.github.amirabbasjadidi.dabir.ai.DebugEntry
import io.github.amirabbasjadidi.dabir.ai.Provider
import io.github.amirabbasjadidi.dabir.ai.ProviderException
import io.github.amirabbasjadidi.dabir.data.Prefs
import io.github.amirabbasjadidi.dabir.testing.MemoryPrefs
import io.github.amirabbasjadidi.dabir.testing.MockAi
import io.github.amirabbasjadidi.dabir.ui.TtsCost
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TtsTest {
    private val dir: File = Files.createTempDirectory("tts").toFile()
    private var clock = 1_000_000L
    private val mock = MockAi()
    private val server = MockWebServer().apply { dispatcher = mock; start() }
    private fun provider(key: String = "k") = Provider({ AiConfig(baseUrl = server.url("/v1").toString(), fallbackModel = "", timeoutSec = 5) }, { key })

    @After fun close() = server.close()

    @Test fun cacheKeyIgnoresSpacingButNotEngineModelOrVoice() {
        val k = AudioCache.key("سلام  دنیا\n", "edge", "", "fa-IR-DilaraNeural")
        assertEquals(k, AudioCache.key(" سلام دنیا", "edge", "", "fa-IR-DilaraNeural"))
        assertNotEquals(k, AudioCache.key("سلام دنیا", "edge", "", "fa-IR-FaridNeural"))
        assertNotEquals(k, AudioCache.key("سلام دنیا", "gemini", "", "fa-IR-DilaraNeural"))
        assertNotEquals(AudioCache.key("hi", "gemini", "a", "Kore"), AudioCache.key("hi", "gemini", "b", "Kore"))
    }

    /** pertts's amir sits next to ganji_adabi, which stays the default and keeps its old folder (no re-download). */
    @Test fun persianPiperVoices() {
        assertEquals(listOf("fa", "fa-amir"), Piper.PERSIAN)
        assertTrue(Piper.PERSIAN.all { it in Piper.SOURCES })
        assertEquals("current", Piper.dirName("fa"))
        assertEquals("fa-amir", Piper.dirName("fa-amir"))
        val (url, sha) = Piper.SOURCES.getValue("fa-amir")
        assertTrue(url.startsWith("https://github.com/Amirabbasjadidi/Dabir/releases/download/"))
        assertTrue(sha.matches(Regex("[0-9a-f]{64}")))
    }

    /** The key is made from the text that goes to the engine: tiny-ava's short-vowel marks make other audio. */
    @Test fun cacheKeyKeepsDiacritics() {
        assertNotEquals(AudioCache.key("گُل", "tinyava", "", "parisa"), AudioCache.key("گل", "tinyava", "", "parisa"))
    }

    @Test fun cacheDropsTheLeastRecentlyUsedOverTheCap() {
        val c = AudioCache(dir, { 2500 }) { clock }
        c.put("a", ByteArray(1000)); clock += 10
        c.put("b", ByteArray(1000)); clock += 10
        assertTrue(c.get("a") != null); clock += 10 // a is now newer than b
        c.put("c", ByteArray(1000))
        assertNull(c.get("b"))
        assertTrue(c.get("a") != null && c.get("c") != null)
        c.put("huge", ByteArray(3000)) // bigger than the whole cache: not kept
        assertNull(c.get("huge"))
        assertEquals(2000, c.size())
        c.clear()
        assertEquals(0, c.size())
    }

    @Test fun audioKindsAndLength() {
        val pcm = ByteArray(48_000) // 1 s of 16-bit mono at 24 kHz
        val w = wav(pcm, 24_000)
        assertTrue(Audio.isWav(w)); assertEquals(1000, Audio.durationMs(w))
        assertArrayEquals(w, Audio.ensureContainer(pcm)) // bare PCM gets a WAV header
        assertArrayEquals(w, Audio.ensureContainer(w))
        assertTrue(Audio.isMp3(MockAi.SILENT_MP3) && Audio.playable(MockAi.SILENT_MP3))
        assertEquals(104, Audio.durationMs(MockAi.SILENT_MP3))
        assertFalse(Audio.playable("""{"error":{"message":"nope"}}""".padEnd(400).toByteArray()))
    }

    @Test fun costPerThousandCharsOrPerMinute() {
        assertEquals(300L, TtsCost.estimate("150|chars", 2000, 0))
        assertEquals(1000L, TtsCost.estimate("500|min", 0, 120_000))
        assertNull(TtsCost.estimate(null, 2000, 60_000))
        assertNull(TtsCost.estimate("|chars", 2000, 60_000))
        assertEquals("12.5", TtsCost.plain(12.5)); assertEquals("12", TtsCost.plain(12.0))
    }

    @Test fun geminiGoesToAudioSpeechWithAVoiceObject() = runBlocking {
        val audio = provider().geminiSpeech("سلام", "gemini-3.8-flash-lite-tts", "Kore", "fa")
        assertTrue(Audio.isMp3(audio))
        val req = mock.requests.last { it["path"]?.jsonPrimitive?.content == "tts" }
        assertEquals("gemini-3.8-flash-lite-tts", req["model"]!!.jsonPrimitive.content)
        assertEquals("سلام", req["input"]!!.jsonPrimitive.content)
        assertEquals("Kore", req["voice"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("fa-IR", req["voice"]!!.jsonObject["languageCode"]!!.jsonPrimitive.content)
    }

    @Test fun ttsCachesLogsAndReportsFailures() = runBlocking {
        val usage = mutableListOf<TtsUsage>()
        val debug = mutableListOf<DebugEntry>()
        val iran = IranTts({ null }, { HttpTtsConfig() })
        val tts = Tts(provider(), EdgeTts(), iran, AudioCache(dir, { 10_000_000 }), { usage += it }, { debug += it })
        val c = TtsChoice(Engines.GEMINI, "gemini-3.8-flash-lite-tts", "Kore", "en")
        val first = tts.audio("Hello there", c)
        val second = tts.audio("Hello  there", c)
        assertArrayEquals(first, second)
        assertEquals(1, mock.requests.count { it["path"]?.jsonPrimitive?.content == "tts" }) // the second came from the cache
        assertEquals(listOf(false, true), usage.map { it.cached })
        assertEquals(104, usage[0].audioMs); assertEquals(11, usage[0].chars)

        // An Iranian service with no key fails; the speaker then falls back to Piper. It is logged as a failure.
        val e = runCatching { tts.audio("سلام", TtsChoice("iran.avasho", "", "shahrzad", "fa")) }.exceptionOrNull()
        assertEquals(ProviderException.Kind.NOT_CONFIGURED, (e as ProviderException).kind)
        assertFalse(usage.last().ok)
        assertEquals("iran.avasho", debug.single().engine)

        // 429 from the provider surfaces as "limited" (the out-of-credit message).
        val limited = Tts(provider("limited-key"), EdgeTts(), iran, AudioCache(File(dir, "2"), { 1 }), { }, { })
        val l = runCatching { limited.audio("x", c) }.exceptionOrNull() as ProviderException
        assertTrue(l.limited)
    }

    @Test fun anEngineOutsideTheCacheIsAskedEveryTime() = runBlocking {
        val usage = mutableListOf<TtsUsage>()
        val tts = Tts(provider(), EdgeTts(), IranTts({ null }, { HttpTtsConfig() }), AudioCache(dir, { 10_000_000 }), { usage += it }, { },
            caching = { it != Engines.GEMINI })
        val c = TtsChoice(Engines.GEMINI, "gemini-3.8-flash-lite-tts", "Kore", "en")
        tts.audio("Hello there", c); tts.audio("Hello there", c)
        assertEquals(2, mock.requests.count { it["path"]?.jsonPrimitive?.content == "tts" })
        assertEquals(listOf(false, false), usage.map { it.cached })
        assertEquals(0L, AudioCache(dir, { 10_000_000 }).size())
    }

    @Test fun voiceListsPerEngine() {
        assertEquals(listOf("fa-IR-DilaraNeural", "fa-IR-FaridNeural"), Engines.voices(Engines.EDGE, "fa").map { it.id })
        assertTrue(Engines.voices(Engines.EDGE, "en").all { it.id.startsWith("en-US-") })
        assertEquals(30, Engines.voices(Engines.GEMINI, "fa").size)
        assertEquals("marin", Engines.voices(Engines.OPENAI, "fa").first().id)
        assertTrue(Engines.voices(Engines.ELEVEN, "fa").isNotEmpty())
        assertEquals(14, Engines.voices("iran.avasho", "fa").size)
        assertEquals(listOf("a", "b"), Engines.voices("iran.custom", "fa", httpVoices = listOf("a", "b")).map { it.id })
        assertEquals("gemini-3.8-flash-lite-tts", Engines.models(Engines.GEMINI).first())
        assertEquals(listOf("gpt-audio-1.5"), Engines.models(Engines.OPENAI)) // gpt-audio-mini was removed in v1.9.0
        // Foreign voices keep their own name in both languages, with a description in the app's language.
        val marin = Engines.voices(Engines.OPENAI, "fa").first()
        assertEquals("Marin, female, warm", marin.label("en")); assertEquals("Marin، زن، گرم", marin.label("fa"))
        assertEquals("Dilara، زن، فارسی", Engines.voices(Engines.EDGE, "fa").first().label("fa"))
        assertEquals("Kore, female, firm", Engines.voices(Engines.GEMINI, "en").first().label("en"))
        assertEquals("Aylin، زن، فارسی", Engines.voices(Engines.ELEVEN, "fa").first().label("fa"))
        assertEquals("Talia, female", Engines.voices(Engines.ELEVEN, "en").first().label("en"))
        assertEquals("پریسا", Engines.voices(Engines.TINYAVA, "fa").first().label("fa")) // own names stay
        assertEquals(Engines.GEMINI, Engines.ALL.first())
    }

    @Test fun oldVoiceSettingsBecomeEngines() {
        fun migrated(vararg kv: Pair<String, String>) = MemoryPrefs().apply { kv.forEach { (k, v) -> values[k] = v }; Prefs.migrateVoice(this) }
        assertEquals("gemini", migrated().values["tts_engine"]) // a new install
        assertEquals("piper", migrated("lang" to "fa", "voiceEngine" to "device").values["tts_engine"])
        assertEquals("piper", migrated("lang" to "fa").values["tts_engine"]) // used before, never chose an AI voice
        migrated("lang" to "fa", "voiceEngine" to "ai", "voice_fa" to "zagI4JNTfBvHyoNxaZWj", "voice_en" to "cedar").values.let {
            assertEquals("eleven", it["tts_engine"]); assertEquals("zagI4JNTfBvHyoNxaZWj", it["tts_voice_eleven_fa"]); assertEquals("cedar", it["tts_voice_openai_en"])
        }
        assertEquals("openai", migrated("lang" to "fa", "voiceEngine" to "ai", "voice_fa" to "marin").values["tts_engine"])
        assertEquals("edge", migrated("tts_engine" to "edge", "voiceEngine" to "ai").values["tts_engine"]) // only once
    }
}
