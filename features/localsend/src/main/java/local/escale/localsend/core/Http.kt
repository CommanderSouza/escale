package local.escale.localsend.core

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder

/** As much of HTTP/1.1 as LocalSend uses, over a socket that is already open. */
internal class HttpError(val status: Int, message: String) : IOException(message)

/** Buffered reading that can also tell whether the other end is still there. */
internal class HttpInput(private val socket: Socket) {
    private val stream: InputStream = socket.inputStream
    private val buffer = ByteArray(64 * 1024)
    private var at = 0
    private var end = 0

    private fun fill(): Boolean {
        if (at < end) return true
        val n = stream.read(buffer)
        if (n <= 0) return false
        at = 0
        end = n
        return true
    }

    /** Waits up to [ms] for the other end to hang up; bytes that arrive are kept for later. */
    fun closedWithin(ms: Int): Boolean {
        if (at < end) { Thread.sleep(ms.toLong()); return false }
        val before = socket.soTimeout
        socket.soTimeout = ms
        return try {
            !fill()
        } catch (_: SocketTimeoutException) {
            false
        } catch (_: IOException) {
            true
        } finally {
            runCatching { socket.soTimeout = before }
        }
    }

    /** Whether another message starts, or the connection has ended. */
    fun more() = fill()

    fun line(limit: Int = 8192): String {
        val out = StringBuilder()
        while (true) {
            if (!fill()) throw EOFException("Connection closed")
            val c = buffer[at++].toInt().toChar()
            if (c == '\n') return out.removeSuffix("\r").toString()
            out.append(c)
            if (out.length > limit) throw HttpError(431, "Header too long")
        }
    }

    fun read(into: ByteArray, max: Int): Int {
        if (!fill()) return -1
        val n = minOf(max, end - at, into.size)
        buffer.copyInto(into, 0, at, at + n)
        at += n
        return n
    }

    fun headers(): Map<String, String> {
        val out = HashMap<String, String>()
        while (true) {
            val line = line()
            if (line.isEmpty()) return out
            if (out.size >= 100) throw HttpError(431, "Too many headers")
            out[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
        }
    }
}

/** A message's body, with its length known or sent in chunks. */
internal class Body(private val input: HttpInput, headers: Map<String, String>, untilClose: Boolean = false) {
    private val chunked = headers["transfer-encoding"]?.lowercase()?.contains("chunked") == true
    private val toClose = untilClose && !chunked && "content-length" !in headers
    private var left = when {
        chunked -> 0L
        toClose -> Long.MAX_VALUE
        else -> headers["content-length"]?.let { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: throw HttpError(400, "Bad length") } ?: 0L
    }
    private var started = false

    /** Whether all of it has been read, so the connection can carry another message. */
    var finished = !chunked && left == 0L
        private set

    /** Reads some bytes; -1 at the end. A connection that breaks off early is an error, never an end. */
    fun read(into: ByteArray): Int {
        if (finished) return -1
        if (chunked && left == 0L) {
            if (started) input.line() // the end of the chunk before
            started = true
            left = input.line().substringBefore(';').trim().toLongOrNull(16)?.takeIf { it >= 0 } ?: throw HttpError(400, "Bad chunk")
            if (left == 0L) {
                input.headers() // trailers
                finished = true
                return -1
            }
        }
        val n = input.read(into, left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        if (n < 0) {
            if (toClose) { finished = true; return -1 }
            throw EOFException("Connection closed early")
        }
        left -= n
        if (!chunked && left == 0L) finished = true
        return n
    }

    fun text(limit: Int): String {
        val out = java.io.ByteArrayOutputStream()
        val part = ByteArray(8192)
        while (true) {
            val n = read(part)
            if (n < 0) return out.toString("UTF-8")
            out.write(part, 0, n)
            if (out.size() > limit) throw HttpError(413, "Too large")
        }
    }
}

internal class HttpRequest(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: Body)

internal fun readRequest(input: HttpInput, output: OutputStream): HttpRequest {
    val first = input.line().split(' ')
    if (first.size != 3) throw HttpError(400, "Bad request")
    val headers = input.headers()
    if (headers["expect"].equals("100-continue", ignoreCase = true)) output.run { write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); flush() }
    val query = first[1].substringAfter('?', "").split('&').filter { '=' in it }.associate {
        val value = try { URLDecoder.decode(it.substringAfter('='), "UTF-8") } catch (_: IllegalArgumentException) { throw HttpError(400, "Bad query") }
        it.substringBefore('=') to value
    }
    return HttpRequest(first[0], first[1].substringBefore('?'), query, headers, Body(input, headers))
}

internal fun writeResponse(output: OutputStream, status: Int, body: String = "", keep: Boolean = false) {
    val bytes = body.toByteArray()
    val head = buildString {
        append("HTTP/1.1 $status ${if (status < 400) "OK" else "Error"}\r\n")
        if (bytes.isNotEmpty()) append("Content-Type: application/json\r\n")
        if (status != 204) append("Content-Length: ${bytes.size}\r\n")
        append("Connection: ${if (keep) "keep-alive" else "close"}\r\n\r\n")
    }
    output.write(head.toByteArray() + bytes)
    output.flush()
}
