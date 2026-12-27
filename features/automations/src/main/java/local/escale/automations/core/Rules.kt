// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Tells whether a condition holds, and when a clock could change that. No Android in here. */
object Rules {
    /** Null while something it needs is not known, or it is not filled in. */
    fun holds(condition: Condition, facts: Facts, now: ZonedDateTime): Boolean? {
        if (condition.isMoment) return null
        return plain(condition, facts, now)?.let { it != condition.not }
    }

    private fun plain(condition: Condition, facts: Facts, now: ZonedDateTime): Boolean? = when (condition.kind) {
        Condition.TIME -> window(condition)?.holds(now)
        Condition.DARK -> isDark(condition, now)
        Condition.POWER -> facts.power?.let { power ->
            val how = condition["how"].ifEmpty { ANY }
            power != Power.None && (how == ANY || how.equals(power.name, ignoreCase = true))
        }
        Condition.BATTERY -> facts.battery?.let { level ->
            val limit = condition["level"].toIntOrNull() ?: return null
            if (condition["side"] == ABOVE) level > limit else level < limit
        }
        Condition.WIFI -> facts.wifi?.let { wifi ->
            val names = condition["names"].entries()
            when {
                !wifi.connected -> false
                names.isEmpty() -> true
                else -> wifi.name?.let { it in names }
            }
        }
        Condition.ONLINE -> facts.online
        Condition.BLUETOOTH -> facts.bluetooth?.let { now ->
            val wanted = condition["devices"].entries()
            if (wanted.isEmpty()) now.isNotEmpty() else wanted.any { it in now }
        }
        Condition.HEADPHONES -> facts.headphones
        Condition.SCREEN -> facts.screen?.let {
            when (condition["state"]) {
                "off" -> it == Screen.Off
                "unlocked" -> it == Screen.Unlocked
                else -> it != Screen.Off
            }
        }
        Condition.APP -> facts.app?.let { app -> condition["apps"].entries().takeIf { it.isNotEmpty() }?.contains(app) }
        Condition.PLACE -> Place.of(condition.values)?.let { facts.places[it.key] }
        Condition.CALENDAR -> facts.calendar?.let { all -> appointments(condition, all).any { (start, end) -> now.millis in start until end } }
        Condition.MODE -> facts.modes[condition["mode"]]
        Condition.VARIABLE -> condition["name"].takeIf { it.isNotEmpty() }?.let { name ->
            val how = Compare.entries.find { it.name == condition["how"] } ?: Compare.Is
            how.holds(facts.variables[name].orEmpty().trim(), condition["value"].trim())
        }
        else -> null
    }

    /** Whether [event] is the moment that [condition] waits for. */
    fun fits(condition: Condition, event: Event): Boolean = condition.kind == event.kind && when (event.kind) {
        Condition.NOTIFICATION -> {
            val apps = condition["apps"].entries()
            (apps.isEmpty() || event.values["app"] in apps) && contains(condition["text"], event.values["title"] + "\n" + event.values["text"])
        }
        Condition.NTFY -> (condition["topic"].isEmpty() || condition["topic"] == event.values["id"]) &&
            contains(condition["text"], event.values["title"] + "\n" + event.values["text"])
        Condition.TAG -> condition["tag"].isNotEmpty() && condition["tag"].equals(event.values["tag"], ignoreCase = true)
        Condition.BOOT -> true
        else -> false
    }

    /** One of the texts, each on a line of its own, is enough. */
    private fun contains(wanted: String, text: String) = wanted.entries().let { all -> all.isEmpty() || all.any { text.contains(it, ignoreCase = true) } }

    // ---- The clock ----

    /** The first time after [after] at which a clock's moment comes. Null when it never does. */
    fun nextMoment(condition: Condition, after: ZonedDateTime): ZonedDateTime? = when (condition.kind) {
        Condition.AT -> time(condition["time"])?.let { time ->
            days(condition).let { days -> dates(after).filter { it.dayOfWeek in days }.map { it.at(time, after) }.firstOrNull { it > after } }
        }
        Condition.SUN -> Place.of(condition.values)?.let { place ->
            val offset = condition["offset"].toLongOrNull() ?: 0
            val days = days(condition)
            dates(after).filter { it.dayOfWeek in days }.mapNotNull { date ->
                val moment = if (condition["which"] == "rise") Sun.rise(date, place.latitude, place.longitude, after.zone) else Sun.set(date, place.latitude, place.longitude, after.zone)
                moment?.plusMinutes(offset)
            }.firstOrNull { it > after }
        }
        Condition.EVERY -> condition["minutes"].toLongOrNull()?.coerceAtLeast(LEAST)?.let { minutes ->
            // Counted from midnight, so that nothing has to be remembered: every half hour is at :00 and :30.
            val midnight = after.toLocalDate().atStartOfDay(after.zone)
            val next = midnight.plusMinutes((Duration.between(midnight, after).toMinutes() / minutes + 1) * minutes)
            minOf(next, midnight.plusDays(1))
        }
        else -> null
    }

    /** The first time after [after] at which a lasting condition may change by the clock alone. */
    fun nextChange(condition: Condition, facts: Facts, after: ZonedDateTime): ZonedDateTime? = when (condition.kind) {
        Condition.TIME -> window(condition)?.let { window ->
            // Midnight only matters to whole days, and not when all of them count.
            val times = if (window.from != window.to) listOf(window.from, window.to) else if (window.days.size < 7) listOf(LocalTime.MIDNIGHT) else emptyList()
            dates(after).take(3).flatMap { date -> times.map { date.at(it, after) } }.filter { it > after }.minOrNull()
        }
        Condition.DARK -> Place.of(condition.values)?.let { place ->
            dates(after).take(3).flatMap { date ->
                listOfNotNull(Sun.rise(date, place.latitude, place.longitude, after.zone), Sun.set(date, place.latitude, place.longitude, after.zone))
            }.filter { it > after }.minOrNull()
        }
        Condition.CALENDAR -> facts.calendar?.let { all ->
            appointments(condition, all).flatMap { (start, end) -> listOf(start, end) }.filter { it > after.millis }.minOrNull()
                ?.let { after.plus(it - after.millis, ChronoUnit.MILLIS) }
        }
        else -> null
    }

    private data class Window(val from: LocalTime, val to: LocalTime, val days: Set<DayOfWeek>) {
        /** A window past midnight belongs to the day it starts on. */
        fun holds(now: ZonedDateTime): Boolean {
            val time = now.toLocalTime()
            return when {
                from == to -> now.dayOfWeek in days
                from < to -> time >= from && time < to && now.dayOfWeek in days
                time >= from -> now.dayOfWeek in days
                else -> time < to && now.dayOfWeek.minus(1) in days
            }
        }
    }

    private fun window(condition: Condition): Window? =
        Window(time(condition["from"]) ?: return null, time(condition["to"]) ?: return null, days(condition))

    private fun isDark(condition: Condition, now: ZonedDateTime): Boolean? {
        val place = Place.of(condition.values) ?: return null
        val rise = Sun.rise(now.toLocalDate(), place.latitude, place.longitude, now.zone) ?: return null
        val set = Sun.set(now.toLocalDate(), place.latitude, place.longitude, now.zone) ?: return null
        return now < rise || now >= set
    }

    /** Start and end of those that count, with the time before them. */
    private fun appointments(condition: Condition, all: List<Appointment>): List<Pair<Long, Long>> {
        val calendars = condition["calendars"].entries()
        val words = condition["text"].entries()
        val before = (condition["before"].toLongOrNull() ?: 0) * 60_000
        return all.filter { event ->
            (calendars.isEmpty() || event.calendar in calendars) && (words.isEmpty() || words.any { event.title.contains(it, ignoreCase = true) }) &&
                (event.busy || condition["free"] == "true") && (!event.allDay || condition["allDay"] == "true")
        }.map { it.start - before to it.end }
    }

    /** No day chosen is every day. */
    private fun days(condition: Condition): Set<DayOfWeek> = parseDays(condition["days"]).ifEmpty { DayOfWeek.entries.toSet() }

    fun parseDays(text: String): Set<DayOfWeek> = text.mapNotNull { it.digitToIntOrNull()?.takeIf { day -> day in 1..7 }?.let(DayOfWeek::of) }.toSet()

    fun writeDays(days: Set<DayOfWeek>): String = days.sorted().joinToString("") { it.value.toString() }

    /** Today and the days after it; a week and a day reaches every weekday, also when today's time has passed. */
    private fun dates(from: ZonedDateTime): Sequence<LocalDate> = (0L..8L).asSequence().map { from.toLocalDate().plusDays(it) }

    private fun LocalDate.at(time: LocalTime, like: ZonedDateTime) = ZonedDateTime.of(this, time, like.zone)

    fun time(text: String): LocalTime? {
        val (hour, minute) = Regex("""(\d{1,2}):(\d{2})""").matchEntire(text.trim())?.destructured ?: return null
        return if (hour.toInt() < 24 && minute.toInt() < 60) LocalTime.of(hour.toInt(), minute.toInt()) else null
    }

    const val ANY = "any"
    const val ABOVE = "above"

    /** The shortest time between two runs of "every", in minutes. */
    const val LEAST = 5L
}

/** A value that holds several, one a line. */
fun String.entries(): List<String> = lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

val ZonedDateTime.millis get() = toInstant().toEpochMilli()
