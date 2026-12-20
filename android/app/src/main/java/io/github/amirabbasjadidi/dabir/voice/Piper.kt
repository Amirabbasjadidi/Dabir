package io.github.amirabbasjadidi.dabir.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A Piper voice, run on the phone by sherpa-onnx (docs/VOICE.md); its files come and go through [VoicePack]. [key] is
 * "fa" (ganji_adabi, the default Persian voice), "fa-amir" (pertts) or "en".
 */
class Piper(context: Context, key: String) : VoicePack(context, key, dirName(key)) {
    companion object {
        /** Download URL and pinned SHA-256 per voice. */
        val SOURCES = mapOf(
            "fa" to ("https://github.com/Amirabbasjadidi/Dabir/releases/download/voice-fa-1/dabir-voice-fa-ganji_adabi.zip" to
                "d7f5290c266610d23d257ad2b4292b5b3f4b277734e4b4a89e78ca888e099a56"),
            // fa_IR-amir-medium from datacula/pertts (MIT), as packaged for sherpa-onnx.
            "fa-amir" to ("https://github.com/Amirabbasjadidi/Dabir/releases/download/voice-fa-amir-1/dabir-voice-fa-amir.zip" to
                "972e76be3be631fcd91fffbb01e5ee9d3b51cc6264b7cf5defa96668f2c06cd9"),
            "en" to ("https://github.com/Amirabbasjadidi/Dabir/releases/download/voice-en-2/dabir-voice-en-cori.zip" to
                "8a482e677b8cf045227170a0bf1b8e756e4634156ea81f4b64937c8c3aae1eca"),
        )

        /** The Persian Piper voices to choose from, the default first. */
        val PERSIAN = listOf("fa", "fa-amir")

        /** The first Persian voice keeps the folder it had before the others were added. */
        fun dirName(key: String) = if (key == "fa") "current" else key
    }

    override val source get() = SOURCES.getValue(key)
    private var engine: OfflineTts? = null
    private var track: AudioTrack? = null

    override fun complete(d: File) = File(d, "tokens.txt").isFile && File(d, "espeak-ng-data").isDirectory && model(d) != null

    override fun release() { engine?.release(); engine = null }

    private fun model(d: File = dir) = d.listFiles { f -> f.name.endsWith(".onnx") }?.firstOrNull()

    /** Synthesizes [text]; null when no voice is installed. */
    suspend fun synthesize(text: String): Pair<FloatArray, Int>? = withContext(Dispatchers.Default) {
        lock.withLock {
            if (!installed) return@withLock null
            val tts = engine ?: OfflineTts(config = OfflineTtsConfig(model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(model = model()!!.path, tokens = File(dir, "tokens.txt").path,
                    dataDir = File(dir, "espeak-ng-data").path),
                numThreads = 2, debug = false, provider = "cpu",
            ))).also { engine = it }
            val audio = tts.generate(text = text, sid = 0, speed = 1.0f)
            audio.samples to audio.sampleRate
        }
    }

    /** Starts speaking [text]; returns how long it lasts in ms, 0 when no voice is installed or it produced nothing. */
    suspend fun speak(text: String): Long {
        val (samples, rate) = synthesize(text) ?: return 0
        if (samples.isEmpty()) return 0
        stop()
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 4)
            .build()
        t.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        t.play()
        track = t
        return samples.size * 1000L / rate
    }

    fun stop() {
        track?.run { runCatching { stop() }; release() }
        track = null
    }
}
