package io.github.amirabbasjadidi.dabir.voice

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class EdgeTtsTest {
    @Test fun tokenShapeAndWindow() {
        val t = EdgeDrm.token(1_700_000_000)
        assertTrue(t, Regex("^[0-9A-F]{16}-[0-9A-F]{64}$").matches(t))
        // Same 5-minute window → same token; the next window → another one.
        val start = (1_700_000_000L + 11644473600L).let { it - it % 300 } - 11644473600L
        assertEquals(EdgeDrm.token(start), EdgeDrm.token(start + 299))
        assertNotEquals(EdgeDrm.token(start), EdgeDrm.token(start + 300))
    }

    @Test fun framesAndMessages() {
        val headers = "X-RequestId:1\r\nContent-Type:audio/mpeg\r\nPath:audio\r\n".toByteArray()
        val frame = byteArrayOf(0, headers.size.toByte()) + headers + byteArrayOf(1, 2, 3)
        assertArrayEquals(byteArrayOf(1, 2, 3), EdgeTts.audioOf(frame))
        assertEquals(null, EdgeTts.audioOf(byteArrayOf(0, 2, 'a'.code.toByte(), 'b'.code.toByte())))
        assertEquals("turn.end", EdgeTts.pathOf("X-RequestId:1\r\nPath:turn.end\r\n\r\n{}"))
        assertEquals("Microsoft Server Speech Text to Speech Voice (fa-IR, DilaraNeural)", EdgeTts.fullName("fa-IR-DilaraNeural"))
        assertTrue(EdgeTts.ssml("a < b & c", "en-US-AriaNeural").contains("a &lt; b &amp; c"))
    }

    @Test fun longTextIsSplitUnderTheByteLimit() {
        val text = List(900) { "سلام" }.joinToString(" ")
        val parts = EdgeTts.chunks(text)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.toByteArray().size <= 4096 - 600 })
        assertEquals(text.replace(" ", ""), parts.joinToString("").replace(" ", ""))
    }

    /** Talks to the real service; run locally with -Dedge.live=true (CI has no business calling Microsoft). */
    @Test fun liveSynthesis() = runBlocking {
        assumeTrue(System.getProperty("edge.live") == "true" || System.getenv("EDGE_LIVE") == "true")
        val mp3 = EdgeTts().synthesize("سلام، این یک آزمایش است.", "fa-IR-DilaraNeural")
        assertTrue("got ${mp3.size} bytes", mp3.size > 4000)
        val en = EdgeTts().synthesize("Hello, this is a test.", "en-US-EmmaMultilingualNeural")
        assertTrue(en.size > 4000)
    }
}
