// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.navigation3.runtime.NavKey
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.service.SyncthingService
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.settings.feed.Confirm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import local.escale.syncthing.EngineOptions
import local.escale.syncthing.Syncthing
import local.escale.syncthing.deleteVersions
import local.escale.syncthing.options
import local.escale.syncthing.setOptions
import local.escale.syncthing.supportBundle
import org.koin.compose.koinInject
import java.io.File

/** The engine's own options. */
@Serializable
data object SyncthingOptionsRoute : NavKey

/** Proxies, debugging and repairs. */
@Serializable
data object SyncthingAdvancedRoute : NavKey

@Composable
fun SyncthingOptionsScreen() {
    val syncthing: Syncthing = koinInject()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<EngineOptions?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = syncthing.use { options() }
            // Only until it is there: what is changed here goes to Syncthing, not the other way.
            if (state == null || now == null) state = now
            delay(1000)
        }
    }
    OptionsScreen(state) { new, password ->
        state = new
        scope.launch { syncthing.use { setOptions(new, password) } }
    }
}

@Composable
internal fun OptionsScreen(state: EngineOptions?, onChange: (EngineOptions, String?) -> Unit) {
    val context = LocalContext.current
    val on = state != null
    val now = state ?: EngineOptions()
    fun number(text: String, range: IntRange, use: (Int) -> Unit) {
        val value = text.trim().toIntOrNull()
        if (value != null && value in range) use(value)
        else Toast.makeText(context, context.getString(R.string.syncthing_invalid_integer_value, range.first, range.last), Toast.LENGTH_LONG).show()
    }
    fun change(new: EngineOptions) = onChange(new, null)
    PreferenceScreen(title = stringResource(R.string.syncthing_category_syncthing_options), helpUrl = HELP) {
        if (!on) item { Explanation(stringResource(R.string.syncthing_needs_running)) }
        item {
            PreferenceCategory {
                TextPreference(stringResource(R.string.syncthing_device_name), now.deviceName, enabled = on, onValueChanged = { change(now.copy(deviceName = it)) }, icon = R.drawable.smartphone_24px)
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_connections)) {
                SwitchPreference(title = stringResource(R.string.syncthing_local_announce_enabled), icon = R.drawable.wifi_24px, value = now.localDiscovery, enabled = on, onValueChanged = { change(now.copy(localDiscovery = it)) })
                SwitchPreference(title = stringResource(R.string.syncthing_global_announce_enabled), icon = R.drawable.travel_explore_24px, value = now.globalDiscovery, enabled = on, onValueChanged = { change(now.copy(globalDiscovery = it)) })
                SwitchPreference(title = stringResource(R.string.syncthing_enable_relaying), icon = R.drawable.sync_24px, value = now.relays, enabled = on, onValueChanged = { change(now.copy(relays = it)) })
                SwitchPreference(title = stringResource(R.string.syncthing_enable_nat_traversal), icon = R.drawable.lan_24px, value = now.nat, enabled = on, onValueChanged = { change(now.copy(nat = it)) })
                TextPreference(stringResource(R.string.syncthing_listen_address), now.listenAddresses, enabled = on, onValueChanged = { change(now.copy(listenAddresses = it)) }, icon = R.drawable.call_received_24px)
                TextPreference(stringResource(R.string.syncthing_global_announce_server), now.globalServers, enabled = on, onValueChanged = { change(now.copy(globalServers = it)) }, icon = R.drawable.public_24px)
                val none = stringResource(R.string.syncthing_no_limit)
                TextPreference(stringResource(R.string.syncthing_max_recv_kbps), now.incomingLimit.toString(), if (now.incomingLimit == 0) none else now.incomingLimit.toString(), on,
                    { text -> number(text, 0..Int.MAX_VALUE) { change(now.copy(incomingLimit = it)) } }, icon = R.drawable.download_24px)
                TextPreference(stringResource(R.string.syncthing_max_send_kbps), now.outgoingLimit.toString(), if (now.outgoingLimit == 0) none else now.outgoingLimit.toString(), on,
                    { text -> number(text, 0..Int.MAX_VALUE) { change(now.copy(outgoingLimit = it)) } }, icon = R.drawable.upload_24px)
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_web_gui_title)) {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_webui_remote_access_title), summary = stringResource(R.string.syncthing_web_remote_summary),
                    icon = R.drawable.public_24px, value = now.webRemote, enabled = on, onValueChanged = { change(now.copy(webRemote = it)) },
                )
                TextPreference(stringResource(R.string.syncthing_webui_tcp_port_title), now.webPort.toString(), enabled = on,
                    onValueChanged = { text -> number(text, 1024..65535) { change(now.copy(webPort = it)) } }, icon = R.drawable._123_24px)
                TextPreference(stringResource(R.string.syncthing_webui_username_title), now.webUser, enabled = on, onValueChanged = { change(now.copy(webUser = it.trim())) }, icon = R.drawable.person_24px)
                TextPreference(stringResource(R.string.syncthing_webui_password_title), "", stringResource(R.string.syncthing_web_password_summary), on,
                    { if (it.isNotEmpty()) onChange(now, it) }, icon = R.drawable.password_24px)
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_reports)) {
                SwitchPreference(title = stringResource(R.string.syncthing_usage_reporting), icon = R.drawable.info_24px, value = now.usageReporting, enabled = on, onValueChanged = { change(now.copy(usageReporting = it)) })
                SwitchPreference(title = stringResource(R.string.syncthing_crash_reporting), icon = R.drawable.bug_report_24px, value = now.crashReporting, enabled = on, onValueChanged = { change(now.copy(crashReporting = it)) })
            }
        }
    }
}

// ---------------------------------------------------------------- advanced

internal data class Advanced(
    val tor: Boolean = false,
    val socks: String = "",
    val http: String = "",
    val verbose: Boolean = false,
    val facilities: Set<String> = emptySet(),
    val environment: String = "",
)

internal enum class Repair(val title: Int, val question: Int) {
    Versions(R.string.syncthing_clear_stversions_title, R.string.syncthing_clear_stversions_question),
    Ignored(R.string.syncthing_undo_ignored_devices_folders_title, R.string.syncthing_undo_ignored_devices_folders_question),
    Deltas(R.string.syncthing_st_reset_deltas_title, R.string.syncthing_st_reset_deltas_question),
    Database(R.string.syncthing_st_reset_database_title, R.string.syncthing_st_reset_database_question),
}

/** What the engine can trace, when it has not told itself yet. */
private val FACILITIES = setOf(
    "beacon", "config", "connections", "db", "dialer", "discover", "events", "fs", "http", "main", "model", "nat", "pmp", "protocol",
    "scanner", "sha256", "stats", "sync", "upgrade", "upnp", "versioner", "walkfs", "watchaggregator",
)

private val SOCKS = Regex("^socks5://.*:\\d{1,5}$")
private val HTTP = Regex("^https?://.*:\\d{1,5}$")

@Composable
fun SyncthingAdvancedScreen() {
    val context = LocalContext.current
    val syncthing: Syncthing = koinInject()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Advanced?>(null) }
    var facilities by remember { mutableStateOf(FACILITIES) }
    var bundling by remember { mutableStateOf(false) }
    val info by produceState<EngineInfo?>(null) {
        value = syncthing.use { EngineInfo(api?.version.orEmpty(), api?.apiKey.orEmpty(), Constants.getIndexDbFolder(context).walk().filter { it.isFile }.sumOf { it.length() }) }
    }
    LaunchedEffect(Unit) {
        state = syncthing.use {
            preferences.getStringSet(Constants.PREF_DEBUG_FACILITIES_AVAILABLE, null)?.takeIf { it.isNotEmpty() }?.let { facilities = it.toSet() }
            Advanced(
                preferences.getBoolean(Constants.PREF_USE_TOR, false),
                preferences.getString(Constants.PREF_SOCKS_PROXY_ADDRESS, "").orEmpty(),
                preferences.getString(Constants.PREF_HTTP_PROXY_ADDRESS, "").orEmpty(),
                preferences.getBoolean(Constants.PREF_VERBOSE_LOG, false),
                preferences.getStringSet(Constants.PREF_DEBUG_FACILITIES_ENABLED, null).orEmpty().toSet(),
                preferences.getString(Constants.PREF_ENVIRONMENT_VARIABLES, "").orEmpty(),
            )
        }
    }
    /** All of these are read when the engine starts, so it starts again. */
    fun change(new: Advanced) {
        if (state == null) return // not read yet: it would save the defaults over the other settings
        state = new
        scope.launch {
            syncthing.use {
                preferences.edit()
                    .putBoolean(Constants.PREF_USE_TOR, new.tor).putString(Constants.PREF_SOCKS_PROXY_ADDRESS, new.socks)
                    .putString(Constants.PREF_HTTP_PROXY_ADDRESS, new.http).putBoolean(Constants.PREF_VERBOSE_LOG, new.verbose)
                    .putStringSet(Constants.PREF_DEBUG_FACILITIES_ENABLED, new.facilities).putString(Constants.PREF_ENVIRONMENT_VARIABLES, new.environment)
                    .apply()
                command(SyncthingService.ACTION_RESTART)
            }
        }
    }

    AdvancedScreen(
        state ?: Advanced(), info, facilities, bundling, ::change,
        onBundle = {
            bundling = true
            scope.launch {
                val file = File(context.cacheDir, "syncthing-support-bundle.zip")
                val done = syncthing.use { supportBundle(file) }
                bundling = false
                if (done) open(context, Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("application/zip").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)), null,
                )) else toast(context, R.string.syncthing_support_bundle_failed)
            }
        },
        onRepair = { repair ->
            scope.launch {
                when (repair) {
                    // Reads the folders on Syncthing's thread, deletes on another.
                    Repair.Versions -> withContext(Dispatchers.IO) { syncthing.versionsOf().forEach(::deleteVersions) }
                    Repair.Ignored -> syncthing.use {
                        api?.undoIgnoredDevicesAndFolders()
                        api?.sendConfig()
                    }
                    Repair.Deltas -> syncthing.use { command(SyncthingService.ACTION_RESET_DELTAS) }
                    Repair.Database -> syncthing.use { command(SyncthingService.ACTION_RESET_DATABASE) }
                }
                toast(context, R.string.syncthing_done)
            }
        },
        onCopyKey = {
            val clip = ClipData.newPlainText("Syncthing", info?.key.orEmpty())
            if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
            scope.launch { clipboard.setClipEntry(ClipEntry(clip)) }
        },
    )
}

@Composable
internal fun AdvancedScreen(
    now: Advanced, info: EngineInfo?, facilities: Set<String>, bundling: Boolean, onChange: (Advanced) -> Unit,
    onBundle: () -> Unit, onRepair: (Repair) -> Unit, onCopyKey: () -> Unit,
) {
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    var repair by remember { mutableStateOf<Repair?>(null) }
    val running = !info?.key.isNullOrEmpty()
    val needsRunning = if (running || info == null) null else stringResource(R.string.syncthing_only_while_running)
    PreferenceScreen(title = stringResource(R.string.syncthing_advanced), helpUrl = HELP) {
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_proxy)) {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_use_tor_title), summary = stringResource(R.string.syncthing_use_tor_summary),
                    icon = R.drawable.lock_24px, value = now.tor, onValueChanged = { onChange(now.copy(tor = it)) },
                )
                val none = stringResource(R.string.syncthing_do_not_use_proxy)
                TextPreference(stringResource(R.string.syncthing_socks_proxy_address_title), now.socks, now.socks.ifEmpty { none }, !now.tor,
                    { if (it.isEmpty() || it.matches(SOCKS)) onChange(now.copy(socks = it)) else toast(context, R.string.syncthing_toast_invalid_socks_proxy_address) },
                    placeholder = "socks5://192.168.0.1:1080", icon = R.drawable.lan_24px)
                TextPreference(stringResource(R.string.syncthing_http_proxy_address_title), now.http, now.http.ifEmpty { none }, !now.tor,
                    { if (it.isEmpty() || it.matches(HTTP)) onChange(now.copy(http = it)) else toast(context, R.string.syncthing_toast_invalid_http_proxy_address) },
                    placeholder = "http://192.168.0.1:8080", icon = R.drawable.public_24px)
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_debug)) {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_verbose_log_title), summary = stringResource(R.string.syncthing_verbose_log_summary),
                    icon = R.drawable.description_24px, value = now.verbose, onValueChanged = { onChange(now.copy(verbose = it)) },
                )
                Preference(
                    title = stringResource(R.string.syncthing_sttrace_title), icon = R.drawable.bug_report_24px,
                    summary = if (now.facilities.isEmpty()) stringResource(R.string.syncthing_sttrace_none_selected) else now.facilities.sorted().joinToString(),
                    onClick = { choosing = true },
                )
                TextPreference(stringResource(R.string.syncthing_environment_variables), now.environment, now.environment.ifEmpty { stringResource(R.string.syncthing_none).trim() }, onValueChanged = { text ->
                    if (text.isBlank() || text.trim().split(" ").all { it.indexOf('=') > 0 }) onChange(now.copy(environment = text.trim()))
                    else toast(context, R.string.syncthing_toast_invalid_environment_variables)
                }, placeholder = "NAME=VALUE", icon = R.drawable.data_object_24px)
                Preference(
                    title = stringResource(R.string.syncthing_download_support_bundle_title), icon = R.drawable.folder_zip_24px, enabled = !bundling && running,
                    summary = if (bundling) stringResource(R.string.syncthing_download_support_bundle_in_progress) else needsRunning,
                    onClick = onBundle,
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_repair)) {
                Preference(title = stringResource(Repair.Versions.title), summary = stringResource(R.string.syncthing_clear_versions_summary), icon = R.drawable.delete_24px, onClick = { repair = Repair.Versions })
                Preference(title = stringResource(Repair.Ignored.title), summary = needsRunning, icon = R.drawable.restore_24px, enabled = running, onClick = { repair = Repair.Ignored })
                Preference(title = stringResource(Repair.Deltas.title), icon = R.drawable.autorenew_24px, onClick = { repair = Repair.Deltas })
                Preference(title = stringResource(Repair.Database.title), icon = R.drawable.warning_24px, onClick = { repair = Repair.Database })
            }
        }
        if (info != null) item {
            PreferenceCategory {
                if (info.version.isNotEmpty()) Preference(title = stringResource(R.string.syncthing_version_title), summary = info.version, icon = R.drawable.info_24px)
                Preference(title = stringResource(R.string.syncthing_index_size), summary = android.text.format.Formatter.formatShortFileSize(context, info.index), icon = R.drawable.storage_24px)
                if (running) Preference(title = stringResource(R.string.syncthing_api_key), icon = R.drawable.key_24px, onClick = onCopyKey)
            }
        }
    }
    if (choosing) ChooseDialog(stringResource(R.string.syncthing_sttrace_title), facilities.sorted().map { it to it }, now.facilities, onDismiss = { choosing = false }) {
        choosing = false
        onChange(now.copy(facilities = it))
    }
    repair?.let { asked ->
        Confirm(stringResource(asked.title), stringResource(asked.question), { repair = null }) {
            onRepair(asked)
        }
    }
}

/** What the engine tells about itself; nothing while it does not run, but for the size of its index. */
internal class EngineInfo(val version: String = "", val key: String = "", val index: Long = 0)

private suspend fun Syncthing.versionsOf(): List<String> = use { config.getFolders(api).map { it.path } }
