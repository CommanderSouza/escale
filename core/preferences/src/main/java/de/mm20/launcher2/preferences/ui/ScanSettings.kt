package de.mm20.launcher2.preferences.ui

import de.mm20.launcher2.preferences.LauncherDataStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class ScanSettings internal constructor(private val dataStore: LauncherDataStore) {
    /** The scan button in the search bar. */
    val button
        get() = dataStore.data.map { it.scanButton }.distinctUntilChanged()

    fun setButton(shown: Boolean) {
        dataStore.update { it.copy(scanButton = shown) }
    }

    val history
        get() = dataStore.data.map { it.scanHistory }.distinctUntilChanged()

    fun setHistory(kept: Boolean) {
        dataStore.update { it.copy(scanHistory = kept) }
    }
}
