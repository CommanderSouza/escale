// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.content.ClipData
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavKey
import com.nutomic.syncthingandroid.model.SystemStatus
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.service.SyncthingService
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.feed.Confirm
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import local.escale.syncthing.BackupException
import local.escale.syncthing.ImportResult
import local.escale.syncthing.RelaisGuard
import local.escale.syncthing.StartOutcome
import local.escale.syncthing.Syncthing
import local.escale.syncthing.SyncthingEngine
import org.koin.compose.koinInject

/** Syncthing's folders, devices and status, or how to turn it on. */
@Serializable
data object SyncthingRoute : NavKey

@Serializable
data object SyncthingSettingsRoute : NavKey

internal const val HELP = "https://github.com/CommanderSouza/escale/blob/main/docs/user-guide/integrations/syncthing.md"

@Composable
fun SyncthingScreen() {
    val syncthing: Syncthing = koinInject()
    val enabled by syncthing.enabled.collectAsStateWithLifecycle(null)
    when (enabled) {
        true -> Running(syncthing)
        false -> TurnedOff(syncthing)
        null -> PreferenceScreen(title = stringResource(R.string.syncthing_name)) {}
    }
}

// ---------------------------------------------------------------- off

@Composable
private fun TurnedOff(syncthing: Syncthing) {
    val scope = rememberCoroutineScope()
    var starting by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<StartOutcome?>(null) }
    val setUp by produceState<Boolean?>(null) { value = syncthing.use { isSetUp } }
    PreferenceScreen(title = stringResource(R.string.syncthing_name), helpUrl = HELP) {
        item { SyncthingBanners() }
        item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_turn_on), summary = stringResource(R.string.syncthing_turn_on_summary),
                    icon = R.drawable.sync_24px, value = starting, enabled = !starting,
                    onValueChanged = {
                        starting = true
                        scope.launch {
                            refused = syncthing.turnOn().takeIf { it != StartOutcome.Started }
                            starting = false
                        }
                    },
                )
            }
        }
        item { BackupCategory(syncthing, setUp == true) }
    }
    refused?.let { outcome ->
        val context = LocalContext.current
        val relais = outcome == StartOutcome.RelaisInstalled
        AlertDialog(
            onDismissRequest = { refused = null },
            icon = { Sym(R.drawable.sync_problem_24px) },
            title = { Text(stringResource(R.string.syncthing_not_started)) },
            text = {
                Text(stringResource(when (outcome) {
                    StartOutcome.RelaisInstalled -> R.string.syncthing_relais_installed
                    StartOutcome.NoFileAccess -> R.string.syncthing_permission_files
                    else -> R.string.syncthing_setup_failed
                }))
            },
            confirmButton = {
                TextButton(onClick = {
                    refused = null
                    if (relais) RelaisGuard.page(context)?.let { open(context, it) }
                }) { Text(stringResource(if (relais) R.string.syncthing_uninstall_relais else android.R.string.ok)) }
            },
            dismissButton = if (relais) {
                { TextButton(onClick = { refused = null }) { Text(stringResource(android.R.string.cancel)) } }
            } else null,
        )
    }
}

// ---------------------------------------------------------------- on

@Composable
private fun Running(syncthing: Syncthing) {
    val context = LocalContext.current
    val backStack = LocalBackStack.current
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(MainState()) }
    var system by remember { mutableStateOf<SystemStatus?>(null) }
    var shown by remember { mutableStateOf<ShownDevice?>(null) }

    LaunchedEffect(syncthing) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            syncthing.ensureRunning()
            // Catches a change to the "metered" flag of the Wi-Fi, which Android does not announce.
            syncthing.use { conditionsChanged() }
            launch {
                while (true) {
                    syncthing.use { ask<SystemStatus> { getSystemStatus(it) } }?.let { system = it }
                    delay(Constants.REST_UPDATE_INTERVAL)
                }
            }
            while (true) {
                val previous = state
                state = syncthing.use { mainState(context, previous, system) }
                delay(1000)
            }
        }
    }

    /** Runs [work] on Syncthing's thread and shows what it changed. */
    fun act(work: suspend SyncthingEngine.() -> Unit) {
        scope.launch {
            val previous = state
            state = syncthing.use {
                work()
                mainState(context, previous, system)
            }
        }
    }

    val actions = MainActions(
        back = { if (backStack.size <= 1) activity?.finish() else backStack.removeLastOrNull() },
        addFolder = { backStack.add(SyncthingFolderRoute()) },
        addDevice = { backStack.add(SyncthingDeviceRoute()) },
        editFolder = { backStack.add(SyncthingFolderRoute(it)) },
        editDevice = { backStack.add(SyncthingDeviceRoute(it)) },
        rescanFolder = { act { rescan(it) } },
        pauseFolder = { id, paused ->
            act {
                settled()
                config.getFolders(api).firstOrNull { it.id == id }?.let {
                    it.paused = paused
                    config.updateFolder(api, it)
                }
            }
        },
        browseFolder = { id ->
            scope.launch { syncthing.use { config.getFolders(api).firstOrNull { it.id == id }?.path }?.let { openPath(context, it) } }
        },
        overrideFolder = { act { command(SyncthingService.ACTION_OVERRIDE_CHANGES, it) } },
        revertFolder = { act { command(SyncthingService.ACTION_REVERT_LOCAL_CHANGES, it) } },
        pauseDevice = { id, paused ->
            act {
                settled()
                config.getDevices(api, false).firstOrNull { it.deviceID == id }?.let {
                    it.paused = paused
                    config.updateDevice(api, it)
                }
            }
        },
        showDeviceId = { asked ->
            scope.launch {
                shown = syncthing.use {
                    val id = asked ?: deviceId
                    ShownDevice(config.getDevices(api, true).firstOrNull { it.deviceID == id }?.displayName.orEmpty(), id)
                }.takeIf { it.id.isNotEmpty() }
            }
        },
        copyDeviceId = {
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(context.getString(R.string.syncthing_device_id), state.status.deviceId))) }
        },
        rescanAll = { act { api?.rescanAll() } },
        setRunMode = { act { runMode = it } },
        settings = { backStack.add(SyncthingSettingsRoute) },
        webGui = { backStack.add(SyncthingWebRoute) },
        recentChanges = { backStack.add(SyncthingChangesRoute) },
        log = { backStack.add(SyncthingLogRoute) },
        restart = { act { command(SyncthingService.ACTION_RESTART) } },
    )
    SyncthingMain(state, actions) { SyncthingBanners() }
    shown?.let { DeviceIdDialog(it) { shown = null } }
}

/** What the main screen shows, from the service, the REST API and the config. */
private fun SyncthingEngine.mainState(context: Context, previous: MainState, system: SystemStatus?): MainState {
    val api = api
    // Asks for every device's connection again; the answers fill the cache read below.
    api?.getRemoteDeviceStatus("")
    // The config is unreadable for a moment while Syncthing writes it.
    val known = runCatching { config.getFolders(api) }.getOrNull()
    val devices = runCatching { config.getDevices(api, false) }.getOrNull()
    val state = service?.currentState
    return MainState(
        service = when (state) {
            SyncthingService.State.INIT, SyncthingService.State.STARTING -> Service.Starting
            SyncthingService.State.ACTIVE -> if (api == null) Service.Starting else Service.Running
            SyncthingService.State.DISABLED, null -> Service.Stopped
            SyncthingService.State.ERROR -> Service.Crashed
        },
        runMode = runMode,
        folders = known?.map { folder ->
            val status = api?.getFolderStatus(folder.id)
            Cards.folder(context, folder, status?.key, status?.value)
        } ?: previous.folders,
        devices = devices?.sortedBy { it.displayName.lowercase() }?.map { device ->
            Cards.device(
                context, device,
                known.orEmpty().filter { it.getDevice(device.deviceID) != null }.map { it.toString() },
                preferences.getString(Constants.PREF_CACHE_DEVICE_LASTSEEN_PREFIX + device.deviceID, "").orEmpty(),
                api?.getRemoteDeviceStatus(device.deviceID),
                api?.getRemoteDeviceCompletion(device.deviceID) ?: 100,
                api?.getRemoteDeviceNeedBytes(device.deviceID) ?: 0.0,
            )
        } ?: previous.devices,
        status = Cards.status(
            context, service?.takeIf { state == SyncthingService.State.ACTIVE || state == SyncthingService.State.DISABLED }?.runDecisionExplanation.orEmpty(),
            system.takeIf { api != null }, api?.totalConnectionStatistic, deviceId,
        ),
        totalProgress = api?.totalSyncCompletion?.takeIf { it in 0..100 },
        now = System.currentTimeMillis(),
    )
}

// ---------------------------------------------------------------- its settings

@Composable
fun SyncthingSettingsScreen() {
    val backStack = LocalBackStack.current
    val syncthing: Syncthing = koinInject()
    val scope = rememberCoroutineScope()
    var stopping by remember { mutableStateOf(false) }
    PreferenceScreen(title = stringResource(R.string.syncthing_settings_title), helpUrl = HELP) {
        item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_name), summary = stringResource(R.string.syncthing_turn_off_summary),
                    icon = R.drawable.sync_24px, value = !stopping, enabled = !stopping,
                    onValueChanged = {
                        stopping = true
                        scope.launch {
                            syncthing.turnOff()
                            backStack.removeLastOrNull()
                        }
                    },
                )
            }
        }
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.syncthing_run_conditions_title), summary = stringResource(R.string.syncthing_run_conditions_summary),
                    icon = R.drawable.rule_24px, onClick = { backStack.add(SyncthingRunConditionsRoute) },
                )
                Preference(
                    title = stringResource(R.string.syncthing_category_syncthing_options), summary = stringResource(R.string.syncthing_category_syncthing_options_summary),
                    icon = R.drawable.tune_24px, onClick = { backStack.add(SyncthingOptionsRoute) },
                )
                Preference(
                    title = stringResource(R.string.syncthing_advanced), summary = stringResource(R.string.syncthing_advanced_summary),
                    icon = R.drawable.terminal_24px, onClick = { backStack.add(SyncthingAdvancedRoute) },
                )
            }
        }
        item { BackupCategory(syncthing, isSetUp = true) }
    }
}

// ---------------------------------------------------------------- export and import

private const val EXPORT_NAME = "syncthing-escale.zip"

/** Import, export and starting over. */
@Composable
private fun BackupCategory(syncthing: Syncthing, isSetUp: Boolean) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var file by remember { mutableStateOf<Pair<android.net.Uri, Boolean>?>(null) } // true to import it
    var working by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ImportResult?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var replacing by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) file = uri to true }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> if (uri != null) file = uri to false }
    fun choose() = pick.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))

    PreferenceCategory(stringResource(R.string.syncthing_category_backup)) {
        Preference(
            title = stringResource(R.string.syncthing_import), summary = stringResource(R.string.syncthing_import_summary),
            icon = R.drawable.file_open_24px, enabled = !working, onClick = { if (isSetUp) replacing = true else choose() },
        )
        if (isSetUp) {
            Preference(
                title = stringResource(R.string.syncthing_export), summary = stringResource(R.string.syncthing_export_summary),
                icon = R.drawable.file_save_24px, enabled = !working, onClick = { create.launch(EXPORT_NAME) },
            )
            Preference(
                title = stringResource(R.string.syncthing_forget), summary = stringResource(R.string.syncthing_forget_summary),
                icon = R.drawable.delete_forever_24px, enabled = !working, onClick = { forgetting = true },
            )
        }
    }

    file?.let { (uri, import) ->
        PasswordDialog(import, onDismiss = { file = null }) { password ->
            file = null
            working = true
            scope.launch {
                try {
                    if (import) result = syncthing.import(uri, password) else {
                        syncthing.export(uri, password)
                        toast(context, R.string.syncthing_exported)
                    }
                } catch (e: BackupException) {
                    problem = when (e.problem) {
                        BackupException.Problem.NotAnExport -> R.string.syncthing_import_not_an_export
                        BackupException.Problem.NotEncrypted -> R.string.syncthing_import_not_encrypted
                        BackupException.Problem.WrongPassword -> R.string.syncthing_import_wrong_password
                        BackupException.Problem.Damaged -> R.string.syncthing_import_damaged
                    }
                } catch (_: java.io.IOException) {
                    problem = if (import) R.string.syncthing_import_failed else R.string.syncthing_export_failed
                } finally {
                    working = false
                }
            }
        }
    }
    if (replacing) Confirm(stringResource(R.string.syncthing_import), stringResource(R.string.syncthing_import_replaces), { replacing = false }) { choose() }
    if (forgetting) Confirm(stringResource(R.string.syncthing_forget), stringResource(R.string.syncthing_forget_question), { forgetting = false }) {
        working = true
        scope.launch {
            syncthing.forget()
            working = false
        }
    }
    problem?.let { text ->
        AlertDialog(
            onDismissRequest = { problem = null }, icon = { Sym(R.drawable.error_24px) }, text = { Text(stringResource(text)) },
            confirmButton = { TextButton(onClick = { problem = null }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
    result?.let { ImportDone(it) { result = null } }
}

@Composable
private fun PasswordDialog(import: Boolean, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val good = password.isNotEmpty() && (import || password == again)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Sym(R.drawable.key_24px) },
        title = { Text(stringResource(if (import) R.string.syncthing_import else R.string.syncthing_export)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (import) R.string.syncthing_import_password else R.string.syncthing_export_password))
                PasswordField(stringResource(R.string.syncthing_password), password) { password = it }
                if (!import) PasswordField(stringResource(R.string.syncthing_password_again), again, wrong = again.isNotEmpty() && again != password) { again = it }
            }
        },
        confirmButton = { TextButton(enabled = good, onClick = { onDone(password) }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** What came over, what needs a look, and the next step. */
@Composable
internal fun ImportDone(result: ImportResult, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val relais = remember { RelaisGuard.isInstalled(context) }
    val lines = buildList {
        add(stringResource(R.string.syncthing_import_done,
            pluralStringResource(R.plurals.syncthing_import_folders, result.folders, result.folders),
            pluralStringResource(R.plurals.syncthing_import_devices, result.devices, result.devices)))
        if (result.insideRelais.isNotEmpty()) add(stringResource(R.string.syncthing_import_inside_relais, result.insideRelais.joinToString()))
        if (result.missing.isNotEmpty()) add(stringResource(R.string.syncthing_import_missing, result.missing.joinToString()))
        add(stringResource(if (relais) R.string.syncthing_import_next_relais else R.string.syncthing_import_next))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Sym(if (result.insideRelais.isEmpty()) R.drawable.check_circle_24px else R.drawable.warning_24px) },
        title = { Text(stringResource(R.string.syncthing_import)) },
        text = { Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) { for (line in lines) Text(line) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = if (relais && result.insideRelais.isEmpty()) {
            { TextButton(onClick = { onDismiss(); RelaisGuard.page(context)?.let { open(context, it) } }) { Text(stringResource(R.string.syncthing_uninstall_relais)) } }
        } else null,
    )
}
