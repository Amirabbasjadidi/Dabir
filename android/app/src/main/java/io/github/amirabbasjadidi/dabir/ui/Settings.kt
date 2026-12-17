package io.github.amirabbasjadidi.dabir.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import io.github.amirabbasjadidi.dabir.ui.theme.ThemeMode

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
    LifecycleResumeEffect(Unit) { notifications = notifOk(); exact = app.reminders.canExact(); onPauseOrDispose {} }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifications = it }
    if (!notifications) Notice(stringResource(R.string.notifications_off)) {
        Button(onClick = { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text(stringResource(R.string.allow)) }
    }
    if (!exact && Build.VERSION.SDK_INT >= 31) Notice(stringResource(R.string.exact_alarms_off)) {
        Button(onClick = { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))) }) {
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
fun SettingsScreen(onBack: () -> Unit, onBatteryGuide: () -> Unit, serverSection: @Composable () -> Unit) {
    val app = DabirApp.get(LocalContext.current)
    val p by app.prefs.state.collectAsStateWithLifecycleCompat()
    Screen(stringResource(R.string.settings), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space2)) {
            ReminderHealth(onBatteryGuide)
            SectionTitle(stringResource(R.string.language))
            Chips(listOf("fa" to "فارسی", "en" to "English"), p.lang) { app.prefs.setLang(it); app.pushProfile() }
            SectionTitle(stringResource(R.string.theme))
            Chips(listOf(ThemeMode.SYSTEM.name to stringResource(R.string.theme_system), ThemeMode.LIGHT.name to stringResource(R.string.theme_light),
                ThemeMode.DARK.name to stringResource(R.string.theme_dark)), p.theme.name) { app.prefs.setTheme(ThemeMode.valueOf(it)); app.pushProfile() }
            SectionTitle(stringResource(R.string.calendar))
            Chips(listOf(CalendarKind.JALALI.name to stringResource(R.string.jalali), CalendarKind.GREGORIAN.name to stringResource(R.string.gregorian)),
                p.calendar.name) { app.prefs.setCalendar(CalendarKind.valueOf(it)); app.pushProfile() }
            serverSection()
            SectionTitle(stringResource(R.string.notifications))
            OutlinedButton(onClick = onBatteryGuide) { Text(stringResource(R.string.battery_guide)) }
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
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space3)) {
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
