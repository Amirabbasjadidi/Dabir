package io.github.amirabbasjadidi.dabir.voice

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** A spoken reply cut into the pieces that are synthesized, cached and played one after another. */
object Sentences {
    private val END = Regex("""(?<=[.!?؟…])\s+|\n+""")

    /**
     * Sentences of [text]. A piece with fewer than [minLetters] letters ("1.", "Ok.") goes with the next one; a first
     * piece longer than [firstMax] is cut at its first comma, so the voice starts sooner.
     */
    fun split(text: String, minLetters: Int = 4, firstMax: Int = 80): List<String> {
        val out = mutableListOf<String>()
        var carry = ""
        for (s in text.split(END).map(String::trim).filter(String::isNotEmpty)) {
            val joined = if (carry.isEmpty()) s else "$carry $s"
            if (joined.count(Char::isLetterOrDigit) < minLetters) carry = joined else { out += joined; carry = "" }
        }
        if (carry.isNotEmpty()) if (out.isEmpty()) out += carry else out[out.lastIndex] = "${out.last()} $carry"
        val first = out.firstOrNull() ?: return out
        if (first.length > firstMax) {
            val i = first.indexOfAny(charArrayOf('،', ','), 30)
            if (i > 0 && first.length - i > 30) { out[0] = first.substring(0, i + 1); out.add(1, first.substring(i + 1).trim()) }
        }
        return out
    }
}

/**
 * Plays [n] pieces in order; while piece i plays, pieces i+1..i+[ahead] are fetched in parallel. Cancelling cancels
 * the fetches still running, so nothing more is paid for. [fetch] should not throw: a failure is part of its value.
 */
suspend fun <T> pipelined(n: Int, ahead: Int, fetch: suspend (Int) -> T, play: suspend (Int, T) -> Unit) = coroutineScope {
    val queue = ArrayDeque<Deferred<T>>()
    var next = 0
    fun fill(size: Int) { while (next < n && queue.size < size) { val i = next++; queue += async { fetch(i) } } }
    fill(ahead + 1)
    for (i in 0 until n) {
        val value = queue.removeFirst().await()
        fill(ahead)
        play(i, value)
    }
}
