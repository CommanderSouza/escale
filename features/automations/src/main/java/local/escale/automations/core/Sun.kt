// SPDX-License-Identifier: GPL-3.0-or-later AND MIT
// The calculation is from OpenTasker (SunEventCalculator), Copyright (c) 2026 SysAdminDoc, MIT, see LICENSE-OpenTasker.
package local.escale.automations.core

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan

/** When the sun rises and sets, to about a minute. */
object Sun {
    /** Null where it does not on that day, near the poles. */
    fun rise(date: LocalDate, latitude: Double, longitude: Double, zone: ZoneId) = moment(date, latitude, longitude, zone, rise = true)

    fun set(date: LocalDate, latitude: Double, longitude: Double, zone: ZoneId) = moment(date, latitude, longitude, zone, rise = false)

    private fun moment(date: LocalDate, latitude: Double, longitude: Double, zone: ZoneId, rise: Boolean): ZonedDateTime? {
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        val hourOfLongitude = longitude / 15
        val time = date.dayOfYear + ((if (rise) 6.0 else 18.0) - hourOfLongitude) / 24
        val anomaly = 0.9856 * time - 3.289
        val sun = circle(anomaly + 1.916 * sinOf(anomaly) + 0.020 * sinOf(2 * anomaly) + 282.634, 360.0)
        var ascension = circle(Math.toDegrees(atan(0.91764 * tan(Math.toRadians(sun)))), 360.0)
        ascension = (ascension + floor(sun / 90) * 90 - floor(ascension / 90) * 90) / 15
        val sinDeclination = 0.39782 * sinOf(sun)
        val cosDeclination = cos(asin(sinDeclination))
        val cosHour = (cos(Math.toRadians(ZENITH)) - sinDeclination * sinOf(latitude)) / (cosDeclination * cos(Math.toRadians(latitude)))
        if (cosHour !in -1.0..1.0) return null
        val hour = (if (rise) 360 - Math.toDegrees(acos(cosHour)) else Math.toDegrees(acos(cosHour))) / 15
        val utc = circle(hour + ascension - 0.06571 * time - 6.622 - hourOfLongitude, 24.0)
        // The hour says nothing about the day: take the one that falls on this date where the clock is.
        val guess = date.atStartOfDay(ZoneId.of("UTC")).plusMinutes((utc * 60).roundToLong())
        return listOf(-1L, 0L, 1L).map { guess.plusDays(it).withZoneSameInstant(zone) }.firstOrNull { it.toLocalDate() == date }
    }

    private fun circle(value: Double, all: Double) = ((value % all) + all) % all
    private fun sinOf(degrees: Double) = sin(Math.toRadians(degrees))

    private const val ZENITH = 90.833
}
