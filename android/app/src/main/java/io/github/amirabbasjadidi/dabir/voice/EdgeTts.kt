package io.github.amirabbasjadidi.dabir.voice

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Microsoft Edge's "read aloud" voices over its WebSocket, straight from the phone (no key, no server). This is the
 * protocol of the open-source edge-tts package (github.com/rany2/edge-tts 7.4.2, LGPL-3.0; this port is GPL-3.0 with
 * the rest of Dabir). The service itself is unofficial and may stop working at any time. MP3, 24 kHz mono.
 */
class EdgeTts(private val http: OkHttpClient = OkHttpClient(), private val url: String = WSS_URL) {
    companion object {
        const val WSS_URL = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"
        private const val ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"
        private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"
        private const val MAX_BYTES = 4096

        /** Seconds to add to the phone's clock, learnt from the server's Date header after a 403. */
        @Volatile var skewSeconds = 0L

        fun fullName(voice: String): String {
            val m = Regex("""^([a-z]{2,3}-[A-Z]{2})-(.+)$""").find(voice) ?: return voice
            return "Microsoft Server Speech Text to Speech Voice (${m.groupValues[1]}, ${m.groupValues[2]})"
        }

        fun escape(text: String) = text.map { if (it.code < 32 && it != '\n' && it != '\r' && it != '\t') ' ' else it }.joinToString("")
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        fun ssml(text: String, voice: String) = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
            "<voice name='${fullName(voice)}'><prosody pitch='+0Hz' rate='+0%' volume='+0%'>${escape(text)}</prosody></voice></speak>"

        /** Splits [text] into pieces of at most [max] UTF-8 bytes, at spaces or newlines when possible. */
        fun chunks(text: String, max: Int = MAX_BYTES - 600): List<String> {
            val out = mutableListOf<String>()
            var rest = text.trim()
            while (rest.toByteArray().size > max) {
                var cut = 0; var bytes = 0
                while (cut < rest.length) {
                    val n = rest.substring(cut, cut + 1).toByteArray().size
                    if (bytes + n > max) break
                    bytes += n; cut++
                }
                val space = rest.lastIndexOfAny(charArrayOf(' ', '\n'), cut - 1).takeIf { it > cut / 2 } ?: cut
                out += rest.substring(0, space).trim(); rest = rest.substring(space).trim()
            }
            if (rest.isNotEmpty()) out += rest
            return out
        }

        private fun date(): String = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(System.currentTimeMillis() + skewSeconds * 1000))

        private fun hex(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02X".format(it) }

        /** The audio of one binary frame: 2-byte big-endian header length, headers, then audio after Path:audio. */
        fun audioOf(frame: ByteArray): ByteArray? {
            if (frame.size < 2) return null
            val len = ((frame[0].toInt() and 0xFF) shl 8) or (frame[1].toInt() and 0xFF)
            if (2 + len > frame.size) return null
            val headers = String(frame, 2, len, Charsets.UTF_8)
            if (!headers.contains("Path:audio")) return null
            return frame.copyOfRange(2 + len, frame.size)
        }

        fun pathOf(message: String) = message.substringBefore("\r\n\r\n").lines()
            .firstOrNull { it.startsWith("Path:", ignoreCase = true) }?.substringAfter(':')?.trim()
    }

    /** MP3 of [text] in [voice] (e.g. fa-IR-DilaraNeural). Throws [IOException] when the service refuses or breaks. */
    suspend fun synthesize(text: String, voice: String): ByteArray {
        val out = ByteArrayOutputStream()
        for (piece in chunks(text)) out.write(withSkewRetry { once(piece, voice) })
        if (out.size() == 0) throw IOException("Edge TTS returned no audio")
        return out.toByteArray()
    }

    private suspend fun withSkewRetry(block: suspend () -> ByteArray): ByteArray = try { block() } catch (e: Rejected) {
        // 403 usually means the phone's clock is off: the token is time-based. Correct it from the server's Date once.
        val server = e.serverDate ?: throw IOException("Edge TTS refused (HTTP ${e.code})")
        skewSeconds += (server - System.currentTimeMillis()) / 1000 - skewSeconds
        block()
    }

    private class Rejected(val code: Int, val serverDate: Long?) : IOException("HTTP $code")

    private suspend fun once(text: String, voice: String): ByteArray = suspendCancellableCoroutine { cont ->
        val now = System.currentTimeMillis() / 1000 + skewSeconds
        val req = Request.Builder()
            .url("$url?TrustedClientToken=${EdgeDrm.TRUSTED_CLIENT_TOKEN}&ConnectionId=${UUID.randomUUID().toString().replace("-", "")}" +
                "&Sec-MS-GEC=${EdgeDrm.token(now)}&Sec-MS-GEC-Version=${EdgeDrm.VERSION}")
            .header("Pragma", "no-cache").header("Cache-Control", "no-cache").header("Origin", ORIGIN).header("User-Agent", UA)
            .header("Accept-Language", "en-US,en;q=0.9").header("Cookie", "muid=${hex(16)};")
            .build()
        val audio = ByteArrayOutputStream()
        val ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val d = date()
                webSocket.send("X-Timestamp:$d\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n" +
                    """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},""" +
                    """"outputFormat":"audio-24khz-48kbitrate-mono-mp3"}}}}""" + "\r\n")
                webSocket.send("X-RequestId:${UUID.randomUUID().toString().replace("-", "")}\r\nContent-Type:application/ssml+xml\r\n" +
                    "X-Timestamp:${d}Z\r\nPath:ssml\r\n\r\n" + ssml(text, voice))
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (pathOf(text) == "turn.end") {
                    webSocket.close(1000, null)
                    if (cont.isActive) {
                        if (audio.size() > 0) cont.resume(audio.toByteArray()) else cont.resumeWithException(IOException("Edge TTS returned no audio"))
                    }
                }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { audioOf(bytes.toByteArray())?.let { audio.write(it) } }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!cont.isActive) return
                val code = response?.code ?: 0
                cont.resumeWithException(if (code == 403) Rejected(code, response?.headers?.getDate("Date")?.time)
                    else IOException(if (code > 0) "Edge TTS HTTP $code" else t.message ?: t.javaClass.simpleName, t))
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (cont.isActive) cont.resumeWithException(IOException("Edge TTS closed early ($code)"))
            }
        })
        cont.invokeOnCancellation { ws.cancel() }
    }
}

/**
 * The Sec-MS-GEC "v2" token Edge's read-aloud service checks: "<16 hex>-<64 hex>", a CS64 digest and a SHA-256 that
 * continues from a fixed hidden prefix. Ported from edge-tts drm.py (`generate_sec_ms_gec_v2`); the unrolled rounds
 * there are ordinary SHA-256 rounds. All arithmetic is on 32-bit values kept in Longs.
 */
object EdgeDrm {
    const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    const val VERSION = "2-143.0.3650.75"
    private const val M = 0xFFFFFFFFL
    private const val WIN_EPOCH = 11644473600L

    private val INITIAL = longs(0x6A09E667, 0xBB67AE85, 0x3C6EF372, 0xA54FF53A, 0x510E527F, 0x9B05688C, 0x1F83D9AB, 0x5BE0CD19)
    private val STATE = longs(0xFD9FBEA2, 0x91243CE7, 0xBE499094, 0xCD2E1E0A, 0x6C006F49, 0x04BD35AB, 0xFEB0A7E4, 0x03EFFBD2)
    private val SCHEDULE = longs(0xEB24BF9E, 0x1558691F, 0xA0C09EE2, 0x0CFA32BA, 0xA622EE8C, 0xD1DD9491, 0xC0DD25A0, 0xF9E70AB6,
        0xF0C31573, 0x7058CE4E, 0x7188E606, 0x00E5AB33, 0xD258B060, 0x72766564)
    private val K = longs(
        0x428A2F98, 0x71374491, 0xB5C0FBCF, 0xE9B5DBA5, 0x3956C25B, 0x59F111F1, 0x923F82A4, 0xAB1C5ED5,
        0xD807AA98, 0x12835B01, 0x243185BE, 0x550C7DC3, 0x72BE5D74, 0x80DEB1FE, 0x9BDC06A7, 0xC19BF174,
        0xE49B69C1, 0xEFBE4786, 0x0FC19DC6, 0x240CA1CC, 0x2DE92C6F, 0x4A7484AA, 0x5CB0A9DC, 0x76F988DA,
        0x983E5152, 0xA831C66D, 0xB00327C8, 0xBF597FC7, 0xC6E00BF3, 0xD5A79147, 0x06CA6351, 0x14292967,
        0x27B70A85, 0x2E1B2138, 0x4D2C6DFC, 0x53380D13, 0x650A7354, 0x766A0ABB, 0x81C2C92E, 0x92722C85,
        0xA2BFE8A1, 0xA81A664B, 0xC24B8B70, 0xC76C51A3, 0xD192E819, 0xD6990624, 0xF40E3585, 0x106AA070,
        0x19A4C116, 0x1E376C08, 0x2748774C, 0x34B0BCB5, 0x391C0CB3, 0x4ED8AA4A, 0x5B9CCA4F, 0x682E6FF3,
        0x748F82EE, 0x78A5636F, 0x84C87814, 0x8CC70208, 0x90BEFFFA, 0xA4506CEB, 0xBEF9A3F7, 0xC67178F2)
    private const val ADJUSTMENT = 0xC9DC06A7L
    private val BLOCK_K = K.copyOf().also { it[14] = ADJUSTMENT }
    private const val SIGMA0_ADJ = 0x059C0B80L
    private const val SIGMA1_ADJ = 0x000B92C0L
    private val CS64 = arrayOf(
        0xE82E91B1L to 0xB32700D0L, 0x44DE24C6L to 0x88DFF51DL, 0x3BEB65BCL to 0x29514038L, 0xC89C5933L to 0xB328CBDFL,
        0x8D1EC211L to 0xD405B4D5L, 0x314EF5D5L to 0x26E55F3CL, 0xE92491B1L to 0x607801C6L, 0xF0A5B9D5L to 0x82B2C1FBL,
        0x06064CF3L to 0xFA51A3DAL, 0xDA79FA60L to 0x207CC464L, 0xBED20560L to 0x3C3C74F3L, 0x89F9C9F8L to 0xD2D14B61L,
        0x35FA38C6L to 0xBB04A2C1L, 0xCB49E3C6L to 0xC5626167L)
    private const val CS64_FACTOR = 0x82893933L
    private const val CS64_ADJ0 = 0xF2F90B1AL
    private const val CS64_ADJ1 = 0x0B1A0000L

    private fun longs(vararg v: Long) = v

    /** The token for the 5-minute window containing [unixSeconds]. */
    fun token(unixSeconds: Long): String {
        var t = unixSeconds + WIN_EPOCH
        t -= t % 300
        val data = ("${t * 10_000_000L}$TRUSTED_CLIENT_TOKEN").toByteArray(Charsets.US_ASCII)
        val digest = sha256(data)
        val (a, b) = cs64(data, digest)
        val cs = ByteArray(8).also { le(it, 0, a); le(it, 4, b) }
        return cs.joinToString("") { "%02X".format(it) } + "-" + digest.joinToString("") { "%02X".format(it) }
    }

    private fun le(out: ByteArray, at: Int, v: Long) { for (i in 0..3) out[at + i] = (v ushr (8 * i)).toByte() }
    private fun rotr(x: Long, n: Int) = ((x ushr n) or (x shl (32 - n))) and M
    private fun rol16(v: Long): Long { val x = v and M; return ((x shl 16) or (x ushr 16)) and M }
    private fun sigma0(v: Long) = ((v ushr 7) xor (v shl 25) xor (v ushr 18) xor (v shl 14) xor (v ushr 3)) and M
    private fun sigma1(v: Long) = ((v ushr 17) xor (v shl 15) xor (v ushr 19) xor (v shl 13) xor (v ushr 10)) and M

    private fun rounds(state: LongArray, w: List<Long>, first: Int): LongArray {
        var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
        var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
        val k = if (first == 14) BLOCK_K else K
        for (i in first until 64) {
            val t1 = (h + (rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)) + (g xor (e and (f xor g))) + k[i] + w[i]) and M
            val t2 = ((rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)) + ((a and b) or (c and (a or b)))) and M
            h = g; g = f; f = e; e = (d + t1) and M; d = c; c = b; b = a; a = (t1 + t2) and M
        }
        return longArrayOf(a, b, c, d, e, f, g, h)
    }

    private fun expand(w: MutableList<Long>, from: Int) {
        for (i in from until 64) w += (sigma1(w[i - 2]) + w[i - 7] + sigma0(w[i - 15]) + w[i - 16]) and M
    }

    private fun be(data: ByteArray, from: Int, n: Int): Long { var v = 0L; for (i in from until from + n) v = (v shl 8) or (data[i].toLong() and 0xFF); return v }

    private fun init(data: ByteArray): LongArray {
        val w = MutableList(14) { 0L }
        w += be(data, 0, 3); w += be(data, 3, 4)
        for (i in 16 until 30) {
            var v = SCHEDULE[i - 16]
            if (i - 2 >= 14) v += if (i == 16) sigma1(w[i - 2]) xor SIGMA1_ADJ else sigma1(w[i - 2])
            if (i - 7 >= 14) v += w[i - 7]
            if (i - 15 >= 14) v += if (i == 29) sigma0(w[i - 15]) xor SIGMA0_ADJ else sigma0(w[i - 15])
            w += v and M
        }
        w += (sigma1(w[28]) + w[23] + sigma0(w[15]) + w[14] + ADJUSTMENT - K[14]) and M
        expand(w, 31)
        val r = rounds(STATE, w, 14)
        return LongArray(8) { (INITIAL[it] + r[it]) and M }
    }

    private fun sha256(data: ByteArray): ByteArray {
        val length = 57 + data.size
        val tail = data.copyOfRange(7, data.size)
        val zeros = Math.floorMod(55 - length, 64)
        val padded = tail + byteArrayOf(0x80.toByte()) + ByteArray(zeros) + ByteArray(8) { ((length.toLong() * 8) ushr (8 * (7 - it))).toByte() }
        var state = init(data.copyOfRange(0, 7))
        for (off in padded.indices step 64) {
            val w = MutableList(16) { be(padded, off + it * 4, 4) }
            expand(w, 16)
            val r = rounds(state, w, 0)
            state = LongArray(8) { (state[it] + r[it]) and M }
        }
        return ByteArray(32) { (state[it / 4] ushr (8 * (3 - it % 4))).toByte() }
    }

    private fun cs64(data: ByteArray, digest: ByteArray): Pair<Long, Long> {
        fun leWord(b: ByteArray, at: Int): Long { var v = 0L; for (i in 3 downTo 0) v = (v shl 8) or (b[at + i].toLong() and 0xFF); return v }
        val keyA = leWord(digest, 0) or 1
        val keyB = leWord(digest, 4) or 1
        val factors = longArrayOf((keyA * CS64_FACTOR) and M, (keyB * CS64_FACTOR) and M)
        val terms = CS64.mapIndexed { i, (coef, _) -> (coef * factors[i % 2]) and M }.toMutableList()
        val offsets = CS64.map { it.second }.toMutableList()
        val src = byteArrayOf(0) + data
        val padded = src + ByteArray(Math.floorMod(-src.size, 4))
        val words = MutableList(padded.size / 4) { leWord(padded, it * 4) }.apply { if (size % 2 == 1) add(0L) }
        words.forEachIndexed { i, word ->
            var term = word * (if (i % 2 == 0) keyA else keyB)
            var offset = rol16(word) * (if (i % 2 == 0) 0xEF0569FBL else 0xC31713DBL)
            if (i == 0) { term += CS64_ADJ0 * factors[0]; offset += CS64_ADJ1 }
            terms += term and M; offsets += offset and M
        }
        var swapAcc = 0L; var swapLast = 0L; var state = 0L; var acc = 0L
        for (i in terms.indices step 2) {
            val x = terms[i]; val y = terms[i + 1]
            var t = rol16((offsets[i] + x) and M)
            var q = (t * 0x76F50F34L) and M
            swapAcc += (rol16(q) * 0xC3EFEA97L + q) and M
            t = rol16((offsets[i + 1] + y) and M)
            q = (t * 0x1881CE3CL) and M
            swapLast = (rol16(q) * 0x35BD1EC9L + q) and M
            swapAcc = (swapAcc + swapLast) and M
            state = (state * keyA + x) and M
            state = (rol16(state) * 0xCF98B111L) and M
            state = (rol16(state) * 0x87085B9FL) and M
            state = (rol16(state) * 0x12CEB96DL) and M
            state = (rol16(state) * 0x257E1D83L) and M
            acc += state
            t = (state * keyB + y) and M
            t = (rol16(t) * 0xA27416F5L) and M
            t = (rol16(t) * 0xD38396FFL) and M
            state = (rol16((rol16(t) * 0x7C932B89L) and M) * 0xBFA49F69L) and M
            acc = (acc + state) and M
        }
        return (swapLast xor state) to (swapAcc xor acc)
    }
}
