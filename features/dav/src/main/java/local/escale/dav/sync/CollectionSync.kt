/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav.sync

import at.bitfire.dav4jvm.Error
import at.bitfire.dav4jvm.ktor.exception.ConflictException
import at.bitfire.dav4jvm.ktor.exception.DavException
import at.bitfire.dav4jvm.ktor.exception.ForbiddenException
import at.bitfire.dav4jvm.ktor.exception.GoneException
import at.bitfire.dav4jvm.ktor.exception.HttpException
import at.bitfire.dav4jvm.ktor.exception.NotFoundException
import at.bitfire.dav4jvm.ktor.exception.PreconditionFailedException
import at.bitfire.dav4jvm.property.webdav.SyncToken
import at.bitfire.dav4jvm.property.webdav.WebDAV
import io.ktor.http.Url
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.flow.toList
import local.escale.dav.DavUtils.extractFileName
import local.escale.dav.local.LocalCollection
import local.escale.dav.local.LocalResource
import local.escale.dav.local.SyncState
import local.escale.dav.remote.CollectionSyncItem
import local.escale.dav.remote.InternalMemberState
import local.escale.dav.remote.WebDavCollection
import java.util.Optional
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Syncs one collection of a server with its copy in Android's storage. Local changes go up first, then
 * the server's come down. Where both changed, the server wins.
 *
 * @param full compare everything, also when the server says nothing changed
 */
internal abstract class CollectionSync<L : LocalResource>(private val full: Boolean) {

    protected val logger: Logger get() = Logger.getLogger(javaClass.name)

    protected abstract val local: LocalCollection<L>
    protected abstract val remote: WebDavCollection

    /** An object ready to be sent. */
    class Upload(val fileName: String, val content: OutgoingContent, val sequence: Int? = null)

    suspend fun run() {
        prepare()
        val (state, capabilities) = remote.queryCapabilities()
        val changed = deleteLocallyDeleted() or uploadDirty(capabilities)
        if (full) local.lastSyncState = null
        if (!changed && !full && state != null && local.lastSyncState.let { it?.type == state.type && it.value == state.value && it.initialSync != true }) {
            logger.info("Nothing changed on the server")
            return
        }
        if (canSyncChanges(capabilities)) syncChanges(capabilities)
        else syncListing(capabilities, if (changed) remote.querySyncState() else state)
    }

    protected open suspend fun prepare() {}

    /** Whether to ask only for the changes since the last time. Otherwise everything is listed and compared. */
    protected open fun canSyncChanges(capabilities: WebDavCollection.Capabilities) = capabilities.canCollectionSync

    protected abstract suspend fun upload(resource: L, capabilities: WebDavCollection.Capabilities): Upload

    /** Stores a downloaded object. */
    protected abstract suspend fun store(item: WebDavCollection.MultiGetItem)

    protected open suspend fun finish() {}

    // ---- Local changes ----

    /** Deletes on the server what was deleted here. True when something was, so the server has to be asked again. */
    private suspend fun deleteLocallyDeleted(): Boolean {
        if (local.readOnly) return ReadOnlyPolicy.resetDeleted(local)
        var deleted = false
        for (resource in local.findDeleted().toList()) {
            val fileName = resource.fileName
            if (fileName != null) {
                val scheduleTag = resource.scheduleTag
                try {
                    remote.deleteMember(fileName, ifETag = resource.eTag.takeIf { scheduleTag == null }, ifScheduleTag = scheduleTag)
                } catch (e: HttpException) {
                    when {
                        e is NotFoundException || e is GoneException -> {}
                        // It changed on the server or may not be deleted: list everything, so it comes back.
                        e is PreconditionFailedException || e is ForbiddenException || e is ConflictException -> {
                            logger.warning("The server kept $fileName (HTTP ${e.statusCode})")
                            local.lastSyncState = null
                        }
                        // Keep it marked as deleted and try again next time.
                        else -> throw e
                    }
                }
                deleted = true
            }
            resource.deleteLocal()
        }
        return deleted
    }

    protected open suspend fun uploadDirty(capabilities: WebDavCollection.Capabilities): Boolean {
        if (local.readOnly) return ReadOnlyPolicy.resetDirty(local)
        val dirty = local.findDirty().toList()
        for (resource in dirty) uploadOne(resource, capabilities)
        return dirty.isNotEmpty()
    }

    private suspend fun uploadOne(resource: L, capabilities: WebDavCollection.Capabilities) {
        val existing = resource.fileName
        val upload = upload(resource, capabilities)
        val fileName = existing ?: upload.fileName
        try {
            val result = if (existing == null) {
                remote.createMember(fileName, upload.content)
            } else {
                val scheduleTag = resource.scheduleTag
                remote.updateMember(fileName, upload.content, ifETag = resource.eTag.takeIf { scheduleTag == null }, ifScheduleTag = scheduleTag)
            }
            if (upload.sequence != null) resource.updateSequence(upload.sequence)
            resource.clearDirty(Optional.of(fileName), result.eTag, result.scheduleTag)
        } catch (e: HttpException) {
            when (e) {
                // Not allowed, or the server does not accept the object. It would refuse it every time.
                is ForbiddenException -> discard(resource, fileName, e)
                // Gone from the server. When it is a new object, its whole collection is.
                is NotFoundException, is GoneException -> if (existing == null) throw e else discard(resource, fileName, e)
                // Changed on the server since, or a new object is there already from a sync that was cut off.
                is PreconditionFailedException -> discard(resource, fileName, e)
                is ConflictException -> if (existing == null && e.errors.isEmpty()) throw e else discard(resource, fileName, e)
                else -> throw e
            }
        }
    }

    /**
     * Gives up a local change: the server's version replaces it, or it is deleted when the server has none.
     * Everything is listed again for that, as the server would not report the object as changed.
     */
    protected open suspend fun discard(resource: L, fileName: String, e: HttpException) {
        logger.log(Level.WARNING, "The server refused a change (HTTP ${e.statusCode}, ${e.errors}), taking its version")
        resource.clearDirty(Optional.empty(), null, null)
        local.lastSyncState = null
    }

    // ---- The server's changes ----

    /** Lists everything and compares, for servers that cannot say what changed. */
    private suspend fun syncListing(capabilities: WebDavCollection.Capabilities, state: SyncState?) {
        local.markNotDirty(0)
        download(remote.listFilteredMembers().toList().filter { isNew(it) }.map { it.href }, capabilities)
        local.removeNotDirtyMarked(0)
        finish()
        local.lastSyncState = state
    }

    /** Asks for the changes since the last sync (RFC 6578). */
    private suspend fun syncChanges(capabilities: WebDavCollection.Capabilities) {
        var state = local.lastSyncState?.takeIf { it.type == SyncState.Type.SYNC_TOKEN }
        // The first time, or when it was cut off: afterwards, what the server did not list is deleted here.
        var first = state == null || state.initialSync == true
        if (state == null) local.markNotDirty(0)
        do {
            val changes = try {
                remote.listChanges(state).toList()
            } catch (e: HttpException) {
                if (state == null || !e.errors.contains(Error(WebDAV.ValidSyncToken))) throw e
                logger.info("The server forgot our sync token, starting over")
                first = true
                local.markNotDirty(0)
                remote.listChanges(null).toList()
            }
            val (token, more) = apply(changes, capabilities)
            state = SyncState.fromSyncToken(token ?: throw DavException("The server sent no sync token"), first)
            local.lastSyncState = state
        } while (more)
        if (first) {
            local.removeNotDirtyMarked(0)
            local.lastSyncState = state.copy(initialSync = false)
        }
        finish()
    }

    private suspend fun apply(changes: List<CollectionSyncItem>, capabilities: WebDavCollection.Capabilities): Pair<SyncToken?, Boolean> {
        val wanted = mutableListOf<Url>()
        for (item in changes) when (item) {
            is CollectionSyncItem.ChangedMember -> if (isNew(item.memberState)) wanted += item.memberState.href
            is CollectionSyncItem.RemovedMember -> local.findByName(extractFileName(item.href))?.deleteLocal()
            else -> {}
        }
        download(wanted, capabilities)
        return changes.filterIsInstance<CollectionSyncItem.SyncToken>().lastOrNull()?.token to changes.any { it is CollectionSyncItem.FurtherChanges }
    }

    /** Whether an object on the server has to be fetched. Also marks its copy here as still being on the server. */
    private suspend fun isNew(member: InternalMemberState): Boolean {
        val copy = local.findByName(member.fileName)
        copy?.updateFlags(LocalResource.FLAG_REMOTELY_PRESENT)
        // Without an ETag it would have to be fetched every time (some servers forget it).
        return member.eTag != null && copy?.eTag != member.eTag
    }

    private suspend fun download(urls: List<Url>, capabilities: WebDavCollection.Capabilities) {
        for (batch in urls.chunked(BATCH)) remote.multiget(batch, capabilities).toList().forEach { store(it) }
    }

    private companion object {
        const val BATCH = 20
    }
}
