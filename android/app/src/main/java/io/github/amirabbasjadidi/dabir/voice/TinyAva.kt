package io.github.amirabbasjadidi.dabir.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import io.github.amirabbasjadidi.dabir.voice.tinyava.EnglishPhonemizer
import io.github.amirabbasjadidi.dabir.voice.tinyava.LanguageSpanSplitter
import io.github.amirabbasjadidi.dabir.voice.tinyava.PersianPhonemeMapper
import io.github.amirabbasjadidi.dabir.voice.tinyava.PersianTextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.abs

/**
 * tiny-ava v2 (Mehdi Allahyari / OncillaAI, https://huggingface.co/mehdi-hf/tiny-ava, CC BY 4.0): a small offline voice
 * for Persian (Parisa, Mana) and English (Maya), run with ONNX Runtime. Persian text goes through the author's
 * normaliser and the persian-g2p-tiny phonemiser (which keeps fatha, kasra, damma and shadda as written), English
 * through the tiny-voca lexicon; this follows the author's Android engine (TinyAvaEngine.kt) at speed 1.
 * The ~40 MB of files are a download ([VoicePack]); [wav] returns 24 kHz 16-bit WAV.
 */
class TinyAva(context: Context) : VoicePack(context, Engines.TINYAVA, "tinyava") {
    companion object {
        const val RATE = 24_000
        const val SOURCE_URL = "https://github.com/Amirabbasjadidi/Dabir/releases/download/voice-tinyava-1/dabir-voice-tinyava-v2.zip"
        const val SOURCE_SHA = "38be0ce3be938d9a2d33aa1a6862dd0dbb0cbee894d92d0f0b40177abc7949cf"
        private val FILES = listOf("tiny-ava-v2.onnx", "g2p_encoder.onnx", "g2p_decoder.onnx", "lexicon_en.tsv")
        /** The model's speaker ids (voa_man, id 1, is left out). */
        val SPEAKERS = mapOf("parisa" to 0L, "mana" to 2L, "maya" to 3L)
        private const val MAYA = 3L
        private const val MAX_G2P_LEN = 256
        private const val MAX_TOKENS = 512
        private const val PITCH_RANGE = 1.05f // the author's default

        /** 16-bit little-endian PCM of [samples] (-1..1). */
        fun pcm16(samples: FloatArray): ByteArray = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            for (s in samples) putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        }.array()

        /** Scales [wave] down when it peaks over 0.99, as the author's engine does. */
        fun limitPeak(wave: FloatArray): FloatArray {
            val max = wave.maxOfOrNull { abs(it) } ?: 0f
            if (max <= 0.99f) return wave
            val k = 0.99f / max
            return FloatArray(wave.size) { wave[it] * k }
        }
    }

    override val source = SOURCE_URL to SOURCE_SHA
    override fun complete(d: File) = FILES.all { File(d, it).isFile }

    private var env: OrtEnvironment? = null
    private var tts: OrtSession? = null
    private var encoder: OrtSession? = null
    private var decoder: OrtSession? = null
    private var english: EnglishPhonemizer? = null

    override fun release() {
        listOfNotNull(tts, encoder, decoder).forEach { runCatching { it.close() } }
        tts = null; encoder = null; decoder = null; english = null
    }

    /** [text] spoken by [voice] ("parisa", "mana" or "maya"), as WAV. Throws when the voice is not installed. */
    suspend fun wav(text: String, voice: String, lang: String): ByteArray = withContext(Dispatchers.Default) {
        lock.withLock {
            check(installed) { "tiny-ava is not downloaded" }
            load()
            val persian = SPEAKERS[voice]?.takeIf { it != MAYA } ?: 0L
            val main = if (lang == "fa") LanguageSpanSplitter.Lang.FA else LanguageSpanSplitter.Lang.EN
            val parts = PersianTextNormalizer.splitSentences(text).map { sentence(it, persian, main) }.filter { it.isNotEmpty() }
            val all = FloatArray(parts.sumOf { it.size }).also { out -> var at = 0; parts.forEach { it.copyInto(out, at); at += it.size } }
            wav(pcm16(limitPeak(all)), RATE)
        }
    }

    private fun load() {
        if (tts != null) return
        // A native library that fails to load is an Error; make it an ordinary failure so the reply falls back.
        val e = try { OrtEnvironment.getEnvironment() } catch (t: LinkageError) { throw IllegalStateException("ONNX Runtime: ${t.message}", t) }
        env = e
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        encoder = e.createSession(File(dir, "g2p_encoder.onnx").path, opts)
        decoder = e.createSession(File(dir, "g2p_decoder.onnx").path, opts)
        tts = e.createSession(File(dir, "tiny-ava-v2.onnx").path, opts)
        english = EnglishPhonemizer.load(File(dir, "lexicon_en.tsv"))
    }

    /** One sentence, Persian and English parts each with its voice, 55 ms apart (as in the author's engine). */
    private fun sentence(raw: String, persian: Long, main: LanguageSpanSplitter.Lang): FloatArray {
        val gap = FloatArray((RATE * 0.055f).toInt())
        val parts = LanguageSpanSplitter.split(raw, main).map { span ->
            when (span.lang) {
                LanguageSpanSplitter.Lang.FA -> persianSpan(span.text, persian)
                LanguageSpanSplitter.Lang.EN -> english!!.phonemize(span.text)?.takeIf { it.tokenIds.size <= MAX_TOKENS }
                    ?.let { run(it.tokenIds, it.stressIds, MAYA) } ?: FloatArray(0)
            }
        }.filter { it.isNotEmpty() }
        return parts.flatMapIndexed { i, p -> if (i == 0) listOf(p) else listOf(gap, p) }
            .let { list -> FloatArray(list.sumOf { it.size }).also { out -> var at = 0; list.forEach { it.copyInto(out, at); at += it.size } } }
    }

    private fun persianSpan(text: String, voice: Long): FloatArray {
        val normalized = PersianTextNormalizer.normalize(text).ifBlank { return FloatArray(0) }
        val chunks = PersianPhonemeMapper.splitPunctChunks(PersianTextNormalizer.ensureTerminalMark(normalized)).map { (punct, piece) ->
            if (punct) true to piece else false to PersianPhonemeMapper.repr1ToWords(g2p(piece))
        }
        val t = PersianPhonemeMapper.buildTokenSequence(chunks) ?: return FloatArray(0)
        if (t.tokenIds.size > MAX_TOKENS) return FloatArray(0)
        return run(t.tokenIds, t.stressIds, voice)
    }

    /** persian-g2p-tiny (ByT5), greedy, on one clause → the phoneme notation [PersianPhonemeMapper.repr1ToWords] reads. */
    private fun g2p(clause: String): String {
        val e = env!!
        val ids = PersianPhonemeMapper.byt5Encode(clause)
        val shape = longArrayOf(1L, ids.size.toLong())
        val input = OnnxTensor.createTensor(e, LongBuffer.wrap(ids), shape)
        val mask = OnnxTensor.createTensor(e, LongBuffer.wrap(LongArray(ids.size) { 1L }), shape)
        val encoded = try { encoder!!.run(mapOf("input_ids" to input, "attention_mask" to mask)) } finally { input.close() }
        val out = arrayListOf(0)
        try {
            val hidden = encoded.get("encoder_hidden_states").get() as OnnxTensor
            for (step in 0 until MAX_G2P_LEN) {
                val d = OnnxTensor.createTensor(e, LongBuffer.wrap(LongArray(out.size) { out[it].toLong() }), longArrayOf(1L, out.size.toLong()))
                val next = try {
                    decoder!!.run(mapOf("decoder_input_ids" to d, "encoder_hidden_states" to hidden, "encoder_attention_mask" to mask)).use { r ->
                        val logits = r.get("logits").get() as OnnxTensor
                        val vocab = logits.info.shape[2].toInt()
                        val fb = logits.floatBuffer
                        val at = (out.size - 1) * vocab
                        (0 until vocab).maxBy { fb.get(at + it) }
                    }
                } finally { d.close() }
                if (next == 1) break // end of sequence
                out.add(next)
            }
        } finally { encoded.close(); mask.close() }
        return PersianPhonemeMapper.byt5Decode(out.drop(1))
    }

    private fun run(tokens: LongArray, stress: LongArray, voice: Long): FloatArray {
        val e = env!!
        val n = longArrayOf(1L, tokens.size.toLong())
        val one = longArrayOf(1L)
        val inputs = mapOf(
            "tokens" to OnnxTensor.createTensor(e, LongBuffer.wrap(tokens), n),
            "stress" to OnnxTensor.createTensor(e, LongBuffer.wrap(stress), n),
            "voice" to OnnxTensor.createTensor(e, LongBuffer.wrap(longArrayOf(voice)), one),
            "speed" to OnnxTensor.createTensor(e, FloatBuffer.wrap(floatArrayOf(1f)), one),
            "pitch_shift" to OnnxTensor.createTensor(e, FloatBuffer.wrap(floatArrayOf(0f)), one),
            "pitch_range" to OnnxTensor.createTensor(e, FloatBuffer.wrap(floatArrayOf(PITCH_RANGE)), one),
        )
        return try {
            tts!!.run(inputs).use { r -> (r.get("audio").get() as OnnxTensor).floatBuffer.let { fb -> FloatArray(fb.remaining()).also { fb.get(it) } } }
        } finally { inputs.values.forEach { it.close() } }
    }
}
