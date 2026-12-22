package local.escale.scan

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** A point in time in milliseconds; whole days count from midnight UTC, as Android's calendar has them. */
data class Moment(val time: Long, val allDay: Boolean)

/** A line of a vCard or an iCalendar file. */
private class Line(val name: String, val parameters: Map<String, String>, val value: String)

private fun lines(text: String): List<Line> = text
    .replace("\r\n", "\n").replace('\r', '\n')
    .replace("\n ", "").replace("\n\t", "") // long lines are folded
    .lines().mapNotNull { line ->
        val colon = line.indexOf(':')
        if (colon < 1) return@mapNotNull null
        val head = line.substring(0, colon).split(';')
        Line(
            // Apple writes groups, like item1.TEL.
            name = head[0].substringAfterLast('.').trim().uppercase(),
            parameters = head.drop(1).associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "").trim('"') },
            value = line.substring(colon + 1).trim(),
        )
    }

private val escaped = """\\([\\;,nN])""".toRegex()

private fun unescape(value: String) =
    escaped.replace(value) { if (it.groupValues[1] in "nN") "\n" else it.groupValues[1] }.trim()

/** Splits "a;b;c", minding escapes. */
private fun parts(value: String) = value.split("""(?<!\\);""".toRegex()).map(::unescape)

internal fun card(raw: String, text: String): Content? {
    if (text.startsWith("MECARD:", true)) return meCard(raw, text.drop(7))
    if (!text.startsWith("BEGIN:VCARD", true)) return null
    val lines = lines(text)
    fun all(name: String) = lines.filter { it.name == name }.map { unescape(it.value) }.filter(String::isNotEmpty)
    fun first(name: String) = all(name).firstOrNull()
    val structured = lines.find { it.name == "N" }?.let { parts(it.value) }.orEmpty()
    return Content.Contact(
        raw = raw,
        name = first("FN") ?: listOf(3, 1, 2, 0, 4).mapNotNull { structured.getOrNull(it)?.takeIf(String::isNotEmpty) }
            .joinToString(" ").takeIf(String::isNotEmpty),
        phones = all("TEL").map { if (it.startsWith("tel:", true)) it.drop(4) else it },
        emails = all("EMAIL").map { if (it.startsWith("mailto:", true)) it.drop(7) else it },
        company = lines.find { it.name == "ORG" }?.let { parts(it.value).filter(String::isNotEmpty).joinToString(", ") }
            ?.takeIf(String::isNotEmpty),
        title = first("TITLE") ?: first("ROLE"),
        address = lines.find { it.name == "ADR" }?.let { parts(it.value).filter(String::isNotEmpty).joinToString("\n") }
            ?.takeIf(String::isNotEmpty),
        website = first("URL"),
        birthday = first("BDAY"),
        note = first("NOTE"),
    )
}

private fun meCard(raw: String, text: String): Content? {
    val all = fieldList(text).filter { it.second.isNotBlank() }.groupBy({ it.first }, { it.second.trim() })
    if (all.isEmpty()) return null
    return Content.Contact(
        raw = raw,
        // Written as "Last,First".
        name = all["N"]?.first()?.split(',')?.map(String::trim)?.reversed()?.joinToString(" ")?.trim(),
        phones = all["TEL"].orEmpty(),
        emails = all["EMAIL"].orEmpty(),
        company = all["ORG"]?.first(),
        title = null,
        address = all["ADR"]?.first()?.split(',')?.filter(String::isNotBlank)?.joinToString("\n") { it.trim() },
        website = all["URL"]?.first(),
        birthday = all["BDAY"]?.first(),
        note = all["NOTE"]?.first(),
    )
}

internal fun event(raw: String, text: String): Content? {
    if (!text.startsWith("BEGIN:VCALENDAR", true) && !text.startsWith("BEGIN:VEVENT", true)) return null
    // Only the first event's own lines: a time zone has a DTSTART too, and an alarm a DESCRIPTION.
    val own = mutableListOf<Line>()
    var depth = 0
    for (line in lines(text)) {
        val begins = line.name == "BEGIN"
        when {
            depth == 0 -> if (begins && line.value.equals("VEVENT", true)) depth = 1
            begins -> depth++
            line.name == "END" -> if (--depth == 0) break
            depth == 1 -> own += line
        }
    }
    if (own.isEmpty()) return null
    fun text(name: String) = own.find { it.name == name }?.let { unescape(it.value) }?.takeIf(String::isNotEmpty)
    fun moment(name: String) = own.find { it.name == name }?.let { moment(it.value, it.parameters["TZID"]) }
    return Content.Event(raw, text("SUMMARY"), moment("DTSTART"), moment("DTEND"), text("LOCATION"), text("DESCRIPTION"))
}

private val times = listOf("yyyyMMdd'T'HHmmssX", "yyyyMMdd'T'HHmmss", "yyyyMMdd'T'HHmm", "yyyy-MM-dd'T'HH:mm:ssX", "yyyy-MM-dd'T'HH:mm:ss")
private val days = listOf("yyyyMMdd", "yyyy-MM-dd")

/** A time without an offset is in [zone], or in the phone's when there is none or it is unknown. */
internal fun moment(value: String, zone: String? = null): Moment? {
    fun parse(pattern: String, timeZone: TimeZone) = try {
        SimpleDateFormat(pattern, Locale.US).run {
            this.timeZone = timeZone
            isLenient = false
            val position = java.text.ParsePosition(0)
            parse(value, position)?.takeIf { position.index == value.length }?.time
        }
    } catch (_: IllegalArgumentException) {
        null
    }
    val own = zone?.let { TimeZone.getTimeZone(it).takeIf { found -> found.id == zone } } ?: TimeZone.getDefault()
    for (pattern in times) parse(pattern, own)?.let { return Moment(it, false) }
    for (pattern in days) parse(pattern, TimeZone.getTimeZone("UTC"))?.let { return Moment(it, true) }
    return null
}
