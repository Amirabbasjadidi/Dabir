package io.github.amirabbasjadidi.dabir.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * A Piper voice for [lang] (Persian or English), run on the phone by sherpa-onnx (docs/VOICE.md). The voice files are
 * downloaded once from this project's GitHub release (checked against a pinned SHA-256), or imported from a zip the
 * user picked, and kept in the app's private storage.
 */
class Piper(private val context: Context, val lang: String) {
    companion object {
        /** Download URL and pinned SHA-256 per language. */
        val SOURCES = mapOf(
            "fa" to ("https://github.com/Amirabbasjadidi/Dabir/releases/download/voice-fa-1/dabir-voice-fa-ganji_adabi.zip" to
                "d7f5290c266610d23d257ad2b4292b5b3f4b277734e4b4a89e78ca888e099a56"),
            "en" to ("https://github.com/Amirabbasjadidi/Dabir/releases/download/voice-en-1/dabir-voice-en-ljspeech.zip" to
                "e4668c99ae0211b50219ace04b3748121161d87cd15ac4f9e71da6271fc736f2"),
        )
    }

    private val root = File(context.filesDir, "voice")
    // The Persian voice keeps the folder name it had before English was added.
    private val dir = File(root, if (lang == "fa") "current" else lang)
    private val lock = Mutex()
    private var engine: OfflineTts? = null
    private var track: AudioTrack? = null

    val installed get() = File(dir, "tokens.txt").isFile && File(dir, "espeak-ng-data").isDirectory && model() != null

    private fun model() = dir.listFiles { f -> f.name.endsWith(".onnx") }?.firstOrNull()

    /** Downloads the voice zip and installs it. [progress] gets a fraction 0..1. Throws on failure or a wrong hash. */
    suspend fun download(progress: (Float) -> Unit, url: String = SOURCES.getValue(lang).first, sha256: String? = SOURCES.getValue(lang).second) = withContext(Dispatchers.IO) {
        val zip = File(root, "voice-$lang.zip").apply { parentFile!!.mkdirs() }
        OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code}" }
            val total = r.body.contentLength()
            r.body.byteStream().use { input -> zip.outputStream().use { out -> copy(input, out::write) { if (total > 0) progress(it.toFloat() / total) } } }
        }
        try { installZip(zip, sha256) } finally { zip.delete() }
    }

    /** Installs a voice zip the user picked (no hash: any Piper voice with the same layout works). */
    suspend fun import(uri: Uri) = withContext(Dispatchers.IO) {
        val zip = File(root, "voice-$lang.zip").apply { parentFile!!.mkdirs() }
        (context.contentResolver.openInputStream(uri) ?: error("cannot open file")).use { input -> zip.outputStream().use { input.copyTo(it) } }
        try { installZip(zip, null) } finally { zip.delete() }
    }

    /** Writes the installed voice as a zip to [uri], in the layout [import] reads, for use on another phone. */
    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) {
        lock.withLock {
            check(installed) { "no voice installed" }
            (context.contentResolver.openOutputStream(uri) ?: error("cannot open file")).use { out ->
                ZipOutputStream(out.buffered()).use { z ->
                    dir.walkTopDown().filter { it.isFile }.forEach { f ->
                        z.putNextEntry(ZipEntry(f.relativeTo(dir).invariantSeparatorsPath))
                        f.inputStream().use { it.copyTo(z) }
                        z.closeEntry()
                    }
                }
            }
        }
    }

    private inline fun copy(input: InputStream, write: (ByteArray, Int, Int) -> Unit, report: (Long) -> Unit) {
        val buf = ByteArray(64 * 1024)
        var done = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            write(buf, 0, n); done += n; report(done)
        }
    }

    private suspend fun installZip(zip: File, sha256: String?) {
        if (sha256 != null) {
            val md = MessageDigest.getInstance("SHA-256")
            zip.inputStream().use { i -> copy(i, { b, o, n -> md.update(b, o, n) }) {} }
            check(md.digest().joinToString("") { "%02x".format(it) } == sha256) { "voice file is damaged (checksum)" }
        }
        val tmp = File(root, "unpack-$lang").apply { deleteRecursively(); mkdirs() }
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val out = File(tmp, e.name)
                require(out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) { "bad zip entry" } // no ../ escapes
                if (e.isDirectory) out.mkdirs() else { out.parentFile!!.mkdirs(); out.outputStream().use { z.copyTo(it) } }
            }
        }
        // A zip with one top folder (as made by hand) is fine too.
        val top = tmp.listFiles()?.singleOrNull()?.takeIf { it.isDirectory && !File(tmp, "tokens.txt").exists() } ?: tmp
        lock.withLock {
            engine?.release(); engine = null
            dir.deleteRecursively()
            check(top.renameTo(dir))
        }
        tmp.deleteRecursively()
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
