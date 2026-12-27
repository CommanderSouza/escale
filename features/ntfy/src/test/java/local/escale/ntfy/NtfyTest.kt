// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.net.ConnectivityManager
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import local.escale.ntfy.core.Inbox
import local.escale.ntfy.core.Message
import local.escale.ntfy.core.Topic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** From the server to the notification, against a small server that answers as ntfy does. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class NtfyTest {
    private val app = RuntimeEnvironment.getApplication()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private val threads = Executors.newCachedThreadPool()
    private val address get() = "http://127.0.0.1:${server.address.port}"
    /** What the server says next on an open connection; empty ends it. */
    private val next = LinkedBlockingQueue<String>()
    /** What it still has, for polls. */
    @Volatile private var held = ""
    private val asked = LinkedBlockingQueue<String>()
    private val shown get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    @Before
    fun start() {
        server.executor = threads
        server.createContext("/v1/health") { it.sendResponseHeaders(200, 0); it.responseBody.use { out -> out.write("""{"healthy":true}""".toByteArray()) } }
        server.createContext("/a/json") { exchange ->
            asked += exchange.requestURI.query.orEmpty()
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { out ->
                if ("poll=1" in exchange.requestURI.query.orEmpty()) out.write(held.toByteArray())
                else while (true) {
                    val line = next.poll(20, TimeUnit.SECONDS)?.ifEmpty { null } ?: break
                    out.write((line + "\n").toByteArray())
                    out.flush()
                }
            }
        }
        server.start()
    }

    @After
    fun stop() {
        next += ""
        server.stop(0)
        threads.shutdownNow()
    }

    private fun event(id: String, time: Long, more: String = "", event: String = Message.MESSAGE) =
        """{"id":"$id","time":$time,"event":"$event","topic":"a","message":"text of $id"$more}"""

    private suspend fun Ntfy.until(condition: (Inbox) -> Boolean) = withTimeout(10_000) { inbox.filterNotNull().first(condition) }

    private fun subscribed(test: suspend CoroutineScope.(Ntfy) -> Unit) = runBlocking {
        val ntfy = Ntfy(app, Notifications(app) { 0 })
        assertNull(ntfy.add(address, "a", "", ""))
        asked.clear()
        test(ntfy)
    }

    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private val Notification.text get() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    @Test
    fun `a topic is added with what it holds, without a notification`() {
        held = event("old", 50) + "\n"
        subscribed { ntfy ->
            assertTrue(ntfy.settings.value!!.active)
            assertTrue(ntfy.inbox.value!!.messages.single().read)
            assertEquals(0, shown.size)
        }
    }

    @Test
    fun `nothing is added when the address is wrong or nobody answers`() = runBlocking {
        val ntfy = Ntfy(app, Notifications(app) { 0 })
        assertEquals(Problem.Address, ntfy.add(address, "two words", "", ""))
        assertEquals(Problem.NoServer, ntfy.add("$address/else.where", "a", "", ""))
        assertEquals(Problem.NoConnection, ntfy.add("http://127.0.0.1:1", "a", "", ""))
        assertTrue(ntfy.settings.value!!.topics.isEmpty())
    }

    @Test
    fun `the whole address may be in the server's place, with a name of its own`() = runBlocking {
        val ntfy = Ntfy(app, Notifications(app) { 0 })
        assertNull(ntfy.add("$address/a", "My bank", "", ""))
        assertEquals(Topic(address, "a", "My bank"), ntfy.settings.value!!.topics.single())
        assertNull(ntfy.add("$address/a/", "Bank", "", ""))
        assertEquals(Topic(address, "a", "Bank"), ntfy.settings.value!!.topics.single())
        assertNull(ntfy.add(address, "a", "", "", "Named"))
        assertEquals(Topic(address, "a", "Named"), ntfy.settings.value!!.topics.single())
    }

    @Test
    fun `an icon comes after its message, and only while that is there`() = subscribed { ntfy ->
        val png = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        server.createContext("/icon.png") { it.sendResponseHeaders(200, 0); it.responseBody.use { out -> out.write(png) } }
        server.createContext("/big.png") { it.sendResponseHeaders(200, 0); it.responseBody.use { out -> out.write(ByteArray(2 * 1024 * 1024)) } }
        val time = System.currentTimeMillis() / 1000
        held = event("1", time, ""","icon":"$address/icon.png"""") + "\n"
        ntfy.catchUp()
        settle { shown.single().getLargeIcon() != null }
        assertEquals("text of 1", shown.single().text)
        assertNull(Client().picture("$address/big.png"))
        // One that was put away does not come back for its icon.
        val message = ntfy.inbox.value!!.messages.single()
        ntfy.markRead(ntfy.settings.value!!.topics.single())
        Notifications(app) { 0 }.addIcon(message, ntfy.settings.value!!.topics.single(), Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))
        assertEquals(0, shown.size)
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE) // the other takes anything for a picture
    fun `a topic has an icon of its own`() = subscribed { ntfy ->
        val wide = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(900, 300, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val topic = ntfy.settings.value!!.topics.single().copy(icon = topicIcon(wide)!!)
        assertEquals(144 to 144, topic.picture()!!.run { width to height })
        assertNull(topicIcon("no picture".toByteArray()))
        assertNull(topic.copy(icon = "?").picture())
        ntfy.update(topic)
        held = event("1", System.currentTimeMillis() / 1000) + "\n"
        ntfy.catchUp()
        assertTrue(shown.single().getLargeIcon() != null)
    }

    @Test
    fun `messages are announced as they arrive, updated and taken back`() = subscribed { ntfy ->
        assertTrue(app.getSystemService(ConnectivityManager::class.java).activeNetwork != null)
        val listening = launch(Dispatchers.Default) { ntfy.listen() }
        next += event("o", 200, event = Message.OPEN)
        next += event("1", 201, ""","title":"Backup","tags":["warning","disk"],"priority":5,"sequence_id":"s","actions":[{"action":"copy","label":"Copy","value":"x"},{"action":"broadcast","label":"No"}]""")
        ntfy.until { it.messages.any { m -> m.id == "1" } }
        settle { shown.size == 1 }
        val first = shown.single()
        assertEquals("⚠️ Backup", first.title)
        assertEquals("text of 1", first.text)
        assertEquals("ntfy-5", first.channelId)
        assertEquals(listOf("Copy"), first.actions.map { it.title.toString() })
        assertEquals(Connection.Connected, ntfy.connections.value[address])

        next += event("2", 202, ""","sequence_id":"s"""")
        ntfy.until { it.messages.any { m -> m.id == "2" } }
        settle { shown.single().text == "text of 2" }

        next += event("3", 203, ""","sequence_id":"s"""", Message.DELETE)
        ntfy.until { it.messages.isEmpty() }
        settle { shown.isEmpty() }
        listening.cancelAndJoin()
        assertTrue(ntfy.connections.value.isEmpty())
    }

    @Test
    fun `without a connection it asks for what it missed, once`() = subscribed { ntfy ->
        val time = System.currentTimeMillis() / 1000
        held = event("1", time) + "\n"
        ntfy.catchUp()
        ntfy.catchUp()
        assertEquals(1, shown.size)
        assertEquals("poll=1&since=$time", asked.last())
        ntfy.markRead(ntfy.settings.value!!.topics.single())
        assertEquals(0, shown.size)
        assertTrue(ntfy.inbox.value!!.messages.single().read)
    }

    @Test
    fun `a muted topic keeps its messages to itself`() = subscribed { ntfy ->
        ntfy.update(ntfy.settings.value!!.topics.single().copy(muted = true))
        held = event("1", System.currentTimeMillis() / 1000) + "\n"
        ntfy.catchUp()
        assertEquals(1, ntfy.inbox.value!!.messages.size)
        assertEquals(0, shown.size)
    }

    @Test
    fun `topics and messages are there after a restart, and gone after leaving`() = subscribed { ntfy ->
        held = event("1", System.currentTimeMillis() / 1000) + "\n"
        ntfy.catchUp()
        val saved = { Ntfy(app, Notifications(app) { 0 }) }
        settle { runBlocking { saved().run { settings.filterNotNull().first() == ntfy.settings.value && inbox.filterNotNull().first() == ntfy.inbox.value } } }
        ntfy.remove(ntfy.settings.value!!.topics.single())
        assertEquals(Inbox(), ntfy.inbox.value)
        settle { runBlocking { saved().run { settings.filterNotNull().first().topics.isEmpty() && inbox.filterNotNull().first() == Inbox() } } }
    }

    /** Files and notifications follow a moment later. */
    private fun settle(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("Did not happen")
            Thread.sleep(20)
        }
    }
}

private fun <T> LinkedBlockingQueue<T>.last(): T = toList().last()
