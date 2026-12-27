// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import local.escale.ntfy.core.Action
import local.escale.ntfy.core.Cursor
import local.escale.ntfy.core.Message
import local.escale.ntfy.core.Topic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The client against a small server that answers as ntfy does. */
class ClientTest {
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private val threads = Executors.newCachedThreadPool()
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    private val address get() = "http://127.0.0.1:${server.address.port}"
    private val client = Client()

    @Before
    fun start() {
        server.executor = threads
        server.start()
    }

    @After
    fun stop() {
        server.stop(0)
        threads.shutdownNow()
    }

    private fun on(path: String, answer: (HttpExchange) -> Unit) {
        server.createContext(path) {
            asked += "${it.requestMethod} ${it.requestURI} ${it.requestHeaders.getFirst("Authorization") ?: "-"}"
            it.use(answer)
        }
    }

    private fun HttpExchange.say(text: String, status: Int = 200) {
        sendResponseHeaders(status, 0)
        responseBody.use { it.write(text.toByteArray()) }
    }

    private fun event(id: String, event: String = Message.MESSAGE) = """{"id":"$id","time":100,"event":"$event","topic":"a"}""" + "\n"

    @Test
    fun `messages arrive while the connection stays open, and it closes with the listener`() = runBlocking {
        val goOn = CountDownLatch(1)
        val closed = CountDownLatch(1)
        on("/a,b/json") {
            it.sendResponseHeaders(200, 0)
            it.responseBody.run { write(event("1", Message.OPEN).toByteArray()); flush() }
            goOn.await(10, TimeUnit.SECONDS)
            it.responseBody.run { write(event("2").toByteArray()); flush() }
            try {
                while (true) {
                    Thread.sleep(20)
                    it.responseBody.run { write(event("3", "keepalive").toByteArray()); flush() }
                }
            } catch (_: IOException) {
                closed.countDown()
            }
        }
        val events = Collections.synchronizedList(mutableListOf<Message>())
        val second = CountDownLatch(1)
        val listening = launch(Dispatchers.Default) {
            client.listen(address, listOf(Topic(address, "a"), Topic(address, "b")), Cursor(90), Client.Access("", "tk_1")) {
                events += it
                if (it.event == Message.OPEN) goOn.countDown()
                if (it.id == "2") second.countDown()
            }
        }
        assertTrue(second.await(10, TimeUnit.SECONDS))
        assertEquals(listOf("1", "2"), events.take(2).map { it.id })
        assertEquals("GET /a,b/json?since=90 Bearer tk_1", asked.single())
        withTimeout(2_000) { listening.cancelAndJoin() }
        assertTrue(closed.await(10, TimeUnit.SECONDS))
    }

    @Test
    fun `a connection the server ends is an error, so that it is made again`() = runBlocking {
        on("/a/json") { it.say(event("1")) }
        val events = mutableListOf<Message>()
        try {
            client.listen(address, listOf(Topic(address, "a")), null, null) { events += it }
        } catch (e: IOException) {
            assertEquals("1", events.single().id)
            return@runBlocking
        }
        fail()
    }

    @Test
    fun `polling reads everything, and logs in with a name and password`() = runBlocking {
        on("/a/json") { it.say(event("1") + "rubbish\n\n" + event("2")) }
        assertEquals(listOf("1", "2"), client.poll(address, listOf(Topic(address, "a")), null, Client.Access("me", "secret")).map { it.id })
        assertEquals("GET /a/json?poll=1 Basic bWU6c2VjcmV0", asked.single())
    }

    @Test
    fun `a topic that is not allowed says so`() = runBlocking {
        on("/a/json") { it.say("""{"code":40301}""", 403) }
        try {
            client.poll(address, listOf(Topic(address, "a")), null, null)
            fail()
        } catch (e: RefusedException) {
            assertTrue(e.needsLogin)
        }
    }

    @Test
    fun `an ntfy server is told from any other`() = runBlocking {
        on("/v1/health") { it.say("""{"healthy":true}""" + "\n") }
        on("/other/v1/health") { it.say("<html>Welcome</html>") }
        on("/none/v1/health") { it.say("", 404) }
        assertTrue(client.isServer(address))
        assertFalse(client.isServer("$address/other"))
        assertFalse(client.isServer("$address/none"))
    }

    @Test
    fun `texts and buttons are sent`() = runBlocking {
        val bodies = mutableListOf<String>()
        for (path in listOf("/a", "/door")) on(path) { bodies += it.requestBody.readBytes().decodeToString(); it.say("{}") }
        client.send(Topic(address, "a"), "olá", null)
        client.act(Action(Action.HTTP, "Open", "$address/door", method = "put", headers = mapOf("Authorization" to "Bearer x"), body = "{}"))
        client.act(Action(Action.HTTP, "Look", "$address/door", method = "GET"))
        assertEquals(listOf("POST /a -", "PUT /door Bearer x", "GET /door -"), asked)
        assertEquals(listOf("olá", "{}", ""), bodies)
    }
}
