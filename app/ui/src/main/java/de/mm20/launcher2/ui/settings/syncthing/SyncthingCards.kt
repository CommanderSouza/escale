// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.content.Context
import de.mm20.launcher2.ui.R
import com.nutomic.syncthingandroid.model.CachedFolderStatus
import com.nutomic.syncthingandroid.model.Connection
import com.nutomic.syncthingandroid.model.Device
import com.nutomic.syncthingandroid.model.Folder
import com.nutomic.syncthingandroid.model.FolderStatus
import com.nutomic.syncthingandroid.model.SystemStatus
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.util.Util
import local.escale.syncthing.RunMode
import local.escale.syncthing.lastSync
import java.time.OffsetDateTime

/** How a state is coloured: the chip, the badge and the progress bar follow it. */
internal enum class Tone { Good, Busy, Waiting, Problem, Paused, Quiet }

/** What Syncthing itself is doing, for the top bar chip and the status card. */
internal enum class Service { Starting, Running, Stopped, Crashed }

internal data class FolderCard(
    val id: String,
    val label: String,
    val path: String,
    val type: String,
    val tone: Tone,
    val state: String,
    /** 0..1 while syncing, else null. */
    val progress: Float?,
    /** "1,204 / 1,210 files · 2.3 GB / 2.4 GB", empty while Syncthing does not run. */
    val summary: String,
    /** When it last became idle or finished a file, in ms; 0 when not known. */
    val lastSync: Long,
    val conflicts: Int,
    /** An error or invalid reason, shown in full under the card. */
    val problem: String,
    val paused: Boolean,
    val canOverride: Boolean,
    val canRevert: Boolean,
)

internal data class DeviceCard(
    val id: String,
    val name: String,
    val tone: Tone,
    val state: String,
    val progress: Float?,
    /** In ms; 0 for a device never seen. */
    val lastSeen: Long,
    val folders: List<String>,
    /** "1.2 MiB/s" while connected, else empty. */
    val download: String,
    val upload: String,
    val paused: Boolean,
)

internal data class StatusInfo(
    /** Why Syncthing runs or not, one plain sentence per line. */
    val reasons: List<String> = emptyList(),
    val uptime: String = "",
    val ram: String = "",
    val downloadRate: String = "",
    val downloadTotal: String = "",
    val uploadRate: String = "",
    val uploadTotal: String = "",
    /** "3/5", empty when not known. */
    val announce: String = "",
    val deviceId: String = "",
)

internal data class MainState(
    val service: Service = Service.Starting,
    val runMode: RunMode = RunMode.Follow,
    /** null while loading. */
    val folders: List<FolderCard>? = null,
    val devices: List<DeviceCard>? = null,
    val status: StatusInfo = StatusInfo(),
    /** 0..100 while something syncs, else null. */
    val totalProgress: Int? = null,
    val now: Long = System.currentTimeMillis(),
)

/** Turns Syncthing's models into what the main screen shows, with the rules of Syncthing-Fork's lists. */
internal object Cards {
    /**
     * If incoming plus outgoing bits per second top this, a device counts as syncing even when its
     * completion says 100.
     */
    private const val ACTIVE_SYNC_BITS_PER_SECOND = 50L * 1024 * 8

    fun folder(context: Context, folder: Folder, status: FolderStatus?, cached: CachedFolderStatus?): FolderCard {
        val label = folder.label.takeUnless { it.isNullOrEmpty() } ?: folder.id
        val base = FolderCard(
            id = folder.id, label = label, path = shortPath(context, folder.path), type = folder.type,
            tone = Tone.Quiet, state = "", progress = null, summary = "", lastSync = 0, conflicts = 0,
            problem = folder.invalid.orEmpty(), paused = folder.paused, canOverride = false, canRevert = false,
        )
        if (status == null || cached == null) {
            return if (folder.paused) base.copy(tone = Tone.Paused, state = context.getString(R.string.syncthing_state_paused)) else base
        }
        val needed = status.needFiles + status.needDirectories + status.needSymlinks + status.needDeletes
        val outOfSync = status.state == "idle" && needed > 0
        val canRevert = when (folder.type) {
            Constants.FOLDER_TYPE_RECEIVE_ONLY -> status.receiveOnlyTotalItems > 0
            Constants.FOLDER_TYPE_RECEIVE_ENCRYPTED -> status.receiveOnlyTotalItems - status.receiveOnlyChangedDeletes > 0
            else -> false
        }
        val completion = cached.completion.toInt().coerceIn(0, 100)
        val (tone, state) = when {
            outOfSync -> Tone.Problem to context.getString(R.string.syncthing_status_outofsync)
            status.errors > 0 -> Tone.Problem to context.getString(R.string.syncthing_state_failed_items, status.errors.toInt())
            folder.paused -> Tone.Paused to context.getString(R.string.syncthing_state_paused)
            else -> when (status.state) {
                "idle" -> when {
                    folder.deviceCount <= 1 -> Tone.Waiting to context.getString(R.string.syncthing_state_unshared)
                    canRevert -> Tone.Good to context.getString(R.string.syncthing_state_local_additions)
                    else -> Tone.Good to context.getString(R.string.syncthing_state_up_to_date)
                }
                "syncing" -> Tone.Busy to context.getString(R.string.syncthing_state_syncing, completion)
                "sync-preparing" -> Tone.Busy to context.getString(R.string.syncthing_state_sync_preparing)
                "scanning" -> Tone.Busy to context.getString(R.string.syncthing_state_scanning)
                "cleaning" -> Tone.Busy to context.getString(R.string.syncthing_state_cleaning)
                "scan-waiting" -> Tone.Waiting to context.getString(R.string.syncthing_state_scan_waiting)
                "sync-waiting" -> Tone.Waiting to context.getString(R.string.syncthing_state_sync_waiting)
                "clean-waiting" -> Tone.Waiting to context.getString(R.string.syncthing_state_clean_waiting)
                "error" -> Tone.Problem to context.getString(R.string.syncthing_state_error)
                "unknown" -> Tone.Problem to context.getString(R.string.syncthing_state_unknown)
                else -> Tone.Problem to status.state
            }
        }
        val problem = listOf(folder.invalid, status.invalid, status.error.takeIf { status.state == "error" })
            .filterNot { it.isNullOrEmpty() }.distinct().joinToString("\n")
        val summary = if (folder.paused) "" else buildString {
            append(context.resources.getQuantityString(R.plurals.syncthing_files, status.inSyncFiles.toInt(), status.inSyncFiles, status.globalFiles))
            append(" · ")
            append(context.getString(R.string.syncthing_folder_size_format,
                Util.readableFileSize(context, status.inSyncBytes.toDouble()), Util.readableFileSize(context, status.globalBytes.toDouble())))
        }
        return base.copy(
            tone = tone, state = state,
            progress = if (status.state == "syncing" && !folder.paused) completion / 100f else null,
            summary = summary,
            lastSync = lastSync(status.state, status.stateChanged, cached.lastItemFinishedTime),
            conflicts = cached.discoveredConflictFiles.size,
            problem = problem,
            canOverride = folder.type == Constants.FOLDER_TYPE_SEND_ONLY && outOfSync,
            canRevert = canRevert,
        )
    }

    /**
     * [connection], [completion] and [needBytes] are null while Syncthing does not run.
     * [lastSeen] is Syncthing's RFC 3339 time, empty when never seen.
     */
    fun device(
        context: Context, device: Device, folders: List<String>, lastSeen: String,
        connection: Connection?, completion: Int, needBytes: Double,
    ): DeviceCard {
        val seen = runCatching { OffsetDateTime.parse(lastSeen).toInstant().toEpochMilli() }.getOrDefault(0L)
        val base = DeviceCard(device.deviceID, device.displayName, Tone.Quiet, "", null, seen, folders, "", "", device.paused)
        return when {
            device.paused -> base.copy(tone = Tone.Paused, state = context.getString(R.string.syncthing_device_paused))
            connection == null -> base.copy(state = context.getString(R.string.syncthing_device_disconnected))
            connection.connected -> {
                val rates = base.copy(
                    download = Util.readableTransferRate(context, connection.inBits),
                    upload = Util.readableTransferRate(context, connection.outBits),
                )
                when {
                    completion < 100 -> rates.copy(tone = Tone.Busy, progress = completion / 100f,
                        state = context.getString(R.string.syncthing_device_syncing_percent_bytes, completion, Util.readableFileSize(context, needBytes)))
                    connection.inBits + connection.outBits >= ACTIVE_SYNC_BITS_PER_SECOND ->
                        rates.copy(tone = Tone.Busy, state = context.getString(R.string.syncthing_state_syncing_general))
                    else -> rates.copy(tone = Tone.Good, state = context.getString(R.string.syncthing_device_up_to_date))
                }
            }
            needBytes > 0 -> base.copy(tone = Tone.Waiting,
                state = context.getString(R.string.syncthing_device_disconnected_not_synced, Util.readableFileSize(context, needBytes)))
            else -> base.copy(state = context.getString(R.string.syncthing_device_disconnected))
        }
    }

    fun status(context: Context, reasons: String, system: SystemStatus?, total: Connection?, deviceId: String): StatusInfo {
        val lines = reasons.lines().map { it.trim().removePrefix("-").trim() }.filter { it.isNotEmpty() }
        if (system == null) return StatusInfo(reasons = lines, deviceId = deviceId)
        val announceTotal = system.discoveryMethods
        val announceUp = announceTotal - (system.discoveryErrors?.size ?: 0)
        // Rates under 1 KiB/s are discovery and index traffic, not worth showing.
        fun rate(bits: Long) = if (bits / 8 < 1024) Util.readableTransferRate(context, 0) else Util.readableTransferRate(context, bits)
        return StatusInfo(
            reasons = lines,
            uptime = uptime(system.uptime),
            ram = Util.readableFileSize(context, system.sys.toDouble()),
            downloadRate = total?.let { rate(it.inBits) }.orEmpty(),
            downloadTotal = total?.let { Util.readableFileSize(context, it.inBytesTotal.toDouble()) }.orEmpty(),
            uploadRate = total?.let { rate(it.outBits) }.orEmpty(),
            uploadTotal = total?.let { Util.readableFileSize(context, it.outBytesTotal.toDouble()) }.orEmpty(),
            announce = if (announceTotal == 0) "" else "$announceUp/$announceTotal",
            deviceId = deviceId,
        )
    }

    fun uptime(seconds: Long): String {
        val days = seconds / 86_400
        val hours = seconds % 86_400 / 3600
        val minutes = seconds % 3600 / 60
        return when {
            days > 0 -> "%dd %02dh %02dm".format(days, hours, minutes)
            hours > 0 -> "%dh %02dm".format(hours, minutes)
            else -> "%dm".format(minutes)
        }
    }

    /** The path as a person reads it: inside the phone's storage, without its root. */
    fun shortPath(context: Context, path: String?): String {
        if (path.isNullOrEmpty()) return ""
        val internal = "/storage/emulated/0"
        return when {
            path == internal -> internal
            path.startsWith("$internal/") -> path.removePrefix("$internal/")
            else -> path.replaceFirst(Regex("^/storage/([A-Za-z0-9]{4}-[A-Za-z0-9]{4})"), "SD $1")
                .replaceFirst("/" + context.packageName, "/…")
        }
    }
}
