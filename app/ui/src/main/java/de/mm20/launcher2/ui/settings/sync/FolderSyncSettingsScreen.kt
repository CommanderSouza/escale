// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.sync

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.MissingPermissionBanner
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.feed.Confirm
import de.mm20.launcher2.ui.settings.webdav.WebDavSettingsRoute
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import local.escale.integrations.CompanionApp
import local.escale.integrations.Companions
import local.escale.sync.FolderSync
import local.escale.sync.ImportOutcome
import local.escale.sync.ImportPlan
import local.escale.sync.LogEntry
import local.escale.sync.PairStatus
import local.escale.sync.SyncPair
import local.navette.sync.Conflict
import local.navette.sync.Event
import org.koin.compose.koinInject
import java.io.File

@Serializable
data object FolderSyncSettingsRoute : NavKey

@Serializable
data class SyncPairRoute(val name: String) : NavKey

/** Adds a pair when [name] is empty, else edits it. */
@Serializable
data class SyncPairEditRoute(val name: String = "") : NavKey

/** The activity of every pair, or of one. */
@Serializable
data class SyncJournalRoute(val pair: String = "") : NavKey

private const val HELP = "https://github.com/CommanderSouza/escale/blob/main/docs/user-guide/integrations/folder-sync.md"

@Composable
fun FolderSyncSettingsScreen() {
    val backStack = LocalBackStack.current
    val context = LocalContext.current
    val sync: FolderSync = koinInject()
    val companions: Companions = koinInject()
    val config by sync.config.collectAsStateWithLifecycle()
    val status by sync.status.collectAsStateWithLifecycle()
    val conflicts by sync.conflicts.collectAsStateWithLifecycle()
    val online by sync.online.collectAsStateWithLifecycle()
    val account by sync.account.collectAsStateWithLifecycle()
    val navette by remember { companions.installed }.collectAsStateWithLifecycle(emptySet())
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<ImportOutcome?>(null) }
    var choosingUpload by remember { mutableStateOf(false) }

    PreferenceScreen(title = stringResource(R.string.sync_name), helpUrl = HELP) {
        item { Permissions() }
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.webdav_name),
                    summary = account?.let { stringResource(R.string.sync_account, it.user, it.url) } ?: stringResource(R.string.sync_account_missing),
                    icon = R.drawable.cloud_24px,
                    onClick = { backStack.add(WebDavSettingsRoute) },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.sync_folders)) {
                for (pair in config.pairs) {
                    val state = status[pair.name] ?: PairStatus()
                    Preference(
                        title = pair.name,
                        summary = pairLine(context, pair, state, conflicts[pair.name].orEmpty().size, online),
                        icon = pairIcon(pair, state, conflicts[pair.name].orEmpty().size),
                        onClick = { backStack.add(SyncPairRoute(pair.name)) },
                    )
                }
                Preference(
                    title = stringResource(R.string.sync_add), summary = stringResource(R.string.sync_add_summary),
                    icon = R.drawable.add_24px, enabled = account != null, onClick = { backStack.add(SyncPairEditRoute()) },
                )
                if (config.pairs.any { !it.paused }) Preference(
                    title = stringResource(R.string.sync_now), icon = R.drawable.sync_24px,
                    enabled = account != null && status.values.none { it.busy }, onClick = { sync.syncAll() },
                )
                if (config.pairs.isNotEmpty()) Preference(
                    title = stringResource(R.string.sync_activity), icon = R.drawable.history_24px,
                    onClick = { backStack.add(SyncJournalRoute()) },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.upload_name)) {
                Preference(
                    title = stringResource(R.string.upload_folder), summary = "/" + config.uploadFolder,
                    icon = R.drawable.cloud_upload_24px, enabled = account != null, onClick = { choosingUpload = true },
                )
            }
        }
        if (CompanionApp.Navette in navette || config.pairs.isEmpty()) item {
            PreferenceCategory(stringResource(R.string.sync_import_title)) {
                Preference(
                    title = stringResource(R.string.sync_import), summary = stringResource(R.string.sync_import_summary),
                    icon = R.drawable.cloud_download_24px, enabled = !importing && account != null,
                    onClick = {
                        importing = true
                        scope.launch {
                            try {
                                imported = sync.importFromNavette()
                            } finally {
                                importing = false
                            }
                        }
                    },
                )
                if (CompanionApp.Navette in navette && config.pairs.isNotEmpty()) Preference(
                    title = stringResource(R.string.sync_uninstall_navette), summary = stringResource(R.string.sync_uninstall_navette_summary),
                    icon = R.drawable.warning_24px,
                    onClick = {
                        // Android's page for the app, where it can be uninstalled.
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", companions.packageOf(CompanionApp.Navette), null))
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                        }
                    },
                )
            }
        }
    }
    imported?.let { ImportResult(it) { imported = null } }
    if (choosingUpload) RemoteFolderDialog(config.uploadFolder, onPick = { sync.setUploadFolder(it); choosingUpload = false }) { choosingUpload = false }
}

@Composable
private fun ImportResult(outcome: ImportOutcome, onDismiss: () -> Unit) {
    val text = when (outcome) {
        ImportOutcome.Missing -> stringResource(R.string.sync_import_missing)
        ImportOutcome.Silent -> stringResource(R.string.sync_import_silent)
        ImportOutcome.Empty -> stringResource(R.string.sync_import_empty)
        ImportOutcome.NoAccount -> stringResource(R.string.sync_account_missing)
        is ImportOutcome.Done -> importText(outcome.plan)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.cloud_download_24px), null) },
        title = { Text(stringResource(R.string.sync_import)) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}

@Composable
private fun importText(plan: ImportPlan): String {
    val lines = mutableListOf<String>()
    lines += if (plan.added.isEmpty()) stringResource(R.string.sync_import_none)
    else pluralStringResource(R.plurals.sync_import_added, plan.added.size, plan.added.size, plan.added.joinToString { it.name })
    plan.otherServer?.let { lines += stringResource(R.string.sync_import_other_server, it) }
    for (skipped in plan.skipped) lines += when (skipped.reason) {
        ImportPlan.Reason.AlreadyHere -> stringResource(R.string.sync_import_already, skipped.name)
        ImportPlan.Reason.OutsideAccount -> stringResource(R.string.sync_import_outside, skipped.name)
    }
    if (plan.added.isNotEmpty()) lines += stringResource(R.string.sync_import_next)
    return lines.joinToString("\n\n")
}

/** All files access, no battery restrictions and notifications, each with a banner until given; those without a text are not needed. */
@Composable
internal fun Permissions(
    @StringRes filesText: Int? = R.string.sync_permission_files,
    @StringRes batteryText: Int? = R.string.sync_permission_battery,
    @StringRes notificationsText: Int = R.string.sync_permission_notifications,
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose {}
    }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val files = remember(tick) { filesText == null || Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager() }
    val battery = remember(tick) { context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }
    val notifications = remember(tick) {
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    Column {
        if (!files && filesText != null) MissingPermissionBanner(Modifier.padding(bottom = 12.dp), stringResource(filesText), onClick = {
            open(context, Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null)))
        })
        if (!battery && batteryText != null) MissingPermissionBanner(Modifier.padding(bottom = 12.dp), stringResource(batteryText), onClick = {
            @Suppress("BatteryLife")
            open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null)))
        })
        if (!notifications) MissingPermissionBanner(Modifier.padding(bottom = 12.dp), stringResource(notificationsText), onClick = {
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        })
    }
}

private fun open(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
}

// ---------------------------------------------------------------- one pair

@Composable
fun SyncPairScreen(name: String) {
    val backStack = LocalBackStack.current
    val context = LocalContext.current
    val sync: FolderSync = koinInject()
    val config by sync.config.collectAsStateWithLifecycle()
    val status by sync.status.collectAsStateWithLifecycle()
    val conflicts by sync.conflicts.collectAsStateWithLifecycle()
    val online by sync.online.collectAsStateWithLifecycle()
    val log by sync.journal.entries.collectAsStateWithLifecycle()
    val pair = config.pairs.firstOrNull { it.name == name } ?: return
    val state = status[name] ?: PairStatus()
    val pending = conflicts[name].orEmpty()
    var removing by remember { mutableStateOf(false) }
    var forcing by remember { mutableStateOf(false) }
    var settle by remember { mutableStateOf<Pair<Conflict, Boolean>?>(null) }
    var choosing by remember { mutableStateOf<Conflict?>(null) }

    PreferenceScreen(title = pair.name, helpUrl = HELP) {
        item {
            PreferenceCategory {
                Preference(
                    title = stateTitle(context, pair, state, online),
                    summary = stateDetail(context, state),
                    icon = pairIcon(pair, state, pending.size),
                    onClick = {},
                )
                if (state.busy) LinearProgressIndicator(
                    progress = { state.fraction ?: 0f },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Preference(
                    title = stringResource(R.string.sync_now), icon = R.drawable.sync_24px,
                    enabled = !pair.paused && !state.busy, onClick = { sync.syncNow(name) },
                )
                Preference(
                    title = stringResource(if (pair.paused) R.string.sync_resume else R.string.sync_pause),
                    icon = if (pair.paused) R.drawable.play_arrow_24px else R.drawable.pause_24px,
                    onClick = { sync.setPaused(name, !pair.paused) },
                )
                if (state.state == PairStatus.State.Stopped) Preference(
                    title = stringResource(R.string.sync_force), summary = stringResource(R.string.sync_force_summary),
                    icon = R.drawable.bolt_24px, onClick = { forcing = true },
                )
            }
        }
        if (pending.isNotEmpty()) item {
            PreferenceCategory(pluralStringResource(R.plurals.sync_conflicts, pending.size, pending.size)) {
                for (conflict in pending) Preference(
                    title = conflict.copy.substringAfterLast('/'),
                    summary = stringResource(R.string.sync_conflict_of, conflict.original),
                    icon = R.drawable.file_copy_24px,
                    onClick = { choosing = conflict },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.sync_pair_settings)) {
                Preference(title = stringResource(R.string.sync_local), summary = shortPath(pair.local), icon = R.drawable.smartphone_24px, onClick = { backStack.add(SyncPairEditRoute(name)) })
                Preference(title = stringResource(R.string.sync_remote), summary = "/" + pair.remote, icon = R.drawable.cloud_24px, onClick = { backStack.add(SyncPairEditRoute(name)) })
                Preference(title = stringResource(R.string.sync_edit), icon = R.drawable.edit_24px, onClick = { backStack.add(SyncPairEditRoute(name)) })
                Preference(title = stringResource(R.string.shares_remove), icon = R.drawable.delete_24px, onClick = { removing = true })
            }
        }
        val mine = log.asReversed().filter { it.pair == name }
        item {
            PreferenceCategory(stringResource(R.string.sync_activity)) {
                if (mine.isEmpty()) Preference(title = stringResource(R.string.sync_activity_empty), enabled = false)
                for (entry in mine.take(8)) LogRow(entry, showPair = false)
                if (mine.size > 8) Preference(
                    title = stringResource(R.string.sync_activity_all), icon = R.drawable.history_24px,
                    onClick = { backStack.add(SyncJournalRoute(name)) },
                )
            }
        }
    }
    if (removing) Confirm(stringResource(R.string.sync_remove_title, pair.name), stringResource(R.string.sync_remove_text), onDismiss = { removing = false }) {
        backStack.removeLastOrNull()
        sync.removePair(name)
    }
    if (forcing) Confirm(stringResource(R.string.sync_force_title), stringResource(R.string.sync_force_text, state.error.substringBefore(". Check")), onDismiss = { forcing = false }) {
        sync.syncNow(name, force = true)
    }
    choosing?.let { conflict ->
        AlertDialog(
            onDismissRequest = { choosing = null },
            icon = { Icon(painterResource(R.drawable.file_copy_24px), null) },
            title = { Text(conflict.copy.substringAfterLast('/')) },
            text = { Text(stringResource(R.string.sync_conflict_explain, conflict.original.substringAfterLast('/'))) },
            confirmButton = { TextButton(onClick = { choosing = null; settle = conflict to true }) { Text(stringResource(R.string.sync_use_copy)) } },
            dismissButton = { TextButton(onClick = { choosing = null; settle = conflict to false }) { Text(stringResource(R.string.sync_keep_file)) } },
        )
    }
    settle?.let { (conflict, useCopy) ->
        val copy = conflict.copy.substringAfterLast('/')
        val original = conflict.original.substringAfterLast('/')
        Confirm(
            stringResource(if (useCopy) R.string.sync_use_copy else R.string.sync_keep_file),
            if (useCopy) stringResource(R.string.sync_use_copy_text, copy, original) else stringResource(R.string.sync_keep_file_text, original),
            onDismiss = { settle = null },
        ) { sync.resolve(name, conflict, useCopy) }
    }
}

// ---------------------------------------------------------------- add or edit a pair

/** /storage/emulated/0/Documents from the folder picker's content:// tree address. */
private fun treePath(uri: Uri): String? {
    val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
    val volume = id.substringBefore(':')
    val relative = id.substringAfter(':', "")
    val root = if (volume == "primary") Environment.getExternalStorageDirectory().path else "/storage/$volume"
    return if (relative.isEmpty()) root else "$root/$relative"
}

@Composable
fun SyncPairEditScreen(name: String) {
    val backStack = LocalBackStack.current
    val sync: FolderSync = koinInject()
    val config by sync.config.collectAsStateWithLifecycle()
    val existing = config.pairs.firstOrNull { it.name == name && name.isNotEmpty() }
    var pairName by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var local by rememberSaveable { mutableStateOf(existing?.local ?: "") }
    var remote by rememberSaveable { mutableStateOf(existing?.remote ?: "") }
    var interval by rememberSaveable { mutableStateOf((existing?.interval ?: 120).toString()) }
    var hidden by rememberSaveable { mutableStateOf(existing?.hidden ?: false) }
    var ignore by rememberSaveable { mutableStateOf(existing?.ignore?.joinToString(", ") ?: "") }
    var browsing by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(::treePath)?.let {
            local = it
            if (pairName.isBlank()) pairName = File(it).name
        }
    }
    val taken = pairName.trim() != existing?.name && config.pairs.any { it.name == pairName.trim() }
    val badName = pairName.isBlank() || '/' in pairName || taken
    val seconds = interval.toIntOrNull() ?: 0
    val valid = !badName && local.isNotBlank() && seconds >= 30

    PreferenceScreen(title = existing?.let { stringResource(R.string.sync_edit_title, it.name) } ?: stringResource(R.string.sync_add)) {
        item {
            PreferenceCategory(stringResource(R.string.sync_what)) {
                Preference(
                    title = stringResource(R.string.sync_local), summary = local.ifEmpty { null }?.let(::shortPath) ?: stringResource(R.string.sync_choose),
                    icon = R.drawable.smartphone_24px, onClick = { pick.launch(null) },
                )
                Preference(
                    title = stringResource(R.string.sync_remote), summary = "/$remote",
                    icon = R.drawable.cloud_24px, onClick = { browsing = true },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.sync_details)) {
                TextPreference(
                    title = stringResource(R.string.shares_label),
                    value = pairName,
                    summary = if (taken) stringResource(R.string.sync_name_taken) else pairName.ifEmpty { null },
                    onValueChanged = { pairName = it.trim() },
                )
                TextPreference(
                    title = stringResource(R.string.sync_interval),
                    value = interval,
                    summary = stringResource(R.string.sync_interval_summary, seconds),
                    onValueChanged = { interval = it.filter(Char::isDigit) },
                )
                TextPreference(
                    title = stringResource(R.string.sync_ignore),
                    value = ignore,
                    summary = ignore.ifBlank { stringResource(R.string.sync_ignore_summary) },
                    placeholder = "*.tmp, node_modules",
                    onValueChanged = { ignore = it },
                )
                SwitchPreference(
                    title = stringResource(R.string.sync_hidden), summary = stringResource(R.string.sync_hidden_summary),
                    value = hidden, onValueChanged = { hidden = it },
                )
            }
        }
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(if (existing == null) R.string.sync_start else R.string.sync_save),
                    icon = R.drawable.check_24px, enabled = valid,
                    onClick = {
                        val pair = SyncPair(
                            pairName.trim(), local, remote.trim('/'), seconds, hidden,
                            ignore.split(',').map { it.trim() }.filter { it.isNotEmpty() }, existing?.paused ?: false,
                        )
                        sync.savePair(existing?.name, pair)
                        backStack.removeLastOrNull()
                    },
                )
            }
        }
    }
    if (browsing) RemoteFolderDialog(remote, onPick = {
        remote = it
        if (pairName.isBlank() && it.isNotEmpty()) pairName = it.substringAfterLast('/')
        browsing = false
    }) { browsing = false }
}

/** Walks the folders of the WebDAV account, starting at [start]. */
@Composable
internal fun RemoteFolderDialog(start: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val sync: FolderSync = koinInject()
    var path by remember { mutableStateOf(start.trim('/')) }
    val folders by produceState<Result<List<String>>?>(null, path) {
        value = null
        value = runCatching { sync.remoteFolders(path) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.cloud_24px), null) },
        title = { Text(if (path.isEmpty()) "/" else path.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                if (path.isNotEmpty()) ListItem(
                    headlineContent = { Text(stringResource(R.string.sync_up_to, "/" + path.substringBeforeLast('/', ""))) },
                    leadingContent = { Icon(painterResource(R.drawable.arrow_back_24px), null) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.clickable { path = path.substringBeforeLast('/', "") },
                )
                val result = folders
                when {
                    result == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    result.isFailure -> Text(result.exceptionOrNull()?.message ?: "", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                    result.getOrThrow().isEmpty() -> Text(stringResource(R.string.sync_no_subfolders), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(result.getOrThrow()) { folder ->
                            ListItem(
                                headlineContent = { Text(folder.substringAfterLast('/')) },
                                leadingContent = { Icon(painterResource(R.drawable.folder_24px), null, tint = MaterialTheme.colorScheme.primary) },
                                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                                modifier = Modifier.clickable { path = folder },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(path) }) { Text(stringResource(R.string.sync_use_folder, "/$path")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

// ---------------------------------------------------------------- activity

@Composable
fun SyncJournalScreen(pair: String) {
    val sync: FolderSync = koinInject()
    val log by sync.journal.entries.collectAsStateWithLifecycle()
    val config by sync.config.collectAsStateWithLifecycle()
    val entries = remember(log, pair) { log.asReversed().filter { pair.isEmpty() || it.pair == pair } }
    val days = remember(entries) { entries.groupBy { DateUtils.isToday(it.time) to (it.time / DateUtils.DAY_IN_MILLIS) }.values.toList() }
    PreferenceScreen(title = if (pair.isEmpty()) stringResource(R.string.sync_activity) else pair) {
        if (entries.isEmpty()) item { PreferenceCategory { Preference(title = stringResource(R.string.sync_activity_empty), enabled = false) } }
        for (day in days.take(30)) item {
            val context = LocalContext.current
            PreferenceCategory(DateUtils.formatDateTime(context, day.first().time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY)) {
                for (entry in day.take(200)) LogRow(entry, showPair = pair.isEmpty() && config.pairs.size > 1)
            }
        }
    }
}

/** The icon of a log entry, and what happened to its file. */
internal fun logLook(entry: LogEntry): Pair<Int, Int> = when (entry.kind) {
    Event.Kind.Download -> R.drawable.cloud_download_24px to if (entry.created) R.string.sync_log_new_here else R.string.sync_log_updated_here
    Event.Kind.Upload -> R.drawable.cloud_upload_24px to if (entry.created) R.string.sync_log_new_there else R.string.sync_log_updated_there
    Event.Kind.DeletedHere -> R.drawable.delete_24px to R.string.sync_log_deleted_here
    Event.Kind.DeletedThere -> R.drawable.delete_24px to R.string.sync_log_deleted_there
    Event.Kind.Merged -> R.drawable.merge_24px to R.string.sync_log_merged
    Event.Kind.Conflict -> R.drawable.file_copy_24px to R.string.sync_log_conflict
    Event.Kind.Error -> R.drawable.error_24px to R.string.sync_log_error
    Event.Kind.Info -> R.drawable.info_24px to R.string.sync_log_info
}

@Composable
private fun LogRow(entry: LogEntry, showPair: Boolean) {
    val context = LocalContext.current
    val (icon, verb) = logLook(entry)
    val what = when {
        entry.kind == Event.Kind.Error || entry.kind == Event.Kind.Info -> entry.detail.ifEmpty { stringResource(verb) }
        else -> stringResource(verb)
    }
    val place = listOfNotNull(entry.pair.takeIf { showPair }, entry.path.substringBeforeLast('/', "").ifEmpty { null }).joinToString(" › ")
    val time = DateUtils.formatDateTime(context, entry.time, DateUtils.FORMAT_SHOW_TIME)
    Preference(
        title = entry.path.substringAfterLast('/').ifEmpty { entry.pair },
        summary = listOf(what, listOf(place, time).filter { it.isNotEmpty() }.joinToString(" · ")).joinToString("\n"),
        icon = {
            Icon(
                painterResource(icon), null,
                tint = if (entry.kind == Event.Kind.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        },
        onClick = {},
    )
}

// ---------------------------------------------------------------- shared

/** "Phone › Documents" for /storage/emulated/0/Documents. */
internal fun shortPath(path: String): String {
    val root = Environment.getExternalStorageDirectory().path
    return when {
        path == root -> "Phone"
        path.startsWith("$root/") -> "Phone › " + path.removePrefix("$root/").replace("/", " › ")
        else -> path
    }
}

internal fun pairIcon(pair: SyncPair, state: PairStatus, conflicts: Int): Int = when {
    pair.paused -> R.drawable.pause_24px
    state.failed || conflicts > 0 -> R.drawable.sync_problem_24px
    state.busy -> R.drawable.sync_24px
    else -> R.drawable.folder_24px
}

private fun ago(context: Context, time: Long): String =
    if (System.currentTimeMillis() - time < DateUtils.MINUTE_IN_MILLIS) context.getString(R.string.sync_just_now)
    else context.getString(R.string.sync_up_to_date_since, DateUtils.getRelativeTimeSpanString(time).toString())

private fun stateTitle(context: Context, pair: SyncPair, state: PairStatus, online: Boolean): String = when {
    pair.paused -> context.getString(R.string.sync_paused)
    state.state == PairStatus.State.Listing -> context.getString(R.string.sync_checking)
    state.state == PairStatus.State.Syncing -> context.getString(R.string.sync_progress, state.done + 1, state.total)
    state.state == PairStatus.State.Stopped -> context.getString(R.string.sync_stopped)
    state.state == PairStatus.State.Error -> context.getString(R.string.sync_failed)
    !online || state.state == PairStatus.State.Offline -> context.getString(R.string.sync_offline)
    state.lastSync == 0L -> context.getString(R.string.sync_not_yet)
    else -> ago(context, state.lastSync)
}

private fun stateDetail(context: Context, state: PairStatus): String? = when {
    state.state == PairStatus.State.Syncing -> state.path
    state.failed -> state.error
    else -> null
}?.ifEmpty { null }

/** The line under a pair in the list. */
private fun pairLine(context: Context, pair: SyncPair, state: PairStatus, conflicts: Int, online: Boolean): String {
    val line = if (state.failed) state.error.ifEmpty { stateTitle(context, pair, state, online) } else stateTitle(context, pair, state, online)
    val parts = listOf(line, "${shortPath(pair.local)}  ⇄  /${pair.remote}")
    return (if (conflicts > 0) listOf(context.resources.getQuantityString(R.plurals.sync_conflicts, conflicts, conflicts)) + parts else parts).joinToString("\n")
}
