package de.mm20.launcher2.ui.settings.light

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.applications.AppRepository
import de.mm20.launcher2.icons.IconService
import de.mm20.launcher2.permissions.PermissionGroup
import de.mm20.launcher2.permissions.PermissionsManager
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.Banner
import de.mm20.launcher2.ui.component.ShapedLauncherIcon
import de.mm20.launcher2.ui.component.colorpicker.HctColorPicker
import de.mm20.launcher2.ui.component.colorpicker.rememberHctColorPickerState
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.MainSwitchPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SliderPreference
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import local.escale.light.Animation
import local.escale.light.ColourMode
import local.escale.light.FilterMode
import local.escale.light.LightConfig
import local.escale.light.LightOff
import local.escale.light.LightRepository
import local.escale.light.LightScreen
import local.escale.light.PULSE_PAUSES
import local.escale.light.PULSE_PERIODS
import local.escale.light.Palette
import local.escale.light.Style
import local.escale.light.visibleOnBlack
import org.koin.compose.koinInject
import java.text.NumberFormat

@Serializable
data object LightSettingsRoute : NavKey

@Serializable
data object LightAppsRoute : NavKey

private const val HELP = "https://git.disroot.org/souzaricardo/escale/src/branch/main/docs/user-guide/integrations/notification-light.md"

@RequiresApi(31)
@Composable
fun LightSettingsScreen() {
    val context = LocalContext.current
    val backStack = LocalBackStack.current
    val repository: LightRepository = koinInject()
    val config by repository.config.collectAsStateWithLifecycle()
    val hasCutout = remember { LightScreen(context).hasCutout }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) repository.test() }

    PreferenceScreen(title = stringResource(R.string.light_name), helpUrl = HELP) {
        item {
            MainSwitchPreference(stringResource(R.string.light_name), config.enabled, onValueChanged = { on -> repository.update { it.copy(enabled = on) } })
        }
        if (config.enabled) item { Missing() }
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.light_test),
                    summary = stringResource(R.string.light_test_summary),
                    icon = R.drawable.notifications_24px,
                    enabled = config.enabled,
                    onClick = { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) },
                )
            }
        }
        item { Look(config, repository, hasCutout) }
        item {
            PreferenceCategory(stringResource(R.string.light_when)) {
                ListPreference(
                    title = stringResource(R.string.light_apps),
                    items = FilterMode.entries.map { stringResource(it.label) to it },
                    value = config.filterMode,
                    onValueChanged = { mode -> repository.update { it.copy(filterMode = mode) } },
                )
                if (config.filterMode != FilterMode.ALL) Preference(
                    title = stringResource(R.string.light_apps_choose),
                    summary = config.apps.size.toString(),
                    onClick = { backStack.add(LightAppsRoute) },
                )
                ListPreference(
                    title = stringResource(R.string.light_off),
                    items = LightOff.entries.map { stringResource(if (it == LightOff.ON_DISMISS) R.string.light_off_dismiss else R.string.light_off_unlock) to it },
                    value = config.lightOff,
                    onValueChanged = { off -> repository.update { it.copy(lightOff = off) } },
                )
                SwitchPreference(
                    title = stringResource(R.string.light_dnd),
                    summary = stringResource(R.string.light_dnd_summary),
                    value = config.respectDnd,
                    onValueChanged = { on -> repository.update { it.copy(respectDnd = on) } },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.light_display)) {
                SwitchPreference(
                    title = stringResource(R.string.light_battery),
                    summary = stringResource(R.string.light_battery_summary),
                    value = config.batteryIcon,
                    onValueChanged = { on -> repository.update { it.copy(batteryIcon = on) } },
                )
                SwitchPreference(
                    title = stringResource(R.string.light_keep_aod),
                    summary = stringResource(R.string.light_keep_aod_summary),
                    value = config.keepSystemAod,
                    onValueChanged = { on -> repository.update { it.copy(keepSystemAod = on) } },
                )
            }
        }
        item {
            Text(
                stringResource(R.string.light_help),
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** What Android has to allow before the light can show. */
@Composable
private fun Missing() {
    val context = LocalContext.current
    val permissions: PermissionsManager = koinInject()
    val listener by remember { permissions.hasPermission(PermissionGroup.Notifications) }.collectAsState(true)
    val accessibility by remember { permissions.hasPermission(PermissionGroup.Accessibility) }.collectAsState(true)
    var display by remember { mutableStateOf(true) }
    var battery by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        display = alwaysOnDisplay(context)
        battery = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        onPauseOrDispose { }
    }
    if (listener && accessibility && display && battery) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!listener) Need(R.string.light_needs_listener) { permissions.requestPermission(context as AppCompatActivity, PermissionGroup.Notifications) }
        if (!accessibility) Need(R.string.light_needs_accessibility) { permissions.requestPermission(context as AppCompatActivity, PermissionGroup.Accessibility) }
        if (!display) Need(R.string.light_needs_aod) { context.open(Intent("android.settings.LOCK_SCREEN_SETTINGS"), Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
        if (!battery) Need(R.string.light_needs_battery, R.string.light_allow) {
            context.open(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri()),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            )
        }
    }
}

@Composable
private fun Need(@StringRes text: Int, @StringRes action: Int = R.string.light_open_settings, onClick: () -> Unit) {
    Banner(
        modifier = Modifier.fillMaxWidth(),
        icon = R.drawable.lock_24px,
        text = stringResource(text),
        primaryAction = { TextButton(onClick) { Text(stringResource(action)) } },
    )
}

/** True as well when Android does not tell. */
private fun alwaysOnDisplay(context: Context) = try {
    Settings.Secure.getInt(context.contentResolver, "doze_always_on", 1) != 0
} catch (_: SecurityException) {
    true
}

private fun Context.open(vararg intents: Intent) {
    for (intent in intents) try {
        return startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Try the next one
    }
}

@Composable
private fun Look(config: LightConfig, repository: LightRepository, hasCutout: Boolean) {
    val context = LocalContext.current
    var picking by remember { mutableStateOf(false) }
    PreferenceCategory(stringResource(R.string.light_look)) {
        ListPreference(
            title = stringResource(R.string.light_style),
            items = Style.entries.filter { hasCutout || it != Style.CUTOUT }.map { stringResource(it.label) to it },
            value = config.style,
            onValueChanged = { style -> repository.update { it.copy(style = style) } },
        )
        // Ripple and Radar only exist in motion, and a dot has no way to go
        if (config.style != Style.RIPPLE && config.style != Style.RADAR) ListPreference(
            title = stringResource(R.string.light_animation),
            items = Animation.entries.filter { config.style != Style.DOT || it != Animation.MOTION }.map {
                stringResource(
                    when (it) {
                        Animation.OFF -> R.string.light_animation_off
                        Animation.PULSE -> R.string.light_animation_pulse
                        Animation.MOTION -> R.string.light_animation_motion
                    }
                ) to it
            },
            value = if (config.style == Style.DOT && config.animation == Animation.MOTION) Animation.PULSE else config.animation,
            onValueChanged = { animation -> repository.update { it.copy(animation = animation) } },
        )
        if (config.animation == Animation.PULSE && config.style != Style.RIPPLE && config.style != Style.RADAR) {
            Steps(stringResource(R.string.light_pulse_length), PULSE_PERIODS, config.pulse.periodMs) { ms -> repository.update { it.copy(pulse = it.pulse.copy(periodMs = ms)) } }
            Steps(stringResource(R.string.light_pulse_pause), PULSE_PAUSES, config.pulse.pauseMs) { ms -> repository.update { it.copy(pulse = it.pulse.copy(pauseMs = ms)) } }
            if (config.pulse.pauseMs > 0) SliderPreference(
                title = stringResource(R.string.light_pulse_count),
                value = config.pulse.blinks, min = 1, max = 10,
                onValueChanged = { blinks -> repository.update { it.copy(pulse = it.pulse.copy(blinks = blinks)) } },
            )
        }
        Preference(
            title = stringResource(R.string.light_place),
            onClick = { context.startActivity(Intent(context, LightEditorActivity::class.java)) },
        )
        ListPreference(
            title = stringResource(R.string.light_colour),
            items = ColourMode.entries.map { stringResource(if (it == ColourMode.APP) R.string.light_colour_app else R.string.light_colour_fixed) to it },
            value = config.colourMode,
            onValueChanged = { mode -> repository.update { it.copy(colourMode = mode) } },
        )
        if (config.colourMode == ColourMode.FIXED) Preference(
            title = stringResource(R.string.light_colour_pick),
            controls = { Box(Modifier.size(32.dp).background(Color(config.fixedColour), CircleShape)) },
            onClick = { picking = true },
        )
    }
    if (picking) ColourDialog(config.fixedColour, onDismiss = { picking = false }) { colour ->
        repository.update { it.copy(fixedColour = colour) }
        picking = false
    }
}

@Composable
private fun Steps(title: String, steps: List<Long>, value: Long, onChange: (Long) -> Unit) {
    SliderPreference(
        title = title,
        value = steps.indexOfFirst { it >= value }.coerceAtLeast(0), min = 0, max = steps.lastIndex,
        onValueChanged = { onChange(steps[it]) },
        label = { Text(duration(steps[it.coerceIn(steps.indices)]), Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleSmall) },
    )
}

@Composable
private fun duration(ms: Long) =
    if (ms >= 60_000) stringResource(R.string.light_minutes, (ms / 60_000).toInt())
    else stringResource(R.string.light_seconds, NumberFormat.getInstance().format(ms / 1000.0))

@Composable
private fun ColourDialog(initial: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var colour by remember { mutableIntStateOf(initial) }
    var preset by remember { mutableIntStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.light_colour)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in Palette.ALL) Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Color(option))
                            .then(if (option == colour) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                            .clickable { colour = option; preset = option },
                    )
                }
                // The picker keeps its own state: start it again from a preset
                key(preset) { HctColorPicker(rememberHctColorPickerState(Color(preset)) { colour = it.toArgb() }, Modifier.fillMaxWidth()) }
                if (!visibleOnBlack(colour)) Text(stringResource(R.string.light_colour_dark), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton({ onPick(colour) }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
fun LightAppsScreen() {
    val repository: LightRepository = koinInject()
    val apps: AppRepository = koinInject()
    val icons: IconService = koinInject()
    val config by repository.config.collectAsStateWithLifecycle()
    val iconSize = with(LocalDensity.current) { 32.dp.roundToPx() }
    // One entry for an app that is in more than one profile: the choice is by package
    val all by remember { apps.findMany().map { list -> list.distinctBy { it.componentName.packageName }.sorted() }.flowOn(Dispatchers.Default) }.collectAsState(emptyList())

    PreferenceScreen(title = stringResource(config.filterMode.label), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(all.size, key = { all[it].key }) { index ->
            val app = all[index]
            val name = app.componentName.packageName
            val icon by remember(app.key) { icons.getIcon(app, iconSize) }.collectAsState(null)
            val toggle = { repository.update { it.copy(apps = if (name in it.apps) it.apps - name else it.apps + name) } }
            Preference(
                title = { Text(app.label) },
                icon = { ShapedLauncherIcon(size = 32.dp, icon = { icon }) },
                controls = { Checkbox(name in config.apps, { toggle() }) },
                onClick = toggle,
            )
        }
    }
}

private val FilterMode.label
    get() = when (this) {
        FilterMode.ALL -> R.string.light_apps_all
        FilterMode.ONLY -> R.string.light_apps_only
        FilterMode.EXCEPT -> R.string.light_apps_except
    }

private val Style.label
    get() = when (this) {
        Style.RING -> R.string.light_style_ring
        Style.RIPPLE -> R.string.light_style_ripple
        Style.RADAR -> R.string.light_style_radar
        Style.DOT -> R.string.light_style_dot
        Style.EDGES -> R.string.light_style_edges
        Style.CUTOUT -> R.string.light_style_cutout
    }
