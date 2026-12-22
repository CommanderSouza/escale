package local.escale.dav

import android.provider.CalendarContract.Reminders
import at.bitfire.synctools.exception.InvalidICalendarException
import at.bitfire.synctools.exception.InvalidResourceException
import at.bitfire.synctools.icalendar.CalendarUidSplitter
import at.bitfire.synctools.icalendar.ICalendarParser
import at.bitfire.synctools.mapping.calendar.AndroidEventBuilder
import at.bitfire.synctools.storage.calendar.AndroidCalendar
import at.bitfire.synctools.storage.calendar.EventAndExceptions
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.charset
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.flow.toList
import local.escale.dav.local.LocalCalendar
import local.escale.dav.local.LocalResource
import net.fortuna.ical4j.model.Calendar
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.Property
import net.fortuna.ical4j.model.component.VEvent
import java.io.StringReader
import java.security.MessageDigest
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.jvm.optionals.getOrNull

/** Fetches a calendar file and copies its events into a calendar on the device. The idea is ICSx5's. */
internal class SubscriptionSync(private val client: HttpClient) {
    private val logger get() = Logger.getLogger(javaClass.name)

    class File(val calendar: Calendar, val etag: String?, val modified: String?) {
        /** The name and color the calendar gives itself, for a new subscription. */
        val name get() = text("X-WR-CALNAME") ?: text("NAME")
        val color get() = (text("X-APPLE-CALENDAR-COLOR") ?: text("COLOR"))?.let { color(it) }

        private fun text(property: String) = calendar.getProperty<Property>(property).getOrNull()?.value?.trim()?.takeIf { it.isNotEmpty() }
    }

    class HttpStatus(val status: Int) : Exception("HTTP $status")

    /** Null when the file did not change since [etag] and [modified]. */
    suspend fun fetch(url: String, etag: String? = null, modified: String? = null): File? {
        val response = client.get(url) {
            header(HttpHeaders.Accept, "text/calendar, */*;q=0.9")
            etag?.let { header(HttpHeaders.IfNoneMatch, it) }
            modified?.let { header(HttpHeaders.IfModifiedSince, it) }
        }
        if (response.status == HttpStatusCode.NotModified) return null
        if (!response.status.isSuccess()) throw HttpStatus(response.status.value)
        val text = text(response)
        // The parser takes an empty calendar out of nearly anything: a web page must not empty the calendar.
        if (!text.trimStart('\uFEFF', ' ', '\r', '\n').startsWith("BEGIN:VCALENDAR", ignoreCase = true)) throw InvalidICalendarException("Not a calendar")
        return File(ICalendarParser().parse(StringReader(text)), response.headers[HttpHeaders.ETag], response.headers[HttpHeaders.LastModified])
    }

    private suspend fun text(response: HttpResponse): String {
        val charset = runCatching { response.contentType()?.charset() }.getOrNull() ?: Charsets.UTF_8
        return response.bodyAsBytes().toString(charset)
    }

    /** Adds, updates and deletes events, leaving alone those that are the same as before. */
    suspend fun store(file: Calendar, target: AndroidCalendar, reminders: Boolean) {
        val local = LocalCalendar(target)
        val old = local.all().toList().associateBy { it.fileName }.toMutableMap()
        for ((uid, event) in CalendarUidSplitter<VEvent>().associateByUid(file, Component.VEVENT)) {
            val hash = hash(listOfNotNull(event.main) + event.exceptions, reminders)
            val name = uid ?: hash
            val before = old.remove(name)
            if (before?.eTag == hash) continue
            try {
                val entity = AndroidEventBuilder(target, name, hash, null, LocalResource.FLAG_REMOTELY_PRESENT).build(event)
                val wanted = if (reminders) entity else entity.withoutReminders()
                if (before != null) before.update(wanted) else local.add(wanted)
            } catch (e: InvalidResourceException) {
                logger.log(Level.WARNING, "Leaving out an event that is not valid", e)
            }
        }
        old.values.forEach { it.deleteLocal() }
    }

    private fun EventAndExceptions.withoutReminders() = apply {
        (exceptions + main).forEach { event -> event.subValues.removeAll { it.uri == Reminders.CONTENT_URI } }
    }

    /** What the events say. DTSTAMP is left out: many servers write the time of the download there. */
    private fun hash(events: List<VEvent>, reminders: Boolean): String {
        val text = events.joinToString("") { it.toString() }.lineSequence().filterNot { it.startsWith("DTSTAMP") }.joinToString("\n")
        return MessageDigest.getInstance("SHA-256").digest("$reminders$text".toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }

    companion object {
        /** The address to fetch: webcal is only another name for https. */
        fun address(typed: String): String? {
            val text = typed.trim()
            if (text.isEmpty() || text.any { it.isWhitespace() }) return null
            val scheme = text.substringBefore("://", "").lowercase()
            val rest = text.substringAfter("://")
            return when (scheme) {
                "", "webcal", "webcals", "https" -> "https://$rest"
                "http" -> "http://$rest"
                else -> null
            }?.takeIf { rest.isNotEmpty() }
        }

        /** `#RRGGBB`, or with the opacity at the end, which is dropped. */
        fun color(text: String): Int? = Regex("#([0-9a-fA-F]{6})(?:[0-9a-fA-F]{2})?").matchEntire(text)
            ?.let { (0xFF000000 or it.groupValues[1].toLong(16)).toInt() }
    }
}
