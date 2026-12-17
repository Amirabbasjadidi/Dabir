package io.github.amirabbasjadidi.dabir.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.CalendarKind
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.core.Recurrence
import io.github.amirabbasjadidi.dabir.data.CategoryEntity
import io.github.amirabbasjadidi.dabir.data.TaskDraft
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.data.json
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import java.time.LocalDate
import java.time.LocalTime

/** Add or edit a task by hand. [initialDate] presets the date for the current view (today/tomorrow). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditor(
    task: TaskEntity?, initialDate: LocalDate?, initialKind: String, categories: List<CategoryEntity>, persian: Boolean, cal: CalendarKind,
    onSave: (TaskDraft) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by rememberSaveable { mutableStateOf(task?.title ?: "") }
    var kind by rememberSaveable { mutableStateOf(task?.kind ?: initialKind) }
    var person by rememberSaveable { mutableStateOf(task?.person ?: "") }
    var notes by rememberSaveable { mutableStateOf(task?.notes ?: "") }
    var date by rememberSaveable { mutableStateOf(task?.dueDate ?: initialDate?.toString()) }
    var time by rememberSaveable { mutableStateOf(task?.dueTime) }
    var remind by rememberSaveable { mutableStateOf(task?.remindAt != null || task == null) }
    var important by rememberSaveable { mutableStateOf(task?.important ?: false) }
    var persistent by rememberSaveable { mutableStateOf(task?.persistent ?: false) }
    var category by rememberSaveable { mutableStateOf(task?.categoryId) }
    var repeat by rememberSaveable { mutableStateOf(task?.recurrence?.let { json.decodeFromString(Recurrence.serializer(), it).freq } ?: "") }
    var error by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Dimens.space4).imePadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Dimens.space3),
        ) {
            Text(stringResource(if (task == null) R.string.add_task else R.string.edit_task), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                listOf("task" to R.string.kind_task, "followup" to R.string.kind_followup, "idea" to R.string.kind_idea).forEach { (k, label) ->
                    FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(stringResource(label)) })
                }
            }
            OutlinedTextField(
                title, { title = it; error = false }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.title)) },
                isError = error, supportingText = if (error) { { Text(stringResource(R.string.title_required)) } } else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), singleLine = false, maxLines = 3,
            )
            if (kind == "followup") OutlinedTextField(person, { person = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.person)) }, singleLine = true)
            if (kind != "idea") {
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                    AssistChip(onClick = { pickDate = true }, label = { Text(date?.let { Dates.date(LocalDate.parse(it), persian, cal) + " · " + Dates.weekday(LocalDate.parse(it), persian) } ?: stringResource(R.string.no_date)) },
                        leadingIcon = { Ic(R.drawable.ic_calendar, null, size = 18) })
                    AssistChip(onClick = { pickTime = true }, label = { Text(time?.let { Dates.time(LocalTime.parse(it), persian) } ?: stringResource(R.string.no_time)) },
                        leadingIcon = { Ic(R.drawable.ic_clock, null, size = 18) })
                }
                if (date != null && time != null) SwitchRow(stringResource(R.string.remind_me), remind, { remind = it }, R.drawable.ic_bell)
                if (remind && date != null && time != null) SwitchRow(stringResource(R.string.persistent), persistent, { persistent = it }, R.drawable.ic_bell_ring)
                SwitchRow(stringResource(R.string.important), important, { important = it }, R.drawable.ic_star)
                Choice(stringResource(R.string.repeat), R.drawable.ic_repeat,
                    listOf("" to stringResource(R.string.repeat_none), "daily" to stringResource(R.string.repeat_daily), "weekly" to stringResource(R.string.repeat_weekly),
                        "monthly" to stringResource(R.string.repeat_monthly), "yearly" to stringResource(R.string.repeat_yearly)),
                    repeat) { repeat = it }
            }
            if (categories.isNotEmpty()) {
                Choice(stringResource(R.string.category), R.drawable.ic_tag,
                    listOf(null to stringResource(R.string.no_category)) + categories.map { it.id to it.name }, category) { category = it }
            }
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.notes)) }, minLines = 2)
            Row(Modifier.fillMaxWidth().padding(bottom = Dimens.space4), horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
                if (onDelete != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                Row(Modifier.weight(1f)) {}
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                Button(onClick = {
                    if (title.isBlank()) { error = true; return@Button }
                    val d = if (kind == "idea") null else date
                    onSave(TaskDraft(
                        title = title, kind = kind, notes = notes, person = if (kind == "followup") person else "", categoryId = category,
                        dueDate = d, dueTime = if (d == null) null else time, remind = remind, important = important,
                        persistent = persistent && remind && time != null,
                        recurrence = repeat.takeIf { it.isNotEmpty() && d != null }?.let {
                            Recurrence(it, byweekday = if (it == "weekly") listOf(LocalDate.parse(d).dayOfWeek.value - 1) else null)
                        },
                    ))
                }) { Text(stringResource(R.string.save)) }
            }
        }
    }
    if (pickDate) DatePickerDialog(date?.let(LocalDate::parse), persian, cal, { date = it?.toString(); if (it == null) time = null; pickDate = false }, { pickDate = false })
    if (pickTime) TimePickerDialog(time?.let(LocalTime::parse), {
        time = it?.toString()
        if (it != null && date == null) date = LocalDate.now().toString()
        pickTime = false
    }, { pickTime = false })
}

@Composable
private fun <T> Choice(label: String, icon: Int, options: List<Pair<T, String>>, value: T, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row {
        AssistChip(onClick = { open = true }, label = { Text("$label: ${options.firstOrNull { it.first == value }?.second ?: options.first().second}") },
            leadingIcon = { Ic(icon, null, size = 18) })
        DropdownMenu(open, { open = false }) {
            options.forEach { (v, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { onPick(v); open = false }) }
        }
    }
}
