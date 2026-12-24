// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.nutomic.syncthingandroid.SyncthingApp
import com.nutomic.syncthingandroid.http.PostRequest
import com.nutomic.syncthingandroid.model.DiskEvent
import com.nutomic.syncthingandroid.model.Folder
import com.nutomic.syncthingandroid.model.FolderStatus
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.service.RestApi
import com.nutomic.syncthingandroid.service.SyncthingService
import com.nutomic.syncthingandroid.util.ConfigRouter
import com.nutomic.syncthingandroid.util.ConfigXml
import com.nutomic.syncthingandroid.util.PermissionUtil
import java.io.File
import java.io.IOException
import java.time.OffsetDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** The run mode buttons, in the order of Constants.BTNSTATE_*. */
enum class RunMode { Follow, Always, Stop }

enum class StartOutcome { Started, RelaisInstalled, NoFileAccess, Failed }

/** What the widget and the clock show. */
data class SyncthingStatus(
    val enabled: Boolean = false,
    val running: Boolean = false,
    /** Stopped by hand, whatever the run conditions say. */
    val paused: Boolean = false,
    val folders: List<FolderInfo> = emptyList(),
    val devices: List<DeviceInfo> = emptyList(),
    /** The last files that changed, newest first. */
    val recent: List<FileInfo> = emptyList(),
) {
    data class FileInfo(val path: String, val folder: String, val time: Long)

    data class FolderInfo(
        val name: String,
        /** Syncthing's own state (`idle`, `scanning`, `syncing`...), or `paused` and `error`. */
        val state: String,
        val error: String,
        /** When it last became idle or finished a file, in ms; 0 when not known. */
        val lastSync: Long,
        val completion: Int,
        val needBytes: Long,
    ) {
        val failed get() = state == "error" || state == "unknown"

        /** Syncing, scanning or waiting for either. */
        val busy get() = !failed && state != "idle" && state != "paused"
    }

    data class DeviceInfo(val name: String, val connected: Boolean, val completion: Int)
}

/** What an import brought along. */
class ImportResult(
    val deviceId: String,
    val folders: Int,
    val devices: Int,
    /** Folders whose files Android deletes together with Relais. */
    val insideRelais: List<String>,
    /** Folders that are not there now; they start paused. */
    val missing: List<String>,
)

/** Syncthing's service, config and REST API as the screens may use them, on [SyncthingThread] only. */
class SyncthingEngine internal constructor(val context: Context) {
    val preferences: SharedPreferences = SyncthingApp.preferences(context)
    val service: SyncthingService? get() = SyncthingService.current()

    /** Null unless Syncthing runs and has told its config. */
    val api: RestApi?
        get() = service?.takeIf { it.currentState == SyncthingService.State.ACTIVE }?.api?.takeIf { it.isConfigLoaded }

    /** Reads and writes the config through the REST API while Syncthing runs, else in its file. */
    val config = ConfigRouter(context)

    val isSetUp: Boolean get() = Constants.getConfigFile(context).exists()

    /** Waits while Syncthing starts: it would overwrite what is written into the file meanwhile. */
    suspend fun settled() {
        withTimeoutOrNull(60_000) {
            while (service?.currentState == SyncthingService.State.STARTING) delay(250)
        }
    }

    /** Sends [request] to the REST API; null when Syncthing does not run or does not answer. */
    suspend fun <T : Any> ask(timeout: Long = 30_000, request: RestApi.(answer: (T?) -> Unit) -> Unit): T? {
        val api = api ?: return null
        return withTimeoutOrNull(timeout) {
            suspendCancellableCoroutine { continuation ->
                api.request { if (continuation.isActive) continuation.resume(it) }
            }
        }
    }

    fun rescan(folder: String) {
        val api = api ?: return
        PostRequest(context, api.url, PostRequest.URI_DB_SCAN, api.apiKey, mapOf("folder" to folder), null, null)
    }

    /** Sends one of SyncthingService.ACTION_* to the service, which does nothing when it is not there. */
    fun command(action: String, folder: String? = null) =
        SyncthingService.command(Intent(action).putExtra(SyncthingService.EXTRA_FOLDER_ID, folder))

    val deviceId: String get() = preferences.getString(Constants.PREF_LOCAL_DEVICE_ID, null).orEmpty()

    /** Takes away the notification that offered a device or folder. */
    fun answered(notification: Int) {
        if (notification != 0) SyncthingApp.notifications(context).cancelConsentNotification(notification)
    }

    /** Tells the service to look at its run conditions again. */
    fun conditionsChanged() {
        service?.evaluateRunConditions()
        SyncthingControl.changed()
    }

    var runMode: RunMode
        get() = when (preferences.getInt(Constants.PREF_BTNSTATE_FORCE_START_STOP, Constants.BTNSTATE_NO_FORCE_START_STOP)) {
            Constants.BTNSTATE_FORCE_START -> RunMode.Always
            Constants.BTNSTATE_FORCE_STOP -> RunMode.Stop
            else -> RunMode.Follow
        }
        set(mode) {
            preferences.edit().putInt(Constants.PREF_BTNSTATE_FORCE_START_STOP, when (mode) {
                RunMode.Follow -> Constants.BTNSTATE_NO_FORCE_START_STOP
                RunMode.Always -> Constants.BTNSTATE_FORCE_START
                RunMode.Stop -> Constants.BTNSTATE_FORCE_STOP
            }).commit()
            if (service == null) SyncthingControl.startService(context) else conditionsChanged()
        }
}

/**
 * Syncthing inside Escale, the only door the rest of Escale uses. Creating it does nothing, and
 * while it is turned off there is no service, thread, notification or receiver.
 */
class Syncthing(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** On the thread the service lives on; [work] must not block it for long. */
    suspend fun <T> use(work: suspend SyncthingEngine.() -> T): T =
        withContext(SyncthingThread.dispatcher) { SyncthingEngine(context).work() }

    suspend fun isEnabled(): Boolean = withContext(Dispatchers.IO) { SyncthingControl.isEnabled(context) }

    val enabled: Flow<Boolean> = SyncthingControl.changes.map { SyncthingControl.isEnabled(context) }
        .distinctUntilChanged().flowOn(Dispatchers.IO)

    /** Starts the service if Syncthing is on and the service is not there, for example after a crash. */
    fun ensureRunning() {
        scope.launch { if (SyncthingService.current() == null) SyncthingControl.startService(context) }
    }

    /** Turns Syncthing on, with new keys and an empty config the first time. */
    suspend fun turnOn(): StartOutcome {
        val outcome = use {
            when {
                RelaisGuard.isInstalled(context) -> StartOutcome.RelaisInstalled
                !PermissionUtil.haveStoragePermission(context) -> StartOutcome.NoFileAccess
                else -> try {
                    if (!isSetUp) ConfigXml(context).generateConfig()
                    StartOutcome.Started
                } catch (e: Exception) {
                    Log.e(TAG, "Could not set Syncthing up", e)
                    StartOutcome.Failed
                }
            }
        }
        if (outcome == StartOutcome.Started) withContext(Dispatchers.IO) {
            SyncthingControl.setEnabled(context, true)
            SyncthingControl.startService(context)
        }
        return outcome
    }

    suspend fun turnOff() {
        withContext(Dispatchers.IO) { SyncthingControl.setEnabled(context, false) }
        context.stopService(Intent(context, SyncthingService::class.java))
        // The engine ends on the thread; whoever waits for this may touch its files.
        withTimeoutOrNull(60_000) { while (SyncthingService.current() != null) delay(100) }
        use { }
    }

    /** Pausing stops Syncthing, resuming lets it follow its run conditions again. */
    suspend fun setPaused(paused: Boolean) = use { runMode = if (paused) RunMode.Stop else RunMode.Follow }

    /** Rescans every folder; false when Syncthing does not run. */
    suspend fun syncNow(): Boolean = use { api?.rescanAll() != null }

    /** Follows Syncthing, at most once a second, for the widget and the clock. */
    val status: Flow<SyncthingStatus> = flow {
        var recent = emptyList<SyncthingStatus.FileInfo>()
        var asked = 0L
        SyncthingControl.changes.collect {
            emit(if (isEnabled()) use {
                val now = SystemClock.elapsedRealtime()
                if (api != null && (asked == 0L || now - asked > 5000)) {
                    asked = now
                    recentFiles()?.let { recent = it }
                }
                status(recent)
            } else SyncthingStatus())
            delay(1000)
        }
    }.distinctUntilChanged()

    private suspend fun SyncthingEngine.recentFiles(): List<SyncthingStatus.FileInfo>? =
        ask<List<DiskEvent>>(3000) { getDiskEvents(20, it) }
            ?.filter { it.data.type == "file" && it.data.action != "deleted" }
            ?.distinctBy { it.data.folder to it.data.path }?.take(3)
            ?.map { SyncthingStatus.FileInfo(it.data.path, it.data.label.orEmpty().ifEmpty { it.data.folder.orEmpty() }, lastSync("", "", it.time)) }

    private fun SyncthingEngine.status(recent: List<SyncthingStatus.FileInfo>): SyncthingStatus {
        val api = api
        val paused = runMode == RunMode.Stop
        if (api == null) return SyncthingStatus(enabled = true, paused = paused)
        return SyncthingStatus(
            enabled = true, running = true, paused = paused,
            folders = api.folders.map { folder ->
                val (status, cached) = api.getFolderStatus(folder.id)
                SyncthingStatus.FolderInfo(
                    name = folder.toString(),
                    state = state(folder, status),
                    error = error(folder, status),
                    lastSync = lastSync(status.state, status.stateChanged, cached.lastItemFinishedTime),
                    completion = cached.completion.toInt().coerceIn(0, 100),
                    needBytes = status.needBytes,
                )
            },
            devices = api.getDevices(false).map {
                SyncthingStatus.DeviceInfo(
                    it.displayName, api.getRemoteDeviceStatus(it.deviceID).connected,
                    api.getRemoteDeviceCompletion(it.deviceID).coerceIn(0, 100),
                )
            },
            recent = recent,
        )
    }

    // ------------------------------------------------------------ export and import

    /**
     * Takes over the setup in [uri], an export of Relais or Syncthing-Fork, and leaves Syncthing
     * off. Nothing changes unless the whole file is good.
     * @throws BackupException
     */
    suspend fun import(uri: Uri, password: String): ImportResult {
        val setup = withContext(Dispatchers.IO) {
            val input = try {
                context.contentResolver.openInputStream(uri)
            } catch (e: Exception) {
                throw BackupException(BackupException.Problem.NotAnExport, e)
            } ?: throw BackupException(BackupException.Problem.NotAnExport)
            SyncthingBackup.read(input.buffered(), password.toCharArray())
        }
        turnOff()
        return use { install(setup) }
    }

    /** Writes this phone's setup to [uri], encrypted with [password]. */
    suspend fun export(uri: Uri, password: String) {
        val (files, preferences) = use {
            SyncthingBackup.FILES.map { File(Constants.getHomeDir(context), it) }.filter { it.exists() }
                .associate { it.name to it.readBytes() } to preferences.all.filterKeys(SyncthingBackup::isKept)
        }
        withContext(Dispatchers.IO) {
            val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write to $uri")
            output.use { SyncthingBackup.write(it, password.toCharArray(), files, preferences) }
        }
    }

    /** Deletes the identity, config, index and settings. The synced folders stay as they are. */
    suspend fun forget() {
        turnOff()
        use {
            Constants.getHomeDir(context).deleteRecursively()
            preferences.edit().clear().commit()
        }
        SyncthingControl.changed()
    }

    private companion object {
        const val TAG = "Syncthing"
    }
}

/** Replaces the setup on disk. The new files are complete before the old ones go. */
internal fun SyncthingEngine.install(setup: SyncthingSetup): ImportResult {
    val home = Constants.getHomeDir(context)
    val fresh = File(home.parentFile, "syncthing-import")
    val old = File(home.parentFile, "syncthing-old")
    try {
        fresh.deleteRecursively()
        if (!fresh.mkdirs()) throw IOException("Cannot create $fresh")
        for ((name, content) in setup.files) File(fresh, name).apply {
            createNewFile()
            setReadable(false, false)
            setReadable(true, true)
            writeBytes(content)
        }
        // Before the files change hands, so that a crash in between cannot start an unchecked folder.
        val editor = preferences.edit().clear()
        for ((key, value) in setup.preferences) when (value) {
            is Boolean -> editor.putBoolean(key, value)
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
        editor.putBoolean(Constants.PREF_CHECK_FOLDERS_AT_START, true)
        editor.putString(Constants.PREF_LOCAL_DEVICE_ID, setup.deviceId)
        if (!editor.commit()) throw IOException("Cannot save the settings")
        old.deleteRecursively()
        home.renameTo(old)
        if (!fresh.renameTo(home)) {
            old.renameTo(home)
            throw IOException("Cannot move the files into place")
        }
    } finally {
        fresh.deleteRecursively()
        old.deleteRecursively()
    }
    SyncthingControl.changed()
    val folders = config.getFolders(null)
    return ImportResult(
        setup.deviceId, setup.folders, setup.devices,
        insideRelais = folders.filter { isInsideRelais(it.path) }.map { it.toString() },
        missing = folders.filter { !it.paused && FolderCheck.isMissing(it) }.map { it.toString() },
    )
}

internal fun isInsideRelais(path: String?): Boolean =
    path != null && Regex("/Android/(data|media)/local\\.relais\\.android(\\.debug)?(/|$)").containsMatchIn(path)

private fun state(folder: Folder, status: FolderStatus) = when {
    folder.paused -> "paused"
    status.errors > 0 || status.state == "error" || !folder.invalid.isNullOrEmpty() -> "error"
    else -> status.state
}

private fun error(folder: Folder, status: FolderStatus): String = when {
    !folder.invalid.isNullOrEmpty() -> folder.invalid
    status.error.isNotEmpty() -> status.error
    status.errors > 0 -> "${status.errors} failed items"
    else -> ""
}

/**
 * When a folder last became idle, else when its last file was done, in ms; 0 when not known.
 * Syncthing gives both times as RFC 3339 text.
 */
fun lastSync(state: String, stateChanged: String, lastItemFinished: String): Long {
    val time = if (state == "idle" && stateChanged.isNotEmpty()) stateChanged else lastItemFinished
    return runCatching { OffsetDateTime.parse(time).toInstant().toEpochMilli() }.getOrDefault(0L)
}
