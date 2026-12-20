package io.github.amirabbasjadidi.dabir.voice

import io.github.amirabbasjadidi.dabir.ai.ProviderException
import io.github.amirabbasjadidi.dabir.testing.MockAi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.util.concurrent.CopyOnWriteArrayList

/** Each Iranian adapter against a stand-in that answers the way the official docs (checked 2026-12-20) describe. */
class IranTtsTest {
    private val seen = CopyOnWriteArrayList<RecordedRequest>()
    private val mp3 = MockAi.SILENT_MP3
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                val p = request.url.encodedPath
                fun json(code: Int, s: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(s).build()
                fun audio() = MockResponse.Builder().code(200).body(Buffer().write(mp3)).build()
                return when {
                    p == "/avasho/request" -> if (request.headers["gateway-token"] == "good") json(201,
                        """{"data":{"status":"success","data":{"id":"68f476fd","aiResponse":{"status":2000,"result":{"filename":"x.mp3"}}}}}""")
                        else json(401, """{"message":"invalid token"}""")
                    p == "/avasho/download/68f476fd" -> audio()
                    p == "/ariana/ReadText/" -> if (request.body!!.utf8().contains("\"APIKey\":\"good\"")) audio() else MockResponse.Builder().code(200).build()
                    p == "/talkbot/REQ" -> if (request.headers["Authorization"] == "Bearer good")
                        json(200, """{"response":{"code":200,"message":"Success","download":"${url("/tmp/a.wav")}","voice_used":"parsa"}}""")
                        else json(200, """{"error":{"code":401,"message":"Authentication failed"}}""")
                    p == "/tmp/a.wav" || p == "/raw" || p == "/get" -> audio()
                    p == "/b64" -> json(200, """{"result":[{"audio":"${Base64.getEncoder().encodeToString(mp3)}"}]}""")
                    p == "/link" -> json(200, """{"data":{"url":"${url("/raw")}"}}""")
                    p == "/busy" -> json(429, """{"error":"too many requests"}""")
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        start()
    }
    private fun url(p: String) = server.url(p).toString()
    private var custom = HttpTtsConfig()
    private fun tts(key: String? = "good") = IranTts({ key }, { custom }, bases = mapOf(IranTts.AVASHO to url("/avasho"),
        IranTts.ARIANA to url("/ariana"), IranTts.TALKBOT to url("/talkbot")))
    private fun failure(block: suspend () -> Unit) = runCatching { runBlocking { block() } }.exceptionOrNull() as ProviderException

    @After fun close() = server.close()

    @Test fun avashoRequestsThenDownloads() = runBlocking {
        assertArrayEquals(mp3, tts().synthesize(IranTts.AVASHO, "سلام", "shahrzad"))
        val body = Json.parseToJsonElement(seen.first().body!!.utf8()).jsonObject
        assertEquals("shahrzad", body["speaker"]!!.jsonPrimitive.content)
        assertEquals("good", seen.last().headers["gateway-token"])
        assertEquals(ProviderException.Kind.BAD_KEY, failure { tts("bad").synthesize(IranTts.AVASHO, "سلام", "sara") }.kind)
    }

    @Test fun avashoSplitsLongTextUnder1000Chars() = runBlocking {
        val text = List(300) { "جمله‌ای کوتاه." }.joinToString(" ")
        val audio = tts().synthesize(IranTts.AVASHO, text, "sara")
        val requests = seen.filter { it.url.encodedPath == "/avasho/request" }
        assertTrue(requests.size > 1)
        assertTrue(requests.all { Json.parseToJsonElement(it.body!!.utf8()).jsonObject["text"]!!.jsonPrimitive.content.length < 1000 })
        assertEquals(mp3.size * requests.size, audio.size)
    }

    @Test fun arianaKeyInBodyAndEmptyAnswerIsABadKey() = runBlocking {
        assertArrayEquals(mp3, tts().synthesize(IranTts.ARIANA, "سلام", "Female1"))
        val body = Json.parseToJsonElement(seen.last().body!!.utf8()).jsonObject
        assertEquals("mp3", body["Format"]!!.jsonPrimitive.content); assertEquals("Female1", body["Speaker"]!!.jsonPrimitive.content)
        assertEquals(null, seen.last().headers["Authorization"])
        assertEquals(ProviderException.Kind.BAD_KEY, failure { tts("bad").synthesize(IranTts.ARIANA, "سلام", "Male1") }.kind)
    }

    @Test fun talkbotFormThenLink() = runBlocking {
        assertArrayEquals(mp3, tts().synthesize(IranTts.TALKBOT, "سلام", "parsa"))
        val form = seen.first { it.url.encodedPath == "/talkbot/REQ" }.body!!.utf8()
        assertTrue(form, form.contains("voice_id=parsa") && form.contains("text="))
        assertEquals(ProviderException.Kind.BAD_KEY, failure { tts("bad").synthesize(IranTts.TALKBOT, "سلام", "parsa") }.kind)
    }

    @Test fun noKeyMeansNotConfigured() {
        assertEquals(ProviderException.Kind.NOT_CONFIGURED, failure { tts(null).synthesize(IranTts.AVASHO, "x", "sara") }.kind)
    }

    @Test fun customRawBase64LinkAndGet() = runBlocking {
        custom = HttpTtsConfig(url = url("/raw"), authHeader = "X-Key", authFormat = "Token {key}", body = """{"t":"{text}","v":"{voice}"}""", voices = "a, b")
        assertArrayEquals(mp3, tts().synthesize(IranTts.CUSTOM, "گفت \"سلام\"\n", "a"))
        val r = seen.last()
        assertEquals("Token good", r.headers["X-Key"])
        assertEquals("گفت \"سلام\"\n", Json.parseToJsonElement(r.body!!.utf8()).jsonObject["t"]!!.jsonPrimitive.content) // escaped into valid JSON
        assertEquals(listOf("a", "b"), custom.voiceList())

        custom = custom.copy(url = url("/b64"), response = "base64", path = "result.0.audio")
        assertArrayEquals(mp3, tts().synthesize(IranTts.CUSTOM, "x", "a"))
        custom = custom.copy(url = url("/link"), response = "url", path = "data.url")
        assertArrayEquals(mp3, tts().synthesize(IranTts.CUSTOM, "x", "a"))
        custom = custom.copy(url = url("/b64"), response = "base64", path = "missing.field")
        assertEquals(ProviderException.Kind.BAD_ANSWER, failure { tts().synthesize(IranTts.CUSTOM, "x", "a") }.kind)

        custom = HttpTtsConfig(url = url("/get") + "?q={text}&v={voice}", method = "GET")
        assertArrayEquals(mp3, tts().synthesize(IranTts.CUSTOM, "سلام دنیا", "b"))
        assertEquals("سلام دنیا", seen.last().url.queryParameter("q"))

        custom = HttpTtsConfig(url = url("/busy"))
        assertTrue(failure { tts().synthesize(IranTts.CUSTOM, "x", "a") }.limited)
        custom = HttpTtsConfig(url = "http://tts.example.com/speak")
        assertEquals(ProviderException.Kind.INSECURE_URL, failure { tts().synthesize(IranTts.CUSTOM, "x", "a") }.kind)
    }

    @Test fun configRoundTripsAndPiecesCutAtSentences() {
        val c = HttpTtsConfig(url = "https://x.ir/tts", response = "url", path = "a.b")
        assertEquals(c, HttpTtsConfig.decode(HttpTtsConfig.encode(c)))
        assertEquals(HttpTtsConfig(), HttpTtsConfig.decode("not json"))
        assertEquals(listOf("یک دو.", "سه چهار."), IranTts.pieces("یک دو. سه چهار.", 9))
    }
}
