// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.dav.tasks

import at.bitfire.dav4jvm.Error
import at.bitfire.dav4jvm.ktor.DavCollection
import at.bitfire.dav4jvm.ktor.exception.ForbiddenException
import at.bitfire.dav4jvm.ktor.exception.HttpException
import at.bitfire.dav4jvm.ktor.exception.NotFoundException
import at.bitfire.dav4jvm.ktor.exception.PreconditionFailedException
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emptyFlow
import local.escale.dav.DavUtils.extractFileName
import local.escale.dav.local.SyncState
import local.escale.dav.remote.CollectionSyncItem
import local.escale.dav.remote.InternalMemberState
import local.escale.dav.remote.WebDavCollection

/** A task list on a server, in memory. */
internal class FakeServer(private val url: String) : WebDavCollection {
    /** The files by their names, with their ETags. */
    val files = sortedMapOf<String, Pair<String, String>>()
    private var version = 0

    /** How often each kind of request came. */
    val requests = mutableMapOf<String, Int>()

    /** Called before a file is taken; may throw. */
    var beforePut: (String) -> Unit = {}

    // ---- What a test does, as another client ----

    fun put(name: String, text: String) {
        files[name] = "\"${++version}\"" to text.trimIndent().trim().replace("\n", "\r\n") + "\r\n"
    }

    fun edit(name: String, change: (String) -> String) = put(name, change(files.getValue(name).second.replace("\r\n", "\n")))

    fun delete(name: String) {
        files.remove(name)
        version++
    }

    fun todo(uid: String, vararg lines: String) = put("$uid.ics", vcalendar("BEGIN:VTODO", "UID:$uid", "DTSTAMP:20261201T080000Z", *lines, "END:VTODO"))

    /** The only file with [text] in it. */
    fun name(text: String) = files.entries.single { text in it.value.second }.key
    fun text(name: String) = files.getValue(name).second.replace("\r\n ", "").replace("\r\n", "\n")

    // ---- The interface ----

    private fun count(what: String) = requests.merge(what, 1, Int::plus)

    override val davCollection: DavCollection get() = throw UnsupportedOperationException()

    override suspend fun createMember(fileName: String, content: OutgoingContent, additionalHeaders: Map<String, String>): WebDavCollection.PutMemberResult {
        count("create")
        beforePut(fileName)
        if (fileName in files) throw answer<PreconditionFailedException>(HttpStatusCode.PreconditionFailed)
        put(fileName, (content as TextContent).text)
        return WebDavCollection.PutMemberResult(eTag = files.getValue(fileName).first)
    }

    override suspend fun updateMember(
        fileName: String, content: OutgoingContent, ifETag: String?, ifScheduleTag: String?, additionalHeaders: Map<String, String>,
    ): WebDavCollection.PutMemberResult {
        count("update")
        beforePut(fileName)
        if (ifETag != null && files[fileName]?.first != ifETag) throw answer<PreconditionFailedException>(HttpStatusCode.PreconditionFailed)
        put(fileName, (content as TextContent).text)
        return WebDavCollection.PutMemberResult(eTag = files.getValue(fileName).first)
    }

    override suspend fun deleteMember(fileName: String, ifETag: String?, ifScheduleTag: String?, additionalHeaders: Map<String, String>) {
        count("delete")
        if (fileName !in files) throw answer<NotFoundException>(HttpStatusCode.NotFound)
        if (ifETag != null && files.getValue(fileName).first != ifETag) throw answer<PreconditionFailedException>(HttpStatusCode.PreconditionFailed)
        delete(fileName)
    }

    override suspend fun queryCapabilities() = WebDavCollection.QueryCapabilitiesResult(querySyncState(), WebDavCollection.Capabilities(canCollectionSync = true))
    override suspend fun querySyncState() = SyncState(SyncState.Type.CTAG, version.toString())

    override fun listFilteredMembers(): Flow<InternalMemberState> {
        count("list")
        return files.map { InternalMemberState(Url(url + it.key), it.value.first) }.asFlow()
    }

    override fun listChanges(since: SyncState?): Flow<CollectionSyncItem> = emptyFlow()

    override fun multiget(urls: List<Url>, capabilities: WebDavCollection.Capabilities): Flow<WebDavCollection.MultiGetItem> {
        count("get")
        return urls.mapNotNull { url -> files[extractFileName(url)]?.let { WebDavCollection.MultiGetItem(url, it.first, null, it.second) } }.asFlow()
    }

    companion object {
        fun vcalendar(vararg lines: String) = (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Test//EN") + lines + "END:VCALENDAR").joinToString("\n")
        /** dav4jvm makes these from an answer only, with constructors of its own. */
        private inline fun <reified E : HttpException> answer(status: HttpStatusCode): E {
            val info = Class.forName("at.bitfire.dav4jvm.ktor.exception.HttpResponseInfo")
            val answer = info.declaredConstructors.first { it.parameterCount == 5 }.newInstance(status, null, null, emptyList<Error>(), null)
            return E::class.java.getDeclaredConstructor(info).newInstance(answer) as E
        }

        fun forbidden(): Nothing = throw answer<ForbiddenException>(HttpStatusCode.Forbidden)
    }
}
