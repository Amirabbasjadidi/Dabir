package io.github.amirabbasjadidi.dabir.reminders

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.localized
import io.github.amirabbasjadidi.dabir.ui.theme.DabirTheme
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import java.lang.ref.WeakReference
import java.time.LocalTime

/**
 * The ringing alarm, over the lock screen: done, snooze (5, 10 or 30 minutes) or stop. The sound belongs to the alarm
 * notification, so pressing a button here or on the notification silences it ([ReminderReceiver]).
 */
class AlarmActivity : ComponentActivity() {
    companion object {
        const val EXTRA_TITLE = "title"
        private var current = WeakReference<AlarmActivity>(null)

        /** Closes the alarm screen once the alarm was answered anywhere. */
        fun close(context: Context) {
            current.get()?.let { a -> a.runOnUiThread { a.finish() } }
        }
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(newBase.localized())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val id = intent.getStringExtra(Reminders.EXTRA_ID) ?: return finish()
        val key = intent.getStringExtra(Reminders.EXTRA_KEY) ?: ""
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val p = DabirApp.get(this).prefs.state.value
        fun send(action: String, minutes: Long = Reminders.SNOOZE_MINUTES) {
            sendBroadcast(Intent(this, ReminderReceiver::class.java).setAction(action).putExtra(Reminders.EXTRA_ID, id)
                .putExtra(Reminders.EXTRA_KEY, key).putExtra(Reminders.EXTRA_ALARM, true).putExtra(Reminders.EXTRA_MINUTES, minutes))
            finish()
        }
        setContent {
            DabirTheme(p.theme, p.persian) {
                AlarmScreen(Dates.time(LocalTime.now(), p.persian), title, p.persian, onDone = { send(Reminders.ACTION_DONE) },
                    onSnooze = { send(Reminders.ACTION_SNOOZE, it) }, onStop = { send(Reminders.ACTION_DISMISS) })
            }
        }
    }

    override fun onDestroy() {
        if (current.get() == this) current = WeakReference(null)
        super.onDestroy()
    }
}

@Composable
private fun AlarmScreen(now: String, title: String, persian: Boolean, onDone: () -> Unit, onSnooze: (Long) -> Unit, onStop: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(Dimens.space5), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.space4)) {
            Spacer(Modifier.weight(1f))
            Text(now, style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.action_done)) }
            Text(stringResource(R.string.snooze_for), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                listOf(5L, 10L, 30L).forEach { m ->
                    OutlinedButton(onClick = { onSnooze(m) }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Text(stringResource(R.string.minutes_n, Dates.digits(m.toString(), persian)))
                    }
                }
            }
            TextButton(onClick = onStop, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.stop_alarm)) }
        }
    }
}
