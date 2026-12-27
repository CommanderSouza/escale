package de.mm20.launcher2.database.migrations

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** Searching in Store comes first. It only shows while Store is installed. */
class Migration_34_35 : Migration(34, 35) {

    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "INSERT INTO `SearchAction` (`position`, `type`) VALUES " +
                    "((SELECT COALESCE(MIN(`position`) - 1, 0) FROM `SearchAction`), 'store')"
        )
    }
}
