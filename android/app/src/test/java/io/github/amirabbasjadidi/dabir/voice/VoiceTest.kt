package io.github.amirabbasjadidi.dabir.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceTest {
    private fun run(vad: Vad, rms: Double, frames: Int) = (1..frames).map { vad.feed(rms) }

    @Test fun speechThenSilenceEnds() {
        val vad = Vad()
        run(vad, 100.0, 20) // room noise
        val talk = run(vad, 3000.0, 50) // 1 s of voice
        assertEquals(Vad.Event.START, talk[3])
        val quiet = run(vad, 100.0, 60)
        assertEquals(Vad.Event.END, quiet[54]) // 1.1 s of quiet
        assertEquals(Vad.Event.SPEECH, quiet[53])
    }

    @Test fun shortNoiseIsDropped() {
        val vad = Vad()
        run(vad, 100.0, 20)
        run(vad, 3000.0, 6) // a 120 ms knock
        assertEquals(Vad.Event.DISCARD, run(vad, 100.0, 60).first { it != Vad.Event.SPEECH })
        // and it listens again afterwards
        assertEquals(Vad.Event.START, run(vad, 3000.0, 5).first { it != Vad.Event.QUIET })
    }

    @Test fun steadyNoiseNeverStarts() {
        val vad = Vad()
        assert(run(vad, 250.0, 500).all { it == Vad.Event.QUIET })
    }

    @Test fun wavHeader() {
        val w = wav(ByteArray(320), 16000)
        assertEquals(364, w.size)
        assertEquals("RIFF", String(w, 0, 4)); assertEquals("WAVE", String(w, 8, 4)); assertEquals("data", String(w, 36, 4))
        assertEquals(16000, (w[24].toInt() and 255) or ((w[25].toInt() and 255) shl 8))
    }

    @Test fun elevenLinks() {
        assertEquals("zagI4JNTfBvHyoNxaZWj", Voices.elevenId("https://elevenlabs.io/voices/zagI4JNTfBvHyoNxaZWj"))
        assertEquals("zagI4JNTfBvHyoNxaZWj", Voices.elevenId(" zagI4JNTfBvHyoNxaZWj "))
        assertEquals("zagI4JNTfBvHyoNxaZWj", Voices.elevenId("https://elevenlabs.io/app/voice-library?voiceId=zagI4JNTfBvHyoNxaZWj"))
        assertEquals("zagI4JNTfBvHyoNxaZWj", Voices.elevenId("https://elevenlabs.io/fa/voices/zagI4JNTfBvHyoNxaZWj?ref=x"))
        assertNull(Voices.elevenId("https://example.com/voices/zagI4JNTfBvHyoNxaZWj"))
        assertNull(Voices.elevenId("hello"))
    }

    @Test fun customVoicesRoundTrip() {
        val v = listOf(Voice("PEdcOLzbXYhL8IKOswXB", "آران\tتست", "fa", custom = true))
        assertEquals(listOf(v[0].copy(name = "آران تست")), Voices.decode(Voices.encode(v)))
        assertEquals("zagI4JNTfBvHyoNxaZWj", Voices.DEFAULT["fa"])
        assert(Voices.forLang("en", emptyList()).none { it.lang == "fa" })
    }
}
