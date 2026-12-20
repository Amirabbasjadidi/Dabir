package io.github.amirabbasjadidi.dabir.voice

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Files of an on-device voice (a Piper voice, tiny-ava), in the app's private storage under voice/[dirName]: downloaded
 * once from this project's GitHub releases (checked against a pinned SHA-256), or imported from a zip the user picked.
 * [key] names it for the download service. Subclasses free their engine in [release], which runs under [lock].
 */
abstract class VoicePack(protected val context: Context, val key: String, dirName: String) {
    protected val root = File(context.filesDir, "voice")
    protected val dir = File(root, dirName)
    protected val lock = Mutex()

    /** Download URL and its SHA-256. */
    abstract val source: Pair<String, String>

    /** Whether [d] holds a complete copy of this voice. */
    protected abstract fun complete(d: File): Boolean

    protected abstract fun release()

    val installed get() = complete(dir)

    /** Downloads the voice zip and installs it. [progress] gets a fraction 0..1. Throws on failure or a wrong hash. */
    suspend fun download(progress: (Float) -> Unit, url: String = source.first, sha256: String? = source.second) = withContext(Dispatchers.IO) {
        val zip = File(root, "voice-$key.zip").apply { parentFile!!.mkdirs() }
        OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code}" }
            val total = r.body.contentLength()
            r.body.byteStream().use { input -> zip.outputStream().use { out -> copy(input, out::write) { if (total > 0) progress(it.toFloat() / total) } } }
        }
        try { installZip(zip, sha256) } finally { zip.delete() }
    }

    /** Installs a voice zip the user picked (no hash: any voice with the same layout works). */
    suspend fun import(uri: Uri) = withContext(Dispatchers.IO) {
        val zip = File(root, "voice-$key.zip").apply { parentFile!!.mkdirs() }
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

    suspend fun remove() = lock.withLock { release(); dir.deleteRecursively() }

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
        val tmp = File(root, "unpack-$key").apply { deleteRecursively(); mkdirs() }
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val out = File(tmp, e.name)
                require(out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) { "bad zip entry" } // no ../ escapes
                if (e.isDirectory) out.mkdirs() else { out.parentFile!!.mkdirs(); out.outputStream().use { z.copyTo(it) } }
            }
        }
        // A zip with one top folder (as made by hand) is fine too.
        val top = tmp.listFiles()?.singleOrNull()?.takeIf { it.isDirectory && !complete(tmp) } ?: tmp
        lock.withLock {
            release()
            dir.deleteRecursively()
            check(top.renameTo(dir))
        }
        tmp.deleteRecursively()
        check(installed) { "voice files incomplete" }
    }
}
