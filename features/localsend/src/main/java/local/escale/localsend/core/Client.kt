package local.escale.localsend.core

import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.util.UUID
import javax.net.ssl.SSLSocket

/** Something to send: [open] is called once, when its turn comes. */
class Outgoing(val name: String, val size: Long, val type: String, val text: String? = null, val open: () -> InputStream)

enum class SendResult { Sent, Declined, Busy, PinNeeded, Cancelled, Unreachable, Failed }

/** Sends to other devices, and tells them that this one is here. */
class Client(private val identity: Identity, private val info: () -> DeviceInfo) {
    private class Response(val status: Int, val body: String)

    /** Introduces this device to the one at [host], and returns it when it answers as [expected] (anyone, if null). */
    fun register(host: String, port: Int, expected: String? = null): Peer? = try {
        connect(host, port, expected, timeout = 3000).use { socket ->
            val fingerprint = Identity.fingerprintOf(socket.session.peerCertificates.first() as java.security.cert.X509Certificate)
            val answer = post(socket, host, "/register", json.encodeToString(DeviceInfo.serializer(), info()))
            if (answer.status != 200) null
            else json.decodeFromString(DeviceInfo.serializer(), answer.body).let {
                Peer(fingerprint, oneLine(it.alias).ifEmpty { "?" }, it.deviceType, it.deviceModel?.let { m -> oneLine(m) }, host, port)
            }
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** One sending, which can be cancelled from another thread. */
    inner class Transfer(val peer: Peer, private val files: List<Outgoing>) {
        @Volatile private var socket: Socket? = null
        @Volatile private var cancelled = false
        @Volatile private var byPeer = false
        @Volatile private var session: String? = null

        /** Why it failed, for the log. */
        var error: Exception? = null
            private set

        /** Runs to the end. [progress] gets the bytes sent so far, of the accepted files' total. */
        fun run(progress: (sent: Long, total: Long) -> Unit): SendResult {
            val byId = files.associateBy { UUID.randomUUID().toString() }
            val offered = byId.mapValues { (id, f) -> FileInfo(id, f.name, f.size, f.type, preview = f.text) }
            try {
                val asked = json.encodeToString(PrepareRequest.serializer(), PrepareRequest(info(), offered))
                // No limit on the wait: someone has to see the question and answer it.
                val answer = exchange { post(it, peer.host, "/prepare-upload", asked, wait = 0) }
                when (answer.status) {
                    200 -> {}
                    204 -> return SendResult.Sent // a message, or nothing they did not have already
                    401 -> return SendResult.PinNeeded
                    403 -> return SendResult.Declined
                    409, 429 -> return SendResult.Busy
                    else -> throw IOException("The device answered ${answer.status}: ${oneLine(answer.body, 200)}")
                }
                val accepted = json.decodeFromString(PrepareResponse.serializer(), answer.body)
                session = accepted.sessionId
                if (cancelled) throw IOException("Cancelled")
                val order = byId.filterKeys { it in accepted.files }
                val total = order.values.sumOf { it.size }
                var before = 0L
                for ((id, file) in order) {
                    progress(before, total)
                    val query = listOf("sessionId" to accepted.sessionId, "fileId" to id, "token" to accepted.files.getValue(id))
                        .joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }
                    val sent = exchange { upload(it, "/upload?$query", file) { n -> progress(before + n, total) } }
                    if (sent.status != 200) throw IOException("The device refused ${file.name}: ${sent.status}")
                    before += file.size
                }
                progress(total, total)
                return SendResult.Sent
            } catch (e: Exception) {
                if (e !is IOException && e !is IllegalArgumentException) throw e
                error = e
                val id = session
                if (id != null && !byPeer) tellCancelled(id)
                return when {
                    cancelled -> SendResult.Cancelled
                    id == null && e is java.net.ConnectException || e is java.net.SocketTimeoutException || e is java.net.NoRouteToHostException -> SendResult.Unreachable
                    else -> SendResult.Failed
                }
            }
        }

        fun cancel() {
            cancelled = true
            runCatching { socket?.close() }
        }

        /** The other device cancelled [sessionId]; does nothing when that is another transfer. */
        fun cancelledBy(sessionId: String, host: String) {
            if (session != sessionId || host != peer.host) return
            byPeer = true
            cancel()
        }

        private fun <T> exchange(what: (SSLSocket) -> T): T {
            if (cancelled) throw IOException("Cancelled")
            val open = connect(peer.host, peer.port, peer.fingerprint) { socket = it }
            return open.use {
                if (cancelled) throw IOException("Cancelled")
                what(it)
            }
        }

        private fun tellCancelled(id: String) {
            runCatching {
                connect(peer.host, peer.port, peer.fingerprint, timeout = 3000).use { post(it, peer.host, "/cancel?sessionId=" + URLEncoder.encode(id, "UTF-8"), "") }
            }
        }

        private fun upload(socket: SSLSocket, path: String, file: Outgoing, progress: (Long) -> Unit): Response {
            val out = socket.outputStream
            out.write(head(peer.host, path, file.size, file.type))
            file.open().use { source ->
                val part = ByteArray(64 * 1024)
                var sent = 0L
                while (sent < file.size) {
                    val n = source.read(part, 0, minOf(part.size.toLong(), file.size - sent).toInt())
                    if (n < 0) throw IOException("${file.name} became shorter")
                    out.write(part, 0, n)
                    sent += n
                    progress(sent)
                }
            }
            out.flush()
            return response(socket, 60_000)
        }
    }

    private fun connect(host: String, port: Int, expected: String?, timeout: Int = 10_000, opened: (Socket) -> Unit = {}): SSLSocket {
        val plain = Socket()
        try {
            opened(plain)
            plain.connect(InetSocketAddress(host, port), timeout)
            plain.soTimeout = timeout
            plain.tcpNoDelay = true
            val secure = identity.context(expected).socketFactory.createSocket(plain, host, port, true) as SSLSocket
            secure.startHandshake()
            return secure
        } catch (e: Exception) {
            runCatching { plain.close() }
            throw e
        }
    }

    private fun head(host: String, path: String, length: Long, type: String): ByteArray {
        // The type comes from another app; nothing in it may start a new header.
        val safe = type.takeIf { t -> t.isNotEmpty() && t.all { it in '!'..'~' } } ?: "application/octet-stream"
        val address = if (':' in host) "[${host.substringBefore('%')}]" else host
        return "POST $API$path HTTP/1.1\r\nHost: $address\r\nContent-Type: $safe\r\nContent-Length: $length\r\nConnection: close\r\n\r\n".toByteArray()
    }

    private fun post(socket: SSLSocket, host: String, path: String, body: String, wait: Int = 10_000): Response {
        val bytes = body.toByteArray()
        socket.outputStream.run { write(head(host, path, bytes.size.toLong(), "application/json") + bytes); flush() }
        return response(socket, wait)
    }

    private fun response(socket: SSLSocket, wait: Int): Response {
        socket.soTimeout = wait
        val input = HttpInput(socket)
        var status: Int
        var headers: Map<String, String>
        do {
            status = input.line().split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("Not an HTTP answer")
            headers = input.headers()
        } while (status in 100..199)
        return Response(status, if (status == 204) "" else Body(input, headers, untilClose = true).text(1024 * 1024))
    }
}
