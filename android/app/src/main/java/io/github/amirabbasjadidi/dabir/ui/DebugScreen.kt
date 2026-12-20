package io.github.amirabbasjadidi.dabir.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.core.content.FileProvider
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.ai.DebugEntry
import io.github.amirabbasjadidi.dabir.ai.DebugLog
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Settings → Debug mode: the switch (off by itself after 24 h), "every call", and a link to the log. */
@Composable
fun DebugSettings(onLog: () -> Unit) {
    val app = DabirApp.get(LocalContext.current)
    val until by app.debug.until.collectAsState()
    val every by app.debug.everyCall.collectAsState()
    val on = until > System.currentTimeMillis()
    SectionTitle(stringResource(R.string.debug))
    SwitchRow(stringResource(R.string.debug_mode), on, { app.debug.setOn(it) }, R.drawable.ic_bug)
    Text(if (on) stringResource(R.string.debug_until, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(until)))
        else stringResource(R.string.debug_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (on) SwitchRow(stringResource(R.string.debug_every_call), every, { app.debug.setEveryCall(it) })
    OutlinedButton(onClick = onLog) { Text(stringResource(R.string.debug_log)) }
}

/** The debug log: filter by kind and failures, copy, or share as .txt / .json through the share sheet. */
@Composable
fun DebugLogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = DabirApp.get(context)
    val p by app.prefs.state.collectAsState()
    val all by app.debug.entries.collectAsState()
    var kind by remember { mutableStateOf<String?>(null) }
    var failuresOnly by remember { mutableStateOf(false) }
    val shown = all.filter { (kind == null || it.kind == kind) && (!failuresOnly || !it.ok) }.asReversed()
    Screen(stringResource(R.string.debug_log), onBack) {
        Column(Modifier.fillMaxSize().padding(horizontal = Dimens.space4)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                FilterChip(kind == null, { kind = null }, { Text(stringResource(R.string.debug_all)) })
                listOf("chat", "stt", "tts", "vision").forEach { k -> FilterChip(kind == k, { kind = if (kind == k) null else k }, { Text(k) }) }
                FilterChip(failuresOnly, { failuresOnly = !failuresOnly }, { Text(stringResource(R.string.debug_failures)) })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                TextButton(onClick = { copy(context, DebugLog.toText(shown.asReversed())) }, enabled = shown.isNotEmpty()) {
                    Ic(R.drawable.ic_copy, null, size = 18); Text(stringResource(R.string.debug_copy), Modifier.padding(start = Dimens.space1))
                }
                TextButton(onClick = { share(context, "txt", DebugLog.toText(shown.asReversed())) }, enabled = shown.isNotEmpty()) {
                    Ic(R.drawable.ic_share_2, null, size = 18); Text(stringResource(R.string.debug_share_txt), Modifier.padding(start = Dimens.space1))
                }
                TextButton(onClick = { share(context, "json", DebugLog.toJson(shown.asReversed())) }, enabled = shown.isNotEmpty()) {
                    Ic(R.drawable.ic_share_2, null, size = 18); Text(stringResource(R.string.debug_share_json), Modifier.padding(start = Dimens.space1))
                }
                TextButton(onClick = { app.debug.clear() }, enabled = all.isNotEmpty()) { Text(stringResource(R.string.debug_clear)) }
            }
            Text(stringResource(R.string.debug_count, Dates.digits(shown.size.toString(), p.persian), Dates.digits(DebugLog.MAX.toString(), p.persian)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (shown.isEmpty()) Text(stringResource(R.string.debug_empty), Modifier.padding(vertical = Dimens.space4), style = MaterialTheme.typography.bodyMedium)
            LazyColumn(Modifier.fillMaxWidth()) {
                items(shown) { e -> Entry(e); HorizontalDivider() }
            }
        }
    }
}

@Composable
private fun Entry(e: DebugEntry) {
    // Provider text is mostly English JSON; left-to-right keeps it readable in the Persian layout.
    val ltr = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr)
    Column(Modifier.fillMaxWidth().padding(vertical = Dimens.space2)) {
        Text(e.text().substringBefore('\n'), style = ltr.copy(color = if (e.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error))
        if (e.error.isNotEmpty()) Text(e.error, style = ltr.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
    }
}

private fun copy(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Dabir debug log", text))
}

/** Writes the log to the app's cache and hands it to the share sheet (save to Files, send, …). */
private fun share(context: Context, ext: String, text: String) {
    val dir = File(context.cacheDir, "debug").apply { mkdirs() }
    val f = File(dir, "dabir-debug-log.$ext").apply { writeText(text) }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
    val send = Intent(Intent.ACTION_SEND).setType(if (ext == "json") "application/json" else "text/plain")
        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null))
}
