package io.github.amirabbasjadidi.dabir.ai

import io.github.amirabbasjadidi.dabir.testing.MockAi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class ProviderTest {
    private val mock = MockAi()
    private val server = MockWebServer().apply { dispatcher = mock }
    private val usage = CopyOnWriteArrayList<Usage>()
    private var cfg = AiConfig()
    private var key: String? = "test-key"
    private lateinit var provider: Provider

    @Before fun start() {
        server.start()
        cfg = AiConfig(baseUrl = server.url("/v1").toString(), fallbackAfterSec = 1, timeoutSec = 5)
        provider = Provider({ cfg }, { key }, { usage += it })
    }

    @After fun stop() = server.close()

    private fun kindOf(block: suspend () -> Unit): ProviderException.Kind = try {
        runBlocking { block() }; fail("expected a ProviderException"); throw IllegalStateException()
    } catch (e: ProviderException) { e.kind }

    @Test fun answersWithMainModelAndLogsUsage() = runBlocking {
        mock.script += MockAi.say("سلام")
        val (msg, model) = provider.chat(listOf(Provider.message("user", "hi")))
        assertEquals("سلام", (msg["content"] as JsonPrimitive).contentOrNull)
        assertEquals("gpt-6-luna", model)
        assertEquals(listOf(true), usage.map { it.ok })
        assertEquals(100, usage[0].promptTokens)
    }

    @Test fun slowMainModelFallsBack() = runBlocking {
        cfg = cfg.copy(mainModel = "slow-main")
        val (_, model) = provider.chat(listOf(Provider.message("user", "hi")))
        assertEquals("gpt-6.1-sol", model)
        assertEquals(listOf("slow-main", "gpt-6.1-sol"), mock.chatModels())
        assertEquals(listOf(false, true), usage.map { it.ok })
    }

    @Test fun brokenMainModelFallsBack() = runBlocking {
        cfg = cfg.copy(mainModel = "broken")
        assertEquals("gpt-6.1-sol", provider.chat(listOf(Provider.message("user", "hi"))).second)
    }

    @Test fun badKeyDoesNotFallBack() {
        key = "bad-key"
        assertEquals(ProviderException.Kind.BAD_KEY, kindOf { provider.chat(listOf(Provider.message("user", "hi"))) })
        assertEquals(1, server.requestCount)
    }

    @Test fun refusesWithoutKeyOrOverPlainHttp() {
        key = null
        assertEquals(ProviderException.Kind.NOT_CONFIGURED, kindOf { provider.test() })
        key = "k"
        cfg = cfg.copy(baseUrl = "http://api.example.com/v1")
        assertEquals(ProviderException.Kind.INSECURE_URL, kindOf { provider.test() })
        assertEquals(0, server.requestCount)
    }

    @Test fun bothModelsTooSlowIsATimeout() {
        cfg = cfg.copy(mainModel = "slow-a", fallbackModel = "slow-b", timeoutSec = 1)
        assertEquals(ProviderException.Kind.TIMEOUT, kindOf { provider.chat(listOf(Provider.message("user", "hi"))) })
    }

    @Test fun transcribesWithVocabularyPrompt() = runBlocking {
        val text = provider.transcribe("....${MockAi.TRANSCRIPT_MARKER}فردا جلسه با آرش".toByteArray(), "v.m4a", "audio/mp4", "fa", "آرش، ماهگون")
        assertEquals("فردا جلسه با آرش", text)
        assertEquals("آرش، ماهگون", mock.requests.last()["prompt"]!!.let { (it as JsonPrimitive).content })
    }

    /** Every offered model is one AvalAI's /audio/transcriptions takes, and each gets the language. */
    @Test fun sttModelsAndTheLanguageField() = runBlocking {
        assertEquals("gpt-4o-mini-transcribe", AiConfig().sttModel)
        assertEquals(listOf("gpt-4o-mini-transcribe", "gpt-4o-transcribe", "groq.whisper-large-v3-turbo", "scribe_v2"), AiConfig.STT_MODELS)
        for (model in AiConfig.STT_MODELS) {
            cfg = cfg.copy(sttModel = model)
            assertEquals("فردا جلسه", provider.transcribe("..${MockAi.TRANSCRIPT_MARKER}فردا جلسه".toByteArray(), "v.wav", "audio/wav", "fa"))
            assertEquals(model, mock.requests.last()["model"]!!.jsonPrimitive.content)
            assertEquals("fa", mock.requests.last()["language"]!!.jsonPrimitive.content)
        }
    }

    /** A model the endpoint rejects ("not supported by the … endpoint") gets its own error, not a bare HTTP 400. */
    @Test fun unsupportedSttModel() = runBlocking {
        for (model in AiConfig.RETIRED_STT) {
            cfg = cfg.copy(sttModel = model)
            assertEquals(ProviderException.Kind.UNSUPPORTED_MODEL, kindOf { provider.transcribe("audio".toByteArray(), "v.wav", "audio/wav", "fa") })
        }
    }

    /** A saved gpt-transcribe or scribe_v3 (v1.7.0–1.8.0) becomes the default; other saved models stay. */
    @Test fun retiredSttModelsMigrate() {
        assertEquals("gpt-4o-mini-transcribe", AiConfig.sttModel("gpt-transcribe"))
        assertEquals("gpt-4o-mini-transcribe", AiConfig.sttModel("scribe_v3"))
        assertEquals("whisper-1", AiConfig.sttModel("whisper-1"))
        assertEquals("scribe_v2", AiConfig.sttModel("scribe_v2"))
    }

    @Test fun readsPhotosOnlyWithAVisionModel() = runBlocking {
        cfg = cfg.copy(visionModel = "")
        assertEquals(ProviderException.Kind.NO_VISION_MODEL, kindOf { provider.readImage(ByteArray(10), "fa") })
        cfg = cfg.copy(visionModel = "mock-vision")
        assertEquals(MockAi.NOTEBOOK_DEFAULT, provider.readImage(ByteArray(10), "fa"))
        assertEquals("white", provider.testVision("mock-vision"))
        assertTrue("mock-vision" in provider.listModels())
    }
}
