// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.webdav

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.basicAuth
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLParserException
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import io.ktor.http.withCharset
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.currentCoroutineContext

/** A WebDAV folder and the login for it. [url] ends with a slash. */
data class WebDavAccount(val url: String, val user: String, val password: String) {
    override fun toString() = "WebDavAccount($url, $user)"
}

/** What checking an account found. */
sealed interface CheckResult {
    data object Ok : CheckResult
    data object InvalidUrl : CheckResult
    data object Unauthorized : CheckResult
    data object NotFound : CheckResult
    data object NotAFolder : CheckResult
    data object NotWebDav : CheckResult
    data class Tls(val detail: String?) : CheckResult
    data class Unreachable(val detail: String?) : CheckResult
    data class Other(val status: Int) : CheckResult
}

/** What a SEARCH request found. */
sealed interface SearchOutcome {
    data class Found(val entries: List<DavEntry>) : SearchOutcome
    /** The server does not know SEARCH, or not at this address. */
    data object Unsupported : SearchOutcome
    /** Offline, the login was refused, or the server had trouble: try again later. */
    data object Failed : SearchOutcome
}

class HttpStatusException(val status: Int) : IOException("HTTP $status")

object WebDavApi {
    private const val MAX_REDIRECTS = 5
    private val REDIRECTS = setOf(301, 302, 303, 307, 308)

    /** Answers to SEARCH that mean the server does not support it. */
    private val UNSUPPORTED = setOf(400, 403, 404, 405, 415, 422, 501)

    private val PROPS = """
        <d:prop>
            <d:displayname/>
            <d:getcontenttype/>
            <d:resourcetype/>
            <d:getcontentlength/>
            <d:getlastmodified/>
            <oc:fileid/>
            <oc:size/>
        </d:prop>
    """.trimIndent()

    // PROPS goes in after trimIndent: put in before, its lines would keep the template's indent in
    // front of <?xml, which makes the body bad XML (Nextcloud answers 400)
    internal val PROPFIND = """
        <?xml version="1.0" encoding="UTF-8"?>
        <d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">
        @PROPS@
        </d:propfind>
    """.trimIndent().replace("@PROPS@", PROPS)

    private val QUOTA = """<?xml version="1.0" encoding="UTF-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:quota-available-bytes/></d:prop></d:propfind>"""

    fun createClient() = HttpClient(OkHttp) {
        expectSuccess = false
        // Followed by hand, so that the login only goes to the account's own server.
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 60_000
        }
        install(UserAgent) { agent = "Escale" }
    }

    /** Address with a slash at the end, as WebDAV folders have; null when it is not http(s). */
    fun normalizeUrl(url: String): String? {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", true) && !trimmed.startsWith("http://", true)) return null
        if (trimmed.substringAfter("://").substringBefore('/').isEmpty()) return null
        return if (trimmed.endsWith('/')) trimmed else "$trimmed/"
    }

    /** Whether the answer to a SEARCH means that the server does not do SEARCH there. */
    fun searchUnsupported(status: Int, multistatus: Boolean): Boolean =
        status in UNSUPPORTED || (status in 200..299 && !multistatus)

    fun searchBody(scope: String, query: String, limit: Int): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <d:searchrequest xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">
            <d:basicsearch>
                <d:select>
                    @PROPS@
                </d:select>
                <d:from>
                    <d:scope>
                        <d:href>${escape(scope)}</d:href>
                        <d:depth>infinity</d:depth>
                    </d:scope>
                </d:from>
                <d:where>
                    <d:like>
                        <d:prop><d:displayname/></d:prop>
                        <d:literal>%${escape(query.replace("%", "").replace("_", ""))}%</d:literal>
                    </d:like>
                </d:where>
                <d:orderby/>
                <d:limit><d:nresults>$limit</d:nresults></d:limit>
            </d:basicsearch>
        </d:searchrequest>
    """.trimIndent().replace("@PROPS@", PROPS)

    /** Where SEARCH may be answered: the folder itself, or the root of Nextcloud's and ownCloud's WebDAV. */
    fun searchArbiters(accountUrl: String): List<String> {
        val marker = "/remote.php/dav/"
        val root = accountUrl.indexOf(marker).takeIf { it > 0 }?.let { accountUrl.substring(0, it + marker.length) }
        return listOfNotNull(root, accountUrl).distinct()
    }

    suspend fun check(client: HttpClient, account: WebDavAccount): CheckResult = try {
        send(client, account, "PROPFIND", account.url, depth = "0", body = PROPFIND) { response, _ ->
            when (val status = response.status.value) {
                207 -> {
                    val entries = try {
                        Multistatus.parse(response.bodyAsChannel().toInputStream())
                    } catch (_: NotMultistatusException) {
                        return@send CheckResult.NotWebDav
                    }
                    if (entries.firstOrNull()?.isDirectory == true) CheckResult.Ok else CheckResult.NotAFolder
                }
                401 -> CheckResult.Unauthorized
                404, 410 -> CheckResult.NotFound
                in 200..299, 405, 501 -> CheckResult.NotWebDav
                else -> CheckResult.Other(status)
            }
        }
    } catch (e: SSLException) {
        CheckResult.Tls(e.message)
    } catch (e: UnknownHostException) {
        CheckResult.Unreachable(e.message)
    } catch (e: IOException) {
        if (e.cause is SSLException) CheckResult.Tls(e.cause?.message) else CheckResult.Unreachable(e.message)
    } catch (_: URLParserException) {
        CheckResult.InvalidUrl
    } catch (_: IllegalArgumentException) {
        CheckResult.InvalidUrl
    }

    /** Asks [arbiter] for up to [limit] names in the account folder that contain [query]. */
    suspend fun search(client: HttpClient, account: WebDavAccount, arbiter: String, query: String, limit: Int): SearchOutcome = try {
        send(client, account, "SEARCH", arbiter, depth = null, body = searchBody(account.url, query, limit)) { response, at ->
            val status = response.status.value
            val entries = if (status == 207) try {
                Multistatus.parse(response.bodyAsChannel().toInputStream())
            } catch (_: NotMultistatusException) {
                null
            } else null
            when {
                entries != null -> {
                    val self = DavPath.comparable(account.url)
                    SearchOutcome.Found(entries
                        .map { it.copy(href = DavPath.resolve(at, it.href)) }
                        .filter { DavPath.comparable(it.href) != self })
                }
                searchUnsupported(status, multistatus = false) -> SearchOutcome.Unsupported
                else -> SearchOutcome.Failed
            }
        }
    } catch (_: IOException) {
        SearchOutcome.Failed
    } catch (_: IllegalArgumentException) {
        SearchOutcome.Failed
    }

    /** What is directly in the folder at [url], with whole addresses. Throws when the folder cannot be read. */
    suspend fun list(client: HttpClient, account: WebDavAccount, url: String): List<DavEntry> =
        send(client, account, "PROPFIND", url, depth = "1", body = PROPFIND) { response, at ->
            if (response.status.value != 207) throw HttpStatusException(response.status.value)
            val self = DavPath.comparable(at)
            Multistatus.parse(response.bodyAsChannel().toInputStream())
                .map { it.copy(href = DavPath.resolve(at, it.href)) }
                .filter { DavPath.comparable(it.href) != self }
        }

    /**
     * Walks the folder tree breadth first, for servers without SEARCH. Hidden entries (starting with
     * a dot) are left out, and so is what is past [maxEntries] or [maxDepth] folders down.
     */
    suspend fun walk(client: HttpClient, account: WebDavAccount, maxEntries: Int = 20_000, maxDepth: Int = 12): List<DavEntry> {
        val found = mutableListOf<DavEntry>()
        val seen = mutableSetOf(DavPath.comparable(account.url))
        val queue = ArrayDeque(listOf(account.url to 0))
        var first = true
        while (queue.isNotEmpty() && found.size < maxEntries) {
            currentCoroutineContext().ensureActive()
            val (folder, depth) = queue.removeFirst()
            val children = try {
                list(client, account, folder)
            } catch (e: Exception) {
                // Without the top folder there is no index; a folder further down can be skipped.
                if (first || e is kotlinx.coroutines.CancellationException) throw e
                continue
            }
            first = false
            for (child in children) {
                if (child.name.startsWith('.')) continue
                if (!seen.add(DavPath.comparable(child.href))) continue
                found += child
                if (found.size >= maxEntries) break
                if (child.isDirectory && depth + 1 < maxDepth) queue.addLast(child.href to depth + 1)
            }
        }
        return found
    }

    /** Saves the file at [url] into [target], telling [progress] the bytes read so far and the size, or -1. */
    suspend fun download(client: HttpClient, account: WebDavAccount, url: String, target: File, progress: (Long, Long) -> Unit) {
        send(client, account, "GET", url, depth = null, body = null) { response, _ ->
            if (response.status.value != 200) throw HttpStatusException(response.status.value)
            val total = response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: -1L
            val input = response.bodyAsChannel().toInputStream()
            target.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var read = 0L
                progress(0, total)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                    read += count
                    progress(read, total)
                }
            }
        }
    }

    /** The file or folder at [url], or null when there is none. */
    suspend fun entry(client: HttpClient, account: WebDavAccount, url: String): DavEntry? =
        send(client, account, "PROPFIND", url, depth = "0", body = PROPFIND) { response, at ->
            when (val status = response.status.value) {
                207 -> Multistatus.parse(response.bodyAsChannel().toInputStream()).firstOrNull()
                    ?.let { it.copy(href = DavPath.resolve(at, it.href)) }
                404, 410 -> null
                else -> throw HttpStatusException(status)
            }
        }

    /** The first [limit] bytes of the file at [url]; servers without ranges send it all, and the rest is not read. */
    suspend fun start(client: HttpClient, account: WebDavAccount, url: String, limit: Int): ByteArray =
        send(client, account, "GET", url, depth = null, body = null, headers = mapOf("Range" to "bytes=0-${limit - 1}")) { response, _ ->
            when (response.status.value) {
                200, 206 -> response.bodyAsChannel().toInputStream().upTo(limit)
                416 -> ByteArray(0) // an empty file has no first byte
                else -> throw HttpStatusException(response.status.value)
            }
        }

    /** The bytes that are free at the folder [url] (RFC 4331), or -1 when the server doesn't say or has no limit. */
    suspend fun free(client: HttpClient, account: WebDavAccount, url: String): Long =
        send(client, account, "PROPFIND", url, depth = "0", body = QUOTA) { response, _ ->
            if (response.status.value != 207) throw HttpStatusException(response.status.value)
            freeIn(response.bodyAsChannel().toInputStream().readBytes().decodeToString())
        }

    private fun InputStream.upTo(limit: Int): ByteArray {
        val bytes = ByteArray(limit)
        var length = 0
        while (length < limit) {
            val count = read(bytes, length, limit - length)
            if (count < 0) break
            length += count
        }
        return bytes.copyOf(length)
    }

    internal fun freeIn(multistatus: String): Long =
        Regex("""quota-available-bytes[^>]*>\s*(\d+)\s*<""").find(multistatus)?.groupValues?.get(1)?.toLongOrNull() ?: -1

    /** Uploads [file], or an empty file when it is null. With [create], never replaces one that is there. */
    suspend fun put(client: HttpClient, account: WebDavAccount, url: String, file: File?, create: Boolean = false) {
        val content = object : OutgoingContent.WriteChannelContent() {
            override val contentLength = file?.length() ?: 0L
            override val contentType = ContentType.Application.OctetStream
            override suspend fun writeTo(channel: ByteWriteChannel) {
                if (file == null) return
                file.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        channel.writeFully(buffer, 0, count)
                    }
                }
            }
        }
        val headers = if (create) mapOf("If-None-Match" to "*") else emptyMap()
        expect(send(client, account, "PUT", url, depth = null, body = null, upload = content, headers = headers) { r, _ -> r.status.value })
    }

    suspend fun createFolder(client: HttpClient, account: WebDavAccount, url: String) =
        expect(send(client, account, "MKCOL", url, depth = null, body = null) { r, _ -> r.status.value })

    suspend fun delete(client: HttpClient, account: WebDavAccount, url: String) =
        expect(send(client, account, "DELETE", url, depth = null, body = null) { r, _ -> r.status.value })

    /** MOVE or COPY on the server. Never replaces what is at [to]. */
    suspend fun transfer(client: HttpClient, account: WebDavAccount, from: String, to: String, copy: Boolean) =
        expect(send(client, account, if (copy) "COPY" else "MOVE", from, depth = if (copy) "infinity" else null, body = null, headers = transferHeaders(to)) { r, _ -> r.status.value })

    fun transferHeaders(to: String) = mapOf("Destination" to to, "Overwrite" to "F")

    private fun expect(status: Int) {
        if (status !in 200..299) throw HttpStatusException(status)
    }

    /** Sends a request, following redirects. The login is only sent to the account's own server. */
    private suspend fun <T> send(
        client: HttpClient,
        account: WebDavAccount,
        method: String,
        url: String,
        depth: String?,
        body: String?,
        upload: OutgoingContent? = null,
        headers: Map<String, String> = emptyMap(),
        block: suspend (HttpResponse, String) -> T,
    ): T {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val statement = client.prepareRequest {
                this.method = HttpMethod(method)
                url(current)
                if (DavPath.origin(current) == DavPath.origin(account.url)) basicAuth(account.user, account.password)
                if (depth != null) header("Depth", depth)
                for ((name, value) in headers) header(name, value)
                if (body != null) setBody(TextContent(body, ContentType.Text.Xml.withCharset(Charsets.UTF_8)))
                else if (upload != null) setBody(upload)
            }
            val next = statement.execute { response ->
                val location = response.headers[HttpHeaders.Location]
                if (response.status.value in REDIRECTS && location != null) Redirect(DavPath.resolve(current, location))
                else Done(block(response, current))
            }
            when (next) {
                is Done -> return next.value
                is Redirect -> current = next.url
            }
        }
        throw IOException("Too many redirects")
    }

    private sealed interface Step<out T>
    private class Done<T>(val value: T) : Step<T>
    private class Redirect(val url: String) : Step<Nothing>

    private fun escape(text: String) = text
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
