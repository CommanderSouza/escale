package de.mm20.launcher2.preferences.search

import de.mm20.launcher2.preferences.LauncherDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class FileSearchSettings internal constructor(
    private val launcherDataStore: LauncherDataStore,
) {
    val enabledProviders: Flow<Set<String>>
        get() = launcherDataStore.data.map { it.fileSearchProviders }

    val localFiles
        get() = launcherDataStore.data.map { it.fileSearchProviders.contains("local") }

    fun setLocalFiles(localFiles: Boolean) {
        launcherDataStore.update {
            if (localFiles) {
                it.copy(fileSearchProviders = it.fileSearchProviders + "local")
            } else {
                it.copy(fileSearchProviders = it.fileSearchProviders - "local")
            }
        }
    }

    val gdriveFiles
        get() = launcherDataStore.data.map { it.fileSearchProviders.contains("gdrive") }

    fun setGdriveFiles(gdriveFiles: Boolean) {
        launcherDataStore.update {
            if (gdriveFiles) {
                it.copy(fileSearchProviders = it.fileSearchProviders + "gdrive")
            } else {
                it.copy(fileSearchProviders = it.fileSearchProviders - "gdrive")
            }
        }
    }

    val webDavFiles
        get() = launcherDataStore.data.map { it.fileSearchProviders.contains(WebDavKey) }

    fun setWebDavFiles(webDavFiles: Boolean) {
        launcherDataStore.update {
            if (webDavFiles) {
                it.copy(fileSearchProviders = it.fileSearchProviders + WebDavKey)
            } else {
                it.copy(fileSearchProviders = it.fileSearchProviders - WebDavKey)
            }
        }
    }

    val enabledPlugins: Flow<Set<String>>
        get() = launcherDataStore.data.map { it.fileSearchProviders - "local" - "gdrive" - WebDavKey }

    fun setPluginEnabled(authority: String, enabled: Boolean) {
        launcherDataStore.update {
            if (enabled) {
                it.copy(fileSearchProviders = it.fileSearchProviders + authority)
            } else {
                it.copy(fileSearchProviders = it.fileSearchProviders - authority)
            }
        }
    }

    companion object {
        const val WebDavKey = "webdav"
    }
}
