package io.github.amirabbasjadidi.dabir.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** Pairing input: the QR link, the typed server address and code, and the HTTP rule (docs/DECISIONS.md). */
object Pairing {
    private const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    const val CODE_LENGTH = 10

    /** The panel's QR code: dabir://pair?server=<url-encoded base URL>&code=<code>. */
    data class Link(val server: String, val code: String)

    fun parseLink(text: String): Link? {
        val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase(Locale.ROOT) != "dabir" || uri.host != "pair") return null
        val params = uri.rawQuery.orEmpty().split('&').mapNotNull { part ->
            val (k, v) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            k to URLDecoder.decode(v, "UTF-8")
        }.toMap()
        return Link(params["server"] ?: return null, params["code"] ?: return null)
    }

    /** Upper case, alphabet characters only; Persian/Arabic digits count as Latin digits. */
    fun normalizeCode(input: String): String = input
        .map { if (it.isDigit()) Character.forDigit(Character.digit(it, 10), 10) else it }
        .joinToString("")
        .uppercase(Locale.ROOT)
        .filter { it in CODE_ALPHABET }

    sealed interface Address {
        data class Ok(val url: HttpUrl) : Address
        data object Invalid : Address
        data object HttpsRequired : Address
    }

    /** "dabir.lan" → http://dabir.lan/ . Plain http only for private/local hosts; everything else must be https. */
    fun serverUrl(input: String): Address {
        val text = input.trim()
        if (text.isEmpty()) return Address.Invalid
        val url = (if ("://" in text) text else "http://$text").toHttpUrlOrNull() ?: return Address.Invalid
        val clean = url.newBuilder().encodedPath("/").query(null).fragment(null).build()
        return if (clean.isHttps || isLocalHost(clean.host)) Address.Ok(clean) else Address.HttpsRequired
    }

    /** Private IPv4/IPv6 literals and .lan/.local names: the only hosts allowed over plain HTTP. */
    fun isLocalHost(host: String): Boolean {
        val h = host.lowercase(Locale.ROOT).trimEnd('.')
        if (h.endsWith(".lan") || h.endsWith(".local") || h == "localhost") return true
        val v4 = h.split('.')
        if (v4.size == 4 && v4.all { p -> p.toIntOrNull()?.let { it in 0..255 && p == it.toString() } == true }) {
            val (a, b) = v4.take(2).map { it.toInt() }
            return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254) ||
                (a == 100 && b in 64..127) // CGNAT range, used by some VPNs (e.g. Tailscale)
        }
        if (':' in h) {
            val first = h.trim('[', ']').substringBefore(':').ifEmpty { "0" }.toIntOrNull(16) ?: return false
            return h.trim('[', ']') == "::1" || (first and 0xfe00) == 0xfc00 || (first and 0xffc0) == 0xfe80
        }
        return false
    }
}
