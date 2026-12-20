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
import io.github.amirabbasjadidi.dabir.ai.ProviderException
import io.github.amirabbasjadidi.dabir.data.Undo
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import kotlinx.coroutines.launch

private enum class Busy { NONE, READING, THINKING }

/** A photo -> JPEG of at most 1600 px on the long side, upright (handwriting reads fine at that size). */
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

/**
 * The command bar at the bottom of the home screen: type a command (applied at once, with Undo), chat about a photo
 * ([PhotoChat]), or tap the microphone for the voice conversation ([VoiceMode]). Needs the AI key.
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
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    val speaker = remember { app.speaker(context) }
    DisposableEffect(Unit) { onDispose { speaker.release() } }
    var voiceMode by remember { mutableStateOf(false) }
    var fullChat by remember { mutableStateOf(false) }
    val res = remember(p.lang) { context }
    val configured by app.secrets.keySet.collectAsStateWithLifecycleCompat()
    fun err(e: Throwable) = res.aiError(e)

    suspend fun undoable(reply: String, undo: Undo?) {
        val r = snackbar.showSnackbar(reply, actionLabel = if (undo != null) res.getString(R.string.undo) else null,
            withDismissAction = true, duration = SnackbarDuration.Long)
        if (r == SnackbarResult.ActionPerformed && undo != null) app.repo.undo(undo)
    }

    fun send() {
        val t = text.trim()
        if (t.isEmpty() || busy != Busy.NONE) return
        busy = Busy.THINKING
        scope.launch {
            try {
                val r = app.agent.run(t, "apply", conversation)
                text = ""
                conversation = r.conversationId
                busy = Busy.NONE
                undoable(r.reply, r.undo)
            } catch (e: ProviderException) {
                busy = Busy.NONE
                snackbar.showSnackbar(err(e), withDismissAction = true)
            }
        }
    }

    fun readPhoto(uri: Uri) {
        busy = Busy.READING
        scope.launch {
            try {
                val jpeg = withContext(Dispatchers.IO) { shrinkPhoto(context, uri) }
                val bytes = try { withContext(Dispatchers.IO) { jpeg.readBytes() } } finally { jpeg.delete() }
                busy = Busy.NONE
                photo = bytes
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

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { voiceMode = it }
    fun hasMic() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding().imePadding()) {
        val status = when (busy) {
            Busy.READING -> R.string.reading_photo
            Busy.THINKING -> R.string.thinking
            Busy.NONE -> null
        }
        if (status != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(status), Modifier.padding(horizontal = Dimens.space4, vertical = Dimens.space1)
                .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.space3, vertical = Dimens.space2),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
            Box {
                IconButton(onClick = { photoMenu = true }, enabled = configured && busy == Busy.NONE, modifier = Modifier.size(Dimens.tap)) {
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
                trailingIcon = if (configured) { { IconButton(onClick = { speaker.stop(); fullChat = true }, enabled = busy == Busy.NONE) {
                    Ic(R.drawable.ic_maximize_2, stringResource(R.string.chat_open_full), size = 20) } } } else null,
                placeholder = { Text(stringResource(if (configured) R.string.type_command else R.string.needs_ai_key)) },
                enabled = configured && busy == Busy.NONE, maxLines = 4, shape = RoundedCornerShape(24.dpx),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            )
            if (text.isNotBlank()) {
                Surface(onClick = ::send, enabled = busy == Busy.NONE, shape = CircleShape, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(52.dpx)) {
                    Box(contentAlignment = Alignment.Center) { Ic(R.drawable.ic_send, stringResource(R.string.send), tint = MaterialTheme.colorScheme.onPrimary) }
                }
            } else {
                Surface(onClick = {
                    speaker.stop()
                    if (hasMic()) voiceMode = true else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }, enabled = configured && busy == Busy.NONE, shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(52.dpx)) {
                    Box(contentAlignment = Alignment.Center) { Ic(R.drawable.ic_mic, stringResource(R.string.voice_mode), tint = MaterialTheme.colorScheme.onPrimary) }
                }
            }
        }
    }
    if (voiceMode) VoiceMode(app) { voiceMode = false }
    if (fullChat) AgentChat(app, conversation, { conversation = it }) { fullChat = false }


    photo?.let { PhotoChat(app, it) { photo = null } }
}
