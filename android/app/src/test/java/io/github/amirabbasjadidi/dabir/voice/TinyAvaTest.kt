package io.github.amirabbasjadidi.dabir.voice

import io.github.amirabbasjadidi.dabir.ai.AiConfig
import io.github.amirabbasjadidi.dabir.ai.Provider
import io.github.amirabbasjadidi.dabir.voice.tinyava.EnglishPhonemizer
import io.github.amirabbasjadidi.dabir.voice.tinyava.LanguageSpanSplitter
import io.github.amirabbasjadidi.dabir.voice.tinyava.PersianPhonemeMapper
import io.github.amirabbasjadidi.dabir.voice.tinyava.PersianTextNormalizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TinyAvaTest {
    @Test fun normaliserKeepsShortVowelsAndSpellsNumbers() {
        val s = PersianTextNormalizer.normalize("كتابِ من ۱۲ تا است")
        assertEquals("کتابِ من دوازده تا است", s) // Arabic kaf folded, kasra kept, digits in words
        assertEquals("گُلّ", PersianTextNormalizer.normalize("گُلّ")) // damma and shadda kept
        assertEquals("مثلا", PersianTextNormalizer.normalize("مثلاً")) // tanvin is not read by the model
        assertEquals("ساعت چهارده و سی دقیقه", PersianTextNormalizer.normalize("ساعت 14:30"))
    }

    @Test fun sentencesAndPunctuation() {
        assertEquals(listOf("سلام.", "خوبی؟"), PersianTextNormalizer.splitSentences("سلام. خوبی؟"))
        assertEquals(listOf(false to "سلام", true to ",", false to "خوبی", true to "?"), PersianPhonemeMapper.splitPunctChunks("سلام، خوبی؟"))
        assertEquals("سلام.", PersianTextNormalizer.ensureTerminalMark("سلام"))
    }

    @Test fun phonemesBecomeTokensWithStressAndEzafe() {
        val words = PersianPhonemeMapper.repr1ToWords("ketAb-e man")
        assertEquals(listOf("k" to 0, "e" to 0, "t" to 0, "ɑ" to 1, "b" to 0, "e" to 2), words[0])
        assertEquals(listOf("m" to 0, "a" to 1, "n" to 0), words[1])
        val t = PersianPhonemeMapper.buildTokenSequence(listOf(false to words, true to "."))!!
        assertEquals(listOf("<bos>", "k", "e", "t", "ɑ", "b", "e", "<sp>", "m", "a", "n", ".", "<eos>"), t.symbols)
        assertEquals(t.symbols.map { PersianPhonemeMapper.SYMBOLS.indexOf(it).toLong() }, t.tokenIds.toList())
        assertEquals(84, PersianPhonemeMapper.SYMBOLS.size) // the model's symbol table (tiny-ava-v2.json)
    }

    @Test fun byt5RoundTrip() {
        val ids = PersianPhonemeMapper.byt5Encode("سلام")
        assertEquals(1L, ids.last()) // </s>
        assertEquals("سلام", PersianPhonemeMapper.byt5Decode(ids.dropLast(1).map { it.toInt() }))
    }

    @Test fun mixedTextIsSplitByScript() {
        assertEquals(listOf(LanguageSpanSplitter.Span(LanguageSpanSplitter.Lang.FA, "جلسه با"), LanguageSpanSplitter.Span(LanguageSpanSplitter.Lang.EN, "Google Meet"),
            LanguageSpanSplitter.Span(LanguageSpanSplitter.Lang.FA, "ساعت ۳")), LanguageSpanSplitter.split("جلسه با Google Meet ساعت ۳"))
    }

    @Test fun englishWordsComeFromTheLexicon() {
        val p = EnglishPhonemizer.fromMaps(PersianPhonemeMapper.SYMBOL_TO_ID, mapOf("hi" to "h ˈaɪ"))
        val t = p.phonemize("hi")!!
        val ids = PersianPhonemeMapper.SYMBOL_TO_ID
        assertEquals(listOf("<bos>", "h", "aɪ", ".", "<eos>").map { ids.getValue(it).toLong() }, t.tokenIds.toList())
        assertEquals(listOf(0L, 0L, 1L, 0L, 0L), t.stressIds.toList())
    }

    @Test fun voicesPerLanguage() {
        assertEquals(listOf("parisa", "mana"), Engines.voices(Engines.TINYAVA, "fa").map { it.id })
        assertEquals(listOf("maya"), Engines.voices(Engines.TINYAVA, "en").map { it.id })
        assertTrue(Engines.TINYAVA in Engines.ALL && Engines.TINYAVA in Engines.OFFLINE)
        assertEquals(mapOf("parisa" to 0L, "mana" to 2L, "maya" to 3L), TinyAva.SPEAKERS)
    }

    @Test fun fallbackOrder() {
        assertEquals(listOf(Engines.PIPER, Engines.TINYAVA), Engines.fallbacks(Engines.GEMINI, Engines.PIPER))
        assertEquals(listOf(Engines.TINYAVA, Engines.PIPER), Engines.fallbacks(Engines.EDGE, Engines.TINYAVA))
        assertEquals(listOf(Engines.PIPER, Engines.TINYAVA), Engines.fallbacks(Engines.PIPER, Engines.TINYAVA)) // Piper chosen: Piper first
        assertEquals(listOf(Engines.PIPER), Engines.fallbacks(Engines.TINYAVA, Engines.TINYAVA)) // never retries the engine that failed
    }

    @Test fun pcmAndPeakLimit() {
        assertArrayEquals(byteArrayOf(0, 0, -1, 127, 1, -128), TinyAva.pcm16(floatArrayOf(0f, 1f, -2f)))
        assertEquals(0.99f, TinyAva.limitPeak(floatArrayOf(0.5f, -2f)).maxOf { kotlin.math.abs(it) }, 1e-6f)
        val quiet = floatArrayOf(0.2f)
        assertTrue(TinyAva.limitPeak(quiet) === quiet)
    }

    @Test fun tinyAvaGoesThroughTheCacheAndUsageLog() = runBlocking {
        val dir = Files.createTempDirectory("tiny").toFile()
        val usage = mutableListOf<TtsUsage>()
        var calls = 0
        val wav = wav(ByteArray(48_000), TinyAva.RATE)
        val tts = Tts(Provider({ AiConfig() }, { null }), EdgeTts(), IranTts({ null }, { HttpTtsConfig() }), AudioCache(dir, { 10_000_000 }),
            { usage += it }, { }, tinyAva = { text, voice, lang -> calls++; assertEquals("سلام" to "mana", text to voice); assertEquals("fa", lang); wav })
        val c = TtsChoice(Engines.TINYAVA, "", "mana", "fa")
        assertArrayEquals(wav, tts.audio("سلام", c))
        assertArrayEquals(wav, tts.audio("سلام", c))
        assertEquals(1, calls)
        assertEquals(listOf(false, true), usage.map { it.cached })
        assertEquals(1000L, usage[0].audioMs)
    }
}
