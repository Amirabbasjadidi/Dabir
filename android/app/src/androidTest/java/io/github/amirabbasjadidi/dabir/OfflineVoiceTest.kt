package io.github.amirabbasjadidi.dabir

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.amirabbasjadidi.dabir.voice.Piper
import io.github.amirabbasjadidi.dabir.voice.Audio
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The on-device voices on the real runtime (one ONNX Runtime for Piper and tiny-ava, see app/build.gradle.kts). They
 * are downloads, so each test is skipped unless that voice is installed on the device (CI has none): install them in
 * AI settings, then run this class. The audio is left in the app's cache (offline-*.wav) to listen to.
 */
@RunWith(AndroidJUnit4::class)
class OfflineVoiceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DabirApp

    /** The author's sample sentence; their Parisa recording of it lasts 4.66 s (samples/v2/01_parisa_greeting.wav). */
    @Test fun tinyAvaSpeaksPersianAndEnglish() = runBlocking {
        assumeTrue(app.tinyAva.installed)
        val fa = app.tinyAva.wav("سلام، حال شما چطور است؟ امروز هوای تهران آفتابی است.", "parisa", "fa")
        File(app.cacheDir, "offline-tinyava-fa.wav").writeBytes(fa)
        val ms = Audio.durationMs(fa)
        assertTrue("$ms ms", ms in 3500..6000)
        val en = app.tinyAva.wav("Your meeting with Sara is at three.", "maya", "en")
        File(app.cacheDir, "offline-tinyava-en.wav").writeBytes(en)
        assertTrue(Audio.durationMs(en) in 1000..4000)
    }

    /** Every installed Persian Piper voice (ganji_adabi, pertts amir) speaks on the shared runtime. */
    @Test fun piperSpeaksOnTheSharedRuntime() = runBlocking {
        val voices = Piper.PERSIAN.map { app.voicePack(it) as Piper }.filter { it.installed }
        assumeTrue(voices.isNotEmpty())
        for (piper in voices) {
            val (samples, rate) = piper.synthesize("سلام، حال شما چطور است؟")!!
            assertTrue(piper.key, samples.size > rate) // over a second of audio
        }
    }
}
