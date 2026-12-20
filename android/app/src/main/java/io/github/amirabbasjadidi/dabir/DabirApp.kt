package io.github.amirabbasjadidi.dabir

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import io.github.amirabbasjadidi.dabir.agent.Agent
import io.github.amirabbasjadidi.dabir.agent.Prompt
import io.github.amirabbasjadidi.dabir.ai.AiSettings
import io.github.amirabbasjadidi.dabir.ai.DebugLog
import io.github.amirabbasjadidi.dabir.ai.Provider
import io.github.amirabbasjadidi.dabir.ai.SecretStore
import io.github.amirabbasjadidi.dabir.data.Backup
import io.github.amirabbasjadidi.dabir.data.nowStamp
import io.github.amirabbasjadidi.dabir.data.AppDatabase
import io.github.amirabbasjadidi.dabir.data.Prefs
import io.github.amirabbasjadidi.dabir.data.Repository
import io.github.amirabbasjadidi.dabir.data.RoomConversations
import io.github.amirabbasjadidi.dabir.data.RoomUsage
import io.github.amirabbasjadidi.dabir.reminders.Briefs
import io.github.amirabbasjadidi.dabir.reminders.Reminders
import io.github.amirabbasjadidi.dabir.voice.Piper
import io.github.amirabbasjadidi.dabir.widget.TodayWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import io.github.amirabbasjadidi.dabir.voice.Speaker
import io.github.amirabbasjadidi.dabir.voice.Voices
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
    /** Debug mode's log of AI calls (Settings → Debug mode). */
    val debug by lazy { DebugLog(java.io.File(filesDir, "debug-log.json"), getSharedPreferences("debug", MODE_PRIVATE)).also { d ->
        d.secrets = { listOfNotNull(secrets.apiKey()) }
    } }
    private val voices by lazy { mapOf("fa" to Piper(this, "fa"), "en" to Piper(this, "en")) }
    /** The on-device voice for [lang]. */
    fun piper(lang: String): Piper = voices.getValue(if (lang == "fa") "fa" else "en")

    /** The reply in the chosen AI voice, or null when spoken replies use the device voice. Throws on provider errors. */
    suspend fun aiSpeech(text: String, lang: String, voiceId: String? = null): ByteArray? {
        val p = prefs.state.value
        if (voiceId == null && (p.voiceEngine != "ai" || !ai.configured)) return null
        val fallback = Voices.DEFAULT.getValue(if (lang == "fa") "fa" else "en")
        val v = Voices.find(voiceId ?: p.voices[lang] ?: fallback, p.customVoices) ?: Voices.find(fallback, p.customVoices) ?: return null
        val c = aiSettings.state.value
        return ai.speech(text, if (v.eleven) c.elevenModel else c.ttsModel, v.id, v.eleven)
    }

    /** The backup file's text (see [Backup]). */
    suspend fun backup(): String {
        val (tasks, categories) = repo.everything()
        val prefsFiles = Backup.PREF_FILES.associateWith { Backup.dump(getSharedPreferences(it, MODE_PRIVATE)) }
        return Backup.encode(Backup.Snapshot(tasks, categories, prefsFiles), BuildConfig.VERSION_NAME, nowStamp())
    }

    /** Restores a backup over everything here. Throws [IllegalArgumentException] for a file that is not one. */
    suspend fun restore(text: String) {
        val s = Backup.decode(text)
        for ((file, values) in s.prefs) Backup.load(getSharedPreferences(file, MODE_PRIVATE), values)
        prefs.reload(); aiSettings.reload()
        repo.restore(s.tasks, s.categories)
        briefs.schedule()
    }

    fun speaker(context: Context) = Speaker(context, ::piper) { t, l -> aiSpeech(t, l) }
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
        ai = Provider({ aiSettings.state.value }, { secrets.apiKey() }, RoomUsage(db.tasks()), debug)
        agent = Agent(ai, repo, RoomConversations(db.tasks()),
            profile = { prefs.state.value.let { Prompt.Profile(it.userName, it.lang, it.tone, it.vocabulary, ZoneId.systemDefault().id) } },
            thinkModel = { aiSettings.state.value.thinkModel }, morningTime = { prefs.state.value.morning },
            visionModel = { aiSettings.state.value.visionModel })
        scope.launch { repo.seedCategories(prefs.state.value.lang) }
        briefs.schedule()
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
