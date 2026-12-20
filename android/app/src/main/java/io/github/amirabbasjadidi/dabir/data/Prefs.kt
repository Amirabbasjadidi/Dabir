package io.github.amirabbasjadidi.dabir.data

import android.content.Context
import androidx.core.content.edit
import io.github.amirabbasjadidi.dabir.core.CalendarKind
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.ui.theme.ThemeMode
import io.github.amirabbasjadidi.dabir.voice.Engines
import io.github.amirabbasjadidi.dabir.voice.Voice
import io.github.amirabbasjadidi.dabir.voice.Voices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.DayOfWeek

/** Small settings store. Observable values are mirrored in [state] for Compose. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("dabir", Context.MODE_PRIVATE)

    data class State(
        val lang: String, val theme: ThemeMode, val calendar: CalendarKind,
        val userName: String, val tone: String, val morning: String, val evening: String, val briefs: Boolean,
        val vocabulary: List<String>, val speak: Boolean, val weekStart: DayOfWeek,
        val updateNotices: Boolean,
        /** Spoken replies: the engine id ([io.github.amirabbasjadidi.dabir.voice.Engine]), its model, and a voice per engine and language. */
        val ttsEngine: String, val ttsModels: Map<String, String>, val ttsVoices: Map<String, String>,
        /** ElevenLabs voices the user added by link. */
        val customVoices: List<Voice>,
        /** The Iranian TTS service ("custom" for the configurable HTTP adapter) and that adapter's settings (JSON). */
        val iranService: String, val httpTts: String,
        /** Spoken-reply cache size in MB, and each engine's price as "<toman>|chars" (per 1000 characters) or "<toman>|min". */
        val ttsCacheMb: Int, val ttsPrices: Map<String, String>,
        /** The audio cache on or off, and the engines it skips (by default the on-device ones, which gain nothing). */
        val ttsCache: Boolean, val ttsCacheSkip: Set<String>,
        /** The on-device engine a failed reply falls back to first ("piper" or "tinyava"; the other comes next). */
        val ttsFallback: String,
        /** The Persian Piper voice ([io.github.amirabbasjadidi.dabir.voice.Piper.PERSIAN]). */
        val piperFa: String,
        /** The alarm sound (a ringtone URI); empty = the phone's default alarm. */
        val alarmSound: String,
    ) {
        val persian get() = lang == "fa"
        /** Whether [engine]'s audio ("iran.avasho" counts as "iran") goes through the cache. */
        fun caches(engine: String) = ttsCache && engine.substringBefore('.') !in ttsCacheSkip
    }

    init { migrateVoice(sp) }

    /**
     * v1.7.0 replaced "device or AI voice" with engines. A fresh install starts on Gemini (cheap, Persian and English;
     * it falls back to Piper without a key). An existing user keeps what they had: the free on-device voice stays
     * Piper, an AI voice becomes the ElevenLabs or OpenAI engine with the same voices.
     */
    companion object {
    fun migrateVoice(sp: android.content.SharedPreferences) {
        if (sp.contains("tts_engine")) return
        val fresh = sp.all.isEmpty()
        val old = listOf("fa", "en").mapNotNull { l -> sp.getString("voice_$l", null)?.let { l to it } }
        val openAi = setOf("marin", "cedar")
        val lang = sp.getString("lang", "fa")!!
        val engine = when {
            sp.getString("voiceEngine", null) == "ai" -> if ((old.toMap()[lang] ?: "") in openAi) "openai" else "eleven"
            fresh -> "gemini"
            else -> "piper"
        }
        sp.edit(commit = true) {
            putString("tts_engine", engine)
            old.forEach { (l, id) -> putString("tts_voice_${if (id in openAi) "openai" else "eleven"}_$l", id) }
        }
    }
    }

    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state

    private fun read() = State(
        lang = sp.getString("lang", "fa")!!,
        theme = ThemeMode.valueOf(sp.getString("theme", ThemeMode.SYSTEM.name)!!),
        calendar = CalendarKind.valueOf(sp.getString("calendar", CalendarKind.JALALI.name)!!),
        userName = sp.getString("userName", "")!!,
        tone = sp.getString("tone", "friendly")!!,
        morning = sp.getString("morning", "08:00")!!,
        evening = sp.getString("evening", "21:00")!!,
        briefs = sp.getBoolean("briefs", true),
        vocabulary = sp.getString("vocabulary", "")!!.split('\n').filter { it.isNotBlank() },
        speak = sp.getBoolean("speak", true),
        weekStart = sp.getString("weekStart", null)?.let(DayOfWeek::valueOf)
            ?: Dates.weekStart(CalendarKind.valueOf(sp.getString("calendar", CalendarKind.JALALI.name)!!)),
        updateNotices = sp.getBoolean("updateNotices", true),
        ttsEngine = sp.getString("tts_engine", "gemini")!!,
        ttsModels = sp.all.keys.filter { it.startsWith("tts_model_") }.associate { it.removePrefix("tts_model_") to sp.getString(it, "")!! },
        ttsVoices = sp.all.keys.filter { it.startsWith("tts_voice_") }.associate { it.removePrefix("tts_voice_") to sp.getString(it, "")!! },
        customVoices = Voices.decode(sp.getString("customVoices", "")!!),
        iranService = sp.getString("tts_iran", "")!!,
        httpTts = sp.getString("tts_http", "")!!,
        ttsCacheMb = sp.getInt("tts_cache_mb", 50),
        ttsCache = sp.getBoolean("tts_cache", true),
        ttsCacheSkip = sp.getString("tts_cache_skip", null)?.split(',')?.filter(String::isNotEmpty)?.toSet() ?: Engines.OFFLINE.toSet(),
        ttsFallback = sp.getString("tts_fallback", "piper")!!,
        piperFa = sp.getString("piper_fa", "fa")!!,
        ttsPrices = sp.all.keys.filter { it.startsWith("tts_price_") }.associate { it.removePrefix("tts_price_") to sp.getString(it, "")!! },
        alarmSound = sp.getString("alarmSound", "")!!,
    )

    private fun update(block: android.content.SharedPreferences.Editor.() -> Unit) {
        sp.edit(commit = true, action = block)
        _state.value = read()
    }

    fun setLang(lang: String) = update {
        putString("lang", lang)
        putString("calendar", (if (lang == "fa") CalendarKind.JALALI else CalendarKind.GREGORIAN).name)
    }
    fun setSpeak(on: Boolean) = update { putBoolean("speak", on) }
    fun setUpdateNotices(on: Boolean) = update { putBoolean("updateNotices", on) }
    fun setTtsEngine(e: String) = update { putString("tts_engine", e) }
    fun setTtsModel(engine: String, model: String) = update { putString("tts_model_$engine", model) }
    fun setTtsVoice(engine: String, lang: String, id: String) = update { putString("tts_voice_${engine}_$lang", id) }
    fun setIranService(id: String) = update { putString("tts_iran", id) }
    fun setHttpTts(json: String) = update { putString("tts_http", json) }
    fun setTtsCacheMb(mb: Int) = update { putInt("tts_cache_mb", mb.coerceIn(5, 2000)) }
    fun setTtsCache(on: Boolean) = update { putBoolean("tts_cache", on) }
    fun setTtsCacheSkip(engines: Set<String>) = update { putString("tts_cache_skip", engines.sorted().joinToString(",")) }
    fun setTtsFallback(engine: String) = update { putString("tts_fallback", engine) }
    fun setPiperFa(key: String) = update { putString("piper_fa", key) }
    fun setTtsPrice(engine: String, value: String) = update { putString("tts_price_$engine", value) }
    fun setCustomVoices(v: List<Voice>) = update { putString("customVoices", Voices.encode(v)) }
    fun setAlarmSound(uri: String) = update { putString("alarmSound", uri) }
    fun setTheme(t: ThemeMode) = update { putString("theme", t.name) }
    fun setCalendar(c: CalendarKind) = update { putString("calendar", c.name) }
    fun setWeekStart(d: DayOfWeek) = update { putString("weekStart", d.name) }
    fun setBriefs(enabled: Boolean, morning: String, evening: String) = update {
        putBoolean("briefs", enabled); putString("morning", morning); putString("evening", evening)
    }
    fun setProfile(userName: String, tone: String, vocabulary: List<String>) = update {
        putString("userName", userName); putString("tone", tone); putString("vocabulary", vocabulary.joinToString("\n"))
    }

    /** After a restore wrote the file directly. */
    fun reload() { _state.value = read() }

    var batteryGuideSeen: Boolean
        get() = sp.getBoolean("batteryGuideSeen", false)
        set(v) = sp.edit { putBoolean("batteryGuideSeen", v) }
}
