package io.github.amirabbasjadidi.dabir.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.media.RingtoneManager
import android.provider.Settings
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.CalendarKind
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import io.github.amirabbasjadidi.dabir.ui.theme.ThemeMode
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import io.github.amirabbasjadidi.dabir.BuildConfig
import androidx.compose.ui.Alignment

@Composable
fun Chips(options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
        options.forEach { (k, label) -> FilterChip(selected = k == value, onClick = { onPick(k) }, label = { Text(label) }) }
    }
}

/** Notification permission, exact alarms and battery hints, re-checked when returning from system settings. */
@Composable
fun ReminderHealth(onBatteryGuide: () -> Unit) {
    val context = LocalContext.current
    val app = DabirApp.get(context)
    fun notifOk() = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    var notifications by remember { mutableStateOf(notifOk()) }
    var exact by remember { mutableStateOf(app.reminders.canExact()) }
    var fullScreen by remember { mutableStateOf(app.reminders.canFullScreen()) }
    LifecycleResumeEffect(Unit) { notifications = notifOk(); exact = app.reminders.canExact(); fullScreen = app.reminders.canFullScreen(); onPauseOrDispose {} }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifications = it }
    if (!notifications) Notice(stringResource(R.string.notifications_off)) {
        Button(onClick = { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text(stringResource(R.string.allow)) }
    }
    if (!exact && Build.VERSION.SDK_INT >= 31) Notice(stringResource(R.string.exact_alarms_off)) {
        Button(onClick = { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))) }) {
            Text(stringResource(R.string.allow))
        }
    }
    if (!fullScreen && Build.VERSION.SDK_INT >= 34) Notice(stringResource(R.string.full_screen_off)) {
        Button(onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))) }) {
            Text(stringResource(R.string.allow))
        }
    }
    if (!app.prefs.batteryGuideSeen && !ignoringBattery(context)) Notice(stringResource(R.string.battery_guide_intro)) {
        TextButton(onClick = onBatteryGuide) { Text(stringResource(R.string.battery_guide)) }
    }
}

fun ignoringBattery(context: android.content.Context) =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

@Composable
fun SettingsScreen(onBack: () -> Unit, onBatteryGuide: () -> Unit, onAi: () -> Unit, onDebugLog: () -> Unit) {
    val app = DabirApp.get(LocalContext.current)
    val p by app.prefs.state.collectAsState()
    Screen(stringResource(R.string.settings), onBack) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space2)) {
            ReminderHealth(onBatteryGuide)
            SectionTitle(stringResource(R.string.language))
            Chips(listOf("fa" to "فارسی", "en" to "English"), p.lang) { app.prefs.setLang(it) }
            SectionTitle(stringResource(R.string.theme))
            Chips(listOf(ThemeMode.SYSTEM.name to stringResource(R.string.theme_system), ThemeMode.LIGHT.name to stringResource(R.string.theme_light),
                ThemeMode.DARK.name to stringResource(R.string.theme_dark)), p.theme.name) { app.prefs.setTheme(ThemeMode.valueOf(it)) }
            SectionTitle(stringResource(R.string.calendar))
            Chips(listOf(CalendarKind.JALALI.name to stringResource(R.string.jalali), CalendarKind.GREGORIAN.name to stringResource(R.string.gregorian)),
                p.calendar.name) { app.prefs.setCalendar(CalendarKind.valueOf(it)) }
            SectionTitle(stringResource(R.string.week_start))
            Chips(listOf(java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY, java.time.DayOfWeek.MONDAY).map {
                it.name to Dates.weekday(java.time.LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(it)), p.persian)
            }, p.weekStart.name) { app.prefs.setWeekStart(java.time.DayOfWeek.valueOf(it)) }
            CategorySettings()
            BriefSettings()
            AssistantSection(onAi)
            SectionTitle(stringResource(R.string.notifications))
            AlarmSettings()
            SwitchRow(stringResource(R.string.update_notices), p.updateNotices, { app.prefs.setUpdateNotices(it) }, R.drawable.ic_bell)
            CheckUpdates()
            BackupSettings()
            OutlinedButton(onClick = onBatteryGuide) { Text(stringResource(R.string.battery_guide)) }
            DebugSettings(onDebugLog)
            AboutSection()
        }
    }
}

@SuppressLint("BatteryLife")
@Composable
fun BatteryGuide(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = DabirApp.get(context)
    val maker = Build.MANUFACTURER.lowercase()
    val mine = when {
        maker in setOf("xiaomi", "redmi", "poco") -> R.string.battery_xiaomi
        maker == "samsung" -> R.string.battery_samsung
        maker in setOf("huawei", "honor") -> R.string.battery_huawei
        else -> R.string.battery_other
    }
    Screen(stringResource(R.string.battery_guide), { app.prefs.batteryGuideSeen = true; onBack() }) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space3)) {
            Text(stringResource(R.string.battery_guide_intro), style = MaterialTheme.typography.bodyLarge)
            Notice(stringResource(mine))
            if (!ignoringBattery(context)) Button(onClick = {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
                }
            }) { Text(stringResource(R.string.battery_ignore)) }
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }) { Text(stringResource(R.string.battery_open_settings)) }
            listOf(R.string.battery_xiaomi, R.string.battery_samsung, R.string.battery_huawei, R.string.battery_other).filter { it != mine }.forEach {
                Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Morning brief and evening review: on/off and times (local alarms). */
@Composable
fun BriefSettings() {
    val app = DabirApp.get(LocalContext.current)
    val p by app.prefs.state.collectAsState()
    var picking by remember { mutableStateOf<String?>(null) }
    fun set(enabled: Boolean = p.briefs, morning: String = p.morning, evening: String = p.evening) {
        app.prefs.setBriefs(enabled, morning, evening)
        app.briefs.schedule()
    }
    SectionTitle(stringResource(R.string.briefs))
    SwitchRow(stringResource(R.string.briefs), p.briefs, { set(enabled = it) }, R.drawable.ic_sunrise)
    if (p.briefs) Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
        OutlinedButton(onClick = { picking = "morning" }) {
            Text(stringResource(R.string.morning_brief) + " · " + Dates.time(java.time.LocalTime.parse(p.morning), p.persian))
        }
        OutlinedButton(onClick = { picking = "evening" }) {
            Text(stringResource(R.string.evening_review) + " · " + Dates.time(java.time.LocalTime.parse(p.evening), p.persian))
        }
    }
    picking?.let { which ->
        TimePickerDialog(java.time.LocalTime.parse(if (which == "morning") p.morning else p.evening), { t ->
            if (t != null) {
                val hhmm = "%02d:%02d".format(t.hour, t.minute)
                if (which == "morning") set(morning = hhmm) else set(evening = hhmm)
            }
            picking = null
        }, { picking = null })
    }
}

/** The alarm sound (the phone's ringtone picker) and a test ring. */
@Composable
private fun AlarmSettings() {
    val context = LocalContext.current
    val app = DabirApp.get(context)
    val sound = io.github.amirabbasjadidi.dabir.reminders.alarmSound(context)
    val name = remember(sound) { runCatching { RingtoneManager.getRingtone(context, sound)?.getTitle(context) }.getOrNull() ?: "" }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        @Suppress("DEPRECATION")
        r.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)?.let { app.prefs.setAlarmSound(it.toString()) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
        OutlinedButton(onClick = {
            pick.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, sound)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, context.getString(R.string.alarm_sound)))
        }) { Text(stringResource(R.string.alarm_sound) + if (name.isNotEmpty()) ": $name" else "") }
        TextButton(onClick = {
            app.reminders.ring(io.github.amirabbasjadidi.dabir.data.TaskEntity("alarm-test", title = context.getString(R.string.alarm_test_title),
                createdAt = "", updatedAt = ""))
        }) { Text(stringResource(R.string.alarm_test)) }
    }
}

/** Asks GitHub now and says what it found (a newer version also gets its notification). */
@Composable
private fun CheckUpdates() {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val persian = DabirApp.get(context).prefs.state.value.persian
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.space2), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        OutlinedButton(onClick = {
            busy = true
            scope.launch {
                val tag = io.github.amirabbasjadidi.dabir.update.Updates.check(context, force = true)
                result = when (tag) {
                    null -> context.getString(R.string.update_failed)
                    "" -> context.getString(R.string.up_to_date)
                    else -> context.getString(R.string.update_found, Dates.digits(tag.removePrefix("v"), persian))
                }
                busy = false
            }
        }, enabled = !busy) { Text(stringResource(R.string.check_updates)) }
    }
    result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** Save everything to a file, or replace everything here with a file from another phone. */
@Composable
private fun BackupSettings() {
    val context = LocalContext.current
    val app = DabirApp.get(context)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Uri?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            message = runCatching {
                val text = app.backup()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }
            }.fold({ context.getString(R.string.backup_saved) }, { context.getString(R.string.backup_failed) })
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pending = uri }
    SectionTitle(stringResource(R.string.backup))
    Text(stringResource(R.string.backup_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.space2)) {
        OutlinedButton(onClick = { save.launch("dabir-backup-${java.time.LocalDate.now()}.json") }) {
            Ic(R.drawable.ic_download, null, size = 18); Text(stringResource(R.string.backup_save), Modifier.padding(start = Dimens.space2))
        }
        OutlinedButton(onClick = { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
            Ic(R.drawable.ic_upload, null, size = 18); Text(stringResource(R.string.backup_restore), Modifier.padding(start = Dimens.space2))
        }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    pending?.let { uri ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.backup_restore)) }, text = { Text(stringResource(R.string.restore_warning)) },
            confirmButton = { TextButton(onClick = {
                pending = null
                scope.launch {
                    message = try {
                        val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                        }
                        app.restore(text)
                        context.getString(R.string.restore_done)
                    } catch (e: IllegalArgumentException) {
                        context.getString(R.string.restore_bad_file)
                    } catch (e: Exception) {
                        context.getString(R.string.backup_failed)
                    }
                }
            }) { Text(stringResource(R.string.backup_restore), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** About and support, at the bottom of Settings: the project on GitHub (a star helps), the support site, the version. */
@Composable
private fun AboutSection() {
    val context = LocalContext.current
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    SectionTitle(stringResource(R.string.about))
    Surface(shape = RoundedCornerShape(16.dpx), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space3)) {
            Row(Modifier.fillMaxWidth().heightIn(min = Dimens.tap).clip(RoundedCornerShape(12.dpx))
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.about_github)) { open(REPO_URL) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.space3)) {
                Ic(R.drawable.ic_github, null, size = 32, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.about_github), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("github.com/Amirabbasjadidi/Dabir", style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                        color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(stringResource(R.string.about_star), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(stringResource(R.string.about_support_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { open(SUPPORT_URL) }) {
                Ic(R.drawable.ic_life_buoy, null, size = 18); Text(stringResource(R.string.about_support), Modifier.padding(start = Dimens.space2))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            TinyAvaCredit()
            Text(stringResource(R.string.about_version, "v" + BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private const val REPO_URL = "https://github.com/Amirabbasjadidi/Dabir"
private const val SUPPORT_URL = "https://amirabbasjadidi.ir"
