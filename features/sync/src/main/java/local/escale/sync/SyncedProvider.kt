// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import android.os.Bundle
import local.escale.integrations.ForFiles
import org.koin.core.component.inject

/** Tells Files which folders on the phone are kept in sync, and how that goes, and syncs one when asked (docs/integrations.md). */
class SyncedProvider : ForFiles() {
    private val folderSync: FolderSync by inject()

    override fun answer(method: String, arg: String?): Bundle? = when (method) {
        "synced" -> {
            val pairs = folderSync.config.value.pairs
            val status = folderSync.status.value
            fun of(pair: SyncPair) = status[pair.name] ?: PairStatus()
            Bundle().apply {
                putStringArray("names", pairs.map { it.name }.toTypedArray())
                putStringArray("folders", pairs.map { it.local }.toTypedArray())
                putStringArray("remotes", pairs.map { it.remote }.toTypedArray())
                putStringArray("states", pairs.map { of(it).state.name }.toTypedArray())
                putStringArray("errors", pairs.map { of(it).error }.toTypedArray())
                putLongArray("synced", pairs.map { of(it).lastSync }.toLongArray())
                putIntArray("conflicts", pairs.map { folderSync.conflicts.value[it.name].orEmpty().size }.toIntArray())
            }
        }
        "sync" -> Bundle().apply {
            val pair = folderSync.config.value.pairs.find { it.name == arg && !it.paused }
            // Files is on the screen, so the service may start now if it had to wait
            if (pair != null) { folderSync.ensureRunning(); folderSync.syncNow(pair.name) }
            putBoolean("done", pair != null)
        }
        else -> null
    }
}
