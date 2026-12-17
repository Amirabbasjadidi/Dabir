package io.github.amirabbasjadidi.dabir

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import io.github.amirabbasjadidi.dabir.data.AppDatabase
import io.github.amirabbasjadidi.dabir.data.Prefs
import io.github.amirabbasjadidi.dabir.data.Repository
import io.github.amirabbasjadidi.dabir.reminders.Reminders
import java.util.Locale

class DabirApp : Application() {
    lateinit var prefs: Prefs
    lateinit var db: AppDatabase
    lateinit var reminders: Reminders
    lateinit var repo: Repository

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        db = AppDatabase.build(this)
        reminders = Reminders(this)
        repo = Repository(db, reminders)
        reminders.createChannels()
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
