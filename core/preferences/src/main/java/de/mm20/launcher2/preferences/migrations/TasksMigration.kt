// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.preferences.migrations

import androidx.datastore.core.DataMigration
import de.mm20.launcher2.preferences.LauncherSettingsData

/** Searches the tasks in Calendar where those in Tasks.org were searched before. Its lists are other ones. */
class TasksMigration : DataMigration<LauncherSettingsData> {
    override suspend fun shouldMigrate(currentData: LauncherSettingsData) = currentData.escaleVersion < 3

    override suspend fun migrate(currentData: LauncherSettingsData) = currentData.copy(
        escaleVersion = 3,
        calendarSearchProviders = currentData.calendarSearchProviders.map { if (it == "tasks.org") "tasks" else it }.toSet(),
        calendarSearchExcludedCalendars = currentData.calendarSearchExcludedCalendars.filterNot { it.startsWith("tasks.org:") }.toSet(),
    )

    override suspend fun cleanUp() {}
}
