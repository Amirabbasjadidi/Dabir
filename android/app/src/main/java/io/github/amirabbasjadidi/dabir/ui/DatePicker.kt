package io.github.amirabbasjadidi.dabir.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.CalendarKind
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.core.Jalali
import java.time.LocalDate
import java.time.LocalTime

/** Month grid in the user's calendar, weeks starting on the day chosen in Settings. Material's picker is Gregorian only. */
@Composable
fun DatePickerDialog(initial: LocalDate?, persian: Boolean, cal: CalendarKind, onPick: (LocalDate?) -> Unit, onDismiss: () -> Unit) {
    val today = LocalDate.now()
    var month by remember { mutableStateOf(initial ?: today) }
    var picked by remember { mutableStateOf(initial ?: today) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(picked) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.no_date)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
        title = { Text(Dates.date(picked, persian, cal, today) + " · " + Dates.weekday(picked, persian)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconAction(R.drawable.ic_chevron_left, stringResource(R.string.prev_month), { month = Dates.shiftMonth(month, -1, cal) })
                    Text(Dates.monthTitle(month, persian, cal), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    IconAction(R.drawable.ic_chevron_right, stringResource(R.string.next_month), { month = Dates.shiftMonth(month, 1, cal) })
                }
                val days = Dates.monthDays(month, cal)
                val start = DabirApp.get(LocalContext.current).prefs.state.collectAsState().value.weekStart
                val lead = (days.first().dayOfWeek.value - start.value + 7) % 7
                val headers = (0 until 7).map { start.plus(it.toLong()) }
                Row(Modifier.fillMaxWidth()) {
                    headers.forEach { d ->
                        Text(Dates.weekday(LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(d)), persian).take(if (persian) 1 else 2),
                            Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val cells: List<LocalDate?> = List(lead) { null } + days
                cells.chunked(7).forEach { week ->
                    Row(Modifier.fillMaxWidth()) {
                        week.forEach { d -> DayCell(d, d == picked, d == today, persian, cal, Modifier.weight(1f)) { picked = it } }
                        repeat(7 - week.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        },
    )
}

@Composable
private fun DayCell(d: LocalDate?, selected: Boolean, today: Boolean, persian: Boolean, cal: CalendarKind, modifier: Modifier, onClick: (LocalDate) -> Unit) {
    if (d == null) { Box(modifier); return }
    val day = if (cal == CalendarKind.JALALI) Jalali.fromGregorian(d).day else d.dayOfMonth
    val label = Dates.date(d, persian, cal)
    Box(
        modifier.aspectRatio(1f).padding(2.dp)
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                  else if (today) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
            .clickable { onClick(d) }
            .semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Text(Dates.digits(day.toString(), persian), color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun TimePickerDialog(initial: LocalTime?, onPick: (LocalTime?) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initial?.hour ?: 9, initial?.minute ?: 0, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.no_time)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
        title = { Text(stringResource(R.string.pick_time)) },
        text = { TimeInput(state) }, // typed hour and minute: quicker than the dial and easy to read in RTL
    )
}
