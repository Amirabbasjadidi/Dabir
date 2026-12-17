package io.github.amirabbasjadidi.dabir

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import io.github.amirabbasjadidi.dabir.data.AppDatabase
import io.github.amirabbasjadidi.dabir.data.Prefs
import io.github.amirabbasjadidi.dabir.data.Repository
import io.github.amirabbasjadidi.dabir.net.Api
import io.github.amirabbasjadidi.dabir.reminders.Reminders
import io.github.amirabbasjadidi.dabir.sync.SyncWorker
import io.github.amirabbasjadidi.dabir.sync.Syncer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.Locale

class DabirApp : Application() {
    lateinit var prefs: Prefs
    lateinit var db: AppDatabase
    lateinit var reminders: Reminders
    lateinit var repo: Repository
    lateinit var api: Api
    lateinit var syncer: Syncer
    val briefs by lazy { io.github.amirabbasjadidi.dabir.reminders.Briefs(this) }
    val piper by lazy { io.github.amirabbasjadidi.dabir.voice.Piper(this) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        db = AppDatabase.build(this)
        reminders = Reminders(this)
        repo = Repository(db, reminders)
        reminders.createChannels()
        api = Api({ prefs.state.value.server }, { prefs.token }, { prefs.state.value.lang })
        syncer = Syncer(api, repo, prefs)
        if (prefs.state.value.paired) SyncWorker.periodic(this)
        briefs.schedule()
        // Keep the home-screen widget in step with every local change (and the language).
        scope.launch { repo.tasks.drop(1).collect { io.github.amirabbasjadidi.dabir.widget.TodayWidget.refresh(this@DabirApp) } }
        scope.launch { prefs.state.map { it.lang }.distinctUntilChanged().drop(1).collect { io.github.amirabbasjadidi.dabir.widget.TodayWidget.refresh(this@DabirApp) } }
    }

    /** Sync now in the app (fast) and leave a background job that retries when the network comes back. */
    fun syncSoon() {
        if (!prefs.state.value.paired) return
        scope.launch { if (!syncer.run()) SyncWorker.soon(this@DabirApp) }
    }

    /** The server keeps the profile too (language and vocabulary go into the agent's prompt). */
    fun pushProfile() {
        val p = prefs.state.value
        if (!p.paired) return
        scope.launch {
            runCatching {
                api.patch("/api/me", buildJsonObject {
                    put("lang", p.lang); put("theme", p.theme.name.lowercase()); put("calendar", p.calendar.name.lowercase())
                    put("tone", p.tone); put("morning_time", p.morning); put("evening_time", p.evening)
                    putJsonArray("vocabulary") { p.vocabulary.forEach { add(JsonPrimitive(it)) } }
                })
            }
        }
    }

    companion object {
        fun get(context: Context): DabirApp = context.applicationContext as DabirApp
    }
}

/** This context in the user's chosen language (not the phone's), for notifications and the activity. */
fun Context.localized(lang: String = DabirApp.get(this).prefs.state.value.lang): Context {
    val config = Configuration(resources.configuration)
    val locale = Locale.forLanguageTag(lang)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    return createConfigurationContext(config)
}
