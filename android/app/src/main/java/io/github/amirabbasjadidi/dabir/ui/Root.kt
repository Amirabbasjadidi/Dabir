package io.github.amirabbasjadidi.dabir.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.data.Repository
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.ui.theme.DabirTheme
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun <T> StateFlow<T>.collectAsStateWithLifecycleCompat(): State<T> = collectAsState()

enum class Route { HOME, SETTINGS, BATTERY, AI, REPORT, THINK }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    if (onBack != null) BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { if (onBack != null) IconAction(R.drawable.ic_arrow_left, stringResource(R.string.back), onBack) },
            actions = { actions() },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            windowInsets = WindowInsets(0), // the Scaffold already pads for the status bar
        )
        content()
    }
}

@Composable
fun DabirRoot(app: DabirApp, openTaskId: String?, openBrief: String? = null) {
    val prefs by app.prefs.state.collectAsState()
    DabirTheme(prefs.theme, prefs.persian) {
        var route by rememberSaveable { mutableStateOf(Route.HOME) }
        val snackbar = remember { SnackbarHostState() }
        Scaffold(snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = if (route == Route.HOME) 72.dpx else 0.dpx)) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
            Box(Modifier.padding(pad).consumeWindowInsets(pad)) {
                when (route) {
                    Route.HOME -> Home(app, snackbar, openTaskId, openBrief, onSettings = { route = Route.SETTINGS }, onBattery = { route = Route.BATTERY },
                        onReport = { route = Route.REPORT }, onThink = { route = Route.THINK })
                    Route.SETTINGS -> SettingsScreen({ route = Route.HOME }, { route = Route.BATTERY }, { route = Route.AI })
                    Route.BATTERY -> BatteryGuide { route = Route.SETTINGS }
                    Route.REPORT -> ReportScreen { route = Route.HOME }
                    Route.THINK -> ThinkScreen { route = Route.HOME }
                    Route.AI -> AiSettingsScreen { route = Route.SETTINGS }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(app: DabirApp, snackbar: SnackbarHostState, openTaskId: String?, openBrief: String?, onSettings: () -> Unit, onBattery: () -> Unit,
         onReport: () -> Unit, onThink: () -> Unit) {
    val prefs by app.prefs.state.collectAsState()
    val tasks by app.repo.tasks.collectAsState(emptyList())
    val categories by app.repo.categories.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var view by rememberSaveable { mutableStateOf(View.TODAY) }
    var editing by remember { mutableStateOf<TaskEntity?>(null) }
    var adding by rememberSaveable { mutableStateOf(openBrief == "add") } // the widget's +
    var reviewing by rememberSaveable { mutableStateOf(openBrief == "evening") }
    LaunchedEffect(openTaskId) { if (openTaskId != null) editing = app.repo.get(openTaskId) }

    fun offerUndo(message: String, undo: io.github.amirabbasjadidi.dabir.data.Undo?) = scope.launch {
        if (undo == null) return@launch
        if (snackbar.showSnackbar(message, context.getString(R.string.undo), duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
            app.repo.undo(undo)
        }
    }

    Screen(stringResource(R.string.app_name), null, actions = {
        val aiReady by app.secrets.keySet.collectAsState()
        if (aiReady) IconAction(R.drawable.ic_message_circle, stringResource(R.string.think_with_me), onThink)
        IconAction(R.drawable.ic_sunset, stringResource(R.string.evening_review), { reviewing = true })
        IconAction(R.drawable.ic_chart_column, stringResource(R.string.weekly_report), onReport)
        IconAction(R.drawable.ic_settings, stringResource(R.string.settings), onSettings)
    }) {
        Column(Modifier.fillMaxSize()) {
          Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.padding(horizontal = 16.dpx)) { ReminderHealth(onBattery) }
                TaskList(
                    tasks, categories, view, { view = it }, prefs.persian, prefs.calendar,
                    onToggle = { t ->
                        scope.launch {
                            if (t.doneAt == null) offerUndo(context.getString(R.string.task_done, t.title), app.repo.complete(t.id))
                            else app.repo.uncomplete(t.id)
                           
                        }
                    },
                    onOpen = { editing = it },
                    onDelete = { t -> scope.launch { offerUndo(context.getString(R.string.task_deleted, t.title), app.repo.delete(t.id)) } },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 96.dpx),
                )
            }
            FloatingActionButton(
                onClick = { adding = true },
                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(end = 16.dpx, bottom = 16.dpx),
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Ic(R.drawable.ic_plus, stringResource(R.string.add_task), tint = MaterialTheme.colorScheme.onPrimary) }
          }
          CommandBar(app, snackbar)
        }
    }
    if (reviewing) EveningReviewDialog(app, onMoved = { undo, n ->
       
        offerUndo(context.getString(R.string.moved_tomorrow, io.github.amirabbasjadidi.dabir.core.Dates.digits(n.toString(), prefs.persian)), undo)
    }, onDismiss = { reviewing = false })
    val today = LocalDate.now()
    if (adding || editing != null) {
        val task = editing
        TaskEditor(
            task, initialDate = when (view) { View.TODAY -> today; View.TOMORROW -> today.plusDays(1); else -> null },
            initialKind = when (view) { View.IDEAS -> "idea"; View.FOLLOWUPS -> "followup"; else -> "task" },
            categories, prefs.persian, prefs.calendar,
            onSave = { d ->
                scope.launch { if (task == null) app.repo.add(d) else app.repo.edit(task.id, d) }
                adding = false; editing = null
            },
            onDelete = task?.let { t -> { scope.launch { offerUndo(context.getString(R.string.task_deleted, t.title), app.repo.delete(t.id)) }; editing = null } },
            onDismiss = { adding = false; editing = null },
        )
    }
}

val Int.dpx get() = androidx.compose.ui.unit.Dp(this.toFloat())
