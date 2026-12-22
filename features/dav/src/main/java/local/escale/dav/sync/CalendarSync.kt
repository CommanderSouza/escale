/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav.sync

import at.bitfire.dav4jvm.ktor.DavCalendar
import at.bitfire.synctools.exception.InvalidResourceException
import at.bitfire.synctools.icalendar.CalendarUidSplitter
import at.bitfire.synctools.icalendar.ICalendarGenerator
import at.bitfire.synctools.icalendar.ICalendarParser
import at.bitfire.synctools.mapping.calendar.AndroidEventBuilder
import at.bitfire.synctools.mapping.calendar.AndroidEventHandler
import at.bitfire.synctools.mapping.calendar.DefaultProdIdGenerator
import at.bitfire.synctools.mapping.calendar.SequenceUpdater
import io.ktor.http.content.TextContent
import local.escale.dav.DavUtils
import local.escale.dav.DavUtils.extractFileName
import local.escale.dav.local.LocalCalendar
import local.escale.dav.local.LocalEvent
import local.escale.dav.local.LocalResource
import local.escale.dav.remote.CalDavCollection
import local.escale.dav.remote.WebDavCollection
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.component.VEvent
import java.io.StringReader
import java.io.StringWriter
import java.util.logging.Level

/** @param all whether past events are wanted too: only then the server can be asked for just the changes */
internal class CalendarSync(
    override val local: LocalCalendar,
    override val remote: CalDavCollection,
    private val all: Boolean,
    full: Boolean,
) : CollectionSync<LocalEvent>(full) {

    override suspend fun prepare() {
        // An event and its changed occurrences are one object on the server.
        local.recurringCalendar.processDeletedExceptions()
        local.recurringCalendar.processDirtyExceptions()
        local.androidCalendar.deleteDirtyEventsWithoutInstances()
    }

    override fun canSyncChanges(capabilities: WebDavCollection.Capabilities) = all && super.canSyncChanges(capabilities)

    override suspend fun upload(resource: LocalEvent, capabilities: WebDavCollection.Capabilities): Upload {
        val event = resource.androidEvent
        val sequence = SequenceUpdater().increaseSequence(event.main)
        val mapped = AndroidEventHandler(local.androidCalendar.account.name, DefaultProdIdGenerator(PRODUCT)).mapToVEvents(event)
        if (mapped.generatedUid) resource.updateUid(mapped.uid)
        val text = StringWriter().also { ICalendarGenerator().write(mapped.associatedEvents, it) }.toString()
        return Upload(DavUtils.fileNameFromUid(mapped.uid, "ics"), TextContent(text, DavCalendar.MIME_ICALENDAR_UTF8), sequence)
    }

    override suspend fun store(item: WebDavCollection.MultiGetItem) {
        val fileName = extractFileName(item.url)
        try {
            val calendar = ICalendarParser().parse(StringReader(item.content))
            // The main event, and occurrences of it that were changed.
            val event = CalendarUidSplitter<VEvent>().associateByUid(calendar, Component.VEVENT).values.singleOrNull()
            if (event == null) {
                logger.warning("$fileName does not have exactly one event, leaving it out")
                return
            }
            val entity = AndroidEventBuilder(local.androidCalendar, fileName, item.eTag, item.scheduleTag, LocalResource.FLAG_REMOTELY_PRESENT).build(event)
            val copy = local.findByName(fileName)
            if (copy != null) copy.update(entity) else local.add(entity)
        } catch (e: InvalidResourceException) {
            logger.log(Level.WARNING, "$fileName is not valid, leaving it out", e)
        }
    }

    companion object {
        const val PRODUCT = "-//local.escale//Escale//EN"
    }
}
