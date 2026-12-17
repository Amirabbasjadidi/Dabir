package io.github.amirabbasjadidi.dabir.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.net.ApiException
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private data class Line(val mine: Boolean, val text: String)

/** "Think with me": a longer conversation with the thinking model; it changes tasks only when asked (with Undo). */
@Composable
fun ThinkScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = DabirApp.get(context)
    val store = remember { context.getSharedPreferences("think", Context.MODE_PRIVATE) }
    var conv by remember { mutableStateOf(store.getString("conversation", null)) }
    val lines = remember { mutableStateListOf<Line>() }
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val network = stringResource(R.string.error_network)
    val undoLabel = stringResource(R.string.undo)

    LaunchedEffect(Unit) {
        val id = conv ?: return@LaunchedEffect
        try {
            app.api.get("/api/agent/conversations/$id")["messages"]!!.jsonArray.map { it.jsonObject }.forEach {
                val role = it["role"]!!.jsonPrimitive.content
                val content = (it["content"] as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content
                if (!content.isNullOrBlank() && (role == "user" || role == "assistant")) lines.add(Line(role == "user", content))
            }
        } catch (e: ApiException) {
            if (e.status == 404) { conv = null; store.edit { remove("conversation") } } // expired: start fresh
        }
    }
    LaunchedEffect(lines.size, busy) { if (lines.isNotEmpty()) list.animateScrollToItem(lines.size - 1 + if (busy) 1 else 0) }

    fun send() {
        val q = text.trim()
        if (q.isEmpty() || busy) return
        lines.add(Line(true, q)); text = ""; busy = true; error = null
        scope.launch {
            try {
                val r = app.api.post("/api/agent/message", buildJsonObject {
                    put("text", q); put("mode", "think"); put("conversation_id", conv?.let(::JsonPrimitive) ?: JsonNull)
                })
                conv = r["conversation_id"]!!.jsonPrimitive.content
                store.edit { putString("conversation", conv) }
                lines.add(Line(false, r["reply"]!!.jsonPrimitive.content))
                busy = false
                val actions = r["actions"]!!.jsonArray
                val batch = (r["batch_id"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
                if (actions.isNotEmpty() && batch != null) {
                    app.syncSoon()
                    val summary = actions.joinToString("، ") { it.jsonObject["summary"]?.jsonPrimitive?.content.orEmpty() }
                    if (snackbar.showSnackbar(summary, undoLabel, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                        runCatching { app.api.post("/api/undo", buildJsonObject { put("batch_id", batch) }) }
                        app.syncSoon()
                    }
                }
            } catch (e: ApiException) {
                busy = false
                error = if (e.status == 0) network else e.message
                lines.removeAt(lines.lastIndex); text = q
            }
        }
    }

    Screen(stringResource(R.string.think_with_me), onBack, actions = {
        IconAction(R.drawable.ic_plus, stringResource(R.string.new_chat), {
            conv = null; lines.clear(); error = null; store.edit { remove("conversation") }
        })
    }) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(Dimens.space4),
                    verticalArrangement = Arrangement.spacedBy(Dimens.space3)) {
                    if (lines.isEmpty()) item {
                        Text(stringResource(R.string.think_hint), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Dimens.space6))
                    }
                    items(lines) { l -> Bubble(l) }
                    if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth(0.4f)) }
                }
                error?.let { Notice(it, Modifier.padding(horizontal = Dimens.space4)) }
                Row(Modifier.fillMaxWidth().padding(Dimens.space3), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                    OutlinedTextField(text, { text = it }, Modifier.weight(1f).heightIn(min = Dimens.tap),
                        placeholder = { Text(stringResource(R.string.think_placeholder)) }, maxLines = 6, shape = RoundedCornerShape(24.dp))
                    Surface(onClick = ::send, enabled = !busy && text.isNotBlank(), shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(52.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Ic(R.drawable.ic_send, stringResource(R.string.send), tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp))
        }
    }
}

@Composable
private fun Bubble(l: Line) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (l.mine) Arrangement.End else Arrangement.Start) {
        Text(l.text, Modifier.widthIn(max = 320.dp)
            .background(if (l.mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(16.dp))
            .padding(horizontal = Dimens.space4, vertical = Dimens.space3)
            .semantics { if (!l.mine) liveRegion = LiveRegionMode.Polite },
            color = if (l.mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge)
    }
}
