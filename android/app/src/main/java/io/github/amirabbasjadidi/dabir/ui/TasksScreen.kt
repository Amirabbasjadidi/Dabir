package io.github.amirabbasjadidi.dabir.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.CalendarKind
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.data.CategoryEntity
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.ui.theme.DabirColors
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import java.time.LocalDate
import java.time.LocalTime

enum class View(val label: Int) { TODAY(R.string.today), TOMORROW(R.string.tomorrow), OVERDUE(R.string.overdue), UPCOMING(R.string.upcoming),
    SOMEDAY(R.string.someday), FOLLOWUPS(R.string.followups), IDEAS(R.string.ideas), DONE(R.string.done_list) }

/** The views, computed on the device from the local copy (works offline). */
fun filter(tasks: List<TaskEntity>, view: View, today: LocalDate = LocalDate.now()): List<TaskEntity> {
    val t = today.toString()
    val tm = today.plusDays(1).toString()
    val open = tasks.filter { it.doneAt == null && it.deletedAt == null }
    val dated = open.filter { it.kind != "idea" }
    return when (view) {
        View.TODAY -> dated.filter { it.dueDate == t }
        View.TOMORROW -> dated.filter { it.dueDate == tm }
        View.OVERDUE -> dated.filter { it.dueDate != null && it.dueDate < t }
        View.UPCOMING -> dated.filter { it.dueDate != null && it.dueDate > t }
        View.SOMEDAY -> dated.filter { it.dueDate == null && it.kind == "task" }
        View.FOLLOWUPS -> open.filter { it.kind == "followup" }
        View.IDEAS -> open.filter { it.kind == "idea" }
        View.DONE -> tasks.filter { it.doneAt != null && it.deletedAt == null }.sortedByDescending { it.doneAt }.take(100)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TaskList(
    tasks: List<TaskEntity>, categories: List<CategoryEntity>, view: View, onView: (View) -> Unit, persian: Boolean, cal: CalendarKind,
    onToggle: (TaskEntity) -> Unit, onOpen: (TaskEntity) -> Unit, onDelete: (TaskEntity) -> Unit, modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    /** Multi-select: a long press starts it; then a tap adds or removes a task. */
    selected: Set<String> = emptySet(), onSelect: (TaskEntity) -> Unit = {},
) {
    val today = LocalDate.now()
    val visible = View.entries.filter { it == View.TODAY || it == View.TOMORROW || filter(tasks, it, today).isNotEmpty() || it == view }
    Column(modifier) {
        PrimaryScrollableTabRow(selectedTabIndex = visible.indexOf(view).coerceAtLeast(0), edgePadding = Dimens.space2, containerColor = MaterialTheme.colorScheme.background) {
            visible.forEach { v ->
                val n = if (v == View.DONE) 0 else filter(tasks, v, today).size
                Tab(selected = v == view, onClick = { onView(v) }, modifier = Modifier.heightIn(min = Dimens.tap),
                    text = { Text(stringResource(v.label) + if (n > 0) " " + Dates.digits(n.toString(), persian) else "") })
            }
        }
        val items = filter(tasks, view, today)
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(Dimens.space6), contentAlignment = Alignment.TopCenter) {
                Text(stringResource(if (view == View.TODAY) R.string.empty_today else R.string.empty_list),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
                items(items, key = { it.id }) { task ->
                    val swipe = rememberSwipeToDismissBoxState()
                    LaunchedEffect(swipe.currentValue) {
                        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) { onDelete(task); swipe.snapTo(SwipeToDismissBoxValue.Settled) }
                    }
                    SwipeToDismissBox(swipe, gesturesEnabled = selected.isEmpty(), backgroundContent = {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = Dimens.space5), contentAlignment = Alignment.CenterEnd) {
                            Ic(R.drawable.ic_trash_2, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }, modifier = Modifier.animateItem()) {
                        TaskRow(task, categories, view, persian, cal, today, { onToggle(task) },
                            { if (selected.isEmpty()) onOpen(task) else onSelect(task) }, task.id in selected, selected.isNotEmpty()) { onSelect(task) }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun TaskRow(task: TaskEntity, categories: List<CategoryEntity>, view: View, persian: Boolean, cal: CalendarKind, today: LocalDate,
                    onToggle: () -> Unit, onOpen: () -> Unit, isSelected: Boolean, selecting: Boolean, onLongPress: () -> Unit) {
    val done = task.doneAt != null
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Row(
        Modifier.fillMaxWidth().background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background)
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress, onLongClickLabel = stringResource(R.string.select))
            .heightIn(min = 64.dp).padding(horizontal = Dimens.space2, vertical = Dimens.space1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val label = stringResource(if (done) R.string.mark_undone else R.string.mark_done, task.title)
        if (selecting) Box(Modifier.size(Dimens.tap), contentAlignment = Alignment.Center) {
            Ic(if (isSelected) R.drawable.ic_square_check_big else R.drawable.ic_square,
                stringResource(if (isSelected) R.string.selected else R.string.not_selected), tint = MaterialTheme.colorScheme.primary)
        } else Checkbox(checked = done, onCheckedChange = { onToggle() }, modifier = Modifier.size(Dimens.tap).semantics { contentDescription = label })
        Column(Modifier.weight(1f).padding(horizontal = Dimens.space2)) {
            Text(
                (if (task.person.isNotBlank()) task.person + ": " else "") + task.title,
                style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (done) TextDecoration.LineThrough else null,
                color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            val meta = buildList {
                if (task.dueDate != null && view !in listOf(View.TODAY, View.TOMORROW)) add(Dates.date(LocalDate.parse(task.dueDate), persian, cal, today))
                task.dueTime?.let { add(Dates.time(LocalTime.parse(it), persian)) }
                categories.firstOrNull { it.id == task.categoryId }?.let { add(it.name) }
            }
            if (meta.isNotEmpty() || task.recurrence != null || task.remindAt != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.space1)) {
                    if (task.remindAt != null && !done) Ic(if (task.persistent) R.drawable.ic_bell_ring else R.drawable.ic_bell, null, size = 14, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (task.recurrence != null) Ic(R.drawable.ic_repeat, null, size = 14, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (task.important && !done) {
            Box(Modifier.size(10.dp).background(if (dark) DabirColors.AccentDark else DabirColors.Accent, CircleShape)
                .semantics { contentDescription = "!" })
        }
    }
}

