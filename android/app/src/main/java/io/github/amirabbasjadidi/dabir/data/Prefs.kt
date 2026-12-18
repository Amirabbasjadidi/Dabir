package io.github.amirabbasjadidi.dabir.data

import android.content.Context
import androidx.core.content.edit
import io.github.amirabbasjadidi.dabir.core.CalendarKind
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.DayOfWeek
import java.util.Locale

/** Small settings store. Observable values are mirrored in [state] for Compose. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("dabir", Context.MODE_PRIVATE)

    data class State(
        val lang: String, val theme: ThemeMode, val calendar: CalendarKind,
        val userName: String, val tone: String, val morning: String, val evening: String, val briefs: Boolean,
        val vocabulary: List<String>, val speak: Boolean, val weekStart: DayOfWeek,
    ) {
        val persian get() = lang == "fa"
    }

    init {
        // First run: start in the phone's language (Persian on a Persian phone, English otherwise).
        // An older install with saved settings but no language key was on the old default, Persian.
        if (!sp.contains("lang")) setLang(if (sp.all.isNotEmpty() || Locale.getDefault().language == "fa") "fa" else "en", publish = false)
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
    )

    private fun update(publish: Boolean = true, block: android.content.SharedPreferences.Editor.() -> Unit) {
        sp.edit(commit = true, action = block)
        if (publish) _state.value = read()
    }

    fun setLang(lang: String, publish: Boolean = true) = update(publish) {
        putString("lang", lang)
        putString("calendar", (if (lang == "fa") CalendarKind.JALALI else CalendarKind.GREGORIAN).name)
    }
    fun setSpeak(on: Boolean) = update { putBoolean("speak", on) }
    fun setTheme(t: ThemeMode) = update { putString("theme", t.name) }
    fun setCalendar(c: CalendarKind) = update { putString("calendar", c.name) }
    fun setWeekStart(d: DayOfWeek) = update { putString("weekStart", d.name) }
    fun setBriefs(enabled: Boolean, morning: String, evening: String) = update {
        putBoolean("briefs", enabled); putString("morning", morning); putString("evening", evening)
    }
    fun setProfile(userName: String, tone: String, vocabulary: List<String>) = update {
        putString("userName", userName); putString("tone", tone); putString("vocabulary", vocabulary.joinToString("\n"))
    }

    var batteryGuideSeen: Boolean
        get() = sp.getBoolean("batteryGuideSeen", false)
        set(v) = sp.edit { putBoolean("batteryGuideSeen", v) }
}
