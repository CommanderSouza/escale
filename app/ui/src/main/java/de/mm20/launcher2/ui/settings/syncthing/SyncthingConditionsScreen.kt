// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation3.runtime.NavKey
import com.nutomic.syncthingandroid.service.Constants
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.MissingPermissionBanner
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SliderPreference
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import local.escale.syncthing.Syncthing
import org.koin.compose.koinInject

/** When Syncthing runs. */
@Serializable
data object SyncthingRunConditionsRoute : NavKey

/** The conditions of one folder or device, whose preferences start with [key]. */
@Serializable
data class SyncthingConditionsRoute(val key: String, val name: String) : NavKey

// ---------------------------------------------------------------- for all of Syncthing

internal data class RunConditions(
    val wifi: Boolean = true,
    val meteredWifi: Boolean = false,
    val chosenWifi: Boolean = false,
    val networks: Set<String> = emptySet(),
    val knownNetworks: Set<String> = emptySet(),
    val mobile: Boolean = false,
    val roaming: Boolean = false,
    val power: String = Constants.PowerSource.CHARGER_BATTERY,
    val minimumBattery: Int = 0,
    val batterySaver: Boolean = true,
    val masterSync: Boolean = false,
    val flightMode: Boolean = false,
    val schedule: Boolean = false,
    val duration: String = "5",
    val pause: String = "60",
) {
    fun save(preferences: SharedPreferences) = preferences.edit()
        .putBoolean(Constants.PREF_RUN_ON_WIFI, wifi)
        .putBoolean(Constants.PREF_RUN_ON_METERED_WIFI, meteredWifi)
        .putBoolean(Constants.PREF_USE_WIFI_SSID_WHITELIST, chosenWifi)
        .putStringSet(Constants.PREF_WIFI_SSID_WHITELIST, networks)
        .putStringSet(Constants.PREF_KNOWN_WIFI_SSIDS, knownNetworks)
        .putBoolean(Constants.PREF_RUN_ON_MOBILE_DATA, mobile)
        .putBoolean(Constants.PREF_RUN_ON_ROAMING, roaming)
        .putString(Constants.PREF_POWER_SOURCE, power)
        .putInt(Constants.PREF_MINIMUM_BATTERY_LEVEL, minimumBattery)
        .putBoolean(Constants.PREF_RESPECT_BATTERY_SAVING, batterySaver)
        .putBoolean(Constants.PREF_RESPECT_MASTER_SYNC, masterSync)
        .putBoolean(Constants.PREF_RUN_IN_FLIGHT_MODE, flightMode)
        .putBoolean(Constants.PREF_RUN_ON_TIME_SCHEDULE, schedule)
        .putString(Constants.PREF_SYNC_DURATION_MINUTES, duration)
        .putString(Constants.PREF_SLEEP_INTERVAL_MINUTES, pause)
        .apply()

    companion object {
        fun load(p: SharedPreferences): RunConditions {
            val networks = p.getStringSet(Constants.PREF_WIFI_SSID_WHITELIST, null).orEmpty().toSet()
            return RunConditions(
                p.getBoolean(Constants.PREF_RUN_ON_WIFI, true),
                p.getBoolean(Constants.PREF_RUN_ON_METERED_WIFI, false),
                p.getBoolean(Constants.PREF_USE_WIFI_SSID_WHITELIST, false),
                networks, networks + p.getStringSet(Constants.PREF_KNOWN_WIFI_SSIDS, null).orEmpty(),
                p.getBoolean(Constants.PREF_RUN_ON_MOBILE_DATA, false),
                p.getBoolean(Constants.PREF_RUN_ON_ROAMING, false),
                p.getString(Constants.PREF_POWER_SOURCE, null) ?: Constants.PowerSource.CHARGER_BATTERY,
                p.getInt(Constants.PREF_MINIMUM_BATTERY_LEVEL, 0),
                p.getBoolean(Constants.PREF_RESPECT_BATTERY_SAVING, true),
                p.getBoolean(Constants.PREF_RESPECT_MASTER_SYNC, false),
                p.getBoolean(Constants.PREF_RUN_IN_FLIGHT_MODE, false),
                p.getBoolean(Constants.PREF_RUN_ON_TIME_SCHEDULE, false),
                p.getString(Constants.PREF_SYNC_DURATION_MINUTES, null) ?: "5",
                p.getString(Constants.PREF_SLEEP_INTERVAL_MINUTES, null) ?: "60",
            )
        }
    }
}

@Composable
fun SyncthingRunConditionsScreen() {
    val syncthing: Syncthing = koinInject()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<RunConditions?>(null) }
    LaunchedEffect(Unit) { state = syncthing.use { RunConditions.load(preferences) } }
    val shown = state
    if (shown == null) {
        PreferenceScreen(title = stringResource(R.string.syncthing_run_conditions_title)) {}
        return
    }
    RunConditionsScreen(shown) { new ->
        state = new
        scope.launch {
            syncthing.use {
                new.save(preferences)
                conditionsChanged()
            }
        }
    }
}

@Composable
internal fun RunConditionsScreen(state: RunConditions, onChange: (RunConditions) -> Unit) {
    val context = LocalContext.current
    PreferenceScreen(title = stringResource(R.string.syncthing_run_conditions_title), helpUrl = HELP) {
        item { Explanation(stringResource(R.string.syncthing_run_conditions_explanation)) }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_wifi)) {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_wifi_title), summary = stringResource(R.string.syncthing_run_on_wifi_summary),
                    icon = R.drawable.wifi_24px, value = state.wifi, onValueChanged = { onChange(state.copy(wifi = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_metered_wifi_title), summary = stringResource(R.string.syncthing_run_on_metered_wifi_summary),
                    icon = R.drawable.wifi_tethering_24px, value = state.meteredWifi, enabled = state.wifi, onValueChanged = { onChange(state.copy(meteredWifi = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_whitelisted_wifi_title), summary = stringResource(R.string.syncthing_run_on_whitelisted_wifi_summary),
                    icon = R.drawable.home_24px, value = state.chosenWifi, enabled = state.wifi, onValueChanged = { onChange(state.copy(chosenWifi = it)) },
                )
                if (state.wifi && state.chosenWifi) WifiNetworks(state, onChange)
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_mobile_data)) {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_mobile_data_title), summary = stringResource(R.string.syncthing_run_on_mobile_data_summary),
                    icon = R.drawable.mobile_24px, value = state.mobile, onValueChanged = { onChange(state.copy(mobile = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_roaming_title), summary = stringResource(R.string.syncthing_run_on_roaming_summary),
                    icon = R.drawable.travel_explore_24px, value = state.roaming, enabled = state.mobile, onValueChanged = { onChange(state.copy(roaming = it)) },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_battery)) {
                ListPreference(
                    title = stringResource(R.string.syncthing_power_source_title), icon = R.drawable.battery_charging_full_24px,
                    items = powerSources(), value = state.power, onValueChanged = { onChange(state.copy(power = it)) },
                )
                SliderPreference(
                    title = stringResource(R.string.syncthing_minimum_battery_level_title), icon = R.drawable.battery_full_24px,
                    value = state.minimumBattery, min = 0, max = 95, step = 5, enabled = state.power != Constants.PowerSource.CHARGER,
                    onValueChanged = { onChange(state.copy(minimumBattery = it)) },
                    label = { Text(if (it == 0) stringResource(R.string.syncthing_off) else "$it%", Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleSmall) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_respect_battery_saving_title), summary = stringResource(R.string.syncthing_respect_battery_saving_summary),
                    icon = R.drawable.bolt_24px, value = state.batterySaver, onValueChanged = { onChange(state.copy(batterySaver = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_respect_master_sync_title), summary = stringResource(R.string.syncthing_respect_master_sync_summary),
                    icon = R.drawable.sync_24px, value = state.masterSync, onValueChanged = { onChange(state.copy(masterSync = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_in_flight_mode_title), summary = stringResource(R.string.syncthing_run_in_flight_mode_summary),
                    icon = R.drawable.flight_24px, value = state.flightMode, onValueChanged = { onChange(state.copy(flightMode = it)) },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_schedule)) {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_time_schedule_title), summary = stringResource(R.string.syncthing_run_on_time_schedule_summary),
                    icon = R.drawable.schedule_24px, value = state.schedule, onValueChanged = { onChange(state.copy(schedule = it)) },
                )
                fun minutes(text: String, most: Int, use: (String) -> Unit) {
                    val value = text.trim().toIntOrNull()
                    if (value != null && value in 1..most) use(value.toString())
                    else android.widget.Toast.makeText(context, context.getString(R.string.syncthing_invalid_integer_value, 1, most), android.widget.Toast.LENGTH_LONG).show()
                }
                if (state.schedule) {
                    TextPreference(
                        title = stringResource(R.string.syncthing_sync_duration_minutes_title), value = state.duration,
                        summary = stringResource(R.string.syncthing_sync_duration_minutes_summary, state.duration),
                        onValueChanged = { text -> minutes(text, 1440) { onChange(state.copy(duration = it)) } },
                    )
                    TextPreference(
                        title = stringResource(R.string.syncthing_sleep_interval_minutes_title), value = state.pause,
                        summary = stringResource(R.string.syncthing_sync_duration_minutes_summary, state.pause),
                        onValueChanged = { text -> minutes(text, 30240) { onChange(state.copy(pause = it)) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun powerSources() = listOf(
    stringResource(R.string.syncthing_power_source_ac_and_battery_power) to Constants.PowerSource.CHARGER_BATTERY,
    stringResource(R.string.syncthing_power_source_ac_power) to Constants.PowerSource.CHARGER,
    stringResource(R.string.syncthing_power_source_battery_power) to Constants.PowerSource.BATTERY,
)

/**
 * Picks the networks Syncthing may use. Android tells an app the network's name only with the
 * location permission, and in the background only with that one too, so both are asked here alone.
 */
@Composable
private fun WifiNetworks(state: RunConditions, onChange: (RunConditions) -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose {}
    }
    fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val location = remember(tick) { has(Manifest.permission.ACCESS_FINE_LOCATION) }
    val background = remember(tick) { Build.VERSION.SDK_INT < 29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
    val askBackground = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }

    Preference(
        title = stringResource(R.string.syncthing_specify_wifi_ssid_whitelist), icon = R.drawable.tune_24px,
        summary = if (state.networks.isEmpty()) stringResource(R.string.syncthing_wifi_none_chosen) else state.networks.joinToString { it.removeSurrounding("\"") },
        onClick = { picking = true },
    )
    if (!location || !background) MissingPermissionBanner(
        Modifier.padding(vertical = 8.dp), stringResource(if (!location) R.string.syncthing_permission_location else R.string.syncthing_permission_background_location),
        onClick = {
            if (!location) ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            else if (Build.VERSION.SDK_INT >= 29) askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        },
    )
    if (picking) {
        val known = remember(tick) { state.knownNetworks + listOfNotNull(currentNetwork(context)) }
        ChooseDialog(
            stringResource(R.string.syncthing_specify_wifi_ssid_whitelist), known.sorted().map { it.removeSurrounding("\"") to it }, state.networks,
            add = stringResource(R.string.syncthing_wifi_add), added = { "\"$it\"" }, onDismiss = { picking = false },
        ) { chosen ->
            picking = false
            onChange(state.copy(networks = chosen, knownNetworks = known + chosen))
        }
    }
}

/** The connected network's name, in the quotes Android gives it; null when it does not tell. */
@Suppress("DEPRECATION")
private fun currentNetwork(context: Context): String? =
    context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }

/** Several of a list, and what the user types when [add] names a field for it. */
@Composable
internal fun ChooseDialog(
    title: String, items: List<Pair<String, String>>, selected: Set<String>, add: String? = null, added: (String) -> String = { it },
    onDismiss: () -> Unit, onDone: (Set<String>) -> Unit,
) {
    var chosen by remember { mutableStateOf(selected) }
    var more by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items((items + more).distinctBy { it.second }, key = { it.second }) { (label, value) ->
                        val on = value in chosen
                        ListItem(
                            headlineContent = { Text(label) }, leadingContent = { Checkbox(on, onCheckedChange = null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier.clickable { chosen = if (on) chosen - value else chosen + value },
                        )
                    }
                }
                if (add != null) OutlinedTextField(
                    typed, { typed = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text(add) }, singleLine = true,
                    trailingIcon = {
                        IconButton(enabled = typed.isNotBlank(), onClick = {
                            val value = added(typed.trim())
                            more = more + (typed.trim() to value)
                            chosen = chosen + value
                            typed = ""
                        }) { Sym(R.drawable.add_24px, add) }
                    },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onDone(if (typed.isBlank()) chosen else chosen + added(typed.trim())) }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

// ---------------------------------------------------------------- for one folder or device

/**
 * What a folder or device syncs on. An `…Allowed` value is false when the condition is off in the
 * run conditions, so it cannot be turned on here.
 */
internal data class SyncConditions(
    val wifiAllowed: Boolean = true,
    val wifi: Boolean = true,
    val whitelistAllowed: Boolean = false,
    val whitelist: Boolean = false,
    val networks: List<String> = emptyList(),
    val chosen: Set<String> = emptySet(),
    val meteredAllowed: Boolean = false,
    val metered: Boolean = false,
    val mobileAllowed: Boolean = false,
    val mobile: Boolean = false,
    val powerAllowed: Boolean = true,
    val power: String = Constants.PowerSource.CHARGER_BATTERY,
) {
    fun save(preferences: SharedPreferences, key: String) = preferences.edit()
        .putBoolean(Constants.DYN_PREF_OBJECT_SYNC_ON_WIFI(key), wifi)
        .putBoolean(Constants.DYN_PREF_OBJECT_USE_WIFI_SSID_WHITELIST(key), whitelist)
        .putBoolean(Constants.DYN_PREF_OBJECT_SYNC_ON_METERED_WIFI(key), metered)
        .putBoolean(Constants.DYN_PREF_OBJECT_SYNC_ON_MOBILE_DATA(key), mobile)
        .putString(Constants.DYN_PREF_OBJECT_SYNC_ON_POWER_SOURCE(key), power)
        .putStringSet(Constants.DYN_PREF_OBJECT_SELECTED_WHITELIST_SSID(key), if (whitelist) chosen else emptySet())
        .apply()

    companion object {
        fun load(preferences: SharedPreferences, key: String): SyncConditions {
            val all = RunConditions.load(preferences)
            fun own(allowed: Boolean, name: String) = allowed && preferences.getBoolean(name, true)
            val anyPower = Constants.PowerSource.CHARGER_BATTERY
            return SyncConditions(
                wifiAllowed = all.wifi,
                wifi = own(all.wifi, Constants.DYN_PREF_OBJECT_SYNC_ON_WIFI(key)),
                whitelistAllowed = all.chosenWifi,
                whitelist = own(all.chosenWifi, Constants.DYN_PREF_OBJECT_USE_WIFI_SSID_WHITELIST(key)),
                networks = all.networks.sorted(),
                // Networks no longer chosen in the run conditions are dropped.
                chosen = preferences.getStringSet(Constants.DYN_PREF_OBJECT_SELECTED_WHITELIST_SSID(key), all.networks).orEmpty().intersect(all.networks),
                meteredAllowed = all.meteredWifi,
                metered = own(all.meteredWifi, Constants.DYN_PREF_OBJECT_SYNC_ON_METERED_WIFI(key)),
                mobileAllowed = all.mobile,
                mobile = own(all.mobile, Constants.DYN_PREF_OBJECT_SYNC_ON_MOBILE_DATA(key)),
                powerAllowed = all.power == anyPower,
                power = if (all.power != anyPower) all.power
                    else preferences.getString(Constants.DYN_PREF_OBJECT_SYNC_ON_POWER_SOURCE(key), null) ?: anyPower,
            )
        }
    }
}

@Composable
fun SyncthingConditionsScreen(key: String, name: String) {
    val syncthing: Syncthing = koinInject()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<SyncConditions?>(null) }
    LaunchedEffect(Unit) {
        // Saved at once: a condition turned off for all of Syncthing also turns the one here off.
        state = syncthing.use { SyncConditions.load(preferences, key).also { it.save(preferences, key) } }
    }
    val shown = state
    val title = name.ifBlank { stringResource(R.string.syncthing_custom_sync_conditions_title) }
    if (shown == null) {
        PreferenceScreen(title = title) {}
        return
    }
    SyncConditionsScreen(title, shown) { new ->
        state = new
        scope.launch {
            syncthing.use {
                new.save(preferences, key)
                conditionsChanged()
            }
        }
    }
}

@Composable
internal fun SyncConditionsScreen(title: String, state: SyncConditions, onChange: (SyncConditions) -> Unit) {
    PreferenceScreen(title = title, helpUrl = HELP) {
        item { Explanation(stringResource(R.string.syncthing_custom_sync_conditions_description)) }
        item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_wifi_title), summary = stringResource(R.string.syncthing_run_on_wifi_summary),
                    icon = R.drawable.wifi_24px, value = state.wifi, enabled = state.wifiAllowed, onValueChanged = { onChange(state.copy(wifi = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_metered_wifi_title), summary = stringResource(R.string.syncthing_run_on_metered_wifi_summary),
                    icon = R.drawable.wifi_tethering_24px, value = state.metered, enabled = state.meteredAllowed, onValueChanged = { onChange(state.copy(metered = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_mobile_data_title), summary = stringResource(R.string.syncthing_run_on_mobile_data_summary),
                    icon = R.drawable.mobile_24px, value = state.mobile, enabled = state.mobileAllowed, onValueChanged = { onChange(state.copy(mobile = it)) },
                )
            }
        }
        item {
            val enabled = state.whitelistAllowed && state.wifi
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_run_on_whitelisted_wifi_title), summary = stringResource(R.string.syncthing_run_on_whitelisted_wifi_summary),
                    icon = R.drawable.home_24px, value = state.whitelist, enabled = enabled, onValueChanged = { onChange(state.copy(whitelist = it)) },
                )
                if (!state.whitelistAllowed) Preference(title = stringResource(R.string.syncthing_wifi_none_in_conditions), enabled = false)
                else for (network in state.networks) SwitchPreference(
                    title = network.removeSurrounding("\""), value = network in state.chosen, enabled = enabled && state.whitelist,
                    onValueChanged = { onChange(state.copy(chosen = if (it) state.chosen + network else state.chosen - network)) },
                )
            }
        }
        item {
            PreferenceCategory {
                ListPreference(
                    title = stringResource(R.string.syncthing_power_source_title), icon = R.drawable.battery_charging_full_24px,
                    items = powerSources(), value = state.power, enabled = state.powerAllowed, onValueChanged = { onChange(state.copy(power = it)) },
                )
            }
        }
    }
}
