// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.preferences.migrations

import androidx.datastore.core.DataMigration
import de.mm20.launcher2.preferences.LauncherSettingsData

/** Drops the Nextcloud and ownCloud file search, which the one WebDAV account replaced. */
class WebDavMigration : DataMigration<LauncherSettingsData> {
    override suspend fun shouldMigrate(currentData: LauncherSettingsData) = currentData.escaleVersion < 2

    override suspend fun migrate(currentData: LauncherSettingsData) = currentData.copy(
        escaleVersion = 2,
        fileSearchProviders = currentData.fileSearchProviders - "nextcloud" - "owncloud",
    )

    override suspend fun cleanUp() {}
}
