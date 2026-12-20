package io.github.amirabbasjadidi.dabir.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.amirabbasjadidi.dabir.core.Diacritics
import io.github.amirabbasjadidi.dabir.core.Emoji
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.max
import kotlin.math.sqrt

/**
 * End-of-speech detection on 20 ms frames of 16-bit audio: calibrates on the room noise first, starts after 80 ms of
 * voice, ends after [silenceMs] of quiet. Speech shorter than [minSpeechMs] (a cough, a door) is dropped.
 */
class Vad(private val frameMs: Int = 20, private val silenceMs: Int = 1100, private val minSpeechMs: Int = 350,
          private val maxMs: Int = 60_000, private val floor: Double = 300.0) {
    enum class Event { QUIET, START, SPEECH, DISCARD, END }

    private var frames = 0
    private var noise = 0.0
    private var voiced = 0
    private var speaking = false
    private var speech = 0
    private var silent = 0

    fun feed(rms: Double): Event {
        frames++
        if (frames <= 10) { noise = max(noise, rms); return Event.QUIET }
        val loud = rms > max(noise * 2.5, floor)
        if (!speaking) {
            if (loud) voiced++ else { voiced = 0; noise = noise * 0.95 + rms * 0.05 }
            if (voiced < 4) return Event.QUIET
            speaking = true; speech = voiced; silent = 0
            return Event.START
        }
        speech++
        silent = if (loud) 0 else silent + 1
        if (silent * frameMs < silenceMs && speech * frameMs < maxMs) return Event.SPEECH
        speaking = false; voiced = 0
        return if ((speech - silent) * frameMs < minSpeechMs) Event.DISCARD else Event.END
    }
}

/** 16-bit mono PCM → a WAV file. */
fun wav(pcm: ByteArray, rate: Int): ByteArray = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN).apply {
    put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
    put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
    put("data".toByteArray()); putInt(pcm.size); put(pcm)
}.array()

/** Listens on the microphone until the user has said something and stopped; [level] (0..1) drives the orb. */
class Listener {
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level

    /** A WAV of one utterance. Cancel the coroutine to stop listening. Needs RECORD_AUDIO. */
    @SuppressLint("MissingPermission")
    suspend fun listen(): ByteArray = withContext(Dispatchers.IO) {
        val rate = 16000
        val frame = 320 // 20 ms
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, max(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), frame * 20))
        check(rec.state == AudioRecord.STATE_INITIALIZED) { "microphone unavailable" }
        val vad = Vad()
        val buf = ShortArray(frame)
        val pre = ArrayDeque<ByteArray>() // 300 ms before the voice starts, so the first syllable is not cut
        val out = ByteArrayOutputStream()
        rec.startRecording()
        try {
            while (isActive) {
                val n = rec.read(buf, 0, frame)
                if (n <= 0) continue
                var sum = 0.0
                for (i in 0 until n) sum += buf[i].toDouble() * buf[i]
                val rms = sqrt(sum / n)
                _level.value = (rms / 4000).toFloat().coerceIn(0f, 1f)
                val bytes = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN).apply { asShortBuffer().put(buf, 0, n) }.array()
                when (vad.feed(rms)) {
                    Vad.Event.QUIET -> { pre.addLast(bytes); if (pre.size > 15) pre.removeFirst() }
                    Vad.Event.START -> { pre.forEach(out::write); pre.clear(); out.write(bytes) }
                    Vad.Event.SPEECH -> out.write(bytes)
                    Vad.Event.DISCARD -> out.reset()
                    Vad.Event.END -> return@withContext wav(out.toByteArray(), rate)
                }
            }
            throw CancellationException()
        } finally {
            runCatching { rec.stop() }
            rec.release()
            _level.value = 0f
        }
    }
}

/**
 * Speaks replies: the chosen engine's audio ([ai]; null means "use the on-device voice"), and when that fails, once
 * on the phone so the reply is still heard: Piper and tiny-ava ([offline]; null when it is not installed or was the
 * engine that failed), in the order [offlineFirst] says, then the phone's own voice; [aiError] says why, for a small
 * note on screen. [onLocal] logs Piper's speech (characters, length) for the usage screen.
 */
class Speaker(context: Context, private val piper: (String) -> Piper, private val ai: suspend (text: String, lang: String) -> ByteArray?,
              private val onLocal: (chars: Int, ms: Long) -> Unit = { _, _ -> },
              private val offline: suspend (text: String, lang: String) -> ByteArray? = { _, _ -> null },
              private val offlineFirst: () -> Boolean = { false }) {
    private val appContext = context.applicationContext
    private var ready = false
    private var done: CompletableDeferred<Unit>? = null
    private var player: MediaPlayer? = null
    private val tts = TextToSpeech(appContext) { ready = it == TextToSpeech.SUCCESS }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { done?.complete(Unit) }
            @Deprecated("Deprecated in Java") override fun onError(id: String?) { done?.complete(Unit) }
        })
    }

    /** Why the chosen engine last failed and Piper spoke instead (null when it worked or is off). */
    var aiError: Exception? = null
        private set

    private var job: Job? = null

    /**
     * Speaks [reply] sentence by sentence and returns when it is over; false when nothing could speak (the reply is on
     * screen anyway). The first sentence plays as soon as it is ready while the next two are made; each sentence that
     * the chosen engine could not make is spoken on the phone. [stop] ends it and cancels the requests still running.
     */
    suspend fun say(reply: String, lang: String): Boolean {
        stop()
        val text = Emoji.strip(reply).ifEmpty { return false }
        val parts = Sentences.split(text)
        var spoke = false
        var failed: Exception? = null
        var mine: Job? = null
        try {
            coroutineScope {
                mine = coroutineContext.job; job = mine
                pipelined(parts.size, ahead = 2, fetch = { i ->
                    try { ai(parts[i], lang) to null } catch (e: CancellationException) { throw e } catch (e: Exception) { null to e }
                }) { i, (audio, error) ->
                    if (error != null && failed == null) failed = error
                    if (speakOne(parts[i], audio, lang)) spoke = true
                }
            }
        } catch (e: CancellationException) {
            if (job === mine) stop() // else a newer [say] already stopped this one
            if (currentCoroutineContext().isActive) return true // stopped by [stop], not by the caller
            throw e
        } finally {
            aiError = failed
            if (job === mine) job = null
        }
        return spoke
    }

    /** One sentence: the engine's [audio], else on the phone (Piper and tiny-ava in the chosen order, then Android's voice). */
    private suspend fun speakOne(text: String, audio: ByteArray?, lang: String): Boolean {
        if (audio != null && playAndWait(audio)) return true
        val tinyFirst = offlineFirst()
        if (tinyFirst && playOffline(text, lang)) return true
        val plain = Diacritics.strip(text) // tiny-ava's marks are for tiny-ava only
        val d = CompletableDeferred<Unit>().also { done = it }
        val ms = try { piper(lang).speak(plain) } catch (e: CancellationException) { throw e } catch (_: Exception) { 0L }
        if (ms > 0) { onLocal(plain.length, ms); withTimeoutOrNull(ms + 150) { d.await() }; return true }
        if (!tinyFirst && playOffline(text, lang)) return true
        if (ready) {
            val locale = Locale.forLanguageTag(lang)
            if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                tts.language = locale
                tts.speak(plain, TextToSpeech.QUEUE_FLUSH, null, "reply")
                withTimeoutOrNull(60_000) { d.await() }
                return true
            }
        }
        return false
    }

    private suspend fun playOffline(text: String, lang: String): Boolean {
        val audio = try { offline(text, lang) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return false
        return playAndWait(audio)
    }

    private suspend fun playAndWait(audio: ByteArray): Boolean {
        val d = CompletableDeferred<Unit>().also { done = it }
        if (!play(audio, d)) return false
        d.await(); return true
    }

    /** Plays audio (a voice sample in Settings) and returns when it is over. */
    suspend fun playOnly(mp3: ByteArray) {
        stop()
        val d = CompletableDeferred<Unit>().also { done = it }
        try { if (play(mp3, d)) d.await() } catch (e: CancellationException) { stop(); throw e }
    }

    private suspend fun play(mp3: ByteArray, d: CompletableDeferred<Unit>): Boolean = withContext(Dispatchers.IO) {
        player?.release(); player = null
        val f = File(appContext.cacheDir, "reply.audio").apply { writeBytes(mp3) }
        runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                setDataSource(f.path)
                setOnCompletionListener { d.complete(Unit) }
                setOnErrorListener { _, _, _ -> d.complete(Unit); true }
                prepare()
                player = this
                start()
            }
        }.isSuccess
    }

    fun stop() {
        job?.cancel(); job = null
        player?.run { runCatching { stop() }; release() }
        player = null
        piper("fa").stop(); piper("en").stop()
        if (ready) tts.stop()
        done?.complete(Unit)
    }

    fun release() { stop(); tts.shutdown() }
}
