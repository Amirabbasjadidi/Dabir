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
import io.github.amirabbasjadidi.dabir.data.RoomTtsUsage
import io.github.amirabbasjadidi.dabir.voice.AudioCache
import io.github.amirabbasjadidi.dabir.voice.EdgeTts
import io.github.amirabbasjadidi.dabir.voice.Engines
import io.github.amirabbasjadidi.dabir.voice.HttpTtsConfig
import io.github.amirabbasjadidi.dabir.voice.IranTts
import io.github.amirabbasjadidi.dabir.voice.Speaker
import io.github.amirabbasjadidi.dabir.voice.TinyAva
import io.github.amirabbasjadidi.dabir.voice.VoicePack
import io.github.amirabbasjadidi.dabir.voice.Tts
import io.github.amirabbasjadidi.dabir.voice.TtsChoice
import io.github.amirabbasjadidi.dabir.voice.TtsUsage
import java.io.File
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
        d.secrets = { secrets.all() }
    } }
    private val voices by lazy { Piper.SOURCES.keys.associateWith { Piper(this, it) } }
    /** The on-device voice for [lang]: for Persian, the one chosen in AI settings. */
    fun piper(lang: String): Piper = voices.getValue(if (lang == "fa") prefs.state.value.piperFa.takeIf { it in Piper.PERSIAN } ?: "fa" else "en")
    /** The offline tiny-ava voice (Persian and English), a download. */
    val tinyAva by lazy { TinyAva(this) }
    /** A downloadable voice by its [VoicePack.key] (for the download service). */
    fun voicePack(key: String): VoicePack = if (key == Engines.TINYAVA) tinyAva else voices.getValue(key)

    /** Spoken replies already made, on disk (AI settings → Voice → cache). */
    val audioCache by lazy { AudioCache(File(cacheDir, "tts"), { prefs.state.value.ttsCacheMb * 1_048_576L }) }
    val tts by lazy {
        Tts(ai, EdgeTts(), IranTts({ secrets.get(it) }, { HttpTtsConfig.decode(prefs.state.value.httpTts) }), audioCache, RoomTtsUsage(db.tasks()), debug,
            tinyAva = { text, voice, lang -> tinyAva.wav(text, voice, lang) }, caching = { prefs.state.value.caches(it) })
    }

    /** The engine, model and voice chosen for [lang] ([engine] "iran" resolves to the chosen Iranian service). */
    fun ttsChoice(lang: String, engine: String = prefs.state.value.ttsEngine, voice: String? = null): TtsChoice {
        val p = prefs.state.value
        val l = if (lang == "fa") "fa" else "en"
        val e = if (engine == Engines.IRAN) "${Engines.IRAN}.${p.iranService.ifEmpty { IranTts.AVASHO }}" else engine
        val models = Engines.models(e)
        val model = p.ttsModels[e]?.takeIf { it in models } ?: models.firstOrNull().orEmpty()
        val voices = Engines.voices(e, l, p.customVoices, HttpTtsConfig.decode(p.httpTts).voiceList())
        val v = (voice ?: p.ttsVoices["${e}_$l"])?.takeIf { id -> voices.any { it.id == id } } ?: voices.firstOrNull()?.id.orEmpty()
        return TtsChoice(e, model, v, l)
    }

    /**
     * The reply's audio from the chosen engine, or null for the on-device voice (Piper chosen, tiny-ava not downloaded,
     * or a provider engine with no AI key yet: a new install speaks offline until a key is set). Throws
     * [ProviderException] on failures.
     */
    suspend fun speech(text: String, lang: String, choice: TtsChoice = ttsChoice(lang)): ByteArray? {
        if (choice.engine == Engines.PIPER) return null
        if (choice.engine == Engines.TINYAVA && !tinyAva.installed) return null
        if (choice.engine in Engines.PROVIDER && !ai.configured) return null
        return tts.audio(text, choice)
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

    fun speaker(context: Context) = Speaker(context, ::piper, { t, l -> speech(t, l) }, { chars, ms ->
        scope.launch { RoomTtsUsage(db.tasks()).record(TtsUsage(Engines.PIPER, "", chars, ms, cached = false, ok = true)) }
    }, offline = { t, l -> tinyAvaFallback(t, l) }, offlineFirst = { fallbacks().first() == Engines.TINYAVA })

    private fun fallbacks() = prefs.state.value.let { Engines.fallbacks(it.ttsEngine, it.ttsFallback) }

    /** tiny-ava's audio for a reply the chosen engine did not speak, unless tiny-ava is missing or was that engine. */
    private suspend fun tinyAvaFallback(text: String, lang: String): ByteArray? =
        if (Engines.TINYAVA !in fallbacks() || !tinyAva.installed) null else tts.audio(text, ttsChoice(lang, Engines.TINYAVA))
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
            profile = { prefs.state.value.let { Prompt.Profile(it.userName, it.lang, it.tone, it.vocabulary, ZoneId.systemDefault().id, diacritics = it.ttsEngine == Engines.TINYAVA) } },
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
