// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.dav.tasks

import local.escale.dav.tasks.FakeServer.Companion.vcalendar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Tasks between iCalendar and Tasks.org's terms. */
class RemoteTaskTest {
    private val before = TimeZone.getDefault()
    private val zone = ZoneId.of("America/Sao_Paulo")

    @Before
    fun setUp() = TimeZone.setDefault(TimeZone.getTimeZone(zone))

    @After
    fun tearDown() = TimeZone.setDefault(before)

    private fun day(date: String) = TaskDate(LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli(), allDay = true)
    private fun time(date: String) = TaskDate(LocalDateTime.parse(date).atZone(zone).toInstant().toEpochMilli(), allDay = false)
    private fun parse(vararg lines: String) = RemoteTask.parse(vcalendar("BEGIN:VTODO", "UID:a", "DTSTAMP:20261201T080000Z", *lines, "END:VTODO").replace("\n", "\r\n"))!!
    private fun RemoteTask.lines() = text.replace("\r\n ", "").split("\r\n")

    @Test
    fun reads() {
        val task = parse(
            "SUMMARY:Buy milk\\, eggs", "DESCRIPTION:At the\\nmarket", "PRIORITY:1", "DUE;VALUE=DATE:20261224", "DTSTART;TZID=America/Sao_Paulo:20261223T090000",
            "RRULE:FREQ=WEEKLY;INTERVAL=2", "CATEGORIES:home,food", "CATEGORIES:weekly", "RELATED-TO:parent",
            "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER;RELATED=END:-PT15M", "REPEAT:2", "DURATION:PT5M", "END:VALARM",
            "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:P1D", "END:VALARM",
            "BEGIN:VALARM", "ACTION:EMAIL", "TRIGGER:-PT1H", "END:VALARM",
            "BEGIN:VALARM", "ACTION:AUDIO", "TRIGGER;VALUE=DATE-TIME:20261224T120000Z", "END:VALARM",
        )
        assertEquals("parent", task.parentUid)
        assertEquals(
            TaskFields(
                title = "Buy milk, eggs", notes = "At the\nmarket", priority = TaskPriority.High, due = day("2026-12-24"), start = time("2026-12-23T09:00:00"),
                recurrence = "FREQ=WEEKLY;INTERVAL=2", parent = 7, tags = setOf("home", "food", "weekly"),
                reminders = setOf(
                    TaskReminder(TaskReminder.Kind.FromDue, -15 * 60_000L, 2, 5 * 60_000L),
                    TaskReminder(TaskReminder.Kind.FromStart, 24 * 60 * 60_000L),
                    TaskReminder(TaskReminder.Kind.At, time("2026-12-24T09:00:00").millis),
                ),
            ),
            task.fields(parent = 7),
        )
    }

    @Test
    fun readsCompleted() {
        assertTrue(parse("STATUS:COMPLETED").fields(0).completed > 0)
        assertEquals(time("2026-12-24T07:00:00").millis, parse("COMPLETED:20261224T100000Z").fields(0).completed)
        // It must not go on to its next date in Tasks.org.
        assertEquals("", parse("RRULE:FREQ=DAILY", "COMPLETED:20261224T100000Z").fields(0).recurrence)
    }

    @Test
    fun readsDuration() = assertEquals(time("2026-12-24T11:30:00"), parse("DTSTART:20261224T123000Z", "DURATION:PT2H").fields(0).due)

    @Test
    fun relatedToOthersIsNoParent() = assertNull(parse("RELATED-TO;RELTYPE=SIBLING:b").parentUid)

    @Test
    fun keepsWhatItDoesNotKnow() {
        val task = parse(
            "SUMMARY:Old", "SEQUENCE:3", "PERCENT-COMPLETE:40", "X-APPLE-SORT-ORDER:12", "GEO:1.0;2.0", "LOCATION:Here", "CLASS:PRIVATE", "RELATED-TO;RELTYPE=SIBLING:b", "CATEGORIES:one",
            "BEGIN:VALARM", "ACTION:EMAIL", "SUMMARY:Mail", "DESCRIPTION:Mail", "ATTENDEE:mailto:a@example.org", "TRIGGER:-PT1H", "END:VALARM",
        )
        val old = task.fields(0)
        val new = old.copy(title = "New", tags = setOf("two"), due = day("2026-12-24"), reminders = setOf(TaskReminder(TaskReminder.Kind.FromDue, 0)))
        val changed = task.changed(old.changes(new), new, parentUid = "p")
        val lines = changed.lines()
        for (line in listOf("X-APPLE-SORT-ORDER:12", "GEO:1.0;2.0", "LOCATION:Here", "CLASS:PRIVATE", "RELATED-TO;RELTYPE=SIBLING:b", "PERCENT-COMPLETE:40", "ACTION:EMAIL", "SUMMARY:New", "SEQUENCE:4", "CATEGORIES:two"))
            assertTrue("$line in ${changed.text}", line in lines)
        assertFalse("SUMMARY:Old" in lines)
        // The parent did not change, so it is not written.
        assertNull(changed.parentUid)
        assertEquals(new, changed.fields(0))
    }

    @Test
    fun keepsTheTimeZone() {
        val task = parse("DUE;TZID=Europe/Berlin:20261224T180000")
        val old = task.fields(0)
        val later = old.copy(due = TaskDate(old.due!!.millis + 3_600_000L, allDay = false))
        assertTrue("DUE;TZID=Europe/Berlin:20261224T190000" in task.changed(old.changes(later), later, null).lines())
        val utc = parse("DUE:20261224T180000Z")
        assertTrue("DUE:20261224T190000Z" in utc.changed(setOf(TaskFields.Field.Due), later.copy(due = TaskDate(utc.fields(0).due!!.millis + 3_600_000L, false)), null).lines())
    }

    @Test
    fun completes() {
        val task = parse("STATUS:NEEDS-ACTION", "RRULE:FREQ=DAILY")
        val done = task.fields(0).copy(completed = time("2026-12-24T07:00:00").millis, recurrence = "")
        val completed = task.changed(setOf(TaskFields.Field.Completed), done, null)
        for (line in listOf("STATUS:COMPLETED", "COMPLETED:20261224T100000Z", "PERCENT-COMPLETE:100", "RRULE:FREQ=DAILY")) assertTrue(line, line in completed.lines())
        val open = completed.changed(setOf(TaskFields.Field.Completed), done.copy(completed = 0), null)
        assertTrue("STATUS:NEEDS-ACTION" in open.lines())
        assertFalse(open.text.contains("COMPLETED"))
    }

    @Test
    fun writesNew() {
        val fields = TaskFields(
            title = "Water the plants", notes = "All of them; also, the cactus", priority = TaskPriority.Medium, due = time("2026-12-24T18:30:00"), start = time("2026-12-24T08:00:00"),
            recurrence = "FREQ=DAILY", tags = setOf("home", "a, b"), reminders = setOf(TaskReminder(TaskReminder.Kind.FromStart, -60_000), TaskReminder(TaskReminder.Kind.At, 1_800_000_000_000L)),
        )
        val task = RemoteTask.create("x", 1_700_000_000_000L).changed(TaskFields.Field.entries.toSet(), fields, parentUid = "p", uid = "x")
        assertEquals("x", task.uid)
        assertEquals("p", task.parentUid)
        assertEquals(fields, RemoteTask.parse(task.text)!!.fields(0))
    }

    @Test
    fun anotherZoneMeansTheSameDay() {
        val task = parse("DUE;VALUE=DATE:20261224")
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        val due = task.fields(0)
        assertTrue("DUE;VALUE=DATE:20261224" in task.changed(setOf(TaskFields.Field.Due), due, null).lines())
    }

    @Test
    fun aPhoneInUtc() {
        TimeZone.setDefault(TimeZone.getTimeZone("Etc/UTC"))
        val fields = TaskFields(title = "a", due = TaskDate(1_800_000_000_000L, allDay = false))
        assertTrue("DUE:20270115T080000Z" in RemoteTask.create("x", 0).changed(TaskFields.Field.entries.toSet(), fields, null).lines())
    }

    @Test
    fun onlyWholeTasks() {
        assertNull(RemoteTask.parse(vcalendar("BEGIN:VEVENT", "UID:a", "DTSTAMP:20261201T080000Z", "DTSTART:20261201T080000Z", "END:VEVENT")))
    }

    @Test
    fun keepsChangedOccurrences() {
        val text = vcalendar(
            "BEGIN:VTODO", "UID:a", "DTSTAMP:20261201T080000Z", "SUMMARY:All", "DUE:20261201T080000Z", "RRULE:FREQ=DAILY", "END:VTODO",
            "BEGIN:VTODO", "UID:a", "RECURRENCE-ID:20261202T080000Z", "DTSTAMP:20261201T080000Z", "SUMMARY:Second", "DUE:20261202T090000Z", "END:VTODO",
        ).replace("\n", "\r\n")
        val task = RemoteTask.parse(text)!!
        val changed = task.changed(setOf(TaskFields.Field.Title), task.fields(0).copy(title = "Every"), null)
        assertTrue("SUMMARY:Second" in changed.lines() && "SUMMARY:Every" in changed.lines() && "SUMMARY:All" !in changed.lines())
    }
}
