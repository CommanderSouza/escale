// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import com.nutomic.syncthingandroid.model.Device
import com.nutomic.syncthingandroid.model.DiscoveredDevice
import com.nutomic.syncthingandroid.service.Constants
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.scan.ScanActivity
import de.mm20.launcher2.ui.settings.feed.Confirm
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import local.escale.syncthing.Syncthing
import local.escale.syncthing.SyncthingOffer
import org.koin.compose.koinInject

/** Adds a device when [id] is empty, else edits it. [offer] is one that wants to connect. */
@Serializable
data class SyncthingDeviceRoute(val id: String = "", val offer: String? = null) : NavKey

/** What the device screen edits. The rest of a device's settings stay as they are. */
@Serializable
internal data class DeviceForm(
    val id: String = "",
    val name: String = "",
    val addresses: String = DYNAMIC,
    val compression: String = "metadata",
    val introducer: Boolean = false,
    val autoAccept: Boolean = false,
    val paused: Boolean = false,
    val untrusted: Boolean = false,
    /** The folders it has, and the password each is encrypted with for it, or nothing. */
    val folders: Map<String, String> = emptyMap(),
    val conditions: Boolean = false,
) {
    fun applyTo(device: Device) {
        device.deviceID = id.trim()
        device.name = name.trim()
        device.addresses = parseAddresses(addresses)
        device.compression = compression
        device.introducer = introducer
        device.autoAcceptFolders = autoAccept
        device.paused = paused
        device.untrusted = untrusted
    }

    companion object {
        const val DYNAMIC = "dynamic"

        fun of(device: Device, folders: Map<String, String>, conditions: Boolean) = DeviceForm(
            device.deviceID, device.name.orEmpty(), device.addresses.orEmpty().joinToString().ifEmpty { DYNAMIC },
            device.compression ?: "metadata", device.introducer, device.autoAcceptFolders, device.paused, device.untrusted, folders, conditions,
        )

        val Saver: Saver<DeviceForm?, String> = Saver(
            save = { form -> form?.let { Json.encodeToString(serializer(), it) } },
            restore = { Json.decodeFromString(serializer(), it) },
        )
    }
}

/** Addresses separated by commas, semicolons or spaces; Syncthing finds the device itself when there are none. */
internal fun parseAddresses(text: String): List<String> =
    text.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }.ifEmpty { listOf(DeviceForm.DYNAMIC) }

/** A device seen on this network. */
internal data class Seen(val id: String, val addresses: String)

@Composable
fun SyncthingDeviceScreen(id: String, offerText: String?) {
    val backStack = LocalBackStack.current
    val context = LocalContext.current
    val syncthing: Syncthing = koinInject()
    val scope = rememberCoroutineScope()
    val offer = remember(offerText) { SyncthingOffer.decode(offerText) }
    val isNew = id.isEmpty()
    var form by rememberSaveable(stateSaver = DeviceForm.Saver) { mutableStateOf(null) }
    var saved by rememberSaveable(stateSaver = DeviceForm.Saver) { mutableStateOf(null) }
    var saving by remember { mutableStateOf(false) }
    var folders by remember { mutableStateOf(emptyList<Choice>()) }
    var connection by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(Unit) {
        val loaded = syncthing.use {
            settled()
            offer?.let { answered(it.notification) }
            val all = config.getFolders(api)
            folders = all.map { Choice(it.id, it.toString()) }
            connection = api?.takeIf { !isNew }?.getRemoteDeviceStatus(id)?.takeIf { !it.at.isNullOrEmpty() }?.let { it.address.orEmpty() to it.clientVersion.orEmpty() }
            config.getDevices(api, false).firstOrNull { it.deviceID == id }?.let { device ->
                val shared = all.mapNotNull { folder -> folder.getDevice(id)?.let { folder.id to it.encryptionPassword.orEmpty() } }.toMap()
                val key = Constants.PREF_OBJECT_PREFIX_DEVICE + device.deviceID
                DeviceForm.of(device, shared, preferences.getBoolean(Constants.DYN_PREF_OBJECT_CUSTOM_SYNC_CONDITIONS(key), false))
            }
        }
        if (form != null) return@LaunchedEffect
        if (!isNew && loaded == null) { // deleted meanwhile
            backStack.removeLastOrNull()
            return@LaunchedEffect
        }
        saved = loaded ?: DeviceForm()
        form = loaded ?: DeviceForm(id = offer?.device.orEmpty(), name = offer?.deviceName.orEmpty())
    }
    // Null while Syncthing does not run, as only it can look.
    val seen by produceState<List<Seen>?>(null, isNew) {
        while (isNew) {
            value = syncthing.use {
                ask<Map<String, DiscoveredDevice>> { getDiscoveredDevices(it) }?.let { found ->
                    val known = config.getDevices(api, true).map { it.deviceID }.toSet()
                    found.filterKeys { it !in known }.map { (key, device) -> Seen(key, device.addresses.orEmpty().joinToString()) }
                }
            }
            delay(5000)
        }
    }

    val shown = form
    if (shown == null) {
        PreferenceScreen(title = "") {}
        return
    }
    DeviceScreen(
        shown, isNew, changed = shown != saved, saving, folders, seen, connection,
        onChange = { form = it },
        onLeave = { backStack.removeLastOrNull() },
        onConditions = { backStack.add(SyncthingConditionsRoute(Constants.PREF_OBJECT_PREFIX_DEVICE + shown.id, shown.name)) },
        onRemove = {
            scope.launch {
                syncthing.use {
                    settled()
                    config.removeDevice(api, shown.id)
                    conditionsChanged()
                }
                backStack.removeLastOrNull()
            }
        },
        onSave = {
            val device = Device().also(shown::applyTo)
            val problem = when {
                shown.id.isBlank() -> R.string.syncthing_device_id_required
                !device.checkDeviceID() -> R.string.syncthing_device_id_invalid
                !device.checkDeviceAddresses() -> R.string.syncthing_device_addresses_invalid
                else -> null
            }
            if (problem != null) toast(context, problem) else {
                saving = true
                scope.launch {
                    syncthing.use {
                        settled()
                        val target = config.getDevices(api, false).firstOrNull { it.deviceID == device.deviceID } ?: device
                        shown.applyTo(target)
                        config.updateDevice(api, target)
                        for (folder in config.getFolders(api)) {
                            val password = shown.folders[folder.id]
                            if (password == folder.getDevice(target.deviceID)?.encryptionPassword) continue
                            share(folder, listOf(target.deviceID), if (password == null) emptyMap() else mapOf(target.deviceID to password))
                            config.updateFolder(api, folder)
                        }
                        val key = Constants.PREF_OBJECT_PREFIX_DEVICE + target.deviceID
                        if (!isNew) preferences.edit().putBoolean(Constants.DYN_PREF_OBJECT_CUSTOM_SYNC_CONDITIONS(key), shown.conditions).apply()
                        conditionsChanged()
                    }
                    saving = false
                    backStack.removeLastOrNull()
                }
            }
        },
    )
}

@Composable
internal fun DeviceScreen(
    form: DeviceForm, isNew: Boolean, changed: Boolean, saving: Boolean, folders: List<Choice>, seen: List<Seen>?, connection: Pair<String, String>?,
    onChange: (DeviceForm) -> Unit, onLeave: () -> Unit, onConditions: () -> Unit, onRemove: () -> Unit, onSave: () -> Unit,
) {
    val context = LocalContext.current
    var removing by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf(false) }
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringExtra("SCAN_RESULT")?.trim()
        if (result.resultCode == Activity.RESULT_OK && !text.isNullOrEmpty()) onChange(form.copy(id = text.removePrefix("syncthing://")))
    }
    val leave = { if (changed) leaving = true else onLeave() }
    BackHandler(enabled = changed) { leaving = true }

    PreferenceScreen(
        title = stringResource(if (isNew) R.string.syncthing_add_device else R.string.syncthing_edit_device), helpUrl = HELP, onBack = leave,
        topBarActions = { SaveAndRemove(isNew, saving, onSave) { removing = true } },
    ) {
        item {
            PreferenceCategory {
                if (isNew) Field(
                    stringResource(R.string.syncthing_device_id), form.id, { onChange(form.copy(id = it)) }, singleLine = false, mono = true,
                    trailing = {
                        IconButton(onClick = { scan.launch(Intent(context, ScanActivity::class.java).setAction("com.google.zxing.client.android.SCAN")) }) {
                            Sym(R.drawable.qr_code_scanner_24px, stringResource(R.string.syncthing_scan_qr_code))
                        }
                    },
                ) else Preference(
                    title = stringResource(R.string.syncthing_device_id), summary = form.id, icon = R.drawable.qr_code_2_24px, onClick = { code = true },
                )
                Field(stringResource(R.string.syncthing_device_name), form.name, { onChange(form.copy(name = it)) })
                Field(
                    stringResource(R.string.syncthing_addresses), form.addresses, { onChange(form.copy(addresses = it)) },
                    singleLine = false, support = stringResource(R.string.syncthing_addresses_hint),
                )
            }
        }
        if (isNew && form.id.isBlank()) item {
            PreferenceCategory(stringResource(R.string.syncthing_discovered_devices)) {
                when {
                    seen == null -> Preference(title = stringResource(R.string.syncthing_discovery_needs_running), enabled = false)
                    seen.isEmpty() -> Preference(title = stringResource(R.string.syncthing_discovery_empty), enabled = false)
                    else -> for (device in seen) Preference(
                        title = device.id.take(23) + "…", summary = device.addresses, icon = R.drawable.devices_24px, onClick = { onChange(form.copy(id = device.id)) },
                    )
                }
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_folders)) {
                for (folder in folders) Shared(folder, form.folders) { onChange(form.copy(folders = it)) }
                if (folders.isEmpty()) Preference(title = stringResource(R.string.syncthing_no_folders_yet), enabled = false)
            }
        }
        item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_pause_device), icon = R.drawable.pause_24px,
                    value = form.paused, onValueChanged = { onChange(form.copy(paused = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_autoAcceptFolders), icon = R.drawable.check_circle_24px,
                    value = form.autoAccept, onValueChanged = { onChange(form.copy(autoAccept = it)) },
                )
                if (!isNew) Conditions(form.conditions, { onChange(form.copy(conditions = it)) }, onConditions)
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_advanced)) {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_introducer), summary = stringResource(R.string.syncthing_introducer_hint),
                    icon = R.drawable.group_24px, value = form.introducer, onValueChanged = { onChange(form.copy(introducer = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_untrusted_device), summary = stringResource(R.string.syncthing_untrusted_device_explanation),
                    icon = R.drawable.lock_24px, value = form.untrusted, onValueChanged = { onChange(form.copy(untrusted = it)) },
                )
                ListPreference(
                    title = stringResource(R.string.syncthing_compression), icon = R.drawable.folder_zip_24px,
                    items = listOf(
                        stringResource(R.string.syncthing_compress_always) to "always",
                        stringResource(R.string.syncthing_compress_metadata) to "metadata",
                        stringResource(R.string.syncthing_compress_never) to "never",
                    ),
                    value = form.compression, onValueChanged = { onChange(form.copy(compression = it)) },
                )
            }
        }
        if (connection != null) item {
            PreferenceCategory {
                Preference(title = stringResource(R.string.syncthing_current_address), summary = connection.first, icon = R.drawable.lan_24px)
                Preference(title = stringResource(R.string.syncthing_version_title), summary = connection.second, icon = R.drawable.info_24px)
            }
        }
    }
    if (code) DeviceIdDialog(ShownDevice(form.name, form.id)) { code = false }
    if (removing) Confirm(stringResource(R.string.syncthing_remove_device), stringResource(R.string.syncthing_remove_device_confirm), { removing = false }, onRemove)
    if (leaving) Confirm(stringResource(R.string.syncthing_edit_device), stringResource(R.string.syncthing_dialog_discard_changes), { leaving = false }, onLeave)
}
