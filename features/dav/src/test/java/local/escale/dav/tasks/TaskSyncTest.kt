// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.dav.tasks

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ProviderInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import at.bitfire.dav4jvm.ktor.exception.ForbiddenException
import kotlinx.coroutines.runBlocking
import local.escale.dav.CollectionKind
import local.escale.dav.DavAccount
import local.escale.dav.DavCollection
import local.escale.dav.Problem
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
import java.time.LocalDate
import java.time.ZoneId

/** Whole syncs between a stand-in for Tasks.org and one for the server. */
@RunWith(AndroidJUnit4::class)
class TaskSyncTest {
    private val tasks = FakeTasksOrg()
    private val base: Context = ApplicationProvider.getApplicationContext()
    private val context = object : ContextWrapper(base) {
        override fun getContentResolver(): ContentResolver = ContentResolver.wrap(tasks)
    }
    private val app = object : TasksApp(context) {
        override val isUsable = true
    }
    private val store = TaskStore(base, name = null)
    private val lists = TaskLists(context, app, store)
    private val home = list("home", "Home")
    private val work = list("work", "Work")
    private val servers = listOf(home, work).associate { it.url to FakeServer(it.url) }
    private val server = servers.getValue(home.url)
    private var account = DavAccount("a", "me", "me", "https://dav.example.org/", collections = listOf(home))

    private fun list(path: String, name: String) = DavCollection("https://dav.example.org/$path/", CollectionKind.TaskList, name, color = 0xFF00897B.toInt(), sync = true)

    @Before
    fun setUp() {
        tasks.attachInfo(base, ProviderInfo().apply { authority = TasksApp.AUTHORITY })
    }

    @After
    fun tearDown() = store.close()

    /** As DavRepository does it. */
    private fun sync(vararg wanted: DavCollection = account.taskLists.toTypedArray(), full: Boolean = false) = runBlocking {
        lists.release(account.id, wanted.toList())
        val open = wanted.map { it to lists.list(account, it) }
        for ((collection, list) in open) TaskSync(list, servers.getValue(collection.url), full).run()
    }

    private fun task(title: String) = tasks.find(title) ?: throw AssertionError("No task $title among ${tasks.table("tasks").values.map { it["title"] }}")

    /** Another sync finds nothing left to do on either side. */
    private fun assertSettled() {
        val before = server.requests.toMap()
        val phone = tasks.table("tasks").toMap()
        assertFalse(lists.hasChanges(account, account.taskLists))
        sync(full = true)
        for (kind in listOf("create", "update", "delete", "get")) assertEquals(kind, before[kind], server.requests[kind])
        assertEquals(phone, tasks.table("tasks").toMap())
    }

    private fun add(title: String, vararg values: Pair<String, Any>, list: String = "Home") =
        tasks.insert(TasksApp.CONTENT.buildUpon().appendPath("tasks").build(), androidx.core.content.contentValuesOf("title" to title, "list_id" to tasks.list(list), *values))

    // ---- From the server ----

    @Test
    fun first() {
        server.todo("a", "SUMMARY:Buy milk", "PRIORITY:1", "DUE;VALUE=DATE:20261224", "CATEGORIES:food", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER;RELATED=END:-PT15M", "END:VALARM")
        server.todo("b", "SUMMARY:Call", "STATUS:COMPLETED", "COMPLETED:20261201T080000Z", "RRULE:FREQ=DAILY", "DUE:20261201T080000Z")
        server.todo("c")
        sync()
        assertEquals(setOf("Buy milk", "Call", "Untitled"), tasks.titles("Home"))
        val milk = task("Buy milk")
        assertEquals("high", milk.values["priority"])
        assertEquals(LocalDate.parse("2026-12-24").atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), milk.values["due_date"])
        assertEquals(1L, milk.values["due_all_day"])
        assertEquals(setOf("food"), tasks.tagsOf(milk.id))
        assertEquals(-900_000L, tasks.table("reminders").values.single()["offset_ms"])
        assertTrue(task("Call").values["completed_at"] as Long > 0)
        assertEquals(0xFF00897B.toInt(), (tasks.table("lists")[tasks.list("Home")]!!["color"] as Long).toInt())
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
        // Another app completes the parent only. Tasks.org completes the subtask with it, but nobody did that here.
        server.edit("z.ics") { it.replace("SUMMARY:Parent", "SUMMARY:Parent\nSTATUS:COMPLETED\nCOMPLETED:20261224T100000Z") }
        sync()
        assertTrue(task("Parent").values["completed_at"] as Long > 0)
        assertFalse("COMPLETED" in server.text("a.ics"))
        assertSettled()
    }

    @Test
    fun repeating() {
        server.todo("a", "SUMMARY:Water", "DUE:20261224T100000Z", "RRULE:FREQ=DAILY")
        sync()
        assertEquals("FREQ=DAILY", task("Water").values["recurrence"])
        val due = task("Water").values["due_date"] as Long
        // Completed here: it moves to its next date, and stays open.
        tasks.change("Water", "completed_at" to 1L)
        sync()
        assertEquals(due + 86_400_000L, task("Water").values["due_date"])
        assertTrue("DUE:20261225T100000Z" in server.text("a.ics"))
        assertFalse("COMPLETED" in server.text("a.ics"))
        assertSettled()
        // Completed for good on the server, and opened again.
        server.edit("a.ics") { it.replace("SUMMARY:Water", "SUMMARY:Water\nSTATUS:COMPLETED") }
        sync()
        assertTrue(task("Water").values["completed_at"] as Long > 0)
        assertSettled()
        tasks.change("Water", "completed_at" to 0L)
        sync()
        assertTrue("RRULE:FREQ=DAILY" in server.text("a.ics") && "STATUS:NEEDS-ACTION" in server.text("a.ics"))
        assertEquals("FREQ=DAILY", task("Water").values["recurrence"])
        assertSettled()
    }

    @Test
    fun ruleThatTasksOrgRefuses() {
        server.todo("a", "SUMMARY:Odd", "RRULE:X-WHAT=1;COUNT=2", "DUE:20261224T100000Z")
        runCatching { sync() }
        // Whether it is left out or stored without the rule, the server keeps it, and the rest goes on.
        assertTrue("RRULE" in server.text("a.ics"))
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
        add("Parent", "due_date" to 1_800_000_000_000L, "priority" to "medium", "notes" to "Text")
        add("Child", "parent_id" to task("Parent").id)
        val tag = tasks.add("tags", mapOf("name" to "home", "color" to 0L, "icon" to "", "order" to 0L))
        tasks.add("task_tags", mapOf("task_id" to task("Child").id, "tag_id" to tag))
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
        tasks.change("One", "title" to "Uno", "completed_at" to 1_800_000_000_000L)
        tasks.table("task_tags").clear()
        tasks.delete(TasksApp.CONTENT.buildUpon().appendPath("tasks").appendPath(task("Two").id.toString()).build(), null, null)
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
        // Tasks.org deletes the subtasks too, and so does the server then.
        tasks.delete(TasksApp.CONTENT.buildUpon().appendPath("tasks").appendPath(task("Parent").id.toString()).build(), null, null)
        sync()
        assertTrue(server.files.isEmpty())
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
        tasks.change("One", "title" to "Here", "due_date" to 1_800_000_000_000L)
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
        tasks.delete(TasksApp.CONTENT.buildUpon().appendPath("tasks").appendPath(task("One").id.toString()).build(), null, null)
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
        assertEquals(1, tasks.table("tasks").size)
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
        assertEquals(2, tasks.table("tasks").size)
        assertEquals(setOf("a.ics", "b.ics"), server.files.keys.toSet())
        assertSettled()
    }

    @Test
    fun tasksOrgInstalledAgain() {
        repeat(3) { server.todo("t$it", "SUMMARY:Task $it") }
        sync()
        tasks.reset(startAt = 1_790_000_000_000L)
        add("Something else", list = "Default list")
        sync()
        assertEquals(3, server.files.size)
        assertEquals(3, tasks.titles("Home").size)
        assertSettled()
    }

    @Test
    fun tasksOrgInstalledAgainWithTheSameList() {
        repeat(3) { server.todo("t$it", "SUMMARY:Task $it") }
        sync()
        tasks.reset(startAt = 1_790_000_000_000L)
        tasks.add("lists", mapOf("title" to "Home", "color" to 0L, "icon" to "", "order" to 0L, "access" to "owner", "account_id" to 1L))
        add("Mine")
        sync()
        assertEquals(4, server.files.size)
        assertEquals(setOf("Task 0", "Task 1", "Task 2", "Mine"), tasks.titles("Home"))
    }

    @Test
    fun allDeletedHere() {
        server.todo("a", "SUMMARY:One")
        server.todo("b", "SUMMARY:Two")
        sync()
        for (title in listOf("One", "Two")) tasks.delete(TasksApp.CONTENT.buildUpon().appendPath("tasks").appendPath(task(title).id.toString()).build(), null, null)
        sync()
        assertTrue(server.files.isEmpty())
        assertSettled()
    }

    @Test
    fun listDeletedHere() {
        server.todo("a", "SUMMARY:One")
        sync()
        tasks.delete(TasksApp.CONTENT.buildUpon().appendPath("lists").appendPath(tasks.list("Home").toString()).build(), null, null)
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
        tasks.delete(TasksApp.CONTENT.buildUpon().appendPath("tasks").appendPath(task("Two").id.toString()).build(), null, null)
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
        assertTrue(tasks.table("lists").values.none { it["title"] == "Home" })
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
        // Turned on again, both are there.
        server.todo("b", "SUMMARY:Two")
        assertNotNull(tasks.find("Not sent yet"))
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
    fun sameListFromTasksOrgsOwnSync() {
        val caldav = tasks.add("accounts", mapOf("type" to "caldav", "url" to "https://dav.example.org/", "name" to "me"))
        tasks.add("lists", mapOf("title" to "Home", "color" to 0L, "icon" to "", "order" to 0L, "access" to "owner", "account_id" to caldav))
        val problem = runCatching { sync() }.exceptionOrNull() as TaskLists.Refused
        assertEquals(Problem.Kind.TasksTwice, problem.kind)
    }

    @Test
    fun noLocalLists() {
        tasks.table("accounts").clear()
        assertEquals(Problem.Kind.TasksLocal, (runCatching { sync() }.exceptionOrNull() as TaskLists.Refused).kind)
    }
}
