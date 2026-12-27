package de.mm20.launcher2.calendar.providers

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.Log
import de.mm20.launcher2.search.CalendarEvent
import de.mm20.launcher2.search.calendar.CalendarListType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.escale.integrations.Companions
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.days

/** The tasks in Calendar, Escale's companion app. Only those with a due date have a place among events. */
internal class TasksCalendarProvider(
    private val context: Context,
    private val find: () -> Uri?,
) : CalendarProvider {
    constructor(context: Context, companions: Companions) : this(context, companions::tasks)

    override suspend fun search(
        query: String?,
        from: Long,
        to: Long,
        excludedCalendars: List<String>,
        excludeAllDayEvents: Boolean,
        allowNetwork: Boolean
    ): List<CalendarEvent> = withContext(Dispatchers.IO) {
        // A day is due at its start in UTC, so ask for some more, and look at the day here.
        val tasks = tasks("tasks") {
            appendQueryParameter("due_from", (from - 2.days.inWholeMilliseconds).toString())
            if (query != null) appendQueryParameter("search", query)
        }
        tasks.filter { (list, task) ->
            list.toString() !in excludedCalendars && task.endTime >= from && (task.startTime ?: 0) <= to
        }.map { it.second }
    }

    override suspend fun getCalendarLists(): List<CalendarList> = withContext(Dispatchers.IO) {
        query("lists") {
            CalendarList(
                id = "$namespace:${long("_id")}",
                name = string("title"),
                color = long("color").toInt(),
                types = listOf(CalendarListType.Tasks),
                providerId = PROVIDER_ID,
                owner = string("account").takeIf { it.isNotBlank() },
            )
        }
    }

    suspend fun get(id: Long): CalendarEvent? = withContext(Dispatchers.IO) { tasks("tasks/$id").firstOrNull()?.second }

    /** Tasks with the id of their list. */
    private fun tasks(path: String, parameters: Uri.Builder.() -> Unit = {}): List<Pair<Long, TasksCalendarEvent>> {
        val lists = query("lists") { long("_id") to (string("title") to long("color").toInt()) }.toMap()
        return query(path, parameters) {
            val due = long("due").takeIf { it != 0L } ?: return@query null
            val allDay = long("due_all_day") != 0L
            val list = lists[long("list_id")]
            long("list_id") to TasksCalendarEvent(
                id = long("_id"),
                label = string("title"),
                description = string("notes").takeIf { it.isNotBlank() },
                color = list?.second,
                calendarName = list?.first,
                startTime = long("start").takeIf { it != 0L }?.let { if (long("start_all_day") != 0L) at(it, LocalTime.MIN) else it },
                endTime = if (allDay) at(due, LocalTime.MAX) else due,
                allDay = allDay,
                isCompleted = long("completed") != 0L,
            )
        }.filterNotNull()
    }

    /** A [time] here on the day that starts at [day] in UTC. */
    private fun at(day: Long, time: LocalTime) =
        LocalDate.ofInstant(Instant.ofEpochMilli(day), ZoneOffset.UTC).atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun <T> query(path: String, parameters: Uri.Builder.() -> Unit = {}, row: Cursor.() -> T): List<T> {
        val uri = (find() ?: return emptyList()).buildUpon().appendEncodedPath(path).apply(parameters).build()
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.row()) } }.orEmpty()
        } catch (e: Exception) {
            Log.w("Escale", "Calendar did not answer", e)
            emptyList()
        }
    }

    private fun Cursor.long(column: String) = getLong(getColumnIndexOrThrow(column))
    private fun Cursor.string(column: String): String = getString(getColumnIndexOrThrow(column)).orEmpty()

    override val namespace: String = PROVIDER_ID

    companion object {
        const val PROVIDER_ID = "tasks"
    }
}
