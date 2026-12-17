package io.github.amirabbasjadidi.dabir.data

import android.content.Context
import androidx.core.content.edit
import io.github.amirabbasjadidi.dabir.core.CalendarKind
import io.github.amirabbasjadidi.dabir.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Small settings store. Observable values are mirrored in [state] for Compose. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("dabir", Context.MODE_PRIVATE)

    data class State(
        val lang: String, val theme: ThemeMode, val calendar: CalendarKind, val server: String?, val paired: Boolean,
        val userName: String, val tone: String, val morning: String, val evening: String, val briefs: Boolean,
        val vocabulary: List<String>, val speak: Boolean,
    ) {
        val persian get() = lang == "fa"
    }

    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state

    private fun read() = State(
        lang = sp.getString("lang", "fa")!!,
        theme = ThemeMode.valueOf(sp.getString("theme", ThemeMode.SYSTEM.name)!!),
        calendar = CalendarKind.valueOf(sp.getString("calendar", CalendarKind.JALALI.name)!!),
        server = sp.getString("server", null),
        paired = sp.getString("token", null) != null,
        userName = sp.getString("userName", "")!!,
        tone = sp.getString("tone", "friendly")!!,
        morning = sp.getString("morning", "08:00")!!,
        evening = sp.getString("evening", "21:00")!!,
        briefs = sp.getBoolean("briefs", true),
        vocabulary = sp.getString("vocabulary", "")!!.split('\n').filter { it.isNotBlank() },
        speak = sp.getBoolean("speak", true),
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
    /** The profile kept on the server (after pairing). */
    fun setFromServer(lang: String, theme: ThemeMode, calendar: CalendarKind, morning: String, evening: String) = update {
        putString("lang", lang); putString("theme", theme.name); putString("calendar", calendar.name)
        putString("morning", morning); putString("evening", evening)
    }
    fun setTheme(t: ThemeMode) = update { putString("theme", t.name) }
    fun setCalendar(c: CalendarKind) = update { putString("calendar", c.name) }
    fun setBriefs(enabled: Boolean, morning: String, evening: String) = update {
        putBoolean("briefs", enabled); putString("morning", morning); putString("evening", evening)
    }
    fun setProfile(userName: String, tone: String, vocabulary: List<String>) = update {
        putString("userName", userName); putString("tone", tone); putString("vocabulary", vocabulary.joinToString("\n"))
    }

    val token: String? get() = sp.getString("token", null)
    var cursor: Long
        get() = sp.getLong("cursor", 0)
        set(v) = sp.edit { putLong("cursor", v) }
    var lastSync: Long
        get() = sp.getLong("lastSync", 0)
        set(v) = sp.edit { putLong("lastSync", v) }
    var batteryGuideSeen: Boolean
        get() = sp.getBoolean("batteryGuideSeen", false)
        set(v) = sp.edit { putBoolean("batteryGuideSeen", v) }

    fun pair(server: String, token: String) = update { putString("server", server); putString("token", token); putLong("cursor", 0) }
    fun unpair() = update { remove("token"); remove("cursor") }
}
