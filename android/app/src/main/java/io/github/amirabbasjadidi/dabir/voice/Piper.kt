package io.github.amirabbasjadidi.dabir.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import io.github.amirabbasjadidi.dabir.net.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

/**
 * The Persian Piper voice, run on the phone by sherpa-onnx (docs/VOICE.md). The voice files (about 70 MB) are
 * downloaded once from the Dabir server and kept in the app's private storage.
 */
class Piper(context: Context) {
    private val root = File(context.filesDir, "voice")
    private val dir = File(root, "current")
    private val lock = Mutex()
    private var engine: OfflineTts? = null
    private var track: AudioTrack? = null

    val installed get() = File(dir, "tokens.txt").isFile && File(dir, "espeak-ng-data").isDirectory && model() != null

    private fun model() = dir.listFiles { f -> f.name.endsWith(".onnx") }?.firstOrNull()

    /** Downloads and unpacks the server's voice. [progress] gets a fraction 0..1. Throws on failure. */
    suspend fun install(api: Api, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val zip = File(root, "voice.zip").apply { parentFile!!.mkdirs() }
        api.download("/api/voice/download", zip) { done, total -> if (total > 0) progress(done.toFloat() / total) }
        val tmp = File(root, "unpack").apply { deleteRecursively(); mkdirs() }
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val out = File(tmp, e.name)
                require(out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) { "bad zip entry" } // no ../ escapes
                if (e.isDirectory) out.mkdirs() else { out.parentFile!!.mkdirs(); out.outputStream().use { z.copyTo(it) } }
            }
        }
        zip.delete()
        lock.withLock {
            engine?.release(); engine = null
            dir.deleteRecursively()
            check(tmp.renameTo(dir))
        }
        check(installed) { "voice files incomplete" }
    }

    suspend fun remove() = lock.withLock { engine?.release(); engine = null; dir.deleteRecursively() }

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

    /** Speaks [text]; false when no voice is installed or it produced nothing. */
    suspend fun speak(text: String): Boolean {
        val (samples, rate) = synthesize(text) ?: return false
        if (samples.isEmpty()) return false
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
        return true
    }

    fun stop() {
        track?.run { runCatching { stop() }; release() }
        track = null
    }
}
