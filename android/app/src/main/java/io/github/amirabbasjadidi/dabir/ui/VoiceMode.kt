package io.github.amirabbasjadidi.dabir.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.ai.ProviderException
import io.github.amirabbasjadidi.dabir.data.Undo
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import io.github.amirabbasjadidi.dabir.voice.Listener
import io.github.amirabbasjadidi.dabir.voice.Voice
import io.github.amirabbasjadidi.dabir.voice.Voices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sin

private enum class Phase { LISTENING, THINKING, SPEAKING, MUTED }

private class Done(val summary: String, val undo: Undo) { var undone by mutableStateOf(false) }

/**
 * The full-screen voice conversation: listen until the user stops talking, transcribe, let the agent answer ("talk"
 * mode: it asks before changing anything and acts on "yes"), speak the answer, listen again. Half-duplex, so the
 * reply never hears itself; tap the orb to cut a reply short. Changes show below with Undo.
 * From the photo chat it gets the [image] and the chat's [conversation], and reports each turn through [onTurn].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceMode(app: DabirApp, image: ByteArray? = null, conversation: String? = null,
              onTurn: (conversation: String, heard: String, reply: String, undo: Undo?) -> Unit = { _, _, _, _ -> }, onClose: () -> Unit) {
    val context = LocalContext.current
    val p by app.prefs.state.collectAsState()
    val listener = remember { Listener() }
    val speaker = remember { app.speaker(context) }
    var phase by remember { mutableStateOf(Phase.LISTENING) }
    var muted by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<ProviderException?>(null) }
    var conversation by remember { mutableStateOf(conversation) }
    val done = remember { mutableStateListOf<Done>() }
    var info by remember { mutableStateOf(false) }
    var voices by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) { onDispose { speaker.release() } }
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) { // the microphone is not ours in the background
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) onClose() }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }

    /** One utterance, or null when the user muted while we listened. */
    suspend fun listenUnlessMuted(): ByteArray? = coroutineScope {
        val job = async { listener.listen() }
        val watch = launch { snapshotFlow { muted }.first { it }; job.cancel() }
        try { job.await() } catch (e: CancellationException) { if (job.isCancelled && !watch.isCancelled) null else throw e } finally { watch.cancel() }
    }

    LaunchedEffect(Unit) {
        while (true) {
            if (muted) { phase = Phase.MUTED; snapshotFlow { muted }.first { !it } }
            phase = Phase.LISTENING
            val audio = try { listenUnlessMuted() ?: continue } catch (e: IllegalStateException) {
                note = context.getString(R.string.vm_mic_error); muted = true; continue
            }
            phase = Phase.THINKING
            note = null
            try {
                val text = app.ai.transcribe(audio, "voice.wav", "audio/wav", p.lang, p.vocabulary.joinToString("، "))
                if (text.isBlank()) continue
                heard = text; reply = ""
                val r = app.agent.run(text, "talk", conversation, image)
                conversation = r.conversationId
                onTurn(r.conversationId, text, r.reply, r.undo)
                reply = r.reply
                r.undo?.let { u -> done.add(0, Done(r.actions.joinToString(if (p.persian) "؛ " else "; ") { it.summary }.ifEmpty { r.reply }, u)) }
            } catch (e: ProviderException) {
                reply = context.aiError(e)
                failed = e
            }
            phase = Phase.SPEAKING
            speaker.say(reply, p.lang)
            // After an error, wait before listening again so a broken key or a 429 never becomes a fast request loop.
            failed?.let { delay(if (it.limited) LIMITED_PAUSE_MS else ERROR_PAUSE_MS); failed = null }
            if (p.voiceEngine == "ai" && speaker.aiError != null) note = context.getString(R.string.vm_ai_voice_failed)
        }
    }

    FullScreen(onClose) {
        run {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(Dimens.space3), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    IconAction(R.drawable.ic_info, stringResource(R.string.vm_info), { info = true })
                    IconAction(R.drawable.ic_audio_lines, stringResource(R.string.vm_voice), { voices = true })
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val level by listener.level.collectAsState()
                    Orb(phase, level, onTap = {
                        when (phase) {
                            Phase.SPEAKING -> speaker.stop()
                            Phase.MUTED -> muted = false
                            else -> {}
                        }
                    })
                }
                val status = when (phase) {
                    Phase.LISTENING -> R.string.vm_listening
                    Phase.THINKING -> R.string.vm_thinking
                    Phase.SPEAKING -> R.string.vm_speaking
                    Phase.MUTED -> R.string.vm_muted
                }
                Text(stringResource(status), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.fillMaxWidth().heightIn(max = 260.dpx).verticalScroll(rememberScrollState()).padding(vertical = Dimens.space2),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                    if (heard.isNotEmpty()) Text(heard, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center)
                    if (reply.isNotEmpty()) Text(reply, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                    done.forEach { d ->
                        AssistChip(onClick = { if (!d.undone) { d.undone = true; scope.launch { app.repo.undo(d.undo) } } }, enabled = !d.undone,
                            label = { Text(d.summary, maxLines = 2) },
                            trailingIcon = { Ic(R.drawable.ic_undo_2, stringResource(R.string.undo), size = 18) })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic,
                        stringResource(if (muted) R.string.vm_unmute else R.string.vm_mute), active = muted) { muted = !muted }
                    RoundButton(R.drawable.ic_x, stringResource(R.string.close), active = false, onClick = onClose)
                }
            }
        }
        if (info) AlertDialog(onDismissRequest = { info = false }, confirmButton = { TextButton({ info = false }) { Text(stringResource(R.string.ok)) } },
            title = { Text(stringResource(R.string.voice_mode)) }, text = { Text(stringResource(R.string.vm_info_text)) })
        if (voices) ModalBottomSheet(onDismissRequest = { voices = false }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Dimens.space4, vertical = Dimens.space2),
                verticalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                SectionTitle(stringResource(R.string.reply_voice))
                VoiceChoice(app)
                Spacer(Modifier.size(Dimens.space4))
            }
        }
    }
}

/** A full-screen dialog over the app, with status-bar icons that suit the theme. */
@Composable
internal fun FullScreen(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        val dialogView = LocalView.current
        LaunchedEffect(window, light) { window?.let { WindowCompat.getInsetsController(it, dialogView).isAppearanceLightStatusBars = light } }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
    }
}

@Composable
internal fun RoundButton(icon: Int, label: String, active: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = CircleShape, color = if (active) c.errorContainer else c.surfaceVariant, modifier = Modifier.size(64.dpx)) {
        Box(contentAlignment = Alignment.Center) { Ic(icon, label, tint = if (active) c.onErrorContainer else c.onSurfaceVariant) }
    }
}

/** The orb: follows the voice while listening, breathes while thinking, pulses while speaking. */
@Composable
private fun Orb(phase: Phase, level: Float, onTap: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val t by rememberInfiniteTransition(label = "orb").animateFloat(0f, 6.2832f,
        infiniteRepeatable(tween(if (phase == Phase.SPEAKING) 900 else 2400, easing = LinearEasing), RepeatMode.Restart), label = "t")
    val heard by animateFloatAsState(if (phase == Phase.LISTENING) level else 0f, tween(90), label = "level")
    val scale = when (phase) {
        Phase.LISTENING -> 1f + heard * 0.35f
        Phase.SPEAKING -> 1.04f + 0.06f * sin(t)
        Phase.THINKING -> 0.94f + 0.03f * sin(t)
        Phase.MUTED -> 0.82f
    }
    val label = stringResource(R.string.voice_mode)
    Canvas(Modifier.size(220.dpx).graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (phase == Phase.MUTED) 0.5f else 1f }
        .clickable(remember { MutableInteractionSource() }, null, onClickLabel = label, role = Role.Button, onClick = onTap)) {
        val r = size.minDimension / 2
        val shift = Offset(r * 0.25f * sin(t), r * 0.25f * kotlin.math.cos(t))
        drawCircle(Brush.radialGradient(listOf(c.tertiary, c.primary, c.primary.copy(alpha = 0.85f)), center + shift - Offset(r * 0.2f, r * 0.2f), r * 1.4f), r)
        drawCircle(Brush.radialGradient(listOf(c.onPrimary.copy(alpha = 0.35f), c.onPrimary.copy(alpha = 0f)), center - shift * 0.6f, r * 0.7f), r)
    }
}

/** Reply voice settings: the free device voice (Piper / phone) or an AI voice; AI voices can be tried and added. */
@Composable
fun VoiceChoice(app: DabirApp) {
    val context = LocalContext.current
    val p by app.prefs.state.collectAsState()
    val scope = rememberCoroutineScope()
    val speaker = remember { app.speaker(context) }
    DisposableEffect(Unit) { onDispose { speaker.release() } }
    var trying by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    Chips(listOf("device" to stringResource(R.string.voice_engine_device), "ai" to stringResource(R.string.voice_engine_ai)), p.voiceEngine) {
        app.prefs.setVoiceEngine(it)
    }
    if (p.voiceEngine != "ai") { VoiceSection(app); return }
    Text(stringResource(R.string.voice_ai_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!app.ai.configured) Text(stringResource(R.string.ai_not_configured), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    val lang = if (p.persian) "fa" else "en"
    Voices.forLang(lang, p.customVoices).forEach { v ->
        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.tap).selectable(v.id == p.voice, role = Role.RadioButton) { app.prefs.setVoice(lang, v.id) },
            verticalAlignment = Alignment.CenterVertically) {
            RadioButton(v.id == p.voice, null)
            Text(v.label(lang), Modifier.weight(1f).padding(start = Dimens.space2), style = MaterialTheme.typography.bodyLarge)
            IconButton(onClick = {
                trying = v.id; message = null
                scope.launch {
                    try {
                        speaker.stop()
                        val mp3 = app.aiSpeech(context.getString(R.string.voice_sample), lang, v.id)
                        if (mp3 != null) speaker.playOnly(mp3)
                    } catch (e: ProviderException) { message = context.aiError(e) }
                    trying = null
                }
            }, enabled = trying == null && app.ai.configured, modifier = Modifier.size(Dimens.tap)) {
                Ic(R.drawable.ic_play, stringResource(R.string.voice_try, v.label(lang)))
            }
            if (v.custom) IconAction(R.drawable.ic_trash_2, stringResource(R.string.voice_delete, v.label(lang)), {
                app.prefs.setCustomVoices(p.customVoices - v)
            })
        }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    TextButton(onClick = { adding = true }) { Text(stringResource(R.string.voice_add)) }
    if (adding) AddVoiceDialog(onAdd = { v -> app.prefs.setCustomVoices(p.customVoices.filter { it.id != v.id } + v.copy(lang = lang)); app.prefs.setVoice(lang, v.id) },
        onDismiss = { adding = false })
}

@Composable
private fun AddVoiceDialog(onAdd: (Voice) -> Unit, onDismiss: () -> Unit) {
    var link by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val id = Voices.elevenId(link)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.voice_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                Text(stringResource(R.string.voice_add_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.voice_add_link)) }, singleLine = true,
                    isError = link.isNotBlank() && id == null,
                    supportingText = { if (link.isNotBlank() && id == null) Text(stringResource(R.string.voice_bad_link)) })
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.voice_name)) }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(Voice(id!!, name.trim(), "", custom = true)); onDismiss() }, enabled = id != null && name.isNotBlank()) {
            Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

private const val ERROR_PAUSE_MS = 3_000L
private const val LIMITED_PAUSE_MS = 15_000L
