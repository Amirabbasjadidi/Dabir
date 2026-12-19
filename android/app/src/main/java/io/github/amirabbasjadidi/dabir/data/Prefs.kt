package io.github.amirabbasjadidi.dabir.data

import android.content.Context
import androidx.core.content.edit
import io.github.amirabbasjadidi.dabir.core.CalendarKind
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.ui.theme.ThemeMode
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
        /** Spoken replies: "device" (Piper or the phone's voice, free) or "ai" (an AI voice through the provider, paid). */
        val voiceEngine: String, val voices: Map<String, String>, val customVoices: List<Voice>,
        /** The alarm sound (a ringtone URI); empty = the phone's default alarm. */
        val alarmSound: String,
    ) {
        val persian get() = lang == "fa"
        val voice get() = voices[lang] ?: Voices.DEFAULT.getValue(if (persian) "fa" else "en")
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
        voiceEngine = sp.getString("voiceEngine", "device")!!,
        voices = listOf("fa", "en").mapNotNull { l -> sp.getString("voice_$l", null)?.let { l to it } }.toMap(),
        customVoices = Voices.decode(sp.getString("customVoices", "")!!),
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
    fun setVoiceEngine(e: String) = update { putString("voiceEngine", e) }
    fun setVoice(lang: String, id: String) = update { putString("voice_$lang", id) }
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
