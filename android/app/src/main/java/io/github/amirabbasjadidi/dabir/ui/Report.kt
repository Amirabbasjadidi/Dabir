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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import io.github.amirabbasjadidi.dabir.data.Completion
import io.github.amirabbasjadidi.dabir.data.completion
import io.github.amirabbasjadidi.dabir.data.weeklyReport
import io.github.amirabbasjadidi.dabir.reminders.briefContent
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Weekly report, computed on the phone: counts, a bar per day (with its number as text), categories, overdue. */
@Composable
fun ReportScreen(onBack: () -> Unit) {
    val app = DabirApp.get(LocalContext.current)
    val p by app.prefs.state.collectAsState()
    val tasks by app.repo.tasks.collectAsState(emptyList())
    val categories by app.repo.categories.collectAsState(emptyList())
    val r = remember(tasks, categories) { weeklyReport(tasks, categories, LocalDate.now()) }
    fun n(i: Int) = Dates.digits(i.toString(), p.persian)
    Screen(stringResource(R.string.weekly_report), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space3)) {
            Text(stringResource(R.string.report_done, n(r.doneCount)), style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.report_created, n(r.createdCount)) + " · " +
                stringResource(R.string.report_followups, n(r.followupsOpen)), style = MaterialTheme.typography.bodyMedium)
            val max = maxOf(1, r.perDay.maxOf { it.second })
            Row(Modifier.fillMaxWidth().height(160.dp), horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                for ((date, done) in r.perDay) {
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
            SectionTitle(stringResource(R.string.report_on_time))
            val today = LocalDate.now()
            listOf(R.string.report_period_day to today, R.string.report_period_week to today.minusDays(6),
                R.string.report_period_month to today.minusDays(29)).forEach { (label, from) ->
                CompletionRow(stringResource(label), remember(tasks, from) { completion(tasks, from, today, today) }, p.persian)
            }
            if (r.byCategory.isNotEmpty()) {
                SectionTitle(stringResource(R.string.report_by_category))
                val none = stringResource(R.string.no_category)
                r.byCategory.forEach { (name, count) -> Text("${name ?: none}: ${n(count)}") }
            }
            if (r.overdue.isNotEmpty()) {
                SectionTitle(stringResource(R.string.report_overdue))
                r.overdue.forEach { Text("• $it") }
            }
        }
    }
}

/** A period's tasks as one stacked bar, with the percentages written out (colour is never the only cue). */
@Composable
private fun CompletionRow(label: String, c: Completion, persian: Boolean) {
    fun pc(n: Int) = Dates.digits(c.percent(n).toString(), persian) + if (persian) "٪" else "%"
    val colors = MaterialTheme.colorScheme
    val parts = listOf(Triple(c.done, colors.primary, R.string.report_done_on_day), Triple(c.moved, colors.tertiary, R.string.report_moved),
        Triple(c.missed, colors.error, R.string.report_missed))
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.space1)) {
        Text(label + " · " + stringResource(R.string.report_tasks, Dates.digits(c.total.toString(), persian)), style = MaterialTheme.typography.titleSmall)
        if (c.total == 0) Text(stringResource(R.string.report_nothing_due), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        else {
            Row(Modifier.fillMaxWidth().height(12.dp).background(colors.surfaceVariant, RoundedCornerShape(6.dp))) {
                parts.filter { it.first > 0 }.forEach { (n, color, _) -> Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(color)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space3)) {
                parts.forEach { (n, color, name) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.space1)) {
                        Box(Modifier.size(10.dp).background(color, CircleShape))
                        Text(stringResource(name) + " " + pc(n), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** Evening review in the app: what is left today (and overdue), moved to tomorrow in one tap. Works offline. */
@Composable
fun EveningReviewDialog(app: DabirApp, onMoved: (io.github.amirabbasjadidi.dabir.data.Undo, Int) -> Unit, onDismiss: () -> Unit) {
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
