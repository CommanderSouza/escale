package local.escale.localsend.core

import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/** Files a device wants to send. Its [sender] is proven; every name in [files] is its own choice. */
class Offer(val sessionId: String, val sender: Peer, val files: List<FileInfo>)

/** Where one file's bytes go. Exactly one of [done] and [failed] ends it. */
interface Sink {
    fun write(bytes: ByteArray, count: Int)
    fun done()
    fun failed()
}

/** What the server asks of the app; called on its connection threads. */
interface Receiver {
    /** A device is there: it said so itself, and proved who it is. */
    fun seen(peer: Peer)

    /** A message rather than a file; nothing is asked. */
    fun message(sender: Peer, text: String)

    /** Asks for the ids of the files to take, none to decline. Completed or cancelled at any time. */
    fun offered(offer: Offer): CompletableFuture<Set<String>>

    /** The sender gave up before there was an answer. */
    fun withdrawn(offer: Offer)

    fun open(offer: Offer, file: FileInfo): Sink

    /** The end of an accepted offer: which files arrived. */
    fun finished(offer: Offer, received: List<FileInfo>, cancelled: Boolean)

    /** The device this one is sending to under [sessionId] wants no more. */
    fun cancelled(sessionId: String, host: String)
}

/** Whether an address is on the local network. On mobile data the phone may be reachable from all over the internet. */
internal fun isLocal(address: InetAddress): Boolean =
    address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress ||
        address is java.net.Inet6Address && address.address[0].toInt() and 0xfe == 0xfc

/** Answers other devices: `info`, `register`, `prepare-upload`, `upload` and `cancel`. One transfer at a time. */
class Server(private val identity: Identity, private val info: () -> DeviceInfo, private val receiver: Receiver) {
    /** How long a sender may take before its next file, in ns. */
    internal var stale = TimeUnit.SECONDS.toNanos(60)

    private var socket: SSLServerSocket? = null
    private var threads: ExecutorService? = null
    private val connections = Semaphore(MAX_CONNECTIONS)
    private val open = HashSet<SSLSocket>()

    val port: Int get() = socket?.localPort ?: 0

    @Synchronized
    fun start(port: Int = DEFAULT_PORT) {
        check(socket == null)
        val server = identity.context().serverSocketFactory.createServerSocket() as SSLServerSocket
        server.reuseAddress = true
        server.needClientAuth = true
        server.bind(InetSocketAddress(port), 50)
        socket = server
        val pool = Executors.newCachedThreadPool { Thread(it, "localsend").apply { isDaemon = true } }
        threads = pool
        pool.execute {
            while (!server.isClosed) {
                val connection = try { server.accept() as SSLSocket } catch (_: IOException) { if (server.isClosed) break; Thread.sleep(200); continue }
                if (!isLocal(connection.inetAddress) || !connections.tryAcquire()) { runCatching { connection.close() }; continue }
                synchronized(open) { open += connection }
                pool.execute {
                    try {
                        serve(connection)
                    } catch (_: Exception) {
                        // A broken connection concerns only the device at its other end.
                    } finally {
                        runCatching { connection.close() }
                        synchronized(open) { open -= connection }
                        connections.release()
                    }
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        runCatching { socket?.close() }
        socket = null
        synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }
        threads?.shutdown()
        threads = null
        val ended = synchronized(this.lock) { session.also { session = null } }
        (ended as? Session.Active)?.let { receiver.finished(it.offer, it.received(), cancelled = true) }
    }

    private fun serve(connection: SSLSocket) {
        connection.soTimeout = IDLE
        connection.tcpNoDelay = true
        connection.startHandshake()
        val certificate = try {
            connection.session.peerCertificates.first() as java.security.cert.X509Certificate
        } catch (_: SSLPeerUnverifiedException) {
            return
        }
        val fingerprint = Identity.fingerprintOf(certificate)
        val input = HttpInput(connection)
        val output = connection.outputStream
        while (input.more()) {
            var keep = false
            try {
                val request = readRequest(input, output)
                val (status, body) = answer(request, input, connection.inetAddress, fingerprint)
                keep = request.body.finished && !request.headers["connection"].equals("close", ignoreCase = true)
                writeResponse(output, status, body, keep)
            } catch (e: HttpError) {
                writeResponse(output, e.status, json.encodeToString(ErrorResponse.serializer(), ErrorResponse(e.message.orEmpty())))
            }
            if (!keep) return
        }
    }

    private fun answer(request: HttpRequest, input: HttpInput, address: InetAddress, fingerprint: String): Pair<Int, String> {
        val host = address.hostAddress.orEmpty()
        fun peer(claimed: DeviceInfo): Peer {
            // Everything else is what the device says of itself, but not who it is.
            if (!claimed.fingerprint.equals(fingerprint, ignoreCase = true)) throw HttpError(403, "Fingerprint does not match the certificate")
            return Peer(fingerprint, oneLine(claimed.alias).ifEmpty { "?" }, claimed.deviceType, claimed.deviceModel?.let { oneLine(it) }, host, claimed.port)
        }
        return when (request.method + " " + request.path.removePrefix(API)) {
            "GET /info" -> 200 to describe()
            "POST /register" -> {
                val claimed = decode(DeviceInfo.serializer(), request.body.text(SMALL))
                if (claimed.protocol == "https" && claimed.port in 1..65535) receiver.seen(peer(claimed))
                200 to describe()
            }
            "POST /prepare-upload" -> {
                val asked = decode(PrepareRequest.serializer(), request.body.text(LARGE))
                prepare(peer(asked.info), asked.files, input)
            }
            "POST /upload" -> {
                upload(request, host)
                200 to ""
            }
            "POST /cancel" -> {
                cancel(request.query["sessionId"], host)
                200 to ""
            }
            else -> throw HttpError(404, "Not found")
        }
    }

    private fun describe() = json.encodeToString(DeviceInfo.serializer(), info())

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T = try {
        json.decodeFromString(serializer, text)
    } catch (_: IllegalArgumentException) {
        throw HttpError(400, "Invalid body")
    }

    // ---- The one session ----

    private sealed interface Session {
        class Pending(val id: String, val host: String, val decision: CompletableFuture<Set<String>>?) : Session
        class Active(val offer: Offer, val host: String, val files: Map<String, Slot>) : Session {
            @Volatile var touched = System.nanoTime()
            fun received() = files.values.filter { it.state == State.Done }.map { it.file }
        }
    }

    private enum class State { Waiting, Running, Done, Failed }
    private class Slot(val file: FileInfo, val token: String, var state: State = State.Waiting, var tries: Int = 0)

    private val lock = Any()
    private var session: Session? = null

    private fun prepare(sender: Peer, files: Map<String, FileInfo>, input: HttpInput): Pair<Int, String> {
        if (files.isEmpty()) throw HttpError(400, "No files provided")
        if (files.any { (id, file) -> file.id != id || file.size < 0 }) throw HttpError(400, "Invalid files")
        files.values.singleOrNull()?.takeIf { it.fileType.startsWith("text/") }?.preview?.let {
            receiver.message(sender, it)
            return 204 to ""
        }
        val offer = Offer(UUID.randomUUID().toString(), sender, files.values.sortedBy { it.fileName })
        synchronized(lock) {
            if (session != null) throw HttpError(409, "Blocked by another session")
            session = Session.Pending(offer.sessionId, sender.host, null)
        }
        var pending = true
        try {
            val decision = receiver.offered(offer)
            synchronized(lock) { session = Session.Pending(offer.sessionId, sender.host, decision) }
            val taken = wait(decision, input) ?: run {
                receiver.withdrawn(offer)
                throw HttpError(403, "Cancelled by sender")
            }
            val slots = files.filterKeys { it in taken }.mapValues { (_, file) -> Slot(file, UUID.randomUUID().toString()) }
            if (slots.isEmpty()) throw HttpError(403, "Rejected")
            val active = Session.Active(offer, sender.host, slots)
            synchronized(lock) { session = active }
            pending = false
            watch(active)
            return 200 to json.encodeToString(PrepareResponse.serializer(), PrepareResponse(offer.sessionId, slots.mapValues { it.value.token }))
        } finally {
            if (pending) synchronized(lock) { session = null }
        }
    }

    /** Ends a transfer whose sender vanished between two files, so that it does not block the next one. */
    private fun watch(active: Session.Active) = Thread {
        while (synchronized(lock) { session === active }) {
            Thread.sleep(1000)
            val gone = synchronized(lock) {
                val gone = session === active && System.nanoTime() - active.touched > stale && active.files.values.none { it.state == State.Running }
                if (gone) session = null
                gone
            }
            if (gone) receiver.finished(active.offer, active.received(), cancelled = true)
        }
    }.apply { isDaemon = true }.start()

    /** The answer, or null when the sender hung up, cancelled or got none in time. */
    private fun wait(decision: CompletableFuture<Set<String>>, input: HttpInput): Set<String>? {
        val end = System.nanoTime() + ANSWER
        while (System.nanoTime() < end) {
            try {
                return decision.get(50, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                if (input.closedWithin(250)) break
            } catch (_: java.util.concurrent.CancellationException) {
                return null
            } catch (_: java.util.concurrent.ExecutionException) {
                break
            }
        }
        decision.cancel(false)
        return null
    }

    private fun upload(request: HttpRequest, host: String) {
        val (id, fileId, token) = listOf("sessionId", "fileId", "token").map { request.query[it] ?: throw HttpError(400, "Missing parameters") }
        val refused = HttpError(403, "Invalid token or IP address")
        val (active, slot) = synchronized(lock) {
            val active = session as? Session.Active ?: throw refused
            val slot = active.files[fileId]
            if (active.offer.sessionId != id || active.host != host || slot == null ||
                !MessageDigest.isEqual(slot.token.toByteArray(), token.toByteArray()) || slot.state != State.Waiting
            ) throw refused
            slot.state = State.Running
            slot.tries++
            active to slot
        }
        var result = State.Failed
        var sink: Sink? = null
        try {
            sink = receiver.open(active.offer, slot.file)
            val digest = slot.file.sha256?.let { MessageDigest.getInstance("SHA-256") }
            val part = ByteArray(64 * 1024)
            var size = 0L
            while (true) {
                val n = request.body.read(part)
                if (n < 0) break
                size += n
                // The user agreed to this many bytes, not to a full disk.
                if (size > slot.file.size) throw HttpError(400, "Larger than announced")
                if (synchronized(lock) { session !== active }) throw HttpError(403, "Cancelled")
                sink.write(part, n)
                digest?.update(part, 0, n)
                active.touched = System.nanoTime()
            }
            if (size != slot.file.size) throw HttpError(400, "Smaller than announced")
            if (digest != null && !digest.digest().joinToString("") { "%02x".format(it) }.equals(slot.file.sha256, ignoreCase = true)) {
                if (slot.tries < 3) result = State.Waiting // the sender may try again
                throw HttpError(422, "Checksum mismatch")
            }
            sink.done()
            result = State.Done
        } catch (e: HttpError) {
            throw e
        } catch (e: Exception) {
            if (e is InterruptedIOException || e is IOException) throw e
            throw HttpError(500, "Could not save the file")
        } finally {
            if (result != State.Done) runCatching { sink?.failed() }
            val over = synchronized(lock) {
                slot.state = result
                active.touched = System.nanoTime()
                val over = session === active && active.files.values.all { it.state == State.Done || it.state == State.Failed }
                if (over) session = null
                over
            }
            if (over) receiver.finished(active.offer, active.received(), cancelled = false)
        }
    }

    private fun cancel(id: String?, host: String) {
        var ended: Session.Active? = null
        val known = synchronized(lock) {
            when (val now = session) {
                // The sender learns the id only from the answer, so while it waits it may leave it out.
                is Session.Pending -> (now.host == host && (id == null || id == now.id)).also { if (it) now.decision?.cancel(false) }
                is Session.Active -> (now.host == host && id == now.offer.sessionId).also { if (it) { ended = now; session = null } }
                null -> false
            }
        }
        ended?.let { receiver.finished(it.offer, it.received(), cancelled = true) }
        if (!known && id != null) receiver.cancelled(id, host)
    }

    /** Ends the transfer that is running, from this side. */
    fun cancel(sessionId: String) {
        val ended = synchronized(lock) {
            (session as? Session.Active)?.takeIf { it.offer.sessionId == sessionId }?.also { session = null }
        }
        ended?.let { receiver.finished(it.offer, it.received(), cancelled = true) }
    }

    private companion object {
        const val MAX_CONNECTIONS = 32
        const val IDLE = 30_000
        const val SMALL = 64 * 1024
        const val LARGE = 8 * 1024 * 1024
        val ANSWER = TimeUnit.MINUTES.toNanos(5)
    }
}
