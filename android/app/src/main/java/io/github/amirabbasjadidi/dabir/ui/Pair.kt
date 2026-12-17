package io.github.amirabbasjadidi.dabir.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.localized
import androidx.compose.runtime.collectAsState
import io.github.amirabbasjadidi.dabir.core.CalendarKind
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.net.Api
import io.github.amirabbasjadidi.dabir.net.ApiException
import io.github.amirabbasjadidi.dabir.net.Pairing
import io.github.amirabbasjadidi.dabir.sync.SyncWorker
import io.github.amirabbasjadidi.dabir.sync.Syncer
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import io.github.amirabbasjadidi.dabir.ui.theme.ThemeMode
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import zxingcpp.BarcodeReader
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Claims a pairing code. Returns null on success, or a message to show. */
suspend fun claimPairing(app: DabirApp, address: String, rawCode: String): String? {
    val ctx = app.localizedRes()
    val url = when (val a = Pairing.serverUrl(address)) {
        is Pairing.Address.Ok -> a.url.toString()
        Pairing.Address.HttpsRequired -> return ctx.getString(R.string.error_https_required)
        Pairing.Address.Invalid -> return ctx.getString(R.string.error_bad_address)
    }
    val code = Pairing.normalizeCode(rawCode)
    if (code.length != Pairing.CODE_LENGTH) return ctx.getString(R.string.error_bad_code)
    val api = Api({ url }, { null }, { app.prefs.state.value.lang })
    val resp = try {
        api.post("/api/pair/claim", buildJsonObject {
            put("code", code); put("device_name", "${Build.MANUFACTURER} ${Build.MODEL}".take(64)); put("platform", "android")
        })
    } catch (e: ApiException) {
        return if (e.status == 0) ctx.getString(R.string.error_network) else e.message
    }
    val user = resp["user"]!!.jsonObject
    fun s(k: String) = user[k]!!.jsonPrimitive.content
    app.prefs.pair(url, resp["token"]!!.jsonPrimitive.content)
    app.prefs.setFromServer(s("lang"), ThemeMode.valueOf(s("theme").uppercase()), CalendarKind.valueOf(s("calendar").uppercase()),
        s("morning_time"), s("evening_time"))
    app.prefs.setProfile(s("display_name").ifEmpty { s("username") }, s("tone"), user["vocabulary"]!!.jsonArray.map { it.jsonPrimitive.content })
    SyncWorker.periodic(app)
    app.syncSoon()
    return null
}

private fun DabirApp.localizedRes() = localized()

/** Addresses and codes read left to right even in the Persian UI. */
private val Ltr @Composable get() = MaterialTheme.typography.bodyLarge.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr)

@Composable
fun PairScreen(onBack: () -> Unit, onPaired: () -> Unit) {
    val app = DabirApp.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val notDabir = stringResource(R.string.error_not_dabir_qr)

    fun connect() {
        busy = true; error = null
        scope.launch {
            error = claimPairing(app, address, code)
            busy = false
            if (error == null) onPaired()
        }
    }

    if (scanning) {
        ScanScreen(onResult = { text ->
            scanning = false
            val link = Pairing.parseLink(text)
            if (link == null) error = notDabir else { address = link.server; code = link.code; connect() }
        }, onClose = { scanning = false })
        return
    }
    Screen(stringResource(R.string.pair), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimens.space4),
            verticalArrangement = Arrangement.spacedBy(Dimens.space3)) {
            Button(onClick = { scanning = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Ic(R.drawable.ic_scan_line, null, tint = MaterialTheme.colorScheme.onPrimary)
                Text(stringResource(R.string.scan_code), Modifier.padding(start = Dimens.space2))
            }
            OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.server_address)) }, textStyle = Ltr,
                supportingText = { Text(stringResource(R.string.server_hint)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next))
            OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.pair_code)) }, textStyle = Ltr,
                supportingText = { Text(stringResource(R.string.pair_code_hint)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done))
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            Button(onClick = ::connect, enabled = !busy && address.isNotBlank() && code.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (busy) R.string.connecting else R.string.connect))
            }
            Notice(stringResource(R.string.lan_warning))
        }
    }
}

/** Server part of the settings: pairing state, sync, and the profile the agent uses. */
@Composable
fun ServerSection(onPair: () -> Unit) {
    val app = DabirApp.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    val p by app.prefs.state.collectAsStateWithLifecycleCompat()
    SectionTitle(stringResource(R.string.server))
    if (!p.paired) {
        Notice(stringResource(R.string.not_paired)) { Button(onClick = onPair) { Text(stringResource(R.string.pair)) } }
        return
    }
    val pending by app.repo.pending.collectAsState(0)
    val status by app.syncer.status.collectAsStateWithLifecycleCompat()
    var confirm by remember { mutableStateOf(false) }
    Text(stringResource(R.string.paired_as, p.server ?: ""), style = MaterialTheme.typography.bodyMedium)
    if (status == Syncer.Status.REVOKED) Notice(stringResource(R.string.device_revoked)) { Button(onClick = onPair) { Text(stringResource(R.string.pair)) } }
    if (pending > 0) Text(stringResource(R.string.sync_pending, Dates.digits(pending.toString(), p.persian)), style = MaterialTheme.typography.bodySmall)
    if (app.prefs.lastSync > 0) {
        val at = Instant.ofEpochMilli(app.prefs.lastSync).atZone(ZoneId.systemDefault())
        Text(stringResource(R.string.synced_at, Dates.date(at.toLocalDate(), p.persian, p.calendar) + " · " + Dates.time(at.toLocalTime(), p.persian)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
        OutlinedButton(onClick = { scope.launch { app.syncer.run() } }, enabled = status != Syncer.Status.RUNNING) { Text(stringResource(R.string.sync_now)) }
        TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.unpair)) }
    }
    SectionTitle(stringResource(R.string.tone))
    Chips(listOf("friendly" to stringResource(R.string.tone_friendly), "formal" to stringResource(R.string.tone_formal),
        "casual" to stringResource(R.string.tone_casual), "short" to stringResource(R.string.tone_short)), p.tone) {
        app.prefs.setProfile(p.userName, it, p.vocabulary); app.pushProfile()
    }
    SwitchRow(stringResource(R.string.speak_replies), p.speak, { app.prefs.setSpeak(it) }, R.drawable.ic_volume_2)
    if (p.speak) VoiceSection(app)
    var vocab by remember { mutableStateOf(p.vocabulary.joinToString("\n")) }
    OutlinedTextField(vocab, { vocab = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.vocabulary)) }, minLines = 3)
    if (vocab.lines().filter { it.isNotBlank() } != p.vocabulary) {
        Button(onClick = { app.prefs.setProfile(p.userName, p.tone, vocab.lines().map { it.trim() }.filter { it.isNotEmpty() }); app.pushProfile() }) {
            Text(stringResource(R.string.save))
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        text = { Text(stringResource(R.string.unpair_confirm)) },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                scope.launch {
                    app.syncer.run() // send what is still waiting, if the server is reachable
                    SyncWorker.stop(app)
                    app.prefs.unpair()
                    app.repo.wipe()
                }
            }) { Text(stringResource(R.string.unpair)) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

// --- QR scanner (CameraX + zxing-cpp, adapted from the owner's Simple-Cloud-Android ScanScreen) -----------

// A camera screen is dark whatever the theme; text sits on a solid scrim so it stays readable over any picture.
private val Scrim = Color.Black.copy(alpha = 0.7f)

/** Full-screen QR scanner. zxing-cpp reads a QR code shown on a monitor where ZXing's Java decoder fails. */
@Composable
fun ScanScreen(onResult: (String) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    fun hasCamera() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(hasCamera()) }
    var denied by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; denied = !it }
    LaunchedEffect(Unit) { if (!granted) request.launch(Manifest.permission.CAMERA) }
    LifecycleResumeEffect(Unit) { granted = hasCamera(); onPauseOrDispose {} }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            CameraPreview(onResult)
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(minOf(maxWidth, maxHeight) * 0.65f).border(3.dp, Color.White, RoundedCornerShape(Dimens.radius)))
            }
        } else if (denied) {
            Column(Modifier.align(Alignment.Center).widthIn(max = 480.dp).fillMaxWidth().padding(Dimens.space5),
                verticalArrangement = Arrangement.spacedBy(Dimens.space4), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.camera_needed), color = Color.White, textAlign = TextAlign.Center)
                Button(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }) { Text(stringResource(R.string.open_app_settings)) }
            }
        }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            IconButton(onClick = onClose, modifier = Modifier.padding(Dimens.space2).size(Dimens.tap).background(Scrim, RoundedCornerShape(50))) {
                Ic(R.drawable.ic_x, stringResource(R.string.close), tint = Color.White)
            }
            if (granted) Text(
                stringResource(R.string.scan_prompt),
                Modifier.align(Alignment.BottomCenter).padding(Dimens.space4).background(Scrim, RoundedCornerShape(Dimens.radius))
                    .padding(horizontal = Dimens.space4, vertical = Dimens.space3),
                color = Color.White, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun CameraPreview(onResult: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onResult)
    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
        }
    }
    DisposableEffect(lifecycleOwner) {
        val reader = BarcodeReader(BarcodeReader.Options(formats = setOf(BarcodeReader.Format.QR_CODE), tryHarder = true, tryDownscale = true))
        val executor = Executors.newSingleThreadExecutor()
        val found = AtomicBoolean(false)
        controller.setImageAnalysisAnalyzer(executor) { image ->
            val text = image.use { runCatching { reader.read(it) }.getOrNull()?.firstNotNullOfOrNull { r -> r.text } }
            if (text != null && found.compareAndSet(false, true)) ContextCompat.getMainExecutor(context).execute { latest(text) }
        }
        controller.bindToLifecycle(lifecycleOwner)
        onDispose { controller.unbind(); controller.clearImageAnalysisAnalyzer(); executor.shutdown() }
    }
    AndroidView(factory = { PreviewView(it).apply { this.controller = controller; scaleType = PreviewView.ScaleType.FILL_CENTER } },
        modifier = Modifier.fillMaxSize())
}

/** The on-device Persian voice: ready, or a button to download it from the server (with progress). */
@Composable
fun VoiceSection(app: DabirApp) {
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(app.piper.installed) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var serverHas by remember { mutableStateOf<Boolean?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    val p by app.prefs.state.collectAsStateWithLifecycleCompat()
    LaunchedEffect(installed) {
        if (!installed) serverHas = runCatching { app.api.get("/api/voice")["available"]!!.jsonPrimitive.content == "true" }.getOrNull()
    }
    when {
        installed -> Text(stringResource(R.string.voice_ready), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        progress != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(stringResource(R.string.voice_downloading, Dates.digits(((progress!! * 100).toInt()).toString(), p.persian)),
                style = MaterialTheme.typography.bodySmall)
            androidx.compose.material3.LinearProgressIndicator(progress = { progress!! }, modifier = Modifier.fillMaxWidth())
        }
        serverHas == false -> Text(stringResource(R.string.voice_fallback), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> Notice(stringResource(R.string.voice_missing)) {
            OutlinedButton(onClick = {
                progress = 0f; failed = null
                scope.launch {
                    try {
                        app.piper.install(app.api) { progress = it }
                        installed = true
                    } catch (e: Exception) {
                        failed = e.message
                    }
                    progress = null
                }
            }, enabled = serverHas == true) { Text(stringResource(R.string.voice_download)) }
            failed?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
