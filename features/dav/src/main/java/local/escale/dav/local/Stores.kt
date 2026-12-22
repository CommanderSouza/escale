/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav.local

import android.accounts.Account
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import android.provider.ContactsContract
import androidx.core.content.contentValuesOf
import at.bitfire.synctools.storage.LocalStorageClient
import at.bitfire.synctools.storage.calendar.AndroidCalendar
import at.bitfire.synctools.storage.calendar.AndroidCalendarProvider
import at.bitfire.synctools.vcard.GroupMethod
import local.escale.dav.DEFAULT_COLOR
import java.time.ZoneId

/** Opens Android's storage of [authority]. Null when it is missing, a SecurityException without permission. */
internal fun Context.storage(authority: String): LocalStorageClient? =
    contentResolver.acquireContentProviderClient(authority)?.let { LocalStorageClient(it) }

/** What a calendar of ours should look like in Android's storage. */
internal class CalendarSpec(
    val id: String,
    val url: String,
    val name: String,
    val color: Int?,
    val readOnly: Boolean,
    val timeZone: String? = null,
)

/** Makes the calendars of [account] match [wanted]: creates, updates and deletes them. */
internal fun LocalStorageClient.matchCalendars(account: Account, wanted: List<CalendarSpec>): Map<String, AndroidCalendar> {
    val provider = AndroidCalendarProvider(account, this)
    val present = provider.findCalendars().groupBy { it.syncId }
    for ((id, calendars) in present) if (wanted.none { it.id == id }) calendars.forEach { it.delete() }
    return wanted.associate { spec ->
        val values = spec.values()
        val calendar = present[spec.id]?.firstOrNull()?.also { it.update(values) } ?: provider.createAndGetCalendar(values.apply {
            put(Calendars.ACCOUNT_NAME, account.name)
            put(Calendars.ACCOUNT_TYPE, account.type)
            // The address that makes someone the organizer of their own events.
            put(Calendars.OWNER_ACCOUNT, account.name)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
            if (spec.color == null) put(Calendars.CALENDAR_COLOR, DEFAULT_COLOR)
        })
        spec.id to (provider.getCalendar(calendar.id) ?: calendar)
    }
}

private fun CalendarSpec.values(): ContentValues = contentValuesOf(
    Calendars._SYNC_ID to id,
    AndroidCalendarProvider.COLUMN_CALENDAR_URL to url,
    Calendars.NAME to url,
    Calendars.CALENDAR_DISPLAY_NAME to name,
    Calendars.ALLOWED_AVAILABILITY to "${Events.AVAILABILITY_BUSY},${Events.AVAILABILITY_FREE}",
    Calendars.ALLOWED_ATTENDEE_TYPES to listOf(Attendees.TYPE_NONE, Attendees.TYPE_OPTIONAL, Attendees.TYPE_REQUIRED, Attendees.TYPE_RESOURCE).joinToString(","),
    Calendars.ALLOWED_REMINDERS to listOf(Reminders.METHOD_DEFAULT, Reminders.METHOD_ALERT, Reminders.METHOD_EMAIL).joinToString(","),
    Calendars.IS_PRIMARY to 0,
).apply {
    if (color != null) put(Calendars.CALENDAR_COLOR, color)
    if (readOnly) put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_READ)
    else {
        put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
        put(Calendars.CAN_MODIFY_TIME_ZONE, 1)
        put(Calendars.CAN_ORGANIZER_RESPOND, 1)
    }
    if (timeZone != null && runCatching { ZoneId.of(timeZone) }.isSuccess) put(Calendars.CALENDAR_TIME_ZONE, timeZone)
}

/** The address book in the Android account [book], set up as it should be. */
internal fun LocalStorageClient.addressBook(context: Context, book: Account, readOnly: Boolean, groups: GroupMethod) =
    LocalAddressBook(context, book, this, groups).also {
        it.settings = contentValuesOf(
            ContactsContract.Settings.SHOULD_SYNC to 1,
            // Contacts without a group stay visible, also over Bluetooth in cars.
            ContactsContract.Settings.UNGROUPED_VISIBLE to 1,
        )
        if (it.readOnly != readOnly) it.readOnly = readOnly
    }
