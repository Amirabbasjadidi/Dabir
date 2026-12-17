package io.github.amirabbasjadidi.dabir.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.core.content.FileProvider
import android.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.core.content.ContextCompat
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.net.ApiException
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import io.github.amirabbasjadidi.dabir.voice.Recorder
import io.github.amirabbasjadidi.dabir.voice.Speaker
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private enum class Busy { NONE, RECORDING, TRANSCRIBING, READING, THINKING }

/** A proposal from voice: the transcript (editable), the agent's reply and the actions to confirm. */
private class Proposal(transcript: String, val source: String = "voice") {
    var transcript by mutableStateOf(transcript)
    var planId by mutableStateOf<String?>(null)
    var reply by mutableStateOf("")
    val actions = mutableStateListOf<Pair<String, Boolean>>() // summary, selected
    var thinking by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

/** Notebook photo -> JPEG of at most 1600 px on the long side, upright (handwriting reads fine at that size). */
internal fun shrinkPhoto(context: Context, uri: Uri): File {
    val src = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw java.io.IOException("unreadable")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(src, 0, src.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
    var bmp = BitmapFactory.decodeByteArray(src, 0, src.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: throw java.io.IOException("not an image")
    val k = 1600f / maxOf(bmp.width, bmp.height)
    if (k < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
    val rotation = when (ExifInterface(src.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (rotation != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true)
    val out = File(context.cacheDir, "photos").apply { mkdirs() }.resolve("upload-${System.nanoTime()}.jpg")
    out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    return out
}

private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

/**
 * The command bar at the bottom of the home screen: type a command (applied at once, with Undo), or hold the
 * microphone to speak (transcript shown at once, then a confirmation card). Needs the server.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommandBar(app: DabirApp, snackbar: SnackbarHostState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p by app.prefs.state.collectAsStateWithLifecycleCompat()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(Busy.NONE) }
    var conversation by remember { mutableStateOf<String?>(null) }
    var proposal by remember { mutableStateOf<Proposal?>(null) }
    val recorder = remember { Recorder(context) }
    val speaker = remember { Speaker(context, app.api, app.piper) }
    DisposableEffect(Unit) { onDispose { speaker.stop(); recorder.stop() } }
    val res = remember(p.lang) { context }
    fun err(e: ApiException) = if (e.status == 0) res.getString(R.string.error_network) else (e.message ?: e.code)

    suspend fun undoable(reply: String, batch: String?) {
        app.syncSoon()
        val r = snackbar.showSnackbar(reply, actionLabel = if (batch != null) res.getString(R.string.undo) else null,
            withDismissAction = true, duration = if (batch != null) SnackbarDuration.Long else SnackbarDuration.Long)
        if (r == SnackbarResult.ActionPerformed && batch != null) {
            runCatching { app.api.post("/api/undo", buildJsonObject { put("batch_id", batch) }) }
            app.syncSoon()
        }
    }

    fun send() {
        val t = text.trim()
        if (t.isEmpty() || busy != Busy.NONE) return
        busy = Busy.THINKING
        scope.launch {
            try {
                val r = app.api.post("/api/agent/message", buildJsonObject {
                    put("text", t); put("conversation_id", conversation?.let(::JsonPrimitive) ?: JsonNull)
                })
                text = ""
                conversation = r.str("conversation_id")
                busy = Busy.NONE
                undoable(r.str("reply") ?: "", r.str("batch_id"))
            } catch (e: ApiException) {
                busy = Busy.NONE
                snackbar.showSnackbar(err(e), withDismissAction = true)
            }
        }
    }

    fun plan(pr: Proposal) {
        pr.thinking = true; pr.error = null; pr.actions.clear(); pr.planId = null
        scope.launch {
            try {
                val r = app.api.post("/api/agent/plan", buildJsonObject {
                    put("text", pr.transcript); put("source", pr.source)
                    put("conversation_id", conversation?.let(::JsonPrimitive) ?: JsonNull)
                })
                conversation = r.str("conversation_id")
                pr.planId = r.str("plan_id")
                pr.reply = r.str("reply") ?: ""
                (r["actions"] as? JsonArray)?.forEach { pr.actions.add((it.jsonObject.str("summary") ?: "") to true) }
                if (p.speak && pr.reply.isNotEmpty()) speaker.speak(pr.reply, p.lang)
            } catch (e: ApiException) {
                pr.error = err(e)
            }
            pr.thinking = false
        }
    }

    fun stopRecording() {
        val file = recorder.stop()
        if (file == null) { busy = Busy.NONE; return }
        busy = Busy.TRANSCRIBING
        scope.launch {
            try {
                val r = app.api.upload("/api/agent/transcribe", file, "audio/mp4")
                busy = Busy.NONE
                val pr = Proposal(r.str("transcript") ?: "")
                proposal = pr // the transcript shows at once; the plan follows
                plan(pr)
            } catch (e: ApiException) {
                busy = Busy.NONE
                snackbar.showSnackbar(err(e), withDismissAction = true)
            }
        }
    }

    fun startRecording() {
        if (busy != Busy.NONE) return
        speaker.stop()
        runCatching { recorder.start(); busy = Busy.RECORDING }
    }

    fun readPhoto(uri: Uri) {
        busy = Busy.READING
        scope.launch {
            try {
                val jpeg = withContext(Dispatchers.IO) { shrinkPhoto(context, uri) }
                val r = try { app.api.upload("/api/agent/read-photo", jpeg, "image/jpeg") } finally { jpeg.delete() }
                busy = Busy.NONE
                val lines = r.str("transcript").orEmpty()
                if (lines.isBlank()) { snackbar.showSnackbar(res.getString(R.string.photo_nothing), withDismissAction = true); return@launch }
                val pr = Proposal(lines, "photo")
                proposal = pr
                plan(pr)
            } catch (e: ApiException) {
                busy = Busy.NONE
                snackbar.showSnackbar(err(e), withDismissAction = true)
            } catch (e: java.io.IOException) {
                busy = Busy.NONE
                snackbar.showSnackbar(res.getString(R.string.photo_unreadable), withDismissAction = true)
            }
        }
    }
    var shot by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> shot?.let { if (ok) readPhoto(it) } }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::readPhoto) }
    var photoMenu by remember { mutableStateOf(false) }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun hasMic() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding().imePadding()) {
        val status = when (busy) {
            Busy.RECORDING -> R.string.listening
            Busy.TRANSCRIBING -> R.string.transcribing
            Busy.READING -> R.string.reading_photo
            Busy.THINKING -> R.string.thinking
            Busy.NONE -> null
        }
        if (status != null) {
            if (busy != Busy.RECORDING) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(status), Modifier.padding(horizontal = Dimens.space4, vertical = Dimens.space1)
                .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.space3, vertical = Dimens.space2),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
            Box {
                IconButton(onClick = { photoMenu = true }, enabled = p.paired && busy == Busy.NONE, modifier = Modifier.size(Dimens.tap)) {
                    Ic(R.drawable.ic_camera, stringResource(R.string.notebook_photo))
                }
                DropdownMenu(photoMenu, { photoMenu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.take_photo)) }, leadingIcon = { Ic(R.drawable.ic_camera, null) }, onClick = {
                        photoMenu = false
                        val f = File(context.cacheDir, "photos").apply { mkdirs() }.resolve("page.jpg")
                        shot = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                        takePhoto.launch(shot!!)
                    })
                    DropdownMenuItem({ Text(stringResource(R.string.choose_photo)) }, leadingIcon = { Ic(R.drawable.ic_image, null) }, onClick = {
                        photoMenu = false
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    })
                }
            }
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f).heightIn(min = Dimens.tap),
                placeholder = { Text(stringResource(if (p.paired) R.string.type_command else R.string.needs_server)) },
                enabled = p.paired && busy == Busy.NONE, maxLines = 4, shape = RoundedCornerShape(24.dpx),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            )
            if (text.isNotBlank()) {
                Surface(onClick = ::send, enabled = busy == Busy.NONE, shape = CircleShape, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(52.dpx)) {
                    Box(contentAlignment = Alignment.Center) { Ic(R.drawable.ic_send, stringResource(R.string.send), tint = MaterialTheme.colorScheme.onPrimary) }
                }
            } else {
                val holdLabel = stringResource(R.string.hold_to_talk)
                val recording = busy == Busy.RECORDING
                Surface(
                    shape = CircleShape,
                    color = if (recording) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(if (recording) 60.dpx else 52.dpx)
                        .semantics {
                            role = Role.Button; contentDescription = holdLabel
                            // Screen readers cannot hold: a tap starts, the next tap sends.
                            onClick { if (recording) stopRecording() else if (hasMic()) startRecording(); true }
                        }
                        .pointerInput(p.paired) {
                            if (!p.paired) return@pointerInput
                            detectTapGestures(onPress = {
                                if (!hasMic()) { micPermission.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures }
                                if (busy == Busy.RECORDING) { stopRecording(); return@detectTapGestures } // second tap of tap-to-talk
                                val down = System.currentTimeMillis()
                                startRecording()
                                tryAwaitRelease()
                                // Held: send on release. A quick tap keeps listening until the next tap.
                                if (System.currentTimeMillis() - down > 400) stopRecording()
                            })
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Ic(R.drawable.ic_mic, null, tint = if (recording) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
    }

    proposal?.let { pr ->
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { speaker.stop(); proposal = null }, sheetState = sheet) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Dimens.space4, vertical = Dimens.space2),
                verticalArrangement = Arrangement.spacedBy(Dimens.space3)) {
                Text(stringResource(R.string.confirm_title), style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(pr.transcript, { pr.transcript = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.transcript)) },
                    minLines = 2)
                if (pr.thinking) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.thinking), style = MaterialTheme.typography.bodySmall)
                }
                pr.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (!pr.thinking && pr.reply.isNotEmpty()) Text(pr.reply, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge)
                pr.actions.forEachIndexed { i, (summary, on) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = Dimens.tap), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, { pr.actions[i] = summary to it })
                        Text(summary, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                    OutlinedButton(onClick = { plan(pr) }, enabled = !pr.thinking && pr.transcript.isNotBlank()) { Text(stringResource(R.string.replan)) }
                    val selected = pr.actions.withIndex().filter { it.value.second }.map { it.index }
                    if (pr.actions.isEmpty()) {
                        Button(onClick = { speaker.stop(); proposal = null }, enabled = !pr.thinking) { Text(stringResource(R.string.ok)) }
                    } else Button(onClick = {
                        val id = pr.planId ?: return@Button
                        proposal = null
                        scope.launch {
                            try {
                                val r = app.api.post("/api/agent/apply", buildJsonObject {
                                    put("plan_id", id); put("selected", JsonArray(selected.map(::JsonPrimitive)))
                                })
                                val n = r["applied"]!!.jsonArray.size
                                undoable(res.getString(R.string.applied, io.github.amirabbasjadidi.dabir.core.Dates.digits(n.toString(), p.persian)),
                                    r.str("batch_id"))
                            } catch (e: ApiException) {
                                snackbar.showSnackbar(err(e), withDismissAction = true)
                            }
                        }
                    }, enabled = !pr.thinking && pr.planId != null && selected.isNotEmpty()) { Text(stringResource(R.string.apply)) }
                    TextButton(onClick = { speaker.stop(); proposal = null }) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }
}
