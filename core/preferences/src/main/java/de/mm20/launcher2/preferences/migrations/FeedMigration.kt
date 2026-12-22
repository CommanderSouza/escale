package de.mm20.launcher2.preferences.migrations

import androidx.datastore.core.DataMigration
import de.mm20.launcher2.preferences.GestureAction
import de.mm20.launcher2.preferences.LauncherSettingsData

/** Puts the feed left of home once, on new installs too, unless that swipe already does something. */
class FeedMigration : DataMigration<LauncherSettingsData> {
    override suspend fun shouldMigrate(currentData: LauncherSettingsData) = currentData.escaleVersion < 1

    override suspend fun migrate(currentData: LauncherSettingsData) = currentData.copy(
        escaleVersion = 1,
        gesturesSwipeRight = if (currentData.gesturesSwipeRight is GestureAction.NoAction) GestureAction.Feed else currentData.gesturesSwipeRight,
    )

    override suspend fun cleanUp() {}
}
