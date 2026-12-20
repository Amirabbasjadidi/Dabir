package io.github.amirabbasjadidi.dabir.voice

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.MainActivity
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.localized
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Downloads and installs an on-device voice ([VoicePack.key]: a Piper language, or tiny-ava) in a foreground service, so it keeps going when the user leaves the
 * screen or the app. Progress is shown in a notification and in [state].
 */
class VoiceDownloadService : Service() {
    sealed interface State {
        data object Idle : State
        data class Running(val fraction: Float) : State
        data object Done : State
        data class Failed(val message: String) : State
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val ID = 7001
        private val _state = MutableStateFlow<State>(State.Idle)
        val state: StateFlow<State> = _state

        /** Which voice is downloading (its key), for the screen that shows the progress. */
        var key: String? = null
            private set

        fun start(context: Context, key: String) {
            if (_state.value is State.Running) return
            _state.value = State.Running(0f)
            this.key = key
            ContextCompat.startForegroundService(context, Intent(context, VoiceDownloadService::class.java).putExtra("key", key))
        }
    }

    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val key = intent?.getStringExtra("key") ?: "fa"
        val c = localized()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun note(percent: Int?) = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(c.getString(R.string.voice_notif_title))
            .setContentText(percent?.let { "$it%" }).setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).build()
        ServiceCompat.startForeground(this, ID, note(null),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        if (job?.isActive == true) return START_NOT_STICKY
        _state.value = State.Running(0f)
        job = DabirApp.get(this).scope.launch {
            var shown = -1
            val end = try {
                DabirApp.get(this@VoiceDownloadService).voicePack(key).download({ f ->
                    _state.value = State.Running(f)
                    val p = (f * 100).toInt()
                    if (p != shown) { shown = p; nm.notify(ID, note(p)) }
                })
                State.Done
            } catch (e: Exception) {
                State.Failed(e.message ?: e.javaClass.simpleName)
            }
            _state.value = end
            ServiceCompat.stopForeground(this@VoiceDownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            nm.notify(ID + 1, NotificationCompat.Builder(this@VoiceDownloadService, CHANNEL)
                .setSmallIcon(if (end is State.Done) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                .setContentTitle(c.getString(if (end is State.Done) R.string.voice_notif_done else R.string.voice_notif_failed))
                .setContentText((end as? State.Failed)?.message).setAutoCancel(true).setContentIntent(open).build())
            stopSelf()
        }
        return START_NOT_STICKY
    }
}
