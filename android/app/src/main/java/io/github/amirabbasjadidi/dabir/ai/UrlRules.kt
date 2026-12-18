package io.github.amirabbasjadidi.dabir.ai

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/** The AI base URL rule (docs/DECISIONS.md 47): https everywhere; plain http only for private/local hosts. */
object UrlRules {
    sealed interface Address {
        data class Ok(val url: HttpUrl) : Address
        data object Invalid : Address
        data object HttpsRequired : Address
    }

    /** "https://api.avalai.ir/v1" → kept as is (path included, no trailing slash); "192.168.1.5:8080/v1" → http. */
    fun baseUrl(input: String): Address {
        val text = input.trim()
        if (text.isEmpty()) return Address.Invalid
        val url = (if ("://" in text) text else "http://$text").toHttpUrlOrNull() ?: return Address.Invalid
        if (url.scheme != "http" && url.scheme != "https") return Address.Invalid
        val clean = url.newBuilder().query(null).fragment(null).build()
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
