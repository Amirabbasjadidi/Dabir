package io.github.amirabbasjadidi.dabir

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import io.github.amirabbasjadidi.dabir.agent.Agent
import io.github.amirabbasjadidi.dabir.agent.Prompt
import io.github.amirabbasjadidi.dabir.ai.AiSettings
import io.github.amirabbasjadidi.dabir.ai.Provider
import io.github.amirabbasjadidi.dabir.ai.SecretStore
import io.github.amirabbasjadidi.dabir.data.AppDatabase
import io.github.amirabbasjadidi.dabir.data.Prefs
import io.github.amirabbasjadidi.dabir.data.Repository
import io.github.amirabbasjadidi.dabir.data.RoomConversations
import io.github.amirabbasjadidi.dabir.data.RoomUsage
import io.github.amirabbasjadidi.dabir.reminders.Briefs
import io.github.amirabbasjadidi.dabir.reminders.Reminders
import io.github.amirabbasjadidi.dabir.update.Updates
import io.github.amirabbasjadidi.dabir.voice.Piper
import io.github.amirabbasjadidi.dabir.widget.TodayWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.Locale

class DabirApp : Application() {
    lateinit var prefs: Prefs
    lateinit var db: AppDatabase
    lateinit var reminders: Reminders
    lateinit var repo: Repository
    lateinit var secrets: SecretStore
    lateinit var aiSettings: AiSettings
    lateinit var ai: Provider
    lateinit var agent: Agent
    val briefs by lazy { Briefs(this) }
    private val voices by lazy { mapOf("fa" to Piper(this, "fa"), "en" to Piper(this, "en")) }
    /** The on-device voice for [lang]. */
    fun piper(lang: String): Piper = voices.getValue(if (lang == "fa") "fa" else "en")
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        db = AppDatabase.build(this)
        reminders = Reminders(this)
        repo = Repository(db, reminders)
        reminders.createChannels()
        secrets = SecretStore(this)
        aiSettings = AiSettings(this)
        ai = Provider({ aiSettings.state.value }, { secrets.apiKey() }, RoomUsage(db.tasks()))
        agent = Agent(ai, repo, RoomConversations(db.tasks()),
            profile = { prefs.state.value.let { Prompt.Profile(it.userName, it.lang, it.tone, it.vocabulary, ZoneId.systemDefault().id) } },
            thinkModel = { aiSettings.state.value.thinkModel }, morningTime = { prefs.state.value.morning })
        scope.launch { repo.seedCategories(prefs.state.value.lang) }
        briefs.schedule()
        scope.launch { Updates.check(this@DabirApp) }
        // Keep the home-screen widget in step with every local change (and the language).
        scope.launch { repo.tasks.drop(1).collect { TodayWidget.refresh(this@DabirApp) } }
        scope.launch {
            prefs.state.map { it.lang }.distinctUntilChanged().drop(1).collect { repo.translateCategories(it); TodayWidget.refresh(this@DabirApp) }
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
