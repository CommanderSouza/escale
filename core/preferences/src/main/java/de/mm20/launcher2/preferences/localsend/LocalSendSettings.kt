package de.mm20.launcher2.preferences.localsend

import de.mm20.launcher2.preferences.LauncherDataStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class LocalSendSettings internal constructor(
    private val launcherDataStore: LauncherDataStore,
) {
    val enabled
        get() = launcherDataStore.data.map { it.localSendEnabled }.distinctUntilChanged()

    fun setEnabled(enabled: Boolean) {
        launcherDataStore.update { it.copy(localSendEnabled = enabled) }
    }

    val alias
        get() = launcherDataStore.data.map { it.localSendAlias }.distinctUntilChanged()

    fun setAlias(alias: String) {
        launcherDataStore.update { it.copy(localSendAlias = alias.trim()) }
    }
}
