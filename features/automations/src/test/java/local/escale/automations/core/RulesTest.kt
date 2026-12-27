// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

class RulesTest {
    private val zone = ZoneId.of("America/Sao_Paulo")

    /** A Sunday. */
    private fun at(time: String, day: Int = 27) = ZonedDateTime.parse("2026-12-${day}T$time:00-03:00[America/Sao_Paulo]")
    private fun condition(kind: String, vararg values: Pair<String, String>, not: Boolean = false) = Condition(kind, mapOf(*values), not)
    private fun holds(condition: Condition, facts: Facts = Facts(), now: ZonedDateTime = at("12:00")) = Rules.holds(condition, facts, now)

    @Test
    fun `a window past midnight belongs to the day it starts on`() {
        val night = condition(Condition.TIME, "from" to "22:00", "to" to "07:00", "days" to "7") // Sundays
        assertEquals(false, holds(night, now = at("06:59"))) // that was Saturday's
        assertEquals(false, holds(night, now = at("21:59")))
        assertEquals(true, holds(night, now = at("22:00")))
        assertEquals(true, holds(night, now = at("06:59", 28)))
        assertEquals(false, holds(night, now = at("07:00", 28)))
        assertEquals(false, holds(night, now = at("22:30", 28)))
    }

    @Test
    fun `a window within a day ends at its end`() {
        val day = condition(Condition.TIME, "from" to "09:00", "to" to "17:00")
        assertEquals(true, holds(day, now = at("16:59")))
        assertEquals(false, holds(day, now = at("17:00")))
        assertEquals(true, holds(condition(Condition.TIME, "from" to "00:00", "to" to "00:00", "days" to "67"), now = at("03:00")))
        assertNull(holds(condition(Condition.TIME, "from" to "25:00", "to" to "17:00")))
    }

    @Test
    fun `what is not known is neither yes nor no`() {
        for (kind in listOf(Condition.POWER, Condition.BATTERY, Condition.WIFI, Condition.ONLINE, Condition.BLUETOOTH, Condition.HEADPHONES, Condition.SCREEN, Condition.CALENDAR)) {
            assertNull(kind, holds(condition(kind, "level" to "20")))
            assertNull(kind, holds(condition(kind, "level" to "20", not = true)))
        }
        assertNull(holds(condition("from a newer Escale")))
    }

    @Test
    fun `power, battery and screen`() {
        assertEquals(false, holds(condition(Condition.POWER), Facts(power = Power.None)))
        assertEquals(true, holds(condition(Condition.POWER, not = true), Facts(power = Power.None)))
        assertEquals(true, holds(condition(Condition.POWER), Facts(power = Power.Wireless)))
        assertEquals(false, holds(condition(Condition.POWER, "how" to "usb"), Facts(power = Power.Wireless)))
        assertEquals(true, holds(condition(Condition.BATTERY, "level" to "20"), Facts(battery = 19)))
        assertEquals(false, holds(condition(Condition.BATTERY, "level" to "20"), Facts(battery = 20)))
        assertEquals(true, holds(condition(Condition.BATTERY, "level" to "80", "side" to "above"), Facts(battery = 81)))
        assertEquals(true, holds(condition(Condition.SCREEN, "state" to "on"), Facts(screen = Screen.Locked)))
        assertEquals(false, holds(condition(Condition.SCREEN, "state" to "unlocked"), Facts(screen = Screen.Locked)))
    }

    @Test
    fun `a network without a name is only good for any network`() {
        val home = condition(Condition.WIFI, "names" to "Home\nHome 5G")
        assertEquals(true, holds(home, Facts(wifi = Wifi(true, "Home 5G"))))
        assertEquals(false, holds(home, Facts(wifi = Wifi(true, "Work"))))
        assertEquals(false, holds(home, Facts(wifi = Wifi(false))))
        assertNull(holds(home, Facts(wifi = Wifi(true))))
        assertEquals(true, holds(condition(Condition.WIFI), Facts(wifi = Wifi(true))))
    }

    @Test
    fun `calendar events count with the time before them`() {
        val start = at("14:00").millis
        val facts = Facts(calendar = listOf(Appointment("Team meeting", "Work", start, start + 3_600_000), Appointment("Holiday", "Home", start - 9e7.toLong(), start + 9e7.toLong(), allDay = true)))
        val meeting = condition(Condition.CALENDAR, "calendars" to "Work", "before" to "10")
        assertEquals(false, holds(meeting, facts, at("13:49")))
        assertEquals(true, holds(meeting, facts, at("13:50")))
        assertEquals(false, holds(meeting, facts, at("15:00")))
        assertEquals(at("13:50"), Rules.nextChange(meeting, facts, at("12:00")))
        assertEquals(at("15:00"), Rules.nextChange(meeting, facts, at("14:30")))
        assertEquals(true, holds(condition(Condition.CALENDAR, "allDay" to "true"), facts, at("12:00")))
        assertEquals(false, holds(condition(Condition.CALENDAR), facts, at("12:00")))
    }

    @Test
    fun `the clock's next moments`() {
        val weekdays = condition(Condition.AT, "time" to "07:00", "days" to "12345")
        assertEquals(at("07:00", 28), Rules.nextMoment(weekdays, at("06:00")))
        assertEquals(at("07:00", 29), Rules.nextMoment(weekdays, at("07:00", 28)))
        assertEquals(at("07:00", 28), Rules.nextMoment(condition(Condition.AT, "time" to "07:00"), at("07:00")))
        assertNull(Rules.nextMoment(condition(Condition.AT), at("07:00")))
        assertEquals(at("12:30"), Rules.nextMoment(condition(Condition.EVERY, "minutes" to "30"), at("12:00")))
        assertEquals(at("00:00", 28), Rules.nextMoment(condition(Condition.EVERY, "minutes" to "420"), at("21:30")))
        assertEquals(at("12:05"), Rules.nextMoment(condition(Condition.EVERY, "minutes" to "1"), at("12:00"))) // not that often
    }

    @Test
    fun `the clock's next changes`() {
        val night = condition(Condition.TIME, "from" to "22:00", "to" to "07:00")
        assertEquals(at("22:00"), Rules.nextChange(night, Facts(), at("12:00")))
        // Nothing changes at midnight, but for whole days.
        assertEquals(at("07:00", 28), Rules.nextChange(night, Facts(), at("22:00")))
        assertEquals(at("00:00", 28), Rules.nextChange(condition(Condition.TIME, "from" to "08:00", "to" to "08:00", "days" to "12345"), Facts(), at("12:00")))
        assertNull(Rules.nextChange(condition(Condition.TIME, "from" to "08:00", "to" to "08:00"), Facts(), at("12:00")))
    }

    @Test
    fun `sunrise and sunset`() {
        // By the equations of NOAA's solar calculator: Sao Paulo on 27 December 2026, 05:20 and 18:55; Berlin on 21 June 2026, 04:43 and 21:33.
        fun near(expected: String, found: ZonedDateTime?) =
            assertTrue("$found", found != null && abs(java.time.Duration.between(java.time.LocalTime.parse(expected), found.toLocalTime()).toMinutes()) <= 3)
        near("05:20", Sun.rise(LocalDate.of(2026, 12, 27), -23.55, -46.63, zone))
        near("18:55", Sun.set(LocalDate.of(2026, 12, 27), -23.55, -46.63, zone))
        val berlin = ZoneId.of("Europe/Berlin")
        near("04:43", Sun.rise(LocalDate.of(2026, 6, 21), 52.52, 13.40, berlin))
        near("21:33", Sun.set(LocalDate.of(2026, 6, 21), 52.52, 13.40, berlin))
        assertNull(Sun.set(LocalDate.of(2026, 6, 21), 78.2, 15.6, berlin))
        val place = arrayOf("latitude" to "-23.55", "longitude" to "-46.63")
        assertEquals(true, holds(condition(Condition.DARK, *place), now = at("20:00")))
        assertEquals(false, holds(condition(Condition.DARK, *place), now = at("12:00")))
        val before = Rules.nextMoment(condition(Condition.SUN, *place, "which" to "set", "offset" to "-30"), at("12:00"))
        near("18:25", before)
        assertEquals(27, before!!.dayOfMonth)
    }

    @Test
    fun `sunset stays on its own date far from Greenwich`() {
        for (zoneName in listOf("Pacific/Auckland", "Pacific/Honolulu", "Asia/Tokyo")) {
            val there = ZoneId.of(zoneName)
            val (latitude, longitude) = mapOf("Pacific/Auckland" to (-36.8 to 174.8), "Pacific/Honolulu" to (21.3 to -157.9), "Asia/Tokyo" to (35.7 to 139.7)).getValue(zoneName)
            val date = LocalDate.of(2026, 3, 10)
            assertEquals(zoneName, date, Sun.set(date, latitude, longitude, there)!!.toLocalDate())
            assertTrue(zoneName, Sun.rise(date, latitude, longitude, there)!! < Sun.set(date, latitude, longitude, there)!!)
        }
    }

    @Test
    fun `events fit by app, text and topic`() {
        val event = Event(Condition.NOTIFICATION, mapOf("app" to "org.bank", "title" to "Payment", "text" to "You paid 20"))
        assertTrue(Rules.fits(condition(Condition.NOTIFICATION), event))
        assertTrue(Rules.fits(condition(Condition.NOTIFICATION, "apps" to "org.mail\norg.bank", "text" to "received\npaid"), event))
        assertFalse(Rules.fits(condition(Condition.NOTIFICATION, "apps" to "org.mail"), event))
        assertFalse(Rules.fits(condition(Condition.NOTIFICATION, "text" to "refund"), event))
        assertFalse(Rules.fits(condition(Condition.NTFY), event))
        assertFalse(Rules.fits(condition(Condition.TAG), Event(Condition.TAG, mapOf("tag" to "04A1"))))
        assertTrue(Rules.fits(condition(Condition.TAG, "tag" to "04a1"), Event(Condition.TAG, mapOf("tag" to "04A1"))))
    }

    @Test
    fun `a place is left later than it is reached`() {
        assertEquals(true, Place.isInside(50.0, 20.0, 200.0, null))
        assertEquals(false, Place.isInside(500.0, 20.0, 200.0, true))
        assertEquals(true, Place.isInside(215.0, 10.0, 200.0, true))
        assertEquals(false, Place.isInside(215.0, 10.0, 200.0, false))
        assertNull(Place.isInside(100.0, 2000.0, 200.0, null))
        assertEquals(-22.25 to -45.7, Place.parse("geo:-22.25,-45.7?z=15"))
        assertNull(Place.parse("nowhere"))
    }

    @Test
    fun `days are written in order`() {
        assertEquals("136", Rules.writeDays(setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)))
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), Rules.parseDays("179"))
    }
}
