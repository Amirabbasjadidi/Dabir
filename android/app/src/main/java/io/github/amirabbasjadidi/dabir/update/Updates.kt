package io.github.amirabbasjadidi.dabir.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import io.github.amirabbasjadidi.dabir.BuildConfig
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.localized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * New-version notice: at most once a day, asks GitHub for the latest release and, when it is newer than this app,
 * posts a notification that opens the release page. The app never downloads or installs the update itself.
 */
object Updates {
    private const val API = "https://api.github.com/repos/Amirabbasjadidi/Dabir/releases/latest"
    private const val CHANNEL = "updates"
    private const val ID = 7101
    private const val DAY_MS = 20 * 60 * 60 * 1000L // a little under a day, so a daily wake-up still checks

    /** True when tag "vX.Y.Z" is a newer version than [current] ("X.Y.Z"). Anything else (voice releases) is not. */
    fun newer(tag: String, current: String): Boolean {
        val m = Regex("""v(\d+)\.(\d+)\.(\d+)""").matchEntire(tag) ?: return false
        val cur = Regex("""(\d+)\.(\d+)\.(\d+)""").find(current) ?: return false
        val a = m.groupValues.drop(1).map(String::toInt)
        val b = cur.groupValues.drop(1).map(String::toInt)
        return compareValuesBy(a, b, { it[0] }, { it[1] }, { it[2] }) > 0
    }

    suspend fun check(context: Context) = withContext(Dispatchers.IO) {
        if (BuildConfig.DEBUG || !DabirApp.get(context).prefs.state.value.updateNotices) return@withContext
        val sp = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - sp.getLong("checkedAt", 0) < DAY_MS) return@withContext
        val release = runCatching {
            OkHttpClient().newCall(Request.Builder().url(API).header("Accept", "application/vnd.github+json").build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                Json.parseToJsonElement(r.body.string()).jsonObject
            }
        }.getOrNull() ?: return@withContext
        sp.edit { putLong("checkedAt", now) }
        val tag = release["tag_name"]?.jsonPrimitive?.content ?: return@withContext
        val url = release["html_url"]?.jsonPrimitive?.content ?: return@withContext
        if (!newer(tag, BuildConfig.VERSION_NAME) || sp.getString("notified", null) == tag) return@withContext
        // Only ever open this project's GitHub pages.
        if (!url.startsWith("https://github.com/Amirabbasjadidi/Dabir/")) return@withContext
        notify(context, tag.removePrefix("v"), url)
        sp.edit { putString("notified", tag) }
    }

    private fun notify(context: Context, version: String, url: String) {
        val c = context.localized()
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, ID, Intent(Intent.ACTION_VIEW, Uri.parse(url)), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(c.getString(R.string.update_title, Dates.digits(version, DabirApp.get(context).prefs.state.value.persian))).setContentText(c.getString(R.string.update_text))
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(context).notify(ID, n) } // no permission: nothing to show
    }
}
