package io.github.amirabbasjadidi.dabir.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.data.Repository
import io.github.amirabbasjadidi.dabir.net.ApiException
import io.github.amirabbasjadidi.dabir.reminders.briefContent
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Weekly report from the server: counts, a bar per day (with its number as text), categories, overdue. */
@Composable
fun ReportScreen(onBack: () -> Unit) {
    val app = DabirApp.get(LocalContext.current)
    val p by app.prefs.state.collectAsState()
    var report by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val network = stringResource(R.string.error_network)
    val needsServer = stringResource(R.string.needs_server)
    LaunchedEffect(Unit) {
        if (!p.paired) { error = needsServer; return@LaunchedEffect }
        try { report = app.api.get("/api/report/weekly") } catch (e: ApiException) { error = if (e.status == 0) network else e.message }
    }
    fun n(i: Int) = Dates.digits(i.toString(), p.persian)
    Screen(stringResource(R.string.weekly_report), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space3)) {
            error?.let { Notice(it) }
            val r = report ?: return@Column
            Text(stringResource(R.string.report_done, n(r["done_count"]!!.jsonPrimitive.int)), style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.report_created, n(r["created_count"]!!.jsonPrimitive.int)) + " · " +
                stringResource(R.string.report_followups, n(r["followups_open"]!!.jsonPrimitive.int)), style = MaterialTheme.typography.bodyMedium)
            val days = r["per_day"]!!.jsonArray.map { it.jsonObject }
            val max = maxOf(1, days.maxOf { it["done"]!!.jsonPrimitive.int })
            Row(Modifier.fillMaxWidth().height(160.dp), horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                for (d in days) {
                    val date = LocalDate.parse(d["date"]!!.jsonPrimitive.content)
                    val done = d["done"]!!.jsonPrimitive.int
                    val label = stringResource(R.string.report_day, Dates.weekday(date, p.persian), n(done))
                    Column(Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics { contentDescription = label },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                        Text(n(done), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(Modifier.fillMaxWidth(0.7f).height((120f * done / max).coerceAtLeast(3f).dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                        Text(Dates.weekday(date, p.persian).take(if (p.persian) 1 else 3), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            val cats = r["by_category"]!!.jsonArray.map { it.jsonObject }
            if (cats.isNotEmpty()) {
                SectionTitle(stringResource(R.string.report_by_category))
                val none = stringResource(R.string.no_category)
                cats.forEach { Text("${it["category"]?.jsonPrimitive?.content?.takeIf { s -> s != "null" } ?: none}: ${n(it["done"]!!.jsonPrimitive.int)}") }
            }
            val overdue = r["overdue"]!!.jsonArray.map { it.jsonObject["title"]!!.jsonPrimitive.content }
            if (overdue.isNotEmpty()) {
                SectionTitle(stringResource(R.string.report_overdue))
                overdue.forEach { Text("• $it") }
            }
        }
    }
}

/** Evening review in the app: what is left today (and overdue), moved to tomorrow in one tap. Works offline. */
@Composable
fun EveningReviewDialog(app: DabirApp, onMoved: (Repository.Undo, Int) -> Unit, onDismiss: () -> Unit) {
    val tasks by app.repo.tasks.collectAsState(emptyList())
    val left = briefContent(tasks, LocalDate.now()).left
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.evening_review)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.space1)) {
                if (left.isEmpty()) Text(stringResource(R.string.nothing_left))
                left.forEach { Text("• ${it.title}") }
            }
        },
        confirmButton = {
            if (left.isNotEmpty()) Button(onClick = {
                val ids = left.map { it.id }
                app.scope.launch(Dispatchers.Main) { onMoved(app.repo.moveTo(ids, LocalDate.now().plusDays(1)), ids.size) }
                onDismiss()
            }) { Text(stringResource(R.string.move_to_tomorrow)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
