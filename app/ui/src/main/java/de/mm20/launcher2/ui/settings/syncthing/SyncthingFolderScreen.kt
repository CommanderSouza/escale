// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import androidx.activity.compose.BackHandler
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.navigation3.runtime.NavKey
import com.nutomic.syncthingandroid.model.Folder
import com.nutomic.syncthingandroid.model.FolderIgnoreList
import com.nutomic.syncthingandroid.model.SharedWithDevice
import com.nutomic.syncthingandroid.service.Constants
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.feed.Confirm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import local.escale.syncthing.FolderCheck
import local.escale.syncthing.Syncthing
import local.escale.syncthing.SyncthingEngine
import local.escale.syncthing.SyncthingOffer
import org.koin.compose.koinInject
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.random.Random

/** Adds a folder when [id] is empty, else edits it. [offer] is what another device wants to share. */
@Serializable
data class SyncthingFolderRoute(val id: String = "", val offer: String? = null) : NavKey

/** A device a folder can be shared with, or a folder a device can have. */
internal data class Choice(val id: String, val name: String)

/** What the folder screen edits. The rest of a folder's settings stay as they are. */
@Serializable
internal data class FolderForm(
    val id: String = "",
    val label: String = "",
    val path: String = "",
    val type: String = Constants.FOLDER_TYPE_SEND_RECEIVE,
    val watch: Boolean = true,
    val paused: Boolean = false,
    val order: String = "random",
    val ignoreDelete: Boolean = false,
    /** Empty for none, else Syncthing's name of the kind. */
    val versioning: String = "trashcan",
    val versioningParams: Map<String, String> = mapOf("cleanoutDays" to "14"),
    val versionsPath: String = "",
    /** The devices it is shared with, and the password it is encrypted with for each, or nothing. */
    val shared: Map<String, String> = emptyMap(),
    val conditions: Boolean = false,
    /** Null until read. */
    val ignore: String? = null,
) {
    fun param(key: String, otherwise: String = "0") = versioningParams[key]?.takeIf { it.isNotBlank() } ?: otherwise
    fun withParam(key: String, value: String) = copy(versioningParams = versioningParams + (key to value))

    fun applyTo(folder: Folder) {
        folder.id = id
        folder.label = label.trim()
        folder.path = path
        folder.type = type
        folder.fsWatcherEnabled = watch
        folder.paused = paused
        folder.order = order
        folder.ignoreDelete = ignoreDelete
        val before = folder.versioning
        folder.versioning = Folder.Versioning().apply {
            type = versioning
            fsPath = if (versioning.isEmpty()) "" else versionsPath
            fsType = before?.fsType?.takeIf { it.isNotEmpty() } ?: "basic"
            cleanupIntervalS = before?.cleanupIntervalS ?: 3600
            val known = VERSIONING_PARAMS[versioning].orEmpty()
            for (key in known) params[key] = param(key, if (key == "keep") "5" else if (key == "command") "" else "0")
        }
    }

    companion object {
        /** The settings of each kind of versioning. */
        val VERSIONING_PARAMS = mapOf(
            "trashcan" to listOf("cleanoutDays", "maxSize"),
            "simple" to listOf("keep", "cleanoutDays", "maxSize"),
            "staggered" to listOf("maxAge", "maxSize"),
            "external" to listOf("command"),
        )

        fun of(folder: Folder, conditions: Boolean) = FolderForm(
            id = folder.id, label = folder.label.orEmpty(), path = folder.path.orEmpty(), type = folder.type,
            watch = folder.fsWatcherEnabled, paused = folder.paused,
            order = folder.order.orEmpty().ifEmpty { "random" }, ignoreDelete = folder.ignoreDelete,
            versioning = folder.versioning?.type.orEmpty(), versioningParams = folder.versioning?.params.orEmpty().toMap(),
            versionsPath = folder.versioning?.fsPath.orEmpty().ifEmpty { folder.versioning?.params?.get("versionsPath").orEmpty() },
            shared = folder.sharedWithDevices.associate { it.deviceID to it.encryptionPassword.orEmpty() },
            conditions = conditions,
        )

        fun randomId(): String {
            val letters = ('a'..'z') + ('0'..'9')
            fun part() = String(CharArray(5) { letters[Random.nextInt(letters.size)] })
            return part() + "-" + part()
        }

        val Saver: Saver<FolderForm?, String> = Saver(
            save = { form -> form?.let { Json.encodeToString(serializer(), it) } },
            restore = { Json.decodeFromString(serializer(), it) },
        )
    }
}

/** Shares [folder] with exactly the devices of [shared], keeping who introduced them. */
internal fun share(folder: Folder, known: Collection<String>, shared: Map<String, String>) {
    for (id in known) {
        val password = shared[id]
        val existing = folder.getDevice(id)
        when {
            password == null -> folder.removeDevice(id)
            existing != null -> existing.encryptionPassword = password
            else -> folder.addDevice(SharedWithDevice().apply { deviceID = id; encryptionPassword = password })
        }
    }
}

private suspend fun SyncthingEngine.ignoreList(folder: Folder): String? = withTimeoutOrNull(10_000) {
    suspendCancellableCoroutine { continuation ->
        config.getFolderIgnoreList(api, folder) { list: FolderIgnoreList? ->
            if (continuation.isActive) continuation.resume(list?.ignore.orEmpty().joinToString("\n"))
        }
    }
}

@Composable
fun SyncthingFolderScreen(id: String, offerText: String?) {
    val backStack = LocalBackStack.current
    val context = LocalContext.current
    val syncthing: Syncthing = koinInject()
    val scope = rememberCoroutineScope()
    val offer = remember(offerText) { SyncthingOffer.decode(offerText) }
    val isNew = id.isEmpty() && offer?.newFolder != false
    var form by rememberSaveable(stateSaver = FolderForm.Saver) { mutableStateOf(null) }
    var saved by rememberSaveable(stateSaver = FolderForm.Saver) { mutableStateOf(null) }
    var saving by remember { mutableStateOf(false) }
    val devices by produceState(emptyList<Choice>()) {
        value = syncthing.use { config.getDevices(api, false).map { Choice(it.deviceID, it.displayName) } }
    }

    LaunchedEffect(Unit) {
        if (form != null) return@LaunchedEffect
        val wanted = id.ifEmpty { offer?.folder.orEmpty() }
        val loaded = syncthing.use {
            settled()
            offer?.let { answered(it.notification) }
            if (isNew) null else config.getFolders(api).firstOrNull { it.id == wanted }?.let { folder ->
                val key = Constants.PREF_OBJECT_PREFIX_FOLDER + folder.id
                FolderForm.of(folder, preferences.getBoolean(Constants.DYN_PREF_OBJECT_CUSTOM_SYNC_CONDITIONS(key), false)).copy(ignore = ignoreList(folder))
            }
        }
        if (!isNew && loaded == null) { // deleted meanwhile
            backStack.removeLastOrNull()
            return@LaunchedEffect
        }
        val start = loaded ?: FolderForm(
            id = wanted.ifEmpty { FolderForm.randomId() }, label = offer?.folderLabel.orEmpty().trim(),
            type = if (offer?.receiveEncrypted == true) Constants.FOLDER_TYPE_RECEIVE_ENCRYPTED else Constants.FOLDER_TYPE_SEND_RECEIVE,
        )
        saved = start
        form = offer?.let { start.copy(shared = start.shared + (it.device to start.shared[it.device].orEmpty())) } ?: start
    }

    val shown = form
    if (shown == null) {
        PreferenceScreen(title = "") {}
        return
    }
    FolderScreen(
        shown, isNew, changed = shown != saved, saving, devices,
        // Android 10 gives apps no way to write to a card by its path.
        canWrite = produceState(true, shown.path) {
            value = shown.path.isEmpty() || withContext(Dispatchers.IO) { FolderCheck.canWrite(shown.path) }
        }.value,
        onChange = { form = it },
        onLeave = { backStack.removeLastOrNull() },
        onConditions = { backStack.add(SyncthingConditionsRoute(Constants.PREF_OBJECT_PREFIX_FOLDER + shown.id, shown.label)) },
        onAddDevice = { backStack.add(SyncthingDeviceRoute()) },
        onRemove = {
            scope.launch {
                syncthing.use {
                    settled()
                    config.removeFolder(api, shown.id)
                    conditionsChanged()
                }
                backStack.removeLastOrNull()
            }
        },
        onSave = {
            val problem = when {
                shown.id.isBlank() -> R.string.syncthing_folder_id_required
                shown.label.isBlank() -> R.string.syncthing_folder_label_required
                shown.path.isBlank() -> R.string.syncthing_folder_path_required
                else -> null
            }
            if (problem != null) toast(context, problem) else {
                saving = true
                scope.launch {
                    val done = syncthing.use {
                        settled()
                        val all = config.getFolders(api)
                        val existing = all.firstOrNull { it.id == shown.id }
                        if (isNew && existing != null) return@use false
                        val folder = existing ?: Folder().apply { minDiskFree = Folder.MinDiskFree() }
                        shown.applyTo(folder)
                        share(folder, (devices.map { it.id } + shown.shared.keys).distinct(), shown.shared)
                        if (existing == null) {
                            FolderCheck.create(folder)
                            config.addFolder(api, folder)
                        } else {
                            val key = Constants.PREF_OBJECT_PREFIX_FOLDER + folder.id
                            preferences.edit().putBoolean(Constants.DYN_PREF_OBJECT_CUSTOM_SYNC_CONDITIONS(key), shown.conditions).apply()
                            val ignore = shown.ignore
                            if (ignore != null && ignore != saved?.ignore) config.postFolderIgnoreList(api, folder, ignore.split("\n").toTypedArray())
                            config.updateFolder(api, folder)
                        }
                        conditionsChanged()
                        true
                    }
                    saving = false
                    if (done) backStack.removeLastOrNull() else toast(context, R.string.syncthing_folder_id_taken)
                }
            }
        },
    )
}

@Composable
internal fun FolderScreen(
    form: FolderForm, isNew: Boolean, changed: Boolean, saving: Boolean, devices: List<Choice>, canWrite: Boolean,
    onChange: (FolderForm) -> Unit, onLeave: () -> Unit, onConditions: () -> Unit, onAddDevice: () -> Unit, onRemove: () -> Unit, onSave: () -> Unit,
) {
    val context = LocalContext.current
    var picking by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val leave = { if (changed) leaving = true else onLeave() }
    BackHandler(enabled = changed) { leaving = true }

    PreferenceScreen(
        title = stringResource(if (isNew) R.string.syncthing_create_folder else R.string.syncthing_edit_folder), helpUrl = HELP, onBack = leave,
        topBarActions = { SaveAndRemove(isNew, saving, onSave) { removing = true } },
    ) {
        item {
            PreferenceCategory {
                Field(stringResource(R.string.syncthing_folder_label), form.label, { onChange(form.copy(label = it)) })
                Field(stringResource(R.string.syncthing_folder_id), form.id, { onChange(form.copy(id = it.trim())) }, enabled = isNew)
                Preference(
                    title = stringResource(R.string.syncthing_directory),
                    summary = if (form.path.isEmpty()) stringResource(R.string.syncthing_directory_hint) else Cards.shortPath(context, form.path),
                    icon = R.drawable.folder_24px, enabled = isNew, onClick = { picking = "path" },
                )
                val types = folderTypes()
                if (!canWrite) Preference(
                    title = stringResource(R.string.syncthing_folder_type), summary = stringResource(R.string.syncthing_folder_path_readonly),
                    icon = R.drawable.upload_24px, enabled = false,
                ) else ListPreference(
                    title = stringResource(R.string.syncthing_folder_type), icon = folderIcon(form.type),
                    summary = types.first { it.second == form.type }.first + "\n" + stringResource(folderTypeHint(form.type)),
                    // An existing folder cannot become encrypted, nor an encrypted one anything else.
                    items = types.filter { isNew || it.second != Constants.FOLDER_TYPE_RECEIVE_ENCRYPTED },
                    enabled = isNew || form.type != Constants.FOLDER_TYPE_RECEIVE_ENCRYPTED,
                    value = form.type, onValueChanged = { onChange(form.copy(type = it)) },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_devices)) {
                for (device in devices) Shared(device, form.shared) { onChange(form.copy(shared = it)) }
                if (devices.isEmpty()) Preference(
                    title = stringResource(R.string.syncthing_add_device), summary = stringResource(R.string.syncthing_no_devices_yet),
                    icon = R.drawable.add_24px, onClick = onAddDevice,
                )
            }
        }
        item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.syncthing_folder_fileWatcher), summary = stringResource(R.string.syncthing_folder_fileWatcherDescription),
                    icon = R.drawable.visibility_24px, value = form.watch, onValueChanged = { onChange(form.copy(watch = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_folder_pause), icon = R.drawable.pause_24px,
                    value = form.paused, onValueChanged = { onChange(form.copy(paused = it)) },
                )
                if (!isNew) Conditions(form.conditions, { onChange(form.copy(conditions = it)) }, onConditions)
            }
        }
        item { Versioning(form, onChange) { picking = "versions" } }
        item {
            PreferenceCategory(stringResource(R.string.syncthing_category_advanced)) {
                if (form.type != Constants.FOLDER_TYPE_SEND_ONLY) ListPreference(
                    title = stringResource(R.string.syncthing_pull_order), icon = R.drawable.sort_24px,
                    items = listOf(
                        stringResource(R.string.syncthing_pull_order_type_random) to "random",
                        stringResource(R.string.syncthing_pull_order_type_alphabetic) to "alphabetic",
                        stringResource(R.string.syncthing_pull_order_type_smallestFirst) to "smallestFirst",
                        stringResource(R.string.syncthing_pull_order_type_largestFirst) to "largestFirst",
                        stringResource(R.string.syncthing_pull_order_type_oldestFirst) to "oldestFirst",
                        stringResource(R.string.syncthing_pull_order_type_newestFirst) to "newestFirst",
                    ),
                    value = form.order, onValueChanged = { onChange(form.copy(order = it)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.syncthing_folder_ignore_delete_caption), summary = stringResource(R.string.syncthing_folder_ignore_delete_description),
                    icon = R.drawable.delete_24px, value = form.ignoreDelete, onValueChanged = { onChange(form.copy(ignoreDelete = it)) },
                )
                if (!isNew && form.ignore != null) Field(
                    stringResource(R.string.syncthing_ignore_patterns), form.ignore, { onChange(form.copy(ignore = it)) },
                    enabled = canWrite, singleLine = false, mono = true, support = stringResource(R.string.syncthing_ignore_patterns_hint),
                )
            }
        }
    }
    picking?.let { what ->
        LocalFolderDialog(if (what == "path") form.path else form.versionsPath, onPick = {
            onChange(if (what == "path") form.copy(path = it) else form.copy(versionsPath = it))
            picking = null
        }) { picking = null }
    }
    if (removing) Confirm(stringResource(R.string.syncthing_remove_folder), stringResource(R.string.syncthing_remove_folder_confirm), { removing = false }, onRemove)
    if (leaving) Confirm(stringResource(R.string.syncthing_edit_folder), stringResource(R.string.syncthing_dialog_discard_changes), { leaving = false }, onLeave)
}

@Composable
internal fun SaveAndRemove(isNew: Boolean, saving: Boolean, onSave: () -> Unit, onRemove: () -> Unit) {
    if (!isNew) IconButton(onClick = onRemove, enabled = !saving) { Sym(R.drawable.delete_24px, stringResource(R.string.shares_remove)) }
    IconButton(onClick = onSave, enabled = !saving) { Sym(R.drawable.check_24px, stringResource(R.string.save)) }
}

@Composable
internal fun Conditions(on: Boolean, onChange: (Boolean) -> Unit, onEdit: () -> Unit) {
    SwitchPreference(
        title = stringResource(R.string.syncthing_custom_sync_conditions_title), summary = stringResource(R.string.syncthing_custom_sync_conditions_description),
        icon = R.drawable.rule_24px, value = on, onValueChanged = onChange,
    )
    if (on) Preference(title = stringResource(R.string.syncthing_custom_sync_conditions_dialog), icon = R.drawable.tune_24px, onClick = onEdit)
}

/** Whether something is shared, and the password it is encrypted with when the other side is not trusted. */
@Composable
internal fun Shared(choice: Choice, shared: Map<String, String>, onChange: (Map<String, String>) -> Unit) {
    val password = shared[choice.id]
    SwitchPreference(
        title = choice.name, value = password != null,
        onValueChanged = { onChange(if (it) shared + (choice.id to "") else shared - choice.id) },
    )
    if (password != null) FieldRow {
        PasswordField(stringResource(R.string.syncthing_deviceEncryptionPasswordHint), password) { onChange(shared + (choice.id to it)) }
    }
}

@Composable
private fun folderTypes() = listOf(
    stringResource(R.string.syncthing_folder_type_sendreceive) to Constants.FOLDER_TYPE_SEND_RECEIVE,
    stringResource(R.string.syncthing_folder_type_sendonly) to Constants.FOLDER_TYPE_SEND_ONLY,
    stringResource(R.string.syncthing_folder_type_receiveonly) to Constants.FOLDER_TYPE_RECEIVE_ONLY,
    stringResource(R.string.syncthing_folder_type_receive_encrypted) to Constants.FOLDER_TYPE_RECEIVE_ENCRYPTED,
)

private fun folderTypeHint(type: String) = when (type) {
    Constants.FOLDER_TYPE_SEND_ONLY -> R.string.syncthing_folder_type_sendonly_description
    Constants.FOLDER_TYPE_RECEIVE_ONLY -> R.string.syncthing_folder_type_receiveonly_description
    Constants.FOLDER_TYPE_RECEIVE_ENCRYPTED -> R.string.syncthing_folder_type_receive_encrypted_description
    else -> R.string.syncthing_folder_type_sendreceive_description
}

@Composable
private fun Versioning(form: FolderForm, onChange: (FolderForm) -> Unit, onPickPath: () -> Unit) {
    val context = LocalContext.current
    PreferenceCategory(stringResource(R.string.syncthing_file_versioning)) {
        ListPreference(
            title = stringResource(R.string.syncthing_versioning_type), icon = R.drawable.history_24px,
            items = listOf(
                stringResource(R.string.syncthing_none).trim() to "",
                stringResource(R.string.syncthing_versioning_type_trashcan) to "trashcan",
                stringResource(R.string.syncthing_versioning_type_simple) to "simple",
                stringResource(R.string.syncthing_versioning_type_staggered) to "staggered",
                stringResource(R.string.syncthing_versioning_type_external) to "external",
            ),
            value = form.versioning, onValueChanged = { onChange(form.copy(versioning = it)) },
        )
        val number = KeyboardType.Number
        fun digits(text: String) = text.filter(Char::isDigit).take(6)
        if (form.versioning == "simple") Field(
            stringResource(R.string.syncthing_keep_versions), form.versioningParams["keep"] ?: "5",
            { onChange(form.withParam("keep", digits(it))) }, keyboard = number, support = stringResource(R.string.syncthing_keep_versions_description),
        )
        if (form.versioning == "simple" || form.versioning == "trashcan") Field(
            stringResource(R.string.syncthing_cleanout_after), form.versioningParams["cleanoutDays"] ?: "0",
            { onChange(form.withParam("cleanoutDays", digits(it))) }, keyboard = number, support = stringResource(R.string.syncthing_cleanout_after_description),
        )
        if (form.versioning == "staggered") Field(
            stringResource(R.string.syncthing_maximum_age), form.versioningParams["maxAge"]?.toLongOrNull()?.let { TimeUnit.SECONDS.toDays(it).toString() } ?: "",
            { text -> onChange(form.withParam("maxAge", digits(text).toLongOrNull()?.let { TimeUnit.DAYS.toSeconds(it).toString() }.orEmpty())) },
            keyboard = number, support = stringResource(R.string.syncthing_maximum_age_description),
        )
        if (form.versioning == "external") Field(
            stringResource(R.string.syncthing_command), form.versioningParams["command"].orEmpty(), { onChange(form.withParam("command", it)) },
            mono = true, support = stringResource(R.string.syncthing_external_versioning_description),
        )
        if ("maxSize" in FolderForm.VERSIONING_PARAMS[form.versioning].orEmpty()) {
            var text by rememberSaveable(form.versioning) { mutableStateOf(mebibytes(form.param("maxSize"))) }
            Field(
                stringResource(R.string.syncthing_versioning_max_size), text,
                { typed ->
                    text = typed
                    onChange(form.withParam("maxSize", bytes(typed)))
                }, keyboard = KeyboardType.Decimal, support = stringResource(R.string.syncthing_versioning_max_size_description),
            )
        }
        if (form.versioning.isNotEmpty() && form.versioning != "external") Preference(
            title = stringResource(R.string.syncthing_versions_path),
            summary = if (form.versionsPath.isEmpty()) stringResource(R.string.syncthing_versions_path_default) else Cards.shortPath(context, form.versionsPath),
            icon = R.drawable.folder_24px, onClick = onPickPath,
            controls = if (form.versionsPath.isEmpty()) null else {
                { IconButton(onClick = { onChange(form.copy(versionsPath = "")) }) { Sym(R.drawable.close_24px, stringResource(R.string.syncthing_versions_path_default)) } }
            },
        )
    }
}

private val MEBIBYTE = BigDecimal(1024 * 1024)

/** Bytes as the MiB a person types; empty for no limit. */
internal fun mebibytes(bytes: String): String {
    val value = bytes.toLongOrNull()?.takeIf { it > 0 } ?: return "0"
    return BigDecimal(value).divide(MEBIBYTE, 6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
}

/** What a person typed as MiB, in bytes; 0, no limit, when it is not a number. */
internal fun bytes(mebibytes: String): String {
    val value = mebibytes.trim().replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return "0"
    val bytes = value.multiply(MEBIBYTE).setScale(0, RoundingMode.HALF_UP)
    return if (bytes > BigDecimal(Long.MAX_VALUE)) Long.MAX_VALUE.toString() else bytes.toPlainString()
}
