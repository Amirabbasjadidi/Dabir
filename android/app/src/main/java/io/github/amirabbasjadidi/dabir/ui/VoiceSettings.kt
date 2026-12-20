package io.github.amirabbasjadidi.dabir.ui

import io.github.amirabbasjadidi.dabir.data.Prefs
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.data.TtsUsageSummary
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import io.github.amirabbasjadidi.dabir.voice.Engines
import io.github.amirabbasjadidi.dabir.voice.HttpTtsConfig
import io.github.amirabbasjadidi.dabir.voice.IranTts
import io.github.amirabbasjadidi.dabir.voice.Piper
import io.github.amirabbasjadidi.dabir.voice.Voice
import io.github.amirabbasjadidi.dabir.voice.Voices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

private val ENGINE_TEXT = mapOf(
    Engines.GEMINI to (R.string.tts_gemini to R.string.tts_gemini_note), Engines.OPENAI to (R.string.tts_openai to R.string.tts_openai_note),
    Engines.ELEVEN to (R.string.tts_eleven to R.string.tts_eleven_note), Engines.EDGE to (R.string.tts_edge to R.string.tts_edge_note),
    Engines.IRAN to (R.string.tts_iran to R.string.tts_iran_note), Engines.TINYAVA to (R.string.tts_tinyava to R.string.tts_tinyava_note),
    Engines.PIPER to (R.string.tts_piper to R.string.tts_piper_note),
)

/** The Persian Piper voices' names and notes (AI settings → offline voice). */
private val PIPER_FA = mapOf("fa" to (R.string.piper_ganji to R.string.piper_ganji_note), "fa-amir" to (R.string.piper_amir to R.string.piper_amir_note))

/** Where tiny-ava's model is published; its licence (CC BY 4.0) asks for the author's name and this link. */
const val TINYAVA_MODEL_URL = "https://huggingface.co/mehdi-hf/tiny-ava"

/** tiny-ava's attribution: the author, the licence and a link to the model. */
@Composable
fun TinyAvaCredit() {
    val context = LocalContext.current
    Text(stringResource(R.string.tinyava_credit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TINYAVA_MODEL_URL))) } }) {
        Text(stringResource(R.string.tinyava_model))
    }
}

/** An engine's name for lists ("iran.avasho" → the service's name). */
@Composable
fun engineLabel(id: String, lang: String): String = when {
    id == "${Engines.IRAN}.${IranTts.CUSTOM}" -> stringResource(R.string.tts_custom)
    id.startsWith("${Engines.IRAN}.") -> IranTts.service(id.substringAfter('.'))?.let { if (lang == "fa") it.nameFa else it.name } ?: id
    else -> ENGINE_TEXT[id]?.let { stringResource(it.first) } ?: id
}

/**
 * The voice of spoken replies (AI settings): engine, model, voice, a "Test voice" button, Iranian services with their
 * own keys, the custom HTTP service, the offline Piper voice every engine falls back to, and the audio cache.
 */
@Composable
fun VoiceChoice(app: DabirApp) {
    val context = LocalContext.current
    val p by app.prefs.state.collectAsState()
    val keySet by app.secrets.keySet.collectAsState()
    app.secrets.changed.collectAsState().value // re-read service keys after a change
    val scope = rememberCoroutineScope()
    val speaker = remember { app.speaker(context) }
    DisposableEffect(Unit) { onDispose { speaker.release() } }
    var testing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val lang = if (p.persian) "fa" else "en"
    val choice = app.ttsChoice(lang)
    val engine = p.ttsEngine

    Picker(stringResource(R.string.tts_engine), Engines.ALL.map { e ->
        val (name, note) = ENGINE_TEXT.getValue(e)
        Option(e, stringResource(name), stringResource(note))
    }, engine, { app.prefs.setTtsEngine(it); message = null })
    if (engine in Engines.PROVIDER && !keySet) Text(stringResource(R.string.tts_needs_ai), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error)
    if (engine == Engines.TINYAVA && !app.tinyAva.installed) Text(stringResource(R.string.tts_tinyava_missing), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error)

    if (engine == Engines.IRAN) IranServiceSettings(app, p.iranService.ifEmpty { IranTts.AVASHO }, p.persian)

    val models = Engines.models(choice.engine)
    if (models.isNotEmpty()) Picker(stringResource(R.string.tts_model), models.map { Option(it, it) }, choice.model,
        { app.prefs.setTtsModel(choice.engine, it) })

    val voices = Engines.voices(choice.engine, lang, p.customVoices, HttpTtsConfig.decode(p.httpTts).voiceList())
    if (engine != Engines.PIPER && voices.size > 1) Picker(stringResource(R.string.tts_voice), voices.map { Option(it.id, it.label(lang)) }, choice.voice,
        { app.prefs.setTtsVoice(choice.engine, lang, it) })
    if (engine == Engines.ELEVEN) Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
        TextButton(onClick = { adding = true }) { Text(stringResource(R.string.voice_add)) }
        p.customVoices.firstOrNull { it.id == choice.voice }?.let { v ->
            TextButton(onClick = { app.prefs.setCustomVoices(p.customVoices - v) }) { Text(stringResource(R.string.voice_delete, v.name)) }
        }
    }

    OutlinedButton(onClick = {
        testing = true; message = null
        scope.launch {
            try {
                speaker.stop()
                val sample = context.getString(R.string.voice_sample)
                val audio = app.speech(sample, lang)
                if (audio != null) speaker.playOnly(audio) else speaker.say(sample, lang)
            } catch (e: Exception) { message = context.aiError(e) }
            testing = false
        }
    }, enabled = !testing) {
        Ic(R.drawable.ic_play, null, size = 18); Text(stringResource(R.string.tts_test), Modifier.padding(start = Dimens.space1))
    }
    if (testing) LinearProgressIndicator(Modifier.fillMaxWidth())
    message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error) }

    SectionTitle(stringResource(R.string.tts_offline))
    Picker(stringResource(R.string.tts_fallback), Engines.OFFLINE.map { e ->
        val (name, note) = ENGINE_TEXT.getValue(e)
        Option(e, stringResource(name), stringResource(note))
    }, p.ttsFallback, { app.prefs.setTtsFallback(it) })
    val sample = stringResource(R.string.voice_sample)
    Text(stringResource(R.string.tts_piper), style = MaterialTheme.typography.titleSmall)
    if (p.persian) Picker(stringResource(R.string.piper_fa_voice), Piper.PERSIAN.map { k ->
        val (name, note) = PIPER_FA.getValue(k)
        Option(k, stringResource(name), stringResource(note))
    }, app.piper("fa").key, { speaker.stop(); app.prefs.setPiperFa(it) })
    VoiceSection(app, test = { speaker.stop(); app.piper(lang).speak(sample) })
    Text(stringResource(R.string.tts_tinyava), style = MaterialTheme.typography.titleSmall)
    VoiceSection(app, app.tinyAva, R.string.tinyava_ready, R.string.tinyava_missing, R.string.tinyava_download, test = {
        speaker.playOnly(app.tinyAva.wav(sample, app.ttsChoice(lang, Engines.TINYAVA).voice, lang))
    })
    TinyAvaCredit()
    AudioCacheSettings(app, p, testing)

    if (adding) AddVoiceDialog(onAdd = { v ->
        app.prefs.setCustomVoices(p.customVoices.filter { it.id != v.id } + v.copy(lang = lang)); app.prefs.setTtsVoice(Engines.ELEVEN, lang, v.id)
    }, onDismiss = { adding = false })
}

@Composable
private fun IranServiceSettings(app: DabirApp, service: String, persian: Boolean) {
    val context = LocalContext.current
    Picker(stringResource(R.string.tts_service), IranTts.SERVICES.map { s ->
        Option(s.id, if (persian) s.nameFa else s.name, stringResource(R.string.tts_verified, Dates.digits(IranTts.VERIFIED, persian)))
    } + Option(IranTts.CUSTOM, stringResource(R.string.tts_custom), stringResource(R.string.tts_custom_note)), service, { app.prefs.setIranService(it) })
    IranTts.service(service)?.let { s ->
        TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.docs))) } }) { Text(stringResource(R.string.tts_docs)) }
    }
    var key by remember(service) { mutableStateOf("") }
    val name = IranTts.secretName(service)
    val saved = app.secrets.has(name)
    Text(stringResource(if (saved) R.string.tts_key_saved else R.string.tts_key_missing), style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tts_service_key)) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
        Button(onClick = { app.secrets.set(name, key); key = "" }, enabled = key.isNotEmpty()) { Text(stringResource(R.string.save)) }
        if (saved) TextButton(onClick = { app.secrets.remove(name) }) { Text(stringResource(R.string.ai_key_remove)) }
    }
    if (service == IranTts.CUSTOM) CustomHttpSettings(app)
}

/** The custom HTTP service: everything needed to call it, kept as JSON in preferences (the key stays in the secret store). */
@Composable
private fun CustomHttpSettings(app: DabirApp) {
    val savedText = app.prefs.state.collectAsState().value.httpTts
    var c by remember(savedText) { mutableStateOf(HttpTtsConfig.decode(savedText)) }
    @Composable
    fun field(label: Int, value: String, onChange: (String) -> Unit, lines: Int = 1) = OutlinedTextField(value, onChange, Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) }, singleLine = lines == 1, minLines = lines, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
    field(R.string.tts_url, c.url, { c = c.copy(url = it.trim()) })
    Text(stringResource(R.string.tts_method), style = MaterialTheme.typography.labelLarge)
    Chips(listOf("POST" to "POST", "GET" to "GET"), c.method) { c = c.copy(method = it) }
    field(R.string.tts_auth_header, c.authHeader, { c = c.copy(authHeader = it) })
    field(R.string.tts_auth_format, c.authFormat, { c = c.copy(authFormat = it) })
    if (c.method != "GET") field(R.string.tts_body, c.body, { c = c.copy(body = it) }, lines = 3)
    Text(stringResource(R.string.tts_response), style = MaterialTheme.typography.labelLarge)
    Chips(listOf("audio" to stringResource(R.string.tts_resp_audio), "base64" to stringResource(R.string.tts_resp_b64),
        "url" to stringResource(R.string.tts_resp_url)), c.response) { c = c.copy(response = it) }
    if (c.response != "audio") field(R.string.tts_path, c.path, { c = c.copy(path = it.trim()) })
    field(R.string.tts_voices, c.voices, { c = c.copy(voices = it) })
    Text(stringResource(R.string.tts_custom_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(onClick = { app.prefs.setHttpTts(HttpTtsConfig.encode(c)) }, enabled = HttpTtsConfig.encode(c) != HttpTtsConfig.encode(HttpTtsConfig.decode(savedText)) &&
        c.url.isNotBlank()) { Text(stringResource(R.string.save)) }
}

@Composable
private fun AudioCacheSettings(app: DabirApp, p: Prefs.State, testing: Boolean) {
    val capMb = p.ttsCacheMb
    val persian = p.persian
    val scope = rememberCoroutineScope()
    var cleared by remember { mutableLongStateOf(0L) }
    // Re-read after a test (it may have added audio) and after a clear or a new limit.
    val used = remember(cleared, testing) { app.audioCache.size() }
    var cap by remember(capMb) { mutableStateOf(capMb.toString()) }
    SectionTitle(stringResource(R.string.tts_cache))
    Text(stringResource(R.string.tts_cache_used, Dates.digits("%.1f".format(java.util.Locale.US, used / 1_048_576.0), persian), Dates.digits(capMb.toString(), persian)),
        style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.tts_cache_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SwitchRow(stringResource(R.string.tts_cache_on), p.ttsCache, { app.prefs.setTtsCache(it) })
    if (p.ttsCache) {
        Text(stringResource(R.string.tts_cache_skip), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.space1)) {
            Engines.ALL.forEach { e ->
                FilterChip(e in p.ttsCacheSkip, { app.prefs.setTtsCacheSkip(if (e in p.ttsCacheSkip) p.ttsCacheSkip - e else p.ttsCacheSkip + e) },
                    { Text(engineLabel(e, if (persian) "fa" else "en")) })
            }
        }
        Text(stringResource(R.string.tts_cache_skip_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
        OutlinedTextField(cap, { cap = it.filter(Char::isDigit).take(4) }, Modifier.width(140.dpx), label = { Text(stringResource(R.string.tts_cache_cap)) },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        if (cap.toIntOrNull()?.let { it != capMb } == true) TextButton(onClick = {
            app.prefs.setTtsCacheMb(cap.toInt()); scope.launch { withContext(Dispatchers.IO) { app.audioCache.trim() }; cleared++ }
        }) { Text(stringResource(R.string.save)) }
        OutlinedButton(onClick = { scope.launch { withContext(Dispatchers.IO) { app.audioCache.clear() }; cleared++ } }, enabled = used > 0) {
            Text(stringResource(R.string.tts_cache_clear))
        }
    }
}

/** Spoken-reply usage for the last 30 days per engine, with the user's own price for each and the estimated cost in toman. */
@Composable
fun TtsUsageSection(app: DabirApp, usage: List<TtsUsageSummary>) {
    val p by app.prefs.state.collectAsState()
    val lang = if (p.persian) "fa" else "en"
    SectionTitle(stringResource(R.string.tts_usage))
    if (usage.isEmpty()) Text(stringResource(R.string.tts_usage_none), style = MaterialTheme.typography.bodySmall)
    fun n(v: String) = Dates.digits(v, p.persian)
    usage.forEach { u ->
        val minutes = u.audioMs / 60_000.0
        val (price, unit) = TtsCost.parse(p.ttsPrices[u.engine])
        var priceText by remember(u.engine) { mutableStateOf(price?.let { TtsCost.plain(it) }.orEmpty()) }
        Column(Modifier.fillMaxWidth().padding(vertical = Dimens.space1), verticalArrangement = Arrangement.spacedBy(Dimens.space1)) {
            val free = u.engine in Engines.FREE
            Text(if (free) stringResource(R.string.tts_free_engine, engineLabel(u.engine, lang)) else engineLabel(u.engine, lang),
                style = MaterialTheme.typography.titleSmall)
            Text(if (p.caches(u.engine)) stringResource(R.string.tts_usage_line, n(u.chars.toString()), n("%.1f".format(java.util.Locale.US, minutes)),
                n(u.cacheHits.toString()), n(u.failed.toString()))
                else stringResource(R.string.tts_usage_line_nocache, n(u.chars.toString()), n("%.1f".format(java.util.Locale.US, minutes)), n(u.failed.toString())),
                style = MaterialTheme.typography.bodyMedium)
            if (!free) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                    OutlinedTextField(priceText, { v -> priceText = v.filter { it.isDigit() || it == '.' }.take(9)
                        app.prefs.setTtsPrice(u.engine, "${priceText}|$unit") }, Modifier.width(140.dpx),
                        label = { Text(stringResource(R.string.tts_price)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.space1)) {
                        FilterChip(unit == TtsCost.PER_1000, { app.prefs.setTtsPrice(u.engine, "$priceText|${TtsCost.PER_1000}") }, { Text(stringResource(R.string.tts_per_1000)) })
                        FilterChip(unit == TtsCost.PER_MIN, { app.prefs.setTtsPrice(u.engine, "$priceText|${TtsCost.PER_MIN}") }, { Text(stringResource(R.string.tts_per_min)) })
                    }
                }
                TtsCost.estimate(p.ttsPrices[u.engine], u.chars, u.audioMs)?.let {
                    Text(stringResource(R.string.tts_cost, n("%,d".format(java.util.Locale.US, it))), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** Prices the user types: "<toman>|chars" per 1000 characters or "<toman>|min" per minute of audio. */
object TtsCost {
    const val PER_1000 = "chars"
    const val PER_MIN = "min"

    fun parse(s: String?): Pair<Double?, String> {
        val (v, u) = (s ?: "").split('|').let { it.getOrElse(0) { "" } to it.getOrElse(1) { PER_1000 } }
        return v.toDoubleOrNull() to (if (u == PER_MIN) PER_MIN else PER_1000)
    }

    fun plain(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    /** Toman, rounded; null without a price. */
    fun estimate(price: String?, chars: Long, audioMs: Long): Long? {
        val (v, unit) = parse(price)
        v ?: return null
        return (if (unit == PER_MIN) audioMs / 60_000.0 * v else chars / 1000.0 * v).roundToLong()
    }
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
