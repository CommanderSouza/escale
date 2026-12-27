// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.dav.tasks

import android.content.Context
import android.content.pm.ProviderInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import at.bitfire.dav4jvm.ktor.exception.ForbiddenException
import kotlinx.coroutines.runBlocking
import local.escale.dav.CollectionKind
import local.escale.dav.DavAccount
import local.escale.dav.DavCollection
import local.escale.dav.sync.TaskSync
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowContentResolver
import java.time.LocalDate
import java.time.ZoneOffset

/** Whole syncs between a stand-in for Calendar and one for the server. */
@RunWith(AndroidJUnit4::class)
class TaskSyncTest {
    private val tasks = FakeCalendar()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = TasksApp(context) { FakeCalendar.CONTENT }
    private val store = TaskStore(context, name = null)
    private val lists = TaskLists(context, app, store)
    private val home = list("home", "Home")
    private val work = list("work", "Work")
    private val servers = listOf(home, work).associate { it.url to FakeServer(it.url) }
    private val server = servers.getValue(home.url)
    private var account = DavAccount("a", "me", "me", "https://dav.example.org/", collections = listOf(home))

    private fun list(path: String, name: String) = DavCollection("https://dav.example.org/$path/", CollectionKind.TaskList, name, color = 0xFF00897B.toInt(), sync = true)

    @Before
    fun setUp() {
        tasks.attachInfo(context, ProviderInfo().apply { authority = FakeCalendar.CONTENT.authority })
        ShadowContentResolver.registerProviderInternal(FakeCalendar.CONTENT.authority, tasks)
    }

    @After
    fun tearDown() = store.close()

    /** As DavRepository does it. */
    private fun sync(vararg wanted: DavCollection = account.taskLists.toTypedArray(), full: Boolean = false) = runBlocking {
        lists.release(account.id, wanted.toList())
        val open = wanted.map { it to lists.list(account, it) }
        for ((collection, list) in open) TaskSync(list, servers.getValue(collection.url), full).run()
    }

    private fun task(title: String) = tasks.find(title) ?: throw AssertionError("No task $title among ${tasks.tasks.values.map { it["title"] }}")

    /** Another sync finds nothing left to do on either side. */
    private fun assertSettled() {
        val before = server.requests.toMap()
        val phone = tasks.tasks.toMap()
        assertFalse(lists.hasChanges(account, account.taskLists))
        sync(full = true)
        for (kind in listOf("create", "update", "delete", "get")) assertEquals(kind, before[kind], server.requests[kind])
        assertEquals(phone, tasks.tasks.toMap())
    }

    private fun add(title: String, vararg values: Pair<String, Any>, list: String = "Home") = tasks.add(title, list, *values)

    // ---- From the server ----

    @Test
    fun first() {
        server.todo("a", "SUMMARY:Buy milk", "PRIORITY:1", "DUE;VALUE=DATE:20261224", "CATEGORIES:food", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER;RELATED=END:-PT15M", "END:VALARM")
        server.todo("b", "SUMMARY:Call", "STATUS:COMPLETED", "COMPLETED:20261201T080000Z", "RRULE:FREQ=DAILY", "DUE:20261201T080000Z")
        server.todo("c")
        sync()
        assertEquals(setOf("Buy milk", "Call", "Untitled"), tasks.titles("Home"))
        val milk = task("Buy milk")
        assertEquals(3L, milk.values["priority"])
        assertEquals(LocalDate.parse("2026-12-24").atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), milk.values["due"])
        assertEquals(1L, milk.values["due_all_day"])
        assertEquals("[\"food\"]", milk.values["tags"])
        assertEquals("""[{"kind":"FromDue","value":-900000,"repeat":0,"interval":0}]""", milk.values["reminders"])
        assertTrue(task("Call").values["completed"] as Long > 0)
        assertEquals("FREQ=DAILY", task("Call").values["recurrence"])
        assertEquals("me", tasks.lists[tasks.list("Home")]!!["account"])
        assertEquals(0xFF00897B.toInt(), (tasks.lists[tasks.list("Home")]!!["color"] as Long).toInt())
        assertSettled()
    }

    @Test
    fun changesAndDeletionsComeDown() {
        server.todo("a", "SUMMARY:One")
        server.todo("b", "SUMMARY:Two")
        sync()
        val id = task("One").id
        server.edit("a.ics") { it.replace("SUMMARY:One", "SUMMARY:Uno\nDESCRIPTION:More") }
        server.delete("b.ics")
        server.todo("c", "SUMMARY:Three")
        sync()
        assertEquals(setOf("Uno", "Three"), tasks.titles("Home"))
        assertEquals(id, task("Uno").id)
        assertEquals("More", task("Uno").values["notes"])
        assertSettled()
    }

    @Test
    fun subtasksWhateverTheOrder() {
        server.todo("a", "SUMMARY:Child", "RELATED-TO:z")
        server.todo("b", "SUMMARY:Grandchild", "RELATED-TO:a")
        server.todo("z", "SUMMARY:Parent")
        sync()
        assertEquals(task("Parent").id, task("Child").values["parent_id"])
        assertEquals(task("Child").id, task("Grandchild").values["parent_id"])
        assertSettled()
        // The server deletes the parent only: its subtask stays.
        server.delete("z.ics")
        sync()
        assertEquals(setOf("Child", "Grandchild"), tasks.titles("Home"))
        assertEquals(0L, task("Child").values["parent_id"])
        assertEquals(task("Child").id, task("Grandchild").values["parent_id"])
        assertSettled()
    }

    @Test
    fun completingDoesNotSpread() {
        server.todo("a", "SUMMARY:Child", "RELATED-TO:z")
        server.todo("z", "SUMMARY:Parent")
        sync()
        // Another app completes the parent only.
        server.edit("z.ics") { it.replace("SUMMARY:Parent", "SUMMARY:Parent\nSTATUS:COMPLETED\nCOMPLETED:20261224T100000Z") }
        sync()
        assertTrue(task("Parent").values["completed"] as Long > 0)
        assertEquals(0L, task("Child").values["completed"])
        assertFalse("COMPLETED" in server.text("a.ics"))
        assertSettled()
    }

    @Test
    fun repeating() {
        server.todo("a", "SUMMARY:Water", "DUE:20261224T100000Z", "RRULE:FREQ=DAILY")
        sync()
        assertEquals("FREQ=DAILY", task("Water").values["recurrence"])
        val due = task("Water").values["due"] as Long
        // Completed here: it moves to its next date, and stays open.
        tasks.change("Water", "due" to due + 86_400_000L)
        sync()
        assertEquals(due + 86_400_000L, task("Water").values["due"])
        assertTrue("DUE:20261225T100000Z" in server.text("a.ics"))
        assertFalse("COMPLETED" in server.text("a.ics"))
        assertSettled()
        // Completed for good on the server, and opened again.
        server.edit("a.ics") { it.replace("SUMMARY:Water", "SUMMARY:Water\nSTATUS:COMPLETED") }
        sync()
        assertTrue(task("Water").values["completed"] as Long > 0)
        assertSettled()
        tasks.change("Water", "completed" to 0L)
        sync()
        assertTrue("RRULE:FREQ=DAILY" in server.text("a.ics") && "STATUS:NEEDS-ACTION" in server.text("a.ics"))
        assertEquals("FREQ=DAILY", task("Water").values["recurrence"])
        assertSettled()
    }

    @Test
    fun manyTasks() {
        repeat(1205) { server.todo("t$it", "SUMMARY:Task $it") }
        sync()
        assertEquals(1205, tasks.titles("Home").size)
        assertSettled()
    }

    @Test
    fun eventsAreLeftOut() {
        server.put("e.ics", FakeServer.vcalendar("BEGIN:VEVENT", "UID:e", "DTSTAMP:20261201T080000Z", "DTSTART:20261201T080000Z", "SUMMARY:Party", "END:VEVENT"))
        server.put("broken.ics", "BEGIN:VCALENDAR\nnonsense")
        server.todo("a", "SUMMARY:One")
        sync()
        assertEquals(setOf("One"), tasks.titles("Home"))
        assertTrue("e.ics" in server.files && "broken.ics" in server.files)
    }

    // ---- From here ----

    @Test
    fun addedHere() {
        sync()
        add("Parent", "due" to 1_800_000_000_000L, "priority" to 2L, "notes" to "Text")
        add("Child", "parent_id" to task("Parent").id)
        tasks.change("Child", "tags" to """["home"]""")
        assertTrue(lists.hasChanges(account, account.taskLists))
        sync()
        val parent = server.text(server.name("SUMMARY:Parent"))
        assertTrue("DUE" in parent && "PRIORITY:5" in parent && "DESCRIPTION:Text" in parent)
        val child = server.text(server.name("SUMMARY:Child"))
        val uid = Regex("UID:(.*)").find(parent)!!.groupValues[1]
        assertTrue("RELATED-TO;RELTYPE=PARENT:$uid" in child && "CATEGORIES:home" in child)
        assertSettled()
    }

    @Test
    fun changedAndDeletedHere() {
        server.todo("a", "SUMMARY:One", "X-OTHER:kept", "CATEGORIES:x")
        server.todo("b", "SUMMARY:Two")
        sync()
        tasks.change("One", "title" to "Uno", "completed" to 1_800_000_000_000L, "tags" to "[]")
        tasks.remove("Two")
        sync()
        val text = server.text("a.ics")
        assertTrue("SUMMARY:Uno" in text && "X-OTHER:kept" in text && "STATUS:COMPLETED" in text)
        assertFalse("CATEGORIES" in text)
        assertEquals(setOf("a.ics"), server.files.keys.toSet())
        assertSettled()
    }

    @Test
    fun deletingAParentHere() {
        server.todo("a", "SUMMARY:Child", "RELATED-TO:z")
        server.todo("z", "SUMMARY:Parent")
        sync()
        // The subtask becomes a task of its own, on both sides.
        tasks.remove("Parent")
        sync()
        assertEquals(setOf("a.ics"), server.files.keys.toSet())
        assertFalse("RELATED-TO" in server.text("a.ics"))
        assertSettled()
    }

    @Test
    fun movedToAnotherList() {
        account = account.copy(collections = listOf(home, work))
        server.todo("a", "SUMMARY:One", "X-OTHER:kept")
        sync()
        tasks.change("One", "list_id" to tasks.list("Work"))
        sync()
        assertTrue(server.files.isEmpty())
        val other = servers.getValue(work.url)
        assertTrue("X-OTHER:kept" in other.text(other.name("SUMMARY:One")))
        assertSettled()
    }

    // ---- Both ----

    @Test
    fun bothChanged() {
        server.todo("a", "SUMMARY:One", "PRIORITY:9")
        sync()
        tasks.change("One", "title" to "Here", "due" to 1_800_000_000_000L)
        server.edit("a.ics") { it.replace("SUMMARY:One", "SUMMARY:There\nDESCRIPTION:Text") }
        sync()
        // The same field: this side's. Others: from the side that changed them.
        assertEquals("Here", task("Here").values["title"])
        assertEquals("Text", task("Here").values["notes"])
        val text = server.text("a.ics")
        assertTrue("SUMMARY:Here" in text && "DESCRIPTION:Text" in text && "DUE" in text && "PRIORITY:9" in text)
        assertSettled()
    }

    @Test
    fun changedHereDeletedThere() {
        server.todo("a", "SUMMARY:One")
        sync()
        tasks.change("One", "title" to "Uno")
        server.delete("a.ics")
        sync()
        assertEquals(setOf("Uno"), tasks.titles("Home"))
        assertTrue("SUMMARY:Uno" in server.text(server.name("UID:a")))
        assertSettled()
    }

    @Test
    fun deletedHereChangedThere() {
        server.todo("a", "SUMMARY:One")
        sync()
        tasks.remove("One")
        server.edit("a.ics") { it.replace("SUMMARY:One", "SUMMARY:There") }
        sync()
        assertEquals(setOf("There"), tasks.titles("Home"))
        assertSettled()
    }

    // ---- When something goes wrong ----

    @Test
    fun cutOffWhileUploading() {
        sync()
        add("One")
        // The server took it, but its answer was lost.
        server.beforePut = { name ->
            server.beforePut = {}
            server.put(name, FakeServer.vcalendar("BEGIN:VTODO", "UID:${name.removeSuffix(".ics")}", "DTSTAMP:20261201T080000Z", "SUMMARY:One", "END:VTODO"))
            throw java.io.IOException("Lost")
        }
        assertTrue(runCatching { sync() }.isFailure)
        sync()
        assertEquals(1, server.files.size)
        assertEquals(1, tasks.tasks.size)
        assertSettled()
    }

    @Test
    fun cutOffWhileDownloading() {
        server.todo("a", "SUMMARY:One")
        server.todo("b", "SUMMARY:Two")
        var added = 0
        tasks.beforeInsert = { if (++added == 2) throw IllegalStateException("Stopped") }
        assertTrue(runCatching { sync() }.isFailure)
        tasks.beforeInsert = {}
        sync()
        assertEquals(2, tasks.tasks.size)
        assertEquals(setOf("a.ics", "b.ics"), server.files.keys.toSet())
        assertSettled()
    }

    @Test
    fun installedAgain() {
        repeat(3) { server.todo("t$it", "SUMMARY:Task $it") }
        sync()
        tasks.reset(startAt = 1_790_000_000_000L)
        add("Something else", list = "My tasks")
        sync()
        assertEquals(3, server.files.size)
        assertEquals(3, tasks.titles("Home").size)
        assertSettled()
    }

    @Test
    fun escaleLostItsData() {
        repeat(3) { server.todo("t$it", "SUMMARY:Task $it") }
        sync()
        store.writableDatabase.execSQL("DELETE FROM lists")
        store.writableDatabase.execSQL("DELETE FROM tasks")
        sync()
        // Nothing is lost: what was there stays as a list of its own.
        assertEquals(3, server.files.size)
        assertEquals(listOf(0, 3, 3), tasks.lists.keys.map { list -> tasks.tasks.values.count { it["list_id"] == list } })
        assertEquals(1, tasks.lists.values.count { it["key"] != "" })
    }

    @Test
    fun allDeletedHere() {
        server.todo("a", "SUMMARY:One")
        server.todo("b", "SUMMARY:Two")
        sync()
        for (title in listOf("One", "Two")) tasks.remove(title)
        sync()
        assertTrue(server.files.isEmpty())
        assertSettled()
    }

    @Test
    fun listDeletedHere() {
        server.todo("a", "SUMMARY:One")
        sync()
        tasks.delete(FakeCalendar.CONTENT.buildUpon().appendPath("lists").appendPath(tasks.list("Home").toString()).build(), null, null)
        sync()
        // It is still turned on in Escale, where it can be turned off: it comes back.
        assertEquals(setOf("One"), tasks.titles("Home"))
        assertEquals(1, server.files.size)
    }

    @Test
    fun serverRefuses() {
        server.todo("a", "SUMMARY:One")
        sync()
        tasks.change("One", "title" to "Uno")
        add("New")
        server.beforePut = { FakeServer.forbidden() }
        assertTrue(runCatching { sync() }.exceptionOrNull() is ForbiddenException)
        // The change of what the server has is given up, the new task stays here.
        assertEquals(setOf("One", "New"), tasks.titles("Home"))
        server.beforePut = {}
        sync()
        assertEquals(2, server.files.size)
        assertSettled()
    }

    @Test
    fun readOnly() {
        val shared = home.copy(readOnly = true)
        server.todo("a", "SUMMARY:One")
        server.todo("b", "SUMMARY:Two")
        sync(shared)
        tasks.change("One", "title" to "Uno")
        tasks.remove("Two")
        add("Mine")
        sync(shared)
        assertEquals(setOf("One", "Two", "Mine"), tasks.titles("Home"))
        assertNull(server.requests["create"] ?: server.requests["update"] ?: server.requests["delete"])
    }

    // ---- Lists ----

    @Test
    fun turnedOff() {
        server.todo("a", "SUMMARY:One")
        sync()
        sync(wanted = emptyArray())
        assertNull(tasks.find("One"))
        assertTrue(tasks.lists.values.none { it["title"] == "Home" })
        assertEquals(1, server.files.size)
        assertFalse(lists.has(account.id))
        sync()
        assertEquals(setOf("One"), tasks.titles("Home"))
    }

    @Test
    fun turnedOffWithChanges() {
        server.todo("a", "SUMMARY:One")
        sync()
        add("Not sent yet")
        sync(wanted = emptyArray())
        assertEquals(setOf("Not sent yet"), tasks.titles("Home"))
        assertEquals("", tasks.lists[tasks.list("Home")]!!["key"])
        // Turned on again, the server's list is another one.
        sync()
        assertNotNull(tasks.find("Not sent yet"))
        assertNotNull(tasks.find("One"))
        assertEquals(1, server.files.size)
    }

    @Test
    fun renamedOnTheServer() {
        server.todo("a", "SUMMARY:One")
        sync()
        val id = tasks.list("Home")
        sync(home.copy(name = "House"))
        assertEquals(id, tasks.list("House"))
        assertEquals(setOf("One"), tasks.titles("House"))
    }

    @Test
    fun calendarIsNotThere() {
        val none = TaskLists(context, TasksApp(context) { null }, store)
        assertTrue(runCatching { none.list(account, home) }.exceptionOrNull() is java.io.IOException)
    }
}
