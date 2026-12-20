package io.github.amirabbasjadidi.dabir.ai

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant

/** One AI call in the debug log. Never holds keys, auth headers or audio: only these fields exist. */
@Serializable
data class DebugEntry(
    val at: Long, val kind: String, val engine: String, val model: String, val endpoint: String,
    val status: Int = 0, val ok: Boolean, val error: String = "", val ms: Long = 0, val chars: Int = 0,
) {
    fun text() = "${Instant.ofEpochMilli(at)} $kind ${if (ok) "OK" else "FAIL"} $engine/$model $endpoint" +
        (if (status > 0) " HTTP $status" else "") + " ${ms}ms ${chars}ch" + (if (error.isNotEmpty()) "\n  $error" else "")
}

fun interface DebugSink {
    fun record(e: DebugEntry)
}

/**
 * Debug mode (Settings): while on, AI calls that fail (or all, with [everyCall]) are kept, last [MAX] in a private
 * file. It switches itself off [DURATION_MS] after being turned on. Error bodies are scrubbed of anything key-like.
 */
class DebugLog(private val file: File, private val sp: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) : DebugSink {
    companion object {
        const val MAX = 500
        const val DURATION_MS = 24 * 3_600_000L
        private val json = Json { ignoreUnknownKeys = true }
        private val LIST = ListSerializer(DebugEntry.serializer())
        private val SECRET = Regex("""(?i)(bearer\s+|api[_-]?key["'=:\s]+|token["'=:\s]+)[A-Za-z0-9._\-]{8,}|\b(sk|aa|key)-[A-Za-z0-9._\-]{12,}""")

        /** Removes key-like strings, and [secrets] verbatim, from provider text before it is stored. */
        fun scrub(text: String, secrets: List<String> = emptyList()): String =
            secrets.filter { it.length >= 6 }.fold(text) { t, s -> t.replace(s, "[key]") }.replace(SECRET) { m ->
                m.groupValues[1].ifEmpty { m.groupValues[2] + "-" } + "[key]"
            }

        fun toJson(entries: List<DebugEntry>) = Json { prettyPrint = true }.encodeToString(LIST, entries)
        fun toText(entries: List<DebugEntry>) = entries.joinToString("\n") { it.text() }
    }

    /** Values that must never reach the log (the AI key and TTS service keys); set by the app. */
    var secrets: () -> List<String> = { emptyList() }

    private val _until = MutableStateFlow(sp.getLong("until", 0))
    /** When debug mode switches off (epoch ms); in the past = off. */
    val until: StateFlow<Long> = _until
    val on get() = now() < _until.value

    private val _everyCall = MutableStateFlow(sp.getBoolean("everyCall", false))
    val everyCall: StateFlow<Boolean> = _everyCall

    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<DebugEntry>> = _entries

    private fun load(): List<DebugEntry> = runCatching { json.decodeFromString(LIST, file.readText()) }.getOrDefault(emptyList())

    fun setOn(enabled: Boolean) {
        val v = if (enabled) now() + DURATION_MS else 0L
        sp.edit { putLong("until", v) }; _until.value = v
    }

    fun setEveryCall(v: Boolean) { sp.edit { putBoolean("everyCall", v) }; _everyCall.value = v }

    @Synchronized
    override fun record(e: DebugEntry) {
        if (!on || (e.ok && !_everyCall.value)) return
        val clean = e.copy(error = scrub(e.error, secrets()).take(8000))
        _entries.value = (_entries.value + clean).takeLast(MAX)
        runCatching { file.writeText(json.encodeToString(LIST, _entries.value)) }
    }

    @Synchronized
    fun clear() { _entries.value = emptyList(); file.delete() }
}
