package de.mm20.launcher2.preferences.ui

import de.mm20.launcher2.preferences.LauncherDataStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class AssistantSettings internal constructor(private val dataStore: LauncherDataStore) {
    /** The package that opens when Escale is Android's assistant, null for Escale's search. */
    val app
        get() = dataStore.data.map { it.assistantApp }.distinctUntilChanged()

    fun setApp(packageName: String?) {
        dataStore.update { it.copy(assistantApp = packageName) }
    }
}
