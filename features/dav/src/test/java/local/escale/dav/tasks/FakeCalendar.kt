// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.dav.tasks

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/** Stands in for the tasks in Calendar: its TasksProvider, as strict about what it takes. Everything is in memory. */
internal class FakeCalendar : ContentProvider() {
    data class Row(val id: Long, val values: Map<String, Any>)

    val tasks = sortedMapOf<Long, Map<String, Any>>()
    val lists = sortedMapOf<Long, Map<String, Any>>()

    /** Ids are not given again, unless all data is lost. */
    private var lastTask = 0L
    private var lastList = 0L
    private var clock = 0L

    /** Called before a task is added, to break in there. */
    var beforeInsert: () -> Unit = {}

    init {
        reset()
    }

    /** As after installing it again. */
    fun reset(startAt: Long = 1_700_000_000_000L) {
        tasks.clear()
        lists.clear()
        lastTask = 0
        lastList = 0
        clock = startAt
        addList("My tasks")
    }

    // ---- What a test does, as someone using the app ----

    fun addList(title: String, key: String = "") = (++lastList).also { lists[it] = EMPTY_LIST + mapOf("title" to title, "key" to key) }
    fun list(title: String) = lists.entries.first { it.value["title"] == title }.key
    fun find(title: String) = tasks.entries.firstOrNull { it.value["title"] == title }?.let { Row(it.key, it.value) }
    fun titles(list: String) = list(list).let { id -> tasks.values.filter { it["list_id"] == id }.map { it["title"] as String }.toSet() }
    fun change(title: String, vararg values: Pair<String, Any>) = find(title)!!.id.let { tasks[it] = tasks.getValue(it) + values }
    fun remove(title: String) = remove(find(title)!!.id)

    fun add(title: String, list: String, vararg values: Pair<String, Any>): Long {
        val id = ++lastTask
        tasks[id] = EMPTY_TASK + mapOf("title" to title, "list_id" to list(list), "created" to clock++) + values
        return id
    }

    private fun remove(id: Long): Int {
        if (tasks.remove(id) == null) return 0
        tasks.filterValues { it["parent_id"] == id }.keys.toList().forEach { tasks[it] = tasks.getValue(it) + ("parent_id" to 0L) }
        return 1
    }

    // ---- The interface ----

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        require(selection == null) { "Use the parameters" }
        val (table, id) = target(uri)
        require((uri.queryParameterNames - "list_id").isEmpty())
        val list = uri.getQueryParameter("list_id")?.toLong()
        val rows = table.filter { (row, values) -> (id == null || row == id) && (list == null || values["list_id"] == list) }
        val columns = listOf("_id") + if (table === tasks) EMPTY_TASK.keys + "created" else EMPTY_LIST.keys
        return MatrixCursor(columns.toTypedArray()).apply { rows.forEach { (row, values) -> addRow(columns.map { if (it == "_id") row else values.getValue(it) }) } }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        val (table, id) = target(uri)
        require(id == null) { "An id is given here" }
        val given = checked(table, values!!)
        val added = if (table === tasks) {
            beforeInsert()
            require(given["list_id"] in lists) { "No such list" }
            (++lastTask).also { tasks[it] = EMPTY_TASK + ("created" to clock++) + given }
        } else (++lastList).also { lists[it] = EMPTY_LIST + given }
        return ContentUris.withAppendedId(uri, added)
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        val (table, id) = target(uri)
        requireNotNull(id)
        val given = checked(table, values!!)
        table[id] = (table[id] ?: return 0) + given
        return 1
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        val (table, id) = target(uri)
        requireNotNull(id)
        if (table === tasks) return remove(id)
        tasks.values.removeAll { it["list_id"] == id }
        return if (lists.remove(id) != null) 1 else 0
    }

    private fun target(uri: Uri): Pair<java.util.SortedMap<Long, Map<String, Any>>, Long?> {
        val path = uri.pathSegments
        require(path.size in 1..2)
        return when (path[0]) {
            "tasks" -> tasks
            "lists" -> lists
            else -> throw IllegalArgumentException("$uri")
        } to path.getOrNull(1)?.toLong()
    }

    private fun checked(table: Any, values: ContentValues): Map<String, Any> = values.keySet().associateWith { name ->
        require(name in if (table === tasks) EMPTY_TASK else EMPTY_LIST) { "$name can not be written" }
        when (val value = values[name]!!) {
            is Int -> value.toLong()
            else -> value
        }
    }

    companion object {
        val CONTENT: Uri = Uri.parse("content://local.calendar.android.tasks")

        private val EMPTY_LIST = mapOf<String, Any>("title" to "", "color" to 0L, "account" to "", "key" to "", "read_only" to 0L)
        private val EMPTY_TASK = mapOf<String, Any>(
            "list_id" to 0L, "title" to "", "notes" to "", "priority" to 0L, "due" to 0L, "due_all_day" to 0L, "start" to 0L, "start_all_day" to 0L, "completed" to 0L,
            "recurrence" to "", "parent_id" to 0L, "tags" to "[]", "reminders" to "[]",
        )
    }
}
