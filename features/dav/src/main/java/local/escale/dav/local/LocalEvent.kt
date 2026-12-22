/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav.local

import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import androidx.core.content.contentValuesOf
import at.bitfire.synctools.storage.calendar.AndroidCalendar
import at.bitfire.synctools.storage.calendar.AndroidRecurringCalendar
import at.bitfire.synctools.storage.calendar.EventAndExceptions
import at.bitfire.synctools.storage.calendar.EventsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.lang3.StringUtils
import java.util.Optional

internal class LocalEvent(
    val recurringCalendar: AndroidRecurringCalendar,
    val androidEvent: EventAndExceptions
) : LocalResource {

    val calendar: AndroidCalendar
        get() = recurringCalendar.calendar
    
    private val mainValues = androidEvent.main.entityValues

    override val id: Long
        get() = mainValues.getAsLong(Events._ID)

    override val fileName: String?
        get() = mainValues.getAsString(Events._SYNC_ID)

    override val eTag: String?
        get() = mainValues.getAsString(EventsContract.COLUMN_ETAG)

    override val scheduleTag: String?
        get() = mainValues.getAsString(EventsContract.COLUMN_SCHEDULE_TAG)

    override val flags: Int
        get() = mainValues.getAsInteger(EventsContract.COLUMN_FLAGS) ?: 0


    // sync methods

    fun update(data: EventAndExceptions) {
        recurringCalendar.updateEventAndExceptions(id, data)
    }


    // LocalResource implementation

    override suspend fun clearDirty(fileName: Optional<String>, eTag: String?, scheduleTag: String?) {
        val values = contentValuesOf(
            Events.DIRTY to 0,
            EventsContract.COLUMN_ETAG to eTag,
            EventsContract.COLUMN_SCHEDULE_TAG to scheduleTag
        )
        if (fileName.isPresent)
            values.put(Events._SYNC_ID, fileName.get())
        withContext(Dispatchers.IO) {
            calendar.updateEventRow(id, values)
        }
    }

    override suspend fun updateFlags(flags: Int) {
        withContext(Dispatchers.IO) {
            calendar.updateEventRow(id, contentValuesOf(
                EventsContract.COLUMN_FLAGS to flags
            ))
        }
    }

    override suspend fun updateSequence(sequence: Int) {
        withContext(Dispatchers.IO) {
            calendar.updateEventRow(
                id, contentValuesOf(
                    EventsContract.COLUMN_SEQUENCE to sequence
                )
            )
        }
    }

    override suspend fun updateUid(uid: String) {
        withContext(Dispatchers.IO) {
            calendar.updateEventRow(id, contentValuesOf(
                Events.UID_2445 to uid
            ))
        }
    }

    override suspend fun deleteLocal() {
        withContext(Dispatchers.IO) {
            recurringCalendar.deleteEventAndExceptions(id)
        }
    }

    override suspend fun resetDeleted() {
        withContext(Dispatchers.IO) {
            calendar.updateEventRow(
                id, contentValuesOf(
                    Events.DELETED to 0
                )
            )
        }
    }

}
