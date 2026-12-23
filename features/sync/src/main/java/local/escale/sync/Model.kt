// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import local.navette.sync.Event
import local.navette.sync.Progress

/**
 * A folder on the phone kept in sync with a folder in the WebDAV account. From Navette for
 * Android's SyncPair; the account is Escale's one WebDAV login instead of Navette's own.
 */
data class SyncPair(
    val name: String,
    val local: String, // absolute path, e.g. /storage/emulated/0/Documents
    val remote: String, // relative to the account's folder, e.g. Documents; empty for the folder itself
    val interval: Int = 120, // seconds between checks for changes on the server
    val hidden: Boolean = false, // sync files and folders whose name starts with a dot
    val ignore: List<String> = emptyList(),
    val paused: Boolean = false,
)

/** The pairs, and the folder that "Upload to cloud" puts shared files in (relative to the account). */
data class SyncConfig(val pairs: List<SyncPair> = emptyList(), val uploadFolder: String = "Uploads")

/** The WebDAV address of [remote] under the account folder [account]. */
fun urlFor(account: String, remote: String): String =
    account.trimEnd('/') + "/" + remote.trim('/').split('/').filter { it.isNotEmpty() }.joinToString("/")

/** What a pair is doing, for the screens, the widget and the notification. */
data class PairStatus(
    val state: State = State.Idle,
    val lastSync: Long = 0,
    val error: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val path: String = "",
    val bytes: Long = 0, // of the file being moved now
    val size: Long = 0,
    val action: Progress.Action = Progress.Action.None,
) {
    /** The run's progress, counting the part of the current file already moved. */
    val fraction: Float?
        get() = if (total == 0) null else ((done + if (size > 0) bytes.toFloat() / size else 0f) / total).coerceIn(0f, 1f)

    val busy get() = state == State.Listing || state == State.Syncing
    val failed get() = state == State.Error || state == State.Stopped

    enum class State { Idle, Listing, Syncing, Error, Stopped, Paused, Offline }
}

/** One pair as the home screen shows it. */
data class SyncFolder(
    val name: String,
    val state: PairStatus.State,
    val error: String,
    /** When it last finished, in ms; 0 when not since Escale started. */
    val lastSync: Long,
    val done: Int,
    val total: Int,
    val conflicts: Int,
) {
    val busy get() = state == PairStatus.State.Listing || state == PairStatus.State.Syncing
    val failed get() = state == PairStatus.State.Error || state == PairStatus.State.Stopped
}

/** Every pair, for the sync widget and the line under the clock; [account] is false without a WebDAV login. */
data class SyncStatus(val account: Boolean, val online: Boolean, val folders: List<SyncFolder>) {
    val busy get() = folders.any { it.busy }
    val conflicts get() = folders.sumOf { it.conflicts }
    val failed get() = folders.filter { it.failed }
    val lastSync get() = folders.maxOfOrNull { it.lastSync } ?: 0L

    /** The folder to look at first: a failed one, then one with conflicts. */
    val troubled get() = failed.firstOrNull() ?: folders.firstOrNull { it.conflicts > 0 }
}

/** One line of the activity log. */
data class LogEntry(val id: Long, val time: Long, val pair: String, val kind: Event.Kind, val path: String, val detail: String, val created: Boolean)
