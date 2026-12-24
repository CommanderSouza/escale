// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.R
import local.escale.syncthing.RunMode
import com.nutomic.syncthingandroid.service.Constants

internal enum class Tab { Folders, Devices, Status }

/** What the main screen can ask for. The defaults do nothing, for previews and tests. */
internal data class MainActions(
    val addFolder: () -> Unit = {},
    val addDevice: () -> Unit = {},
    val editFolder: (String) -> Unit = {},
    val editDevice: (String) -> Unit = {},
    val rescanFolder: (String) -> Unit = {},
    val pauseFolder: (String, Boolean) -> Unit = { _, _ -> },
    val browseFolder: (String) -> Unit = {},
    val overrideFolder: (String) -> Unit = {},
    val revertFolder: (String) -> Unit = {},
    val pauseDevice: (String, Boolean) -> Unit = { _, _ -> },
    /** Shows a device's ID and QR code; this device's when null. */
    val showDeviceId: (String?) -> Unit = {},
    val copyDeviceId: () -> Unit = {},
    val rescanAll: () -> Unit = {},
    val setRunMode: (RunMode) -> Unit = {},
    val settings: () -> Unit = {},
    val webGui: () -> Unit = {},
    val recentChanges: () -> Unit = {},
    val log: () -> Unit = {},
    val restart: () -> Unit = {},
    val back: () -> Unit = {},
)

// ---------------------------------------------------------------- shared pieces

@Composable
private fun toneColors(tone: Tone): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    return when (tone) {
        Tone.Good -> c.tertiaryContainer to c.onTertiaryContainer
        Tone.Busy -> c.primaryContainer to c.onPrimaryContainer
        Tone.Waiting -> c.secondaryContainer to c.onSecondaryContainer
        Tone.Problem -> c.errorContainer to c.onErrorContainer
        Tone.Paused, Tone.Quiet -> c.surfaceDim to c.onSurfaceVariant
    }
}

/** A state on its colour, with the small corners of a chip. */
@Composable
private fun StateChip(text: String, tone: Tone, modifier: Modifier = Modifier) {
    val (container, content) = toneColors(tone)
    val animated by animateColorAsState(container, label = "chip")
    Surface(modifier, shape = MaterialTheme.shapes.small, color = animated, contentColor = content) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- the screen

@Composable
internal fun SyncthingMain(
    state: MainState, actions: MainActions, initialTab: Tab = Tab.Folders,
    /** What is missing for Syncthing to work, above everything else. */
    banners: @Composable () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    val running = state.service == Service.Running
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.syncthing_name), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(12.dp))
                        ServiceChip(state)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = actions.back) { Sym(R.drawable.arrow_back_24px, stringResource(R.string.syncthing_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                actions = {
                    if (tab == Tab.Folders && running && !state.folders.isNullOrEmpty()) {
                        IconButton(onClick = actions.rescanAll) {
                            Sym(R.drawable.sync_24px, stringResource(R.string.syncthing_activity_main_bottom_navigation_rescan_all))
                        }
                    }
                    MoreMenu { close ->
                        MenuItem(stringResource(R.string.syncthing_show_device_id), R.drawable.qr_code_2_24px) { close(); actions.showDeviceId(null) }
                        MenuItem(stringResource(R.string.syncthing_recent_changes_title), R.drawable.history_24px, running) { close(); actions.recentChanges() }
                        MenuItem(stringResource(R.string.syncthing_web_gui_title), R.drawable.public_24px, running) { close(); actions.webGui() }
                        MenuItem(stringResource(R.string.syncthing_open_log), R.drawable.description_24px) { close(); actions.log() }
                        MenuItem(stringResource(R.string.syncthing_restart), R.drawable.autorenew_24px, running) { close(); confirm = Confirm.Restart }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        MenuItem(stringResource(R.string.syncthing_settings_title), R.drawable.settings_24px) { close(); actions.settings() }
                    }
                },
                scrollBehavior = scroll,
            )
        },
        bottomBar = { Tabs(tab) { tab = it } },
        floatingActionButton = {
            when (tab) {
                Tab.Folders -> if (!state.folders.isNullOrEmpty()) AddButton(R.string.syncthing_add_folder, actions.addFolder)
                Tab.Devices -> if (!state.devices.isNullOrEmpty()) AddButton(R.string.syncthing_add_device, actions.addDevice)
                Tab.Status -> Unit
            }
        },
    ) { padding ->
        val folders = state.folders
        val devices = state.devices
        val fill = Modifier.fillMaxSize().padding(padding)
        when {
            tab == Tab.Folders && folders == null || tab == Tab.Devices && devices == null -> Loading(fill)
            tab == Tab.Folders && folders!!.isEmpty() -> Empty(banners, R.drawable.folder_24px, stringResource(R.string.syncthing_folders_empty_hint),
                stringResource(R.string.syncthing_add_folder), R.drawable.add_24px, fill, actions.addFolder)
            tab == Tab.Devices && devices!!.isEmpty() -> Empty(banners, R.drawable.devices_24px, stringResource(R.string.syncthing_devices_empty_hint),
                stringResource(R.string.syncthing_add_device), R.drawable.add_24px, fill, actions.addDevice)
            else -> key(tab) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(
                    start = 12.dp, end = 12.dp, top = padding.calculateTopPadding() + 12.dp,
                    // Room to scroll the last row clear of the add button.
                    bottom = padding.calculateBottomPadding() + if (tab == Tab.Status) 12.dp else 88.dp)) {
                    item(key = "banners") { banners() }
                    when (tab) {
                        Tab.Folders -> items(folders!!.size, key = { folders[it].id }) { index ->
                            FolderRow(folders[index], state.now, running, rowShape(index, folders.size), actions, { confirm = it },
                                Modifier.padding(bottom = 2.dp).animateItem())
                        }
                        Tab.Devices -> items(devices!!.size, key = { devices[it].id }) { index ->
                            DeviceRow(devices[index], state.now, rowShape(index, devices.size), actions, Modifier.padding(bottom = 2.dp).animateItem())
                        }
                        Tab.Status -> status(state, actions)
                    }
                }
            }
        }
    }

    confirm?.let { asked ->
        ConfirmDialog(asked, onDismiss = { confirm = null }) {
            confirm = null
            when (asked) {
                Confirm.Restart -> actions.restart()
                is Confirm.Override -> actions.overrideFolder(asked.folder)
                is Confirm.Revert -> actions.revertFolder(asked.folder)
            }
        }
    }
}

@Composable
private fun Empty(
    banners: @Composable () -> Unit, @DrawableRes icon: Int, text: String, button: String, @DrawableRes buttonIcon: Int,
    modifier: Modifier, onClick: () -> Unit,
) {
    Column(modifier) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)) { banners() }
        EmptyMessage(icon, text, button, buttonIcon, Modifier.fillMaxWidth().weight(1f), onClick)
    }
}

@Composable
private fun AddButton(@StringRes label: Int, onClick: () -> Unit) {
    FloatingActionButton(onClick = onClick, shape = MaterialTheme.shapes.large, containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Sym(R.drawable.add_24px, stringResource(label))
    }
}

/** The bottom navigation bar. Material's own always marks the tab with a pill; this mark follows the roundness. */
@Composable
private fun Tabs(selected: Tab, onSelect: (Tab) -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(color = c.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp).selectableGroup()) {
            for ((tab, icon, label) in listOf(
                Triple(Tab.Folders, R.drawable.folder_24px, R.string.syncthing_folders_fragment_title),
                Triple(Tab.Devices, R.drawable.devices_24px, R.string.syncthing_devices_fragment_title),
                Triple(Tab.Status, R.drawable.speed_24px, R.string.syncthing_status_fragment_title),
            )) {
                val on = tab == selected
                val mark by animateColorAsState(if (on) c.secondaryContainer else c.secondaryContainer.copy(alpha = 0f), label = "tab")
                Column(
                    Modifier.weight(1f).fillMaxHeight().selectable(on, role = Role.Tab, onClick = { onSelect(tab) }),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(56.dp, 32.dp).clip(MaterialTheme.shapes.large).background(mark), contentAlignment = Alignment.Center) {
                        Sym(icon, tint = if (on) c.onSecondaryContainer else c.onSurfaceVariant)
                    }
                    Text(stringResource(label), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium,
                        color = if (on) c.secondary else c.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

private sealed interface Confirm {
    data object Restart : Confirm
    data class Override(val folder: String) : Confirm
    data class Revert(val folder: String, val delete: Boolean) : Confirm
}

@Composable
private fun ConfirmDialog(asked: Confirm, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val (title, text) = when (asked) {
        Confirm.Restart -> stringResource(R.string.syncthing_dialog_confirm_restart) to null
        is Confirm.Override -> stringResource(R.string.syncthing_override_changes) to stringResource(R.string.syncthing_override_changes_question)
        is Confirm.Revert -> stringResource(if (asked.delete) R.string.syncthing_delete_unexpected_items else R.string.syncthing_revert_local_changes) to
            stringResource(R.string.syncthing_revert_local_changes_question)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** Running, starting, paused or crashed; while running, the total sync progress if something moves. */
@Composable
private fun ServiceChip(state: MainState) {
    val progress = state.totalProgress
    val (text, tone) = when (state.service) {
        Service.Running -> if (progress != null && progress < 100) "$progress%" to Tone.Busy
            else stringResource(R.string.syncthing_running) to Tone.Good
        Service.Starting -> stringResource(R.string.syncthing_starting) to Tone.Waiting
        Service.Stopped -> stringResource(R.string.syncthing_state_paused) to Tone.Paused
        Service.Crashed -> stringResource(R.string.syncthing_crashed) to Tone.Problem
    }
    StateChip(text, tone)
}

@Composable
private fun Loading(modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) { LoadingIndicator() }
}

/** A folder or device: its icon, name and a line about it, a menu, and its state below. */
@Composable
private fun ItemRow(
    @DrawableRes icon: Int, title: String, line: String, shape: Shape, modifier: Modifier, onClick: () -> Unit,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit, state: @Composable ColumnScope.() -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, color = c.surfaceBright) {
        Row(Modifier.padding(start = 8.dp, top = 12.dp, end = 4.dp, bottom = 16.dp)) {
            Box(Modifier.size(56.dp, 48.dp).padding(end = 8.dp), contentAlignment = Alignment.Center) { Sym(icon, tint = c.primary) }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(line, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MoreMenu(menu)
                }
                Column(Modifier.padding(end = 12.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = state)
            }
        }
    }
}

@Composable
private fun Detail(text: String, modifier: Modifier = Modifier, lines: Int = 1) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** Progress as a still wave: it moves only when the progress does, which spares the battery. */
@Composable
private fun ProgressWave(progress: Float) {
    LinearWavyProgressIndicator({ progress }, Modifier.fillMaxWidth(), waveSpeed = 0.dp)
}

// ---------------------------------------------------------------- folders

@DrawableRes
internal fun folderIcon(type: String) = when (type) {
    Constants.FOLDER_TYPE_RECEIVE_ENCRYPTED -> R.drawable.lock_24px
    Constants.FOLDER_TYPE_RECEIVE_ONLY -> R.drawable.download_24px
    Constants.FOLDER_TYPE_SEND_ONLY -> R.drawable.upload_24px
    else -> R.drawable.folder_24px
}

private fun ago(time: Long, now: Long): String =
    DateUtils.getRelativeTimeSpanString(time, now.coerceAtLeast(time), DateUtils.MINUTE_IN_MILLIS).toString()

@Composable
private fun FolderRow(folder: FolderCard, now: Long, running: Boolean, shape: Shape, actions: MainActions, confirm: (Confirm) -> Unit, modifier: Modifier) {
    ItemRow(folderIcon(folder.type), folder.label, folder.path, shape, modifier, { actions.editFolder(folder.id) }, menu = { close ->
        MenuItem(stringResource(R.string.syncthing_rescan), R.drawable.sync_24px, running && !folder.paused) { close(); actions.rescanFolder(folder.id) }
        if (folder.paused) {
            MenuItem(stringResource(R.string.syncthing_resume), R.drawable.play_arrow_24px) { close(); actions.pauseFolder(folder.id, false) }
        } else {
            MenuItem(stringResource(R.string.syncthing_pause), R.drawable.pause_24px) { close(); actions.pauseFolder(folder.id, true) }
        }
        MenuItem(stringResource(R.string.syncthing_open_file_manager), R.drawable.folder_open_24px) { close(); actions.browseFolder(folder.id) }
        MenuItem(stringResource(R.string.syncthing_edit), R.drawable.edit_24px) { close(); actions.editFolder(folder.id) }
    }) {
        if (folder.state.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateChip(folder.state, folder.tone)
                Spacer(Modifier.width(8.dp))
                when {
                    folder.lastSync > 0 -> Detail(stringResource(R.string.syncthing_synced_ago, ago(folder.lastSync, now)))
                    !folder.paused -> Detail(stringResource(R.string.syncthing_not_synced_yet))
                }
            }
        }
        folder.progress?.let { progress -> ProgressWave(progress) }
        if (folder.summary.isNotEmpty()) Detail(folder.summary)
        if (folder.conflicts > 0) {
            Notice(R.drawable.warning_24px, pluralStringResource(R.plurals.syncthing_conflicts, folder.conflicts, folder.conflicts))
        }
        if (folder.problem.isNotEmpty()) Notice(R.drawable.error_24px, folder.problem)
        if (folder.canOverride) {
            ContentButton(stringResource(R.string.syncthing_override_changes), R.drawable.upload_24px) { confirm(Confirm.Override(folder.id)) }
        }
        if (folder.canRevert) {
            val delete = folder.type == Constants.FOLDER_TYPE_RECEIVE_ENCRYPTED
            ContentButton(stringResource(if (delete) R.string.syncthing_delete_unexpected_items else R.string.syncthing_revert_local_changes),
                if (delete) R.drawable.delete_24px else R.drawable.restore_24px) { confirm(Confirm.Revert(folder.id, delete)) }
        }
    }
}

/** A line that asks for attention: an error or conflicts. */
@Composable
private fun Notice(@DrawableRes icon: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Sym(icon, null, Modifier.size(16.dp).padding(top = 1.dp), MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- devices

@Composable
private fun DeviceRow(device: DeviceCard, now: Long, shape: Shape, actions: MainActions, modifier: Modifier) {
    val line = if (device.download.isNotEmpty()) "↓ ${device.download}  ·  ↑ ${device.upload}" else
        stringResource(R.string.syncthing_device_last_seen, if (device.lastSeen > 0) ago(device.lastSeen, now) else stringResource(R.string.syncthing_device_last_seen_never))
    ItemRow(R.drawable.devices_24px, device.name, line, shape, modifier, { actions.editDevice(device.id) }, menu = { close ->
        if (device.paused) {
            MenuItem(stringResource(R.string.syncthing_resume), R.drawable.play_arrow_24px) { close(); actions.pauseDevice(device.id, false) }
        } else {
            MenuItem(stringResource(R.string.syncthing_pause), R.drawable.pause_24px) { close(); actions.pauseDevice(device.id, true) }
        }
        MenuItem(stringResource(R.string.syncthing_show_device_id), R.drawable.qr_code_2_24px) { close(); actions.showDeviceId(device.id) }
        MenuItem(stringResource(R.string.syncthing_edit), R.drawable.edit_24px) { close(); actions.editDevice(device.id) }
    }) {
        StateChip(device.state, device.tone)
        device.progress?.let { progress -> ProgressWave(progress) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sym(R.drawable.folder_24px, null, Modifier.size(16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Detail(device.folders.joinToString(", ").ifEmpty { stringResource(R.string.syncthing_device_state_unused) }, lines = 2)
        }
    }
}

// ---------------------------------------------------------------- status

/** As PreferenceCategory draws its title. */
@Composable
private fun GroupTitle(text: String) = Text(
    text, Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary,
)

private fun LazyListScope.status(state: MainState, actions: MainActions) {
    item(key = "service") { ServiceCard(state) }
    item(key = "mode") {
        GroupTitle(stringResource(R.string.syncthing_run_mode))
        RunModeButtons(state.runMode, actions.setRunMode)
    }
    val s = state.status
    if (state.service == Service.Running && s.uptime.isNotEmpty()) {
        item(key = "stats") {
            GroupTitle(stringResource(R.string.syncthing_statistics))
            Column(Modifier.clip(MaterialTheme.shapes.medium), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StatPair(
                    { Stat(R.drawable.timer_24px, stringResource(R.string.syncthing_uptime), s.uptime, "", it) },
                    { Stat(R.drawable.memory_24px, stringResource(R.string.syncthing_ram_usage), s.ram, "", it) },
                )
                StatPair(
                    { Stat(R.drawable.arrow_downward_24px, stringResource(R.string.syncthing_download_title), s.downloadRate,
                        stringResource(R.string.syncthing_total_amount, s.downloadTotal), it) },
                    { Stat(R.drawable.arrow_upward_24px, stringResource(R.string.syncthing_upload_title), s.uploadRate,
                        stringResource(R.string.syncthing_total_amount, s.uploadTotal), it) },
                )
                if (s.announce.isNotEmpty()) {
                    Stat(R.drawable.travel_explore_24px, stringResource(R.string.syncthing_discovery), s.announce,
                        stringResource(R.string.syncthing_discovery_servers), Modifier.fillMaxWidth())
                }
            }
        }
    }
    if (s.deviceId.isNotEmpty()) {
        item(key = "device") {
            GroupTitle(stringResource(R.string.syncthing_this_device))
            ThisDevice(s.deviceId, actions)
        }
    }
}

/** What Syncthing is doing, and why, on the state's colour. */
@Composable
private fun ServiceCard(state: MainState) {
    val c = MaterialTheme.colorScheme
    val (icon, title) = when (state.service) {
        Service.Running -> R.drawable.check_circle_24px to R.string.syncthing_status_title_running
        Service.Starting -> R.drawable.hourglass_top_24px to R.string.syncthing_status_title_starting
        Service.Stopped -> R.drawable.pause_circle_24px to R.string.syncthing_status_title_stopped
        Service.Crashed -> R.drawable.sync_problem_24px to R.string.syncthing_status_title_crashed
    }
    val (container, content) = when (state.service) {
        Service.Running -> c.primaryContainer to c.onPrimaryContainer
        Service.Starting -> c.secondaryContainer to c.onSecondaryContainer
        Service.Stopped -> c.surfaceBright to c.onSurface
        Service.Crashed -> c.errorContainer to c.onErrorContainer
    }
    val animated by animateColorAsState(container, label = "service")
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = animated, contentColor = content) {
        Row(Modifier.padding(start = 8.dp, end = 16.dp, top = 16.dp, bottom = 16.dp)) {
            Box(Modifier.width(56.dp).padding(end = 8.dp), contentAlignment = Alignment.Center) { Sym(icon) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                for (reason in state.status.reasons) Text(reason, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Follow the run conditions, always run, or stop: a connected button group like Escale's. */
@Composable
private fun RunModeButtons(mode: RunMode, onChange: (RunMode) -> Unit) {
    // One size for all three; a long word in a language or a big font wraps, and all grow together.
    val modes = listOf(
        RunMode.Follow to R.string.syncthing_run_mode_follow,
        RunMode.Always to R.string.syncthing_run_mode_always,
        RunMode.Stop to R.string.syncthing_run_mode_stop,
    )
    val outer = MaterialTheme.shapes.large as CornerBasedShape
    val inner = MaterialTheme.shapes.small as CornerBasedShape
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        modes.forEachIndexed { index, (value, label) ->
            val shape = when (index) {
                0 -> inner.copy(topStart = outer.topStart, bottomStart = outer.bottomStart)
                modes.lastIndex -> inner.copy(topEnd = outer.topEnd, bottomEnd = outer.bottomEnd)
                else -> inner
            }
            ToggleButton(
                checked = mode == value,
                onCheckedChange = { if (it) onChange(value) },
                modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).semantics { role = Role.RadioButton },
                shapes = ToggleButtonShapes(shape, inner, shape),
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceBright),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Text(stringResource(label), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Detail(
        stringResource(when (mode) {
            RunMode.Follow -> R.string.syncthing_run_mode_follow_hint
            RunMode.Always -> R.string.syncthing_run_mode_always_hint
            RunMode.Stop -> R.string.syncthing_run_mode_stop_hint
        }),
        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), lines = 3,
    )
}

@Composable
private fun StatPair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        first(Modifier.weight(1f).fillMaxHeight())
        second(Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun Stat(@DrawableRes icon: Int, label: String, value: String, detail: String, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Surface(modifier, shape = MaterialTheme.shapes.extraSmall, color = c.surfaceBright) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Sym(icon, null, Modifier.size(20.dp), c.primary)
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(value, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Detail(detail)
        }
    }
}

@Composable
private fun ThisDevice(id: String, actions: MainActions) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceBright) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.syncthing_device_id), style = MaterialTheme.typography.titleMedium)
            Text(id, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace)
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ContentButton(stringResource(R.string.syncthing_copy), R.drawable.content_copy_24px, Modifier.weight(1f), onClick = actions.copyDeviceId)
                ContentButton(stringResource(R.string.syncthing_qr_code), R.drawable.qr_code_2_24px, Modifier.weight(1f)) { actions.showDeviceId(null) }
            }
        }
    }
}
