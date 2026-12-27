// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.ntfy.core.Action
import local.escale.ntfy.core.Cursor
import local.escale.ntfy.core.Message
import local.escale.ntfy.core.Topic
import local.escale.ntfy.core.Wire
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** An answer that is an error: [status] is the HTTP one. */
class RefusedException(val status: Int) : IOException("HTTP $status") {
    val needsLogin get() = status == 401 || status == 403
}

/** Talks to ntfy servers. */
internal class Client {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    /** A server says something at least every 45 seconds; when it does not, the connection is gone. */
    private val patient = http.newBuilder().readTimeout(80, TimeUnit.SECONDS).build()

    /** What to send as `Authorization`, from a name and password, or a token when [user] is empty. */
    class Access(user: String, secret: String) {
        val header: String = if (user.isEmpty()) "Bearer $secret" else Credentials.basic(user, secret, Charsets.UTF_8)
    }

    private fun request(server: String, path: String, access: Access?) = Request.Builder().url("$server/$path")
        .header("User-Agent", "Escale").apply { if (access != null) header("Authorization", access.header) }

    /** Hands over events of [topics], all on [server], until the connection ends, which it always does with an exception. */
    suspend fun listen(server: String, topics: List<Topic>, since: Cursor?, access: Access?, onEvent: (Message) -> Unit): Nothing {
        patient.newCall(request(server, Wire.path(topics, since), access).build()).read { answer ->
            answer.lines(onEvent)
        }
        throw IOException("The server ended the connection")
    }

    /** The messages at hand of [topics], all on [server]. */
    suspend fun poll(server: String, topics: List<Topic>, since: Cursor?, access: Access?): List<Message> = buildList {
        http.newCall(request(server, Wire.path(topics, since, poll = true), access).build()).read { answer -> answer.lines(::add) }
    }

    /** Whether there is an ntfy server at this address. */
    suspend fun isServer(server: String): Boolean = try {
        http.newCall(request(server, "v1/health", null).build()).read { "\"healthy\"" in it.peekBody(1000).string() }
    } catch (_: RefusedException) {
        false
    }

    suspend fun send(topic: Topic, text: String, access: Access?) =
        http.newCall(request(topic.server, topic.name, access).post(text.toRequestBody()).build()).read {}

    /** The picture at [address], or null when it is too big to be an icon. */
    suspend fun picture(address: String): ByteArray? =
        http.newCall(Request.Builder().url(address).header("User-Agent", "Escale").build()).read { answer ->
            val source = answer.body.source()
            if (source.request(MAX_PICTURE + 1)) null else source.readByteArray()
        }

    /** Does what an "http" button asks for. */
    suspend fun act(action: Action) {
        val body = action.body.toRequestBody()
        val method = action.method.uppercase()
        val request = Request.Builder().url(action.url).apply {
            for ((name, value) in action.headers) header(name, value)
            method(method, body.takeUnless { method == "GET" || method == "HEAD" })
        }.build()
        http.newCall(request).read {}
    }

    private fun Response.lines(onEvent: (Message) -> Unit) {
        val source = body.source()
        while (!source.exhausted()) Wire.event(source.readUtf8LineStrict(MAX_LINE))?.let(onEvent)
    }

    /** Waits for the answer and reads it. Stops waiting, also in the middle of it, when the caller does. */
    private suspend fun <T> Call.read(read: (Response) -> T): T = coroutineScope {
        val call = this@read
        val watch = launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) {
                call.execute().use { if (it.isSuccessful) read(it) else throw RefusedException(it.code) }
            }
        } catch (e: IOException) {
            ensureActive() // closed from here, which is no error
            throw e
        } finally {
            watch.cancel()
        }
    }

    private companion object {
        const val MAX_LINE = 1024L * 1024
        const val MAX_PICTURE = 1024L * 1024
    }
}
