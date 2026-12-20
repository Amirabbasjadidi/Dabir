package io.github.amirabbasjadidi.dabir.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.core.content.ContextCompat
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.ai.ProviderException
import io.github.amirabbasjadidi.dabir.data.Undo
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import kotlinx.coroutines.launch

private class Msg(val mine: Boolean, val text: String, val undo: Undo? = null, val done: String = "", val error: Boolean = false) {
    var undone by mutableStateOf(false)
}

/**
 * A conversation about one photo: the user says what they want (typed, or by voice through [VoiceMode]), the agent sees
 * the photo on every turn, asks before changing anything ("chat" mode) and acts on "yes". Changes show with Undo.
 */
@Composable
fun PhotoChat(app: DabirApp, image: ByteArray, onClose: () -> Unit) = ChatScreen(app, image, "chat", null, {}, R.string.photo_chat, onClose)

/**
 * The command bar's chat, full screen: the same conversation (its id comes in and every new id goes back through
 * [onConversation]), its earlier turns shown, commands applied at once with Undo, voice through [VoiceMode].
 */
@Composable
fun AgentChat(app: DabirApp, conversation: String?, onConversation: (String) -> Unit, onClose: () -> Unit) =
    ChatScreen(app, null, "apply", conversation, onConversation, R.string.chat_full, onClose)

@Composable
private fun ChatScreen(app: DabirApp, image: ByteArray?, mode: String, startConversation: String?, onConversation: (String) -> Unit,
                       title: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val p by app.prefs.state.collectAsState()
    val scope = rememberCoroutineScope()
    val msgs = remember { mutableStateListOf<Msg>() }
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var conversation by remember { mutableStateOf(startConversation) }
    var voice by remember { mutableStateOf(false) }
    val bitmap = remember(image) { image?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
    LaunchedEffect(Unit) { startConversation?.let { id -> msgs.addAll(0, app.agent.transcript(id, mode).map { (mine, t) -> Msg(mine, t) }) } }
    fun setConversation(id: String) { conversation = id; onConversation(id) }
    val speaker = remember { app.speaker(context) }
    DisposableEffect(Unit) { onDispose { speaker.release() } }
    val list = rememberLazyListState()
    LaunchedEffect(msgs.size, busy) { list.animateScrollToItem(maxOf(0, list.layoutInfo.totalItemsCount - 1)) }

    fun send(t: String) {
        val said = t.trim()
        if (said.isEmpty() || busy) return
        msgs += Msg(true, said)
        text = ""
        busy = true
        speaker.stop()
        scope.launch {
            try {
                val r = app.agent.run(said, mode, conversation, image)
                setConversation(r.conversationId)
                msgs += Msg(false, r.reply, r.undo, r.actions.joinToString(if (p.persian) "؛ " else "; ") { it.summary })
                if (p.speak) launch {
                    speaker.say(r.speech, p.lang)
                    if (speaker.aiError != null) android.widget.Toast.makeText(context, R.string.vm_ai_voice_failed, android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (e: ProviderException) {
                msgs += Msg(false, context.aiError(e), error = true)
            }
            busy = false
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { voice = it }
    fun talk() {
        speaker.stop()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) voice = true
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    FullScreen(onClose) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.space2), verticalAlignment = Alignment.CenterVertically) {
                IconAction(R.drawable.ic_x, stringResource(R.string.close), onClose)
                Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space3)) {
                item {
                    bitmap?.let {
                        Image(it, stringResource(R.string.photo), Modifier.fillMaxWidth().heightIn(max = 280.dpx).clip(RoundedCornerShape(16.dpx)),
                            contentScale = ContentScale.Fit)
                    }
                }
                if (msgs.isEmpty() && image == null) item {
                    Text(stringResource(R.string.chat_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (msgs.isEmpty() && image != null) item {
                    Column(verticalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                        Text(stringResource(R.string.photo_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                            listOf(R.string.photo_suggest_tasks, R.string.photo_suggest_what).forEach { id ->
                                val s = stringResource(id)
                                SuggestionChip(onClick = { send(s) }, label = { Text(s) }, enabled = !busy)
                            }
                        }
                    }
                }
                items(msgs) { m -> Bubble(m) { if (!m.undone && m.undo != null) { m.undone = true; scope.launch { app.repo.undo(m.undo) } } } }
                if (busy) item {
                    Column {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.thinking), Modifier.padding(top = Dimens.space1).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.space3, vertical = Dimens.space2),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                OutlinedTextField(text, { text = it }, Modifier.weight(1f).heightIn(min = Dimens.tap),
                    placeholder = { Text(stringResource(R.string.type_message)) }, maxLines = 4, shape = RoundedCornerShape(24.dpx),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send(text) }))
                val typing = text.isNotBlank()
                Surface(onClick = { if (typing) send(text) else talk() }, enabled = !busy, shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(52.dpx)) {
                    Box(contentAlignment = Alignment.Center) {
                        Ic(if (typing) R.drawable.ic_send else R.drawable.ic_mic, stringResource(if (typing) R.string.send else R.string.voice_mode),
                            tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
    }

    if (voice) VoiceMode(app, image, conversation, onTurn = { c, heard, reply, undo ->
        setConversation(c)
        msgs += Msg(true, heard)
        msgs += Msg(false, reply, undo)
    }) { voice = false }
}

@Composable
private fun Bubble(m: Msg, onUndo: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(Dimens.space1)) {
        Surface(shape = RoundedCornerShape(18.dpx), color = when { m.mine -> c.primaryContainer; m.error -> c.errorContainer; else -> c.surfaceVariant },
            modifier = Modifier.widthIn(max = 320.dpx)) {
            Text(m.text, Modifier.padding(horizontal = Dimens.space3, vertical = Dimens.space2), style = MaterialTheme.typography.bodyLarge,
                color = when { m.mine -> c.onPrimaryContainer; m.error -> c.onErrorContainer; else -> c.onSurfaceVariant })
        }
        if (m.undo != null) AssistChip(onClick = onUndo, enabled = !m.undone, label = { Text(m.done.ifEmpty { m.text }, maxLines = 2) },
            trailingIcon = { Ic(R.drawable.ic_undo_2, stringResource(R.string.undo), size = 18) })
    }
}
