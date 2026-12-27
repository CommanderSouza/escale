// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.calendar.providers

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowContentResolver
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Calendar's tasks among events: a day is due until it ends here, also far from UTC. */
@RunWith(AndroidJUnit4::class)
class TasksCalendarProviderTest {
    private val before = TimeZone.getDefault()
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val content = Uri.parse("content://test.tasks")
    private val tasks = TasksCalendarProvider(ApplicationProvider.getApplicationContext<Context>()) { content }

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        ShadowContentResolver.registerProviderInternal("test.tasks", Tasks())
    }

    @After
    fun tearDown() = TimeZone.setDefault(before)

    private fun search(from: String, to: String = "2027-12-31T00:00", excluded: List<String> = emptyList()) =
        runBlocking { tasks.search(null, millis(from), millis(to), excluded, excludeAllDayEvents = false, allowNetwork = false) }.map { it.label }

    private fun millis(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun dueOnADayUntilItEnds() {
        assertEquals(listOf("Day", "Later"), search("2026-12-24T23:30"))
        assertEquals(listOf("Later"), search("2026-12-25T00:10"))
    }

    @Test
    fun dueAtATimeUntilThen() = assertEquals(listOf("Time", "Day", "Later"), search("2026-12-24T09:00"))

    /** One that starts later is not shown yet. */
    @Test
    fun hiddenUntilItStarts() = assertEquals(listOf("Time", "Day"), search("2026-12-24T09:00", to = "2026-12-29T23:00"))

    @Test
    fun withoutAList() = assertEquals(listOf("Time", "Day"), search("2026-12-24T09:00", excluded = listOf("2")))

    @Test
    fun one() {
        val task = runBlocking { tasks.get(1) } as TasksCalendarEvent
        assertEquals("Home", task.calendarName)
        assertEquals(LocalDateTime.parse("2026-12-24T23:59:59.999"), java.time.Instant.ofEpochMilli(task.endTime).atZone(zone).toLocalDateTime())
        assertNull(runBlocking { tasks.get(9) })
    }

    @Test
    fun nothingWithoutCalendar() =
        assertEquals(emptyList<Any>(), runBlocking { TasksCalendarProvider(ApplicationProvider.getApplicationContext<Context>()) { null }.getCalendarLists() })

    private class Tasks : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) =
            if (uri.pathSegments[0] == "lists") MatrixCursor(arrayOf("_id", "title", "color", "account")).apply {
                addRow(arrayOf<Any>(1, "Home", 0xFF00FF00, ""))
                addRow(arrayOf<Any>(2, "Work", 0xFF0000FF, "me"))
            } else MatrixCursor(arrayOf("_id", "list_id", "title", "notes", "due", "due_all_day", "start", "start_all_day", "completed")).apply {
                fun at(time: String) = LocalDateTime.parse(time).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
                listOf(
                    arrayOf<Any>(3, 1, "Time", "", at("2026-12-24T13:00"), 0, 0, 0, 0),
                    arrayOf<Any>(1, 1, "Day", "", at("2026-12-24T00:00"), 1, 0, 0, 0),
                    arrayOf<Any>(2, 2, "Later", "", at("2027-01-02T00:00"), 1, at("2026-12-30T00:00"), 1, 0),
                ).filter { uri.pathSegments.size == 1 || it[0].toString() == uri.pathSegments[1] }.forEach { addRow(it) }
            }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}
