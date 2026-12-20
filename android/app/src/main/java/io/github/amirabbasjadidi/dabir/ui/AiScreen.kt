package io.github.amirabbasjadidi.dabir.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.voice.wav
import io.github.amirabbasjadidi.dabir.voice.Engines
import android.content.Context
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.ai.AiConfig
import io.github.amirabbasjadidi.dabir.ai.UrlRules
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import io.github.amirabbasjadidi.dabir.voice.VoiceDownloadService
import io.github.amirabbasjadidi.dabir.voice.VoicePack
import kotlinx.coroutines.launch

/** AI provider: base URL, API key (Android Keystore), model names, timeouts, tests and the usage log (docs/AGENT.md). */
@Composable
fun AiSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = DabirApp.get(context)
    val scope = rememberCoroutineScope()
    val saved by app.aiSettings.state.collectAsState()
    val keySet by app.secrets.keySet.collectAsState()
    val p by app.prefs.state.collectAsState()
    var c by remember { mutableStateOf(saved) }
    var timeout by remember { mutableStateOf(saved.timeoutSec.toString()) }
    var fallbackAfter by remember { mutableStateOf(saved.fallbackAfterSec.toString()) }
    var key by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var sttResult by remember { mutableStateOf<String?>(null) } // shown under its own button
    var sttBusy by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val since = remember { System.currentTimeMillis() - 30L * 86_400_000 }
    val usage by app.db.tasks().observeUsage(since).collectAsState(emptyList())
    val ttsUsage by app.db.tasks().observeTtsUsage(since).collectAsState(emptyList())
    val urlError = when (UrlRules.baseUrl(c.baseUrl)) {
        is UrlRules.Address.Ok -> null
        UrlRules.Address.HttpsRequired -> stringResource(R.string.ai_insecure_url)
        UrlRules.Address.Invalid -> stringResource(R.string.ai_bad_url)
    }
    val draft = c.copy(timeoutSec = timeout.toIntOrNull() ?: saved.timeoutSec, fallbackAfterSec = fallbackAfter.toIntOrNull() ?: saved.fallbackAfterSec)
    val dirty = draft != saved

    fun check(stt: Boolean = false, block: suspend () -> String) {
        if (dirty) app.aiSettings.save(draft)
        busy = true; sttBusy = stt; result = null; sttResult = null
        scope.launch {
            val r = try { block() } catch (e: Exception) { context.aiError(e) }
            if (stt) sttResult = r else result = r
            busy = false; sttBusy = false
        }
    }

    @Composable
    fun field(label: Int, value: String, onChange: (String) -> Unit, number: Boolean = false) = OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Uri),
    )

    Screen(stringResource(R.string.ai_settings), onBack) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space2)) {
            if (!keySet) Notice(stringResource(R.string.ai_intro))
            OutlinedTextField(c.baseUrl, { c = c.copy(baseUrl = it) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.ai_base_url)) },
                singleLine = true, isError = urlError != null, supportingText = { Text(urlError ?: stringResource(R.string.ai_base_url_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))

            SectionTitle(stringResource(R.string.ai_key))
            Text(stringResource(if (keySet) R.string.ai_key_saved else R.string.ai_key_missing), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.ai_key_new)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                Button(onClick = { app.secrets.setApiKey(key); key = "" }, enabled = key.isNotEmpty()) { Text(stringResource(R.string.save)) }
                if (keySet) TextButton(onClick = { app.secrets.clear() }) { Text(stringResource(R.string.ai_key_remove)) }
            }
            Text(stringResource(R.string.ai_key_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            SectionTitle(stringResource(R.string.ai_models))
            field(R.string.ai_main_model, c.mainModel, { c = c.copy(mainModel = it) })
            field(R.string.ai_fallback_model, c.fallbackModel, { c = c.copy(fallbackModel = it) })
            field(R.string.ai_think_model, c.thinkModel, { c = c.copy(thinkModel = it) })
            // A model typed in by hand before v1.7.0 stays listed, so choosing nothing changes nothing.
            Picker(stringResource(R.string.ai_stt_model), (AiConfig.STT_MODELS + c.sttModel).distinct().map {
                Option(it, it, stringResource(when (it) { AiConfig.STT_MODELS[0] -> R.string.stt_note_default; AiConfig.STT_MODELS[1] -> R.string.stt_note_accurate
                    AiConfig.STT_MODELS[2] -> R.string.stt_note_fast; AiConfig.STT_MODELS[3] -> R.string.stt_note_scribe; else -> R.string.stt_note_custom }))
            }, c.sttModel, { c = c.copy(sttModel = it) })
            OutlinedButton(onClick = { check(stt = true) { context.testStt(app, p.lang) } }, enabled = keySet && !busy && urlError == null) {
                Text(stringResource(R.string.stt_test))
            }
            if (sttBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            sttResult?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium) }
            field(R.string.ai_vision_model, c.visionModel, { c = c.copy(visionModel = it) })
            Text(stringResource(R.string.ai_vision_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            field(R.string.ai_timeout_sec, timeout, { timeout = it.filter(Char::isDigit) }, number = true)
            field(R.string.ai_fallback_after, fallbackAfter, { fallbackAfter = it.filter(Char::isDigit) }, number = true)
            Button(onClick = { app.aiSettings.save(draft); c = app.aiSettings.state.value }, enabled = dirty && urlError == null) { Text(stringResource(R.string.save)) }

            SectionTitle(stringResource(R.string.tts_section))
            VoiceChoice(app)

            SectionTitle(stringResource(R.string.ai_checks))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                OutlinedButton(onClick = { check { context.getString(R.string.ai_test_ok, app.ai.test()) } }, enabled = keySet && !busy && urlError == null) {
                    Text(stringResource(R.string.ai_test))
                }
                OutlinedButton(onClick = { check { app.ai.listModels().also { models = it }.size.let { context.getString(R.string.ai_models_found, Dates.digits(it.toString(), p.persian)) } } },
                    enabled = keySet && !busy && urlError == null) { Text(stringResource(R.string.ai_list_models)) }
            }
            OutlinedButton(onClick = { check { context.getString(R.string.ai_test_ok, app.ai.testVision(draft.visionModel)) } },
                enabled = keySet && !busy && urlError == null && draft.visionModel.isNotBlank()) { Text(stringResource(R.string.ai_test_vision)) }
            if (busy && !sttBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            result?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium) }
            if (models.isNotEmpty()) Text(models.joinToString("\n"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            SectionTitle(stringResource(R.string.ai_usage))
            if (usage.isEmpty()) Text(stringResource(R.string.ai_usage_none), style = MaterialTheme.typography.bodySmall)
            usage.forEach { u ->
                fun n(v: Number) = Dates.digits(v.toString(), p.persian)
                Text(stringResource(R.string.ai_usage_line, u.model, n(u.calls), n(u.failed), n(u.promptTokens + u.completionTokens)),
                    style = MaterialTheme.typography.bodyMedium)
            }
            TtsUsageSection(app, ttsUsage)
        }
    }
}

/** Assistant preferences in Settings: AI entry, tone, spoken replies with the Persian voice, vocabulary. */
@Composable
fun AssistantSection(onAi: () -> Unit) {
    val app = DabirApp.get(LocalContext.current)
    val p by app.prefs.state.collectAsState()
    val keySet by app.secrets.keySet.collectAsState()
    SectionTitle(stringResource(R.string.assistant))
    if (keySet) OutlinedButton(onClick = onAi) { Text(stringResource(R.string.ai_settings)) }
    else Notice(stringResource(R.string.ai_not_configured)) { Button(onClick = onAi) { Text(stringResource(R.string.ai_settings)) } }
    var name by remember { mutableStateOf(p.userName) }
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.your_name)) }, singleLine = true)
    SectionTitle(stringResource(R.string.tone))
    Chips(listOf("friendly" to stringResource(R.string.tone_friendly), "formal" to stringResource(R.string.tone_formal),
        "casual" to stringResource(R.string.tone_casual), "short" to stringResource(R.string.tone_short)), p.tone) {
        app.prefs.setProfile(p.userName, it, p.vocabulary)
    }
    SwitchRow(stringResource(R.string.speak_replies), p.speak, { app.prefs.setSpeak(it) }, R.drawable.ic_volume_2)
    if (p.speak) TextButton(onClick = onAi) { Text(stringResource(R.string.tts_open_settings)) }
    var vocab by remember { mutableStateOf(p.vocabulary.joinToString("\n")) }
    OutlinedTextField(vocab, { vocab = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.vocabulary)) }, minLines = 3)
    val words = vocab.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (words != p.vocabulary || name.trim() != p.userName) {
        Button(onClick = { app.prefs.setProfile(name.trim(), p.tone, words) }) { Text(stringResource(R.string.save)) }
    }
}

/** The on-device voice for the app's language: ready, or download it (pinned checksum) / import a voice zip from a file. */
@Composable
fun VoiceSection(app: DabirApp, pack: VoicePack? = null, ready: Int = R.string.voice_ready, missing: Int = R.string.voice_missing,
                 downloadLabel: Int = R.string.voice_download, test: (suspend () -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val state by VoiceDownloadService.state.collectAsState()
    val p by app.prefs.state.collectAsState()
    val piper = pack ?: app.piper(p.lang)
    // One download runs at a time; only the voice being downloaded shows its progress.
    val download = state.takeIf { VoiceDownloadService.key == piper.key } ?: VoiceDownloadService.State.Idle
    var installed by remember(piper) { mutableStateOf(piper.installed) }
    var busy by remember { mutableStateOf<Int?>(null) } // a string id while importing or saving a file
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(download) {
        if (download is VoiceDownloadService.State.Done) installed = piper.installed
        if (download is VoiceDownloadService.State.Failed) message = (download as VoiceDownloadService.State.Failed).message
    }
    val focus = LocalFocusManager.current
    /** Runs [block] with a progress line; its result (or the error) is shown afterwards. */
    fun work(label: Int, block: suspend () -> String?) {
        focus.clearFocus() // otherwise the keyboard comes back over the section after the file picker
        busy = label; message = null
        scope.launch {
            message = try { block() } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
            installed = piper.installed; busy = null
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { work(R.string.voice_importing) { piper.import(it); null } } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { work(R.string.voice_saving) { piper.export(it); context.getString(R.string.voice_saved) } }
    }
    val running = download as? VoiceDownloadService.State.Running
    when {
        running != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(stringResource(R.string.voice_downloading, Dates.digits(((running.fraction * 100).toInt()).toString(), p.persian)),
                style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { running.fraction }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.voice_background), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        busy != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(stringResource(busy!!), style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        installed -> Column {
            Text(stringResource(ready), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (test != null) OutlinedButton(onClick = { work(R.string.tts_testing) { test(); null } }) {
                Ic(R.drawable.ic_play, null, size = 18); Text(stringResource(R.string.tts_test), Modifier.padding(start = Dimens.space1))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                TextButton(onClick = { save.launch("dabir-voice-${piper.key}.zip") }) { Text(stringResource(R.string.voice_export)) }
                TextButton(onClick = { message = null; scope.launch { piper.remove(); installed = false } }) { Text(stringResource(R.string.voice_remove)) }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        else -> Notice(stringResource(missing)) {
            Column {
                // Stacked: the download label is long, and side by side it squeezes the other button.
                OutlinedButton(onClick = { focus.clearFocus(); message = null; VoiceDownloadService.start(context, piper.key) },
                    enabled = state !is VoiceDownloadService.State.Running) { Text(stringResource(downloadLabel)) }
                TextButton(onClick = { pick.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text(stringResource(R.string.voice_import)) }
                message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/**
 * Sends a short WAV to the chosen speech-to-text model. The sample is a sentence spoken by tiny-ava when it is
 * downloaded (so the result shows what was heard), otherwise one second of silence (which still proves the model is taken).
 */
private suspend fun Context.testStt(app: DabirApp, lang: String): String {
    val sentence = getString(R.string.voice_sample)
    val sample = if (app.tinyAva.installed) app.tinyAva.wav(sentence, app.ttsChoice(lang, Engines.TINYAVA).voice, lang)
        else wav(ByteArray(16_000 * 2), 16_000)
    val heard = app.ai.transcribe(sample, "test.wav", "audio/wav", lang)
    return if (heard.isBlank()) getString(R.string.stt_test_silent) else getString(R.string.stt_test_heard, heard)
}
