package at.bitfire.synctools.icalendar

import at.bitfire.synctools.icalendar.DatePropertyTzMapper.normalizedDate
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.component.VEvent
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.StringReader
import java.time.Instant
import java.time.ZonedDateTime

class SystemZoneFinderTest {
    private fun start(tzId: String, vararg zone: String): ZonedDateTime {
        val text = listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:x", "BEGIN:VTIMEZONE", "TZID:$tzId", *zone, "END:VTIMEZONE",
            "BEGIN:VEVENT", "UID:1", "DTSTAMP:20261201T000000Z", "DTSTART;TZID=$tzId:20260701T120000", "END:VEVENT", "END:VCALENDAR").joinToString("\r\n", postfix = "\r\n")
        val event = ICalendarParser().parse(StringReader(text)).getComponents<VEvent>(Component.VEVENT).first()
        return event.getDateTimeStart<java.time.temporal.Temporal>()!!.normalizedDate() as ZonedDateTime
    }

    private val plus530 = arrayOf("BEGIN:STANDARD", "DTSTART:19700101T000000", "TZOFFSETFROM:+0530", "TZOFFSETTO:+0530", "END:STANDARD")
    private val central = arrayOf(
        "BEGIN:STANDARD", "DTSTART:19701025T030000", "RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU", "TZOFFSETFROM:+0200", "TZOFFSETTO:+0100", "END:STANDARD",
        "BEGIN:DAYLIGHT", "DTSTART:19700329T020000", "RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU", "TZOFFSETFROM:+0100", "TZOFFSETTO:+0200", "END:DAYLIGHT",
    )

    @Test
    fun `by its rules`() {
        assertEquals(Instant.parse("2026-07-01T06:30:00Z"), start("My Odd Zone", *plus530).toInstant())
        val summer = start("Office", *central)
        assertEquals(Instant.parse("2026-07-01T10:00:00Z"), summer.toInstant())
        assertEquals("follows daylight saving", 3600, summer.plusMonths(6).offset.totalSeconds)
    }

    @Test
    fun `by its name`() {
        assertEquals("Europe/Vienna", start("/freeassociation.sourceforge.net/Tzfile/Europe/Vienna", *central).zone.id)
        assertEquals("Europe/Vienna", start("W. Europe Standard Time", *plus530).zone.id)
        assertEquals("Europe/Lisbon", start("Europe/Lisbon", *plus530).zone.id)
    }
}
