package io.github.amirabbasjadidi.dabir

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.amirabbasjadidi.dabir.ui.DabirRoot
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.localized())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = DabirApp.get(this)
        // A language change re-creates the activity so every string, dialog and the layout direction follow it.
        lifecycleScope.launch { app.prefs.state.distinctUntilChangedBy { it.lang }.drop(1).collect { recreate() } }
        setContent { DabirRoot(app, intent?.getStringExtra("task_id"), intent?.getStringExtra("kind")) }
    }
}
