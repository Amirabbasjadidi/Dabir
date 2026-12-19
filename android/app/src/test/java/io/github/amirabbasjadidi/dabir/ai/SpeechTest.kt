package io.github.amirabbasjadidi.dabir.ai

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** The two AI voice paths: ElevenLabs through /audio/speech, OpenAI voices through an audio chat completion. */
class SpeechTest {
    private val mp3 = ByteArray(1000) { (it % 251).toByte() }.also { it[0] = 0x49 } // "ID3…"
    private val seen = mutableListOf<String>()
    private var speechBody: ByteArray = mp3
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body!!.utf8()
                seen += request.url.encodedPath + " " + body
                return when (request.url.encodedPath) {
                    "/v1/audio/speech" -> MockResponse.Builder().code(200).body(Buffer().write(speechBody)).build()
                    else -> MockResponse.Builder().code(200).body(
                        """{"choices":[{"message":{"content":null,"audio":{"data":"${Base64.getEncoder().encodeToString(mp3)}","transcript":"x"}}}]}""").build()
                }
            }
        }
        start()
    }
    private val provider = Provider({ AiConfig(baseUrl = server.url("/v1").toString(), timeoutSec = 5) }, { "k" })

    @After fun stop() = server.close()

    @Test fun elevenVoiceUsesSpeechEndpoint() = runBlocking {
        assertArrayEquals(mp3, provider.speech("سلام", "eleven_v4", "zagI4JNTfBvHyoNxaZWj", eleven = true))
        assertTrue(seen.single().startsWith("/v1/audio/speech "))
        assertTrue("\"voice\":\"zagI4JNTfBvHyoNxaZWj\"" in seen.single())
    }

    @Test fun openAiVoiceUsesAudioChat() = runBlocking {
        assertArrayEquals(mp3, provider.speech("سلام", "gpt-audio-1.5", "marin", eleven = false))
        assertTrue(seen.single().startsWith("/v1/chat/completions "))
        assertTrue("\"modalities\":[\"text\",\"audio\"]" in seen.single() && "\"voice\":\"marin\"" in seen.single())
    }

    @Test fun jsonInsteadOfAudioIsAnError() {
        speechBody = """{"error":{"message":"no"}}""".padEnd(400).toByteArray()
        val kind = runCatching { runBlocking { provider.speech("x", "eleven_v4", "v", eleven = true) } }.exceptionOrNull() as ProviderException
        assertEquals(ProviderException.Kind.BAD_ANSWER, kind.kind)
    }
}
