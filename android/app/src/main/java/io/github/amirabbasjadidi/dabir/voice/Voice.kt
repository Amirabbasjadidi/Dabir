package io.github.amirabbasjadidi.dabir.voice

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.speech.tts.TextToSpeech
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
 * Spoken replies. Order: the on-device Piper voice for the language when installed; then the phone's own voice when it
 * has the language. Returns false when nothing spoke (the reply is on screen anyway).
 */
class Speaker(context: Context, private val piper: (String) -> Piper) {
    private val appContext = context.applicationContext
    private var ready = false
    private val tts = TextToSpeech(appContext) { ready = it == TextToSpeech.SUCCESS }

    suspend fun speak(text: String, lang: String): Boolean {
        stop()
        if (runCatching { piper(lang).speak(text) }.getOrDefault(false)) return true
        if (ready) {
            val locale = Locale.forLanguageTag(lang)
            if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                tts.language = locale
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
                return true
            }
        }
        return false
    }

    fun stop() {
        piper("fa").stop(); piper("en").stop()
        if (ready) tts.stop()
    }
}
