package io.github.amirabbasjadidi.dabir.voice

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.speech.tts.TextToSpeech
import io.github.amirabbasjadidi.dabir.net.Api
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.Locale

/** Push-to-talk recording: AAC in an MP4 container (accepted by the transcription API as audio/mp4). */
class Recorder(private val context: Context) {
    private var rec: MediaRecorder? = null
    private var started = 0L
    val file = File(context.cacheDir, "voice.m4a")

    fun start() {
        stop()
        file.delete()
        rec = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()).apply {
            setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(16000)
            setAudioEncodingBitRate(48000)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        started = System.currentTimeMillis()
    }

    /** The recording, or null when it was too short to hold any words. */
    fun stop(): File? {
        val r = rec ?: return null
        rec = null
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        return if (ok && System.currentTimeMillis() - started > 600 && file.length() > 0) file else null
    }
}

/**
 * Spoken replies. Order: for Persian the on-device Piper voice when downloaded; then the phone's own voice when it
 * has the language; then the server's speech endpoint (if the admin enabled one). Returns false when nothing spoke.
 */
class Speaker(context: Context, private val api: Api, private val piper: Piper) {
    private val appContext = context.applicationContext
    private var ready = false
    private val tts = TextToSpeech(appContext) { ready = it == TextToSpeech.SUCCESS }
    private var player: MediaPlayer? = null

    suspend fun speak(text: String, lang: String): Boolean {
        stop()
        if (lang == "fa" && runCatching { piper.speak(text) }.getOrDefault(false)) return true
        if (ready) {
            val locale = Locale.forLanguageTag(lang)
            if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                tts.language = locale
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
                return true
            }
        }
        val audio = runCatching { api.bytes("/api/tts", buildJsonObject { put("text", text) }) }.getOrNull() ?: return false
        val f = File(appContext.cacheDir, "reply.mp3").apply { writeBytes(audio) }
        player = MediaPlayer().apply { setDataSource(f.absolutePath); setOnCompletionListener { it.release(); player = null }; prepare(); start() }
        return true
    }

    fun stop() {
        piper.stop()
        if (ready) tts.stop()
        player?.run { runCatching { stop() }; release() }
        player = null
    }
}
