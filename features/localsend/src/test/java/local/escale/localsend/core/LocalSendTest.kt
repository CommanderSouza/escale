package local.escale.localsend.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import kotlin.random.Random

/** Two devices on this machine, each with its own key. */
class LocalSendTest {
    private class Inbox(val answer: (Offer) -> CompletableFuture<Set<String>>) : Receiver {
        val seen = CopyOnWriteArrayList<Peer>()
        val messages = CopyOnWriteArrayList<String>()
        val offers = CopyOnWriteArrayList<Offer>()
        val withdrawn = CopyOnWriteArrayList<Offer>()
        val saved = HashMap<String, ByteArray>()
        val failed = CopyOnWriteArrayList<String>()
        val ends = CopyOnWriteArrayList<Pair<List<String>, Boolean>>()
        val cancelled = CopyOnWriteArrayList<String>()

        override fun seen(peer: Peer) { seen += peer }
        override fun message(sender: Peer, text: String) { messages += text }
        override fun offered(offer: Offer): CompletableFuture<Set<String>> { offers += offer; return answer(offer) }
        override fun withdrawn(offer: Offer) { withdrawn += offer }
        override fun open(offer: Offer, file: FileInfo) = object : Sink {
            val bytes = ByteArrayOutputStream()
            override fun write(bytes: ByteArray, count: Int) = this.bytes.write(bytes, 0, count)
            override fun done() { synchronized(saved) { saved[file.fileName] = bytes.toByteArray() } }
            override fun failed() { failed += file.fileName }
        }
        override fun finished(offer: Offer, received: List<FileInfo>, cancelled: Boolean) { ends += received.map { it.fileName } to cancelled }
        override fun cancelled(sessionId: String, host: String) { cancelled += sessionId }
    }

    private val here = Identity.generate()
    private val there = Identity.generate()
    private var server: Server? = null

    private fun serve(answer: (Offer) -> CompletableFuture<Set<String>> = { CompletableFuture.completedFuture(it.files.map(FileInfo::id).toSet()) }): Inbox {
        val inbox = Inbox(answer)
        server = Server(there, { DeviceInfo("There", fingerprint = there.fingerprint) }, inbox).apply { start(0) }
        return inbox
    }

    private val client = Client(here) { DeviceInfo("Here", fingerprint = here.fingerprint, port = 1234) }
    private fun peer(fingerprint: String = there.fingerprint) = Peer(fingerprint, "There", null, null, "127.0.0.1", server!!.port)
    private fun file(name: String, bytes: ByteArray, size: Long = bytes.size.toLong()) = Outgoing(name, size, "text/plain") { bytes.inputStream() }
    private fun send(vararg files: Outgoing, to: Peer = peer()) = client.Transfer(to, files.toList()).run { _, _ -> }

    private fun eventually(what: String, check: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!check()) { assertTrue(what, System.nanoTime() < end); Thread.sleep(20) }
    }

    @After fun stop() { server?.stop() }

    @Test fun identityIsKept() {
        val file = File.createTempFile("identity", null).apply { delete() }
        val first = Identity.load(file)
        assertEquals(first.fingerprint, Identity.load(file).fingerprint)
        first.certificate.verify(first.certificate.publicKey)
        first.certificate.checkValidity()
        assertEquals(64, first.fingerprint.length)
        file.delete()
    }

    @Test fun devicesMeet() {
        val inbox = serve()
        val found = client.register("127.0.0.1", server!!.port)
        assertEquals(there.fingerprint to "There", found!!.fingerprint to found.alias)
        assertEquals(listOf(here.fingerprint to 1234), inbox.seen.map { it.fingerprint to it.port })
        assertNull("another device than expected", client.register("127.0.0.1", server!!.port, here.fingerprint))
    }

    @Test fun nobodyPassesForAnother() {
        val inbox = serve()
        val liar = Client(here) { DeviceInfo("There", fingerprint = there.fingerprint) }
        assertNull(liar.register("127.0.0.1", server!!.port))
        assertEquals(SendResult.Declined, liar.Transfer(peer(), listOf(file("a", ByteArray(1)))).run { _, _ -> })
        assertTrue(inbox.seen.isEmpty() && inbox.offers.isEmpty())
        assertEquals("nothing is sent to the wrong device", SendResult.Failed, send(file("a", ByteArray(1)), to = peer(here.fingerprint)))
        assertTrue(inbox.offers.isEmpty())
    }

    @Test fun filesArrive() {
        val inbox = serve()
        val big = Random(1).nextBytes(3_000_000)
        val steps = ArrayList<Long>()
        val result = client.Transfer(peer(), listOf(file("Big.bin", big), file("empty.txt", ByteArray(0)), file("Fotos/ação.txt", "olá".toByteArray())))
            .run { sent, total -> steps += sent; assertEquals(3_000_004L, total) }
        assertEquals(SendResult.Sent, result)
        eventually("the end is told") { inbox.ends.isNotEmpty() }
        assertArrayEquals(big, inbox.saved["Big.bin"])
        assertEquals("olá", inbox.saved["Fotos/ação.txt"]!!.decodeToString())
        assertEquals(0, inbox.saved["empty.txt"]!!.size)
        assertEquals(3 to false, inbox.ends.single().let { it.first.size to it.second })
        assertEquals(steps.sorted(), steps)
        assertEquals("the next one is not blocked", SendResult.Sent, send(file("again", ByteArray(5))))
    }

    @Test fun onlyAcceptedFilesAreSent() {
        val inbox = serve { offer -> CompletableFuture.completedFuture(offer.files.filter { it.fileName == "yes" }.map { it.id }.toSet()) }
        assertEquals(SendResult.Sent, send(file("yes", ByteArray(3)), file("no", ByteArray(3))))
        assertEquals(setOf("yes"), inbox.saved.keys)
        assertEquals(SendResult.Declined, send(file("no", ByteArray(3))))
    }

    @Test fun textIsAMessage() {
        val inbox = serve()
        assertEquals(SendResult.Sent, send(Outgoing("x.txt", 5, "text/plain", text = "hello") { InputStream.nullInputStream() }))
        assertEquals(listOf("hello"), inbox.messages.toList())
        assertTrue(inbox.offers.isEmpty())
    }

    @Test fun senderGivesUpWhileAsking() {
        val inbox = serve { CompletableFuture() }
        val transfer = client.Transfer(peer(), listOf(file("a", ByteArray(1))))
        val result = CompletableFuture.supplyAsync { transfer.run { _, _ -> } }
        eventually("the question is asked") { inbox.offers.isNotEmpty() }
        assertEquals("one at a time", SendResult.Busy, send(file("b", ByteArray(1))))
        transfer.cancel()
        assertEquals(SendResult.Cancelled, result.get(5, TimeUnit.SECONDS))
        eventually("the question goes away") { inbox.withdrawn.isNotEmpty() }
    }

    @Test fun cancelledMidway() {
        val inbox = serve()
        lateinit var transfer: Client.Transfer
        transfer = client.Transfer(peer(), listOf(Outgoing("slow", 10_000_000, "a/b") {
            object : InputStream() {
                var n = 0
                override fun read() = 0
                override fun read(b: ByteArray, off: Int, len: Int): Int { if (n++ == 5) transfer.cancel(); return len }
            }
        }))
        assertEquals(SendResult.Cancelled, transfer.run { _, _ -> })
        eventually("the receiver knows") { inbox.ends.isNotEmpty() && inbox.failed.isNotEmpty() }
        assertTrue(inbox.saved.isEmpty())
        assertEquals(SendResult.Sent, send(file("next", ByteArray(1))))
    }

    @Test fun moreThanAnnouncedIsRefused() {
        val inbox = serve()
        val (path, _) = prepared(inbox, size = 3)
        assertEquals(400, raw("POST $path HTTP/1.1\r\nContent-Length: 9\r\n\r\n123456789"))
        assertTrue(inbox.saved.isEmpty() && inbox.failed.size == 1)
    }

    @Test fun chunkedUploadsAreRead() {
        val inbox = serve()
        val (path, id) = prepared(inbox, size = 9)
        assertEquals(403, raw("POST ${path.replace("token=", "token=x")} HTTP/1.1\r\nContent-Length: 0\r\n\r\n"))
        assertEquals(200, raw("POST $path HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n4;x=y\r\n1234\r\n5\r\n56789\r\n0\r\n\r\n"))
        assertEquals("123456789", inbox.saved[id]!!.decodeToString())
        assertEquals("a token works once", 403, raw("POST $path HTTP/1.1\r\nContent-Length: 0\r\n\r\n"))
    }

    @Test fun aSenderThatVanishesDoesNotBlockTheNext() {
        val inbox = serve()
        server!!.stale = TimeUnit.MILLISECONDS.toNanos(500)
        prepared(inbox, size = 3)
        assertEquals(SendResult.Busy, send(file("b", ByteArray(1))))
        eventually("the first one ends") { inbox.ends.isNotEmpty() }
        assertEquals(SendResult.Sent, send(file("b", ByteArray(1))))
    }

    @Test fun nonsenseIsRefused() {
        serve()
        assertEquals(400, raw("nonsense\r\n\r\n"))
        assertEquals(404, raw("GET /etc/passwd HTTP/1.1\r\n\r\n"))
        assertEquals(400, raw("POST $API/register HTTP/1.1\r\nContent-Length: 3\r\n\r\nabc"))
        assertEquals(413, raw("POST $API/register HTTP/1.1\r\nContent-Length: 100000\r\n\r\n" + "a".repeat(100000)))
        assertEquals(400, raw("POST $API/register HTTP/1.1\r\nContent-Length: -1\r\n\r\n"))
        assertNotNull(client.register("127.0.0.1", server!!.port))
    }

    @Test fun aDeviceNeedsACertificate() {
        serve()
        val trustAll = here.context().let {
            javax.net.ssl.SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(object : javax.net.ssl.X509TrustManager {
                    override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>?, t: String?) {}
                    override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>?, t: String?) {}
                    override fun getAcceptedIssuers() = emptyArray<java.security.cert.X509Certificate>()
                }), null)
            }
        }
        val answered = runCatching {
            trustAll.socketFactory.createSocket("127.0.0.1", server!!.port).use {
                it.outputStream.write("GET $API/info HTTP/1.1\r\n\r\n".toByteArray()); it.inputStream.read() != -1
            }
        }.getOrDefault(false)
        assertFalse(answered)
    }

    /** LocalSend refuses a message without these, even where ours would do without. */
    @Test fun requiredFieldsAreAlwaysWritten() {
        assertEquals("""{"id":"1","fileName":"a","size":0,"fileType":"application/octet-stream"}""", json.encodeToString(FileInfo.serializer(), FileInfo("1", "a", 0)))
        assertEquals(
            """{"alias":"A","version":"2.1","fingerprint":"","port":53317,"protocol":"https","download":false}""",
            json.encodeToString(DeviceInfo.serializer(), DeviceInfo("A")),
        )
    }

    @Test fun strangersFromTheInternetAreLeftOut() {
        for (local in listOf("127.0.0.1", "192.168.1.5", "10.0.2.2", "172.16.0.9", "169.254.1.1", "::1", "fe80::1", "fd12::1"))
            assertTrue(local, isLocal(java.net.InetAddress.getByName(local)))
        for (far in listOf("8.8.8.8", "172.32.0.1", "2001:4860:4860::8888")) assertFalse(far, isLocal(java.net.InetAddress.getByName(far)))
    }

    @Test fun namesStayInTheFolder() {
        assertEquals(emptyList<String>() to "a.txt", safePath("a.txt"))
        assertEquals(listOf("Trip", "Day 1") to "x.jpg", safePath("Trip/Day 1/x.jpg"))
        assertEquals(listOf("etc") to "passwd", safePath("../../../etc/passwd"))
        assertEquals(listOf("C") to "evil", safePath("C:\\..\\evil"))
        assertEquals(emptyList<String>() to "bashrc", safePath("./.bashrc"))
        assertEquals(emptyList<String>() to "file", safePath("/.."))
        assertEquals(emptyList<String>() to "agpj.exe", safePath("a\u202egpj.exe\u0000\n"))
        val long = safePath("é".repeat(300) + ".tar").second
        assertTrue(long.toByteArray().size <= 200 && long.endsWith(".tar"))
    }

    /** Has one file accepted; returns the upload path and the file's name. */
    private fun prepared(inbox: Inbox, size: Long): Pair<String, String> {
        val body = json.encodeToString(PrepareRequest.serializer(), PrepareRequest(DeviceInfo("Here", fingerprint = here.fingerprint), mapOf("f" to FileInfo("f", "f.txt", size))))
        val answer = StringBuilder()
        assertEquals(200, raw("POST $API/prepare-upload HTTP/1.1\r\nContent-Length: ${body.length}\r\n\r\n$body", answer))
        val response = json.decodeFromString(PrepareResponse.serializer(), answer.substring(answer.indexOf("{")))
        assertEquals(response.sessionId, inbox.offers.last().sessionId)
        return "$API/upload?sessionId=${response.sessionId}&fileId=f&token=${response.files["f"]}" to "f.txt"
    }

    private fun raw(request: String, answer: StringBuilder = StringBuilder()): Int =
        (here.context().socketFactory.createSocket("127.0.0.1", server!!.port) as SSLSocket).use { socket ->
            socket.outputStream.run { write(request.replace("\r\n\r\n", "\r\nConnection: close\r\n\r\n").toByteArray()); flush() }
            answer.append(socket.inputStream.readBytes().decodeToString())
            answer.substring(9, 12).toInt()
        }
}
