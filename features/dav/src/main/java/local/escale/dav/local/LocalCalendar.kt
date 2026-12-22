/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav.local

import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import androidx.core.content.contentValuesOf
import at.bitfire.synctools.storage.BatchOperation
import at.bitfire.synctools.storage.calendar.AndroidCalendar
import at.bitfire.synctools.storage.calendar.AndroidRecurringCalendar
import at.bitfire.synctools.storage.calendar.CalendarBatchOperation
import at.bitfire.synctools.storage.calendar.EventAndExceptions
import at.bitfire.synctools.storage.calendar.EventsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** A calendar of ours in Android's calendar storage. Its `_SYNC_ID` is the address of the collection. */
internal class LocalCalendar(
    internal val androidCalendar: AndroidCalendar
) : LocalCollection<LocalEvent> {

    override val readOnly
        get() = androidCalendar.accessLevel <= Calendars.CAL_ACCESS_READ

    override var lastSyncState: SyncState?
        get() = androidCalendar.readSyncState()?.let {
            SyncState.fromString(it)
        }
        set(state) {
            androidCalendar.writeSyncState(state.toString())
        }

    internal val recurringCalendar = AndroidRecurringCalendar(androidCalendar)


    fun add(event: EventAndExceptions): Long {
        return recurringCalendar.addEventAndExceptions(event)
    }

    fun all(): Flow<LocalEvent> =
        recurringCalendar.queryEventsAndExceptions(null, null).map { LocalEvent(recurringCalendar, it) }

    override fun findDeleted(): Flow<LocalEvent> =
        recurringCalendar.queryEventsAndExceptions(Events.DELETED, null).map { LocalEvent(recurringCalendar, it) }

    override fun findDirty(): Flow<LocalEvent> =
        recurringCalendar.queryEventsAndExceptions(Events.DIRTY, null).map { LocalEvent(recurringCalendar, it) }

    override suspend fun findByName(name: String) =
        recurringCalendar.findEventAndExceptions("${Events._SYNC_ID}=?", arrayOf(name))?.let {
            LocalEvent(recurringCalendar, it)
        }

    override suspend fun markNotDirty(flags: Int) =
        withContext(Dispatchers.IO) {
            androidCalendar.updateEventRows(
                contentValuesOf(EventsContract.COLUMN_FLAGS to flags),
                // `dirty` can be 0, 1, or null. "NOT dirty" is not enough.
                """
                    ${Events.CALENDAR_ID}=?
                    AND (${Events.DIRTY} IS NULL OR ${Events.DIRTY}=0)
                    AND ${Events.ORIGINAL_ID} IS NULL
                """.trimIndent(),
                arrayOf(androidCalendar.id.toString())
            )
        }

    override suspend fun removeNotDirtyMarked(flags: Int): Int =
        withContext(Dispatchers.IO) {
            // list all non-dirty events with the given flags and delete every row + its exceptions
            val batch = CalendarBatchOperation(androidCalendar.client)
            androidCalendar.iterateEventRows(
                arrayOf(Events._ID),
                // `dirty` can be 0, 1, or null. "NOT dirty" is not enough.
                """
                ${Events.CALENDAR_ID}=?
                AND (${Events.DIRTY} IS NULL OR ${Events.DIRTY}=0)
                AND ${Events.ORIGINAL_ID} IS NULL
                AND ${EventsContract.COLUMN_FLAGS}=?
                """.trimIndent(),
                arrayOf(androidCalendar.id.toString(), flags.toString())
            ) { values ->
                val id = values.getAsLong(Events._ID)

                // delete event and possible exceptions (content provider doesn't delete exceptions itself)
                batch += BatchOperation.CpoBuilder
                    .newDelete(androidCalendar.eventsUri)
                    .withSelection(
                        "${Events._ID}=? OR ${Events.ORIGINAL_ID}=?",
                        arrayOf(id.toString(), id.toString())
                    )
            }
            batch.commit()
        }


}
