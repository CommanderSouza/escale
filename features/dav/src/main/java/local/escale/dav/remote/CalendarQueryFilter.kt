/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav.remote

import java.time.Instant

/**
 * Restricts the members returned by [CalDavCollection.listFilteredMembers].
 */
internal data class CalendarQueryFilter(
    /** iCalendar component names to query (for instance `VEVENT`, `VTODO`) */
    val components: List<String>,

    /** if given, only components ending after this instant are returned */
    val timeRangeStart: Instant? = null,

    /** if given, only components starting before this instant are returned */
    val timeRangeEnd: Instant? = null
)
