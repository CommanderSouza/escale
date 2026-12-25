// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NtfyCoreTest {
    private val server = "https://ntfy.sh"
    private val topic = Topic(server, "backups")

    private fun message(id: String, time: Long, event: String = Message.MESSAGE, sequence: String? = null, topic: String = "backups") =
        Message(id, time, event, topic, sequence, message = "text of $id")

    private fun Inbox.receive(vararg messages: Message) = messages.fold(this) { inbox, it -> inbox.receive(server, it).inbox }
    private val Inbox.ids get() = messages.map { it.id }

    // ---- Addresses ----

    @Test
    fun `topics and servers are read as people write them`() {
        assertEquals(topic, Topic.parse("", " backups "))
        assertEquals(topic, Topic.parse("ntfy.sh/", "backups"))
        assertEquals(topic, Topic.parse("", "https://ntfy.sh/backups"))
        assertEquals(topic, Topic.parse("https://other.example", "ntfy.sh/backups/"))
        assertEquals(Topic("http://192.168.1.20:8080", "a_b-C1"), Topic.parse("http://192.168.1.20:8080/", "a_b-C1"))
        assertEquals(Topic("https://example.com/ntfy", "x"), Topic.parse("https://Example.com/ntfy", "x"))
    }

    @Test
    fun `what cannot be a topic is refused`() {
        for (name in listOf("", "two words", "a,b", "x?y", "é", "a".repeat(65))) assertNull(name, Topic.parse("", name))
        for (server in listOf("ftp://ntfy.sh", "https://", "https://user:pass@ntfy.sh", "https://ntfy.sh?x=1", "not a server")) assertNull(server, Topic.parse(server, "x"))
    }

    // ---- The stream ----

    @Test
    fun `a whole message is read`() {
        val read = Wire.event(
            """{"id":"sPs71M8A2T","time":1643935928,"expires":1643936928,"event":"message","topic":"mytopic","priority":5,"tags":["warning","skull"],
            "click":"https://homecam.mynet.lan/incident/1234","attachment":{"name":"camera.jpg","type":"image/png","size":33848,"expires":1643946728,"url":"https://ntfy.sh/file/sPs71M8A2T.png"},
            "title":"Unauthorized access detected","message":"Movement detected in the yard","content_type":"text/markdown",
            "actions":[{"id":"a1","action":"http","label":"Close door","clear":true,"url":"https://api.mygarage.lan/","method":"PUT","headers":{"Authorization":"Bearer x"},"body":"{}"}]}""".replace("\n", ""),
        )!!
        assertEquals("Unauthorized access detected", read.title)
        assertEquals(5, read.priority)
        assertEquals(listOf("warning", "skull"), read.tags)
        assertEquals("camera.jpg", read.attachment!!.name)
        assertTrue(read.isMarkdown)
        assertEquals(Action("http", "Close door", "https://api.mygarage.lan/", "PUT", mapOf("Authorization" to "Bearer x"), "{}", clear = true), read.actions.single())
    }

    @Test
    fun `other events, gaps and rubbish are read without failing`() {
        assertEquals(Message.OPEN, Wire.event("""{"id":"1","time":1,"event":"open","topic":"a,b"}""")!!.event)
        assertEquals("keepalive", Wire.event("""{"id":"1","time":1,"event":"keepalive","topic":"a"}""")!!.event)
        assertEquals(3, Wire.event("""{"id":"1","time":1,"event":"message","topic":"a","priority":null,"title":null,"tags":null,"actions":null}""")!!.priority)
        assertEquals(5, Wire.event("""{"id":"1","time":1,"priority":99}""")!!.priority)
        for (line in listOf("", "<html>", "{}", "[]", """{"id":1""")) assertNull(line, Wire.event(line))
    }

    @Test
    fun `all topics of a server share a connection`() {
        val topics = listOf(topic, Topic(server, "alerts"))
        assertEquals("backups,alerts/json", Wire.path(topics, null))
        assertEquals("backups,alerts/json?since=120", Wire.path(topics, Cursor(120, setOf("x"))))
        assertEquals("backups/json?poll=1&since=120", Wire.path(listOf(topic), Cursor(120), poll = true))
    }

    @Test
    fun `pauses grow up to ten minutes`() {
        assertEquals(listOf(5L, 10L, 20L, 40L), (0..3).map { Wire.pause(it) / 1000 })
        assertEquals(600_000L, Wire.pause(7))
        assertEquals(600_000L, Wire.pause(10_000))
    }

    // ---- What is new ----

    @Test
    fun `a message is announced once, also when it is sent again after a break`() {
        val first = Inbox().receive(server, message("a", 100))
        assertEquals("a", first.new!!.id)
        val again = first.inbox.receive(server, message("a", 100))
        assertNull(again.new)
        assertEquals(first.inbox, again.inbox)
    }

    @Test
    fun `a message deleted here does not come back with the next connection`() {
        val inbox = Inbox().receive(message("a", 100), message("b", 100))
        val without = inbox.without(inbox.messages.first { it.id == "b" })
        assertEquals(Cursor(100, setOf("a", "b")), without.cursors[server])
        assertNull(without.receive(server, message("b", 100)).new)
        assertEquals(listOf("a"), without.receive(message("b", 100)).ids)
    }

    @Test
    fun `what came while there was no connection is asked for, also before the first message`() {
        val opened = Inbox().receive(message("open", 50, Message.OPEN, topic = "backups,alerts"))
        assertEquals(50L, opened.cursors.getValue(server).time)
        assertTrue(opened.messages.isEmpty())
        // A later connection does not skip what was missed.
        assertEquals(opened, opened.receive(message("open2", 90, Message.OPEN)))
    }

    @Test
    fun `an update takes the place of the message, and is announced`() {
        val inbox = Inbox().receive(message("a", 100, sequence = "download"), message("x", 101))
        val updated = inbox.receive(server, message("b", 102, sequence = "download"))
        assertEquals("b", updated.new!!.id)
        assertEquals(listOf("b", "x"), updated.inbox.ids)
    }

    @Test
    fun `an update may name the first message itself`() {
        val updated = Inbox().receive(message("a", 100), message("b", 102, sequence = "a"))
        assertEquals(listOf("b"), updated.ids)
    }

    @Test
    fun `a message deleted by its sender goes, and one cleared is read`() {
        val inbox = Inbox().receive(message("a", 100, sequence = "s"), message("b", 101))
        val deleted = inbox.receive(server, message("d", 103, Message.DELETE, sequence = "s"))
        assertEquals(listOf("b"), deleted.inbox.ids)
        assertEquals(listOf("a"), deleted.gone.map { it.id })
        val cleared = inbox.receive(server, message("c", 103, Message.CLEAR, sequence = "s"))
        assertEquals(listOf("a"), cleared.gone.map { it.id })
        assertTrue(cleared.inbox.messages.single { it.id == "a" }.read)
        assertFalse(cleared.inbox.messages.single { it.id == "b" }.read)
    }

    @Test
    fun `the same sequence in another topic is another message`() {
        val inbox = Inbox().receive(message("a", 100, sequence = "s"), message("b", 101, sequence = "s", topic = "alerts"))
        assertEquals(listOf("b", "a"), inbox.ids)
    }

    @Test
    fun `old messages of a new topic are there, but not new`() {
        val inbox = Inbox().receive(message("a", 100)).fill(server, listOf(message("x", 40, topic = "alerts"), message("y", 180, topic = "alerts")), now = 200)
        assertEquals(listOf("y", "a", "x"), inbox.ids)
        assertEquals(listOf(true, false, true), inbox.messages.map { it.read })
        // "backups" may have something from between 100 and 180.
        assertEquals(100L, inbox.cursors.getValue(server).time)
        assertNull(inbox.receive(server, message("y", 180, topic = "alerts")).new)
        assertEquals("z", inbox.receive(server, message("z", 150)).new!!.id)
    }

    @Test
    fun `each topic keeps its latest messages`() {
        val inbox = (1..150).fold(Inbox().receive(message("other", 1, topic = "alerts"))) { inbox, i -> inbox.receive(message("m$i", 10L + i)) }
        assertEquals(Inbox.PER_TOPIC, inbox.of(topic).size)
        assertEquals("m150", inbox.messages.first().id)
        assertTrue("other" in inbox.ids)
    }

    @Test
    fun `a topic that is left takes its messages and its server's login along`() {
        val other = Topic("https://example.com", "x")
        val settings = Settings(logins = mapOf(server to Login("me", "?"), other.server to Login(secret = "?"))).with(topic).with(other)
        val left = settings.without(topic)
        assertEquals(listOf(other), left.topics)
        assertEquals(setOf(other.server), left.logins.keys)
        assertEquals(Inbox(), Inbox().receive(message("a", 1)).only(left.topics))
    }

    @Test
    fun `quiet topics and low priorities are not announced`() {
        val message = message("a", 1)
        assertTrue(topic.announces(message))
        assertFalse(topic.copy(muted = true).announces(message))
        assertFalse(topic.copy(least = 4).announces(message))
        assertTrue(topic.copy(least = 4).announces(message.copy(priority = 4)))
    }

    // ---- Safety ----

    @Test
    fun `links that reach into the phone are not opened`() {
        for (link in listOf("https://example.com", "mailto:a@b.c", "geo:0,0", "tel:123")) assertTrue(link, isSafeLink(link))
        for (link in listOf("javascript:alert(1)", "FILE:///data", "content://x", "intent://x#Intent;end", "android-app://x", "example.com", "", " file:///x")) {
            assertFalse(link, isSafeLink(link))
        }
        assertFalse(Action("broadcast", "Run").works)
        assertFalse(Action("http", "Call", "file:///x").works)
        assertTrue(Action("copy", "Copy", value = "123").works)
    }

    @Test
    fun `tags become emojis where there is one`() {
        val emojis = Emojis("⚠️ warning\n👍️ +1 thumbsup\n")
        assertEquals("⚠️👍️" to listOf("backup"), emojis.split(listOf("warning", "backup", "+1")))
        assertEquals("" to emptyList<String>(), emojis.split(emptyList()))
    }
}
