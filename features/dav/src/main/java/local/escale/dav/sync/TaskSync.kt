package local.escale.dav.sync

import at.bitfire.dav4jvm.ktor.DavCalendar
import at.bitfire.dav4jvm.ktor.exception.ForbiddenException
import at.bitfire.dav4jvm.ktor.exception.HttpException
import at.bitfire.dav4jvm.ktor.exception.PreconditionFailedException
import at.bitfire.synctools.exception.InvalidResourceException
import io.ktor.http.content.TextContent
import local.escale.dav.DavUtils
import local.escale.dav.DavUtils.extractFileName
import local.escale.dav.remote.WebDavCollection
import local.escale.dav.tasks.LocalTask
import local.escale.dav.tasks.LocalTaskList
import local.escale.dav.tasks.RemoteTask
import java.util.logging.Level

/**
 * Syncs a task list with one in Tasks.org, which was [scanned][LocalTaskList.scan] before.
 *
 * Other than for events, a change here is not given up when the server has another one: the server's version is merged
 * into the task, and the result goes up at the end.
 */
internal class TaskSync(override val local: LocalTaskList, override val remote: WebDavCollection, full: Boolean) : CollectionSync<LocalTask>(full) {
    private lateinit var capabilities: WebDavCollection.Capabilities
    private var refused: HttpException? = null

    /** The changes are of every object in the collection, and it may hold events too. */
    override fun canSyncChanges(capabilities: WebDavCollection.Capabilities) = false

    override suspend fun uploadDirty(capabilities: WebDavCollection.Capabilities): Boolean {
        this.capabilities = capabilities
        return super.uploadDirty(capabilities)
    }

    override suspend fun upload(resource: LocalTask, capabilities: WebDavCollection.Capabilities): Upload {
        val task = resource.toUpload()
        return Upload(DavUtils.fileNameFromUid(task.uid.orEmpty(), "ics"), TextContent(task.text, DavCalendar.MIME_ICALENDAR_UTF8))
    }

    override suspend fun discard(resource: LocalTask, fileName: String, e: HttpException) {
        logger.warning("The server refused a task (HTTP ${e.statusCode}, ${e.errors})")
        when {
            e is PreconditionFailedException -> if (resource.fileName == null) resource.adopt(fileName)
            e is ForbiddenException && resource.fileName != null -> super.discard(resource, fileName, e)
            // It stays here as it is, and is tried again the next time.
            else -> refused = e
        }
        local.lastSyncState = null
    }

    override suspend fun store(item: WebDavCollection.MultiGetItem) {
        val fileName = extractFileName(item.url)
        try {
            val task = RemoteTask.parse(item.content)
            if (task == null) logger.warning("$fileName does not have exactly one task, leaving it out")
            else local.store(fileName, item.eTag, task)
        } catch (e: InvalidResourceException) {
            logger.log(Level.WARNING, "$fileName is not valid, leaving it out", e)
        }
    }

    override suspend fun finish() {
        local.settle()
        // What was merged, and what the server had deleted while it was changed here.
        if (!local.readOnly) super.uploadDirty(capabilities)
        refused?.let { throw it }
    }
}
