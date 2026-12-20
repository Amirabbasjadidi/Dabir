package io.github.amirabbasjadidi.dabir.ai

import io.github.amirabbasjadidi.dabir.testing.MemoryPrefs
import io.github.amirabbasjadidi.dabir.testing.MockAi
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DebugLogTest {
    private var now = 1_000_000L
    private val dir: File = Files.createTempDirectory("debug").toFile()
    private val sp = MemoryPrefs()
    private fun log() = DebugLog(File(dir, "log.json"), sp) { now }
    private fun entry(ok: Boolean, error: String = "") = DebugEntry(now, "chat", "provider", "m", "/chat/completions", if (ok) 200 else 500, ok, error)

    @Test fun recordsOnlyWhileOnAndTurnsItselfOffAfterADay() {
        val d = log()
        d.record(entry(false))
        assertTrue(d.entries.value.isEmpty())
        d.setOn(true)
        d.record(entry(false)); d.record(entry(true))
        assertEquals(1, d.entries.value.size) // successes only with "every call"
        d.setEveryCall(true); d.record(entry(true))
        assertEquals(2, d.entries.value.size)
        now += DebugLog.DURATION_MS + 1
        assertFalse(d.on)
        d.record(entry(false))
        assertEquals(2, d.entries.value.size)
        assertEquals(2, log().entries.value.size) // kept on disk
    }

    @Test fun keepsTheLast500AndNeverAKey() {
        val d = log().apply { setOn(true); secrets = { listOf("aa-SECRETKEY123456") } }
        repeat(DebugLog.MAX + 20) { d.record(entry(false, "#$it")) }
        assertEquals(DebugLog.MAX, d.entries.value.size)
        assertEquals("#20", d.entries.value.first().error)
        d.record(entry(false, """{"error":"bad key aa-SECRETKEY123456"} Authorization: Bearer sk-abcdefghijklmnop api_key=zzzzzzzzzzzz"""))
        val stored = d.entries.value.last().error
        assertFalse(stored, "SECRETKEY" in stored || "abcdefghijklmnop" in stored || "zzzzzzzz" in stored)
        assertTrue(DebugLog.toText(d.entries.value).contains("HTTP 500"))
        assertTrue(DebugLog.toJson(d.entries.value).contains("\"endpoint\""))
    }

    @Test fun providerFailuresCarryTheFullErrorAnd429IsLimited() = runBlocking {
        val server = MockWebServer().apply { dispatcher = MockAi(); start() }
        val d = log().apply { setOn(true) }
        val p = Provider({ AiConfig(baseUrl = server.url("/v1").toString(), fallbackModel = "", timeoutSec = 5) }, { "limited-key" }, debug = d)
        val e = runCatching { p.chat(listOf(Provider.message("user", "hi"))) }.exceptionOrNull() as ProviderException
        assertTrue(e.limited)
        assertTrue(e.body.contains("insufficient credit"))
        val logged = d.entries.value.single()
        assertEquals(429, logged.status); assertEquals("chat", logged.kind); assertEquals("/chat/completions", logged.endpoint)
        assertTrue(logged.error.contains("insufficient_quota"))
        assertEquals(2, logged.chars)
        server.close()
    }
}
