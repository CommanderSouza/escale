// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.dav.tasks

import android.content.ContentProvider
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.core.os.bundleOf
import java.time.LocalDate
import java.time.ZoneId

/**
 * Stands in for Tasks.org, after its CONTENT_PROVIDER.md: as strict about what it takes, and with what it does by
 * itself. Everything is in memory.
 */
internal class FakeTasksOrg : ContentProvider() {
    data class Row(val id: Long, val values: Map<String, Any>)

    val tables = mutableMapOf<String, MutableMap<Long, Map<String, Any>>>()

    /** Goes up like Tasks.org's row ids, which are not given again. */
    private val ids = mutableMapOf<String, Long>()
    private var clock = 1_700_000_000_000L

    /** Called before a task is added, to break in there. */
    var beforeInsert: () -> Unit = {}

    init {
        reset()
    }

    /** As after installing it again. */
    fun reset(startAt: Long = 1_700_000_000_000L) {
        tables.clear()
        ids.clear()
        clock = startAt
        add("accounts", mapOf("type" to "local", "url" to "", "name" to ""))
        add("lists", mapOf("title" to "Default list", "color" to 0L, "icon" to "", "order" to 0L, "access" to "owner", "account_id" to 1L))
    }

    fun table(name: String) = tables.getOrPut(name) { sortedMapOf() }

    fun add(table: String, values: Map<String, Any>): Long {
        val id = (ids[table] ?: 0) + 1
        ids[table] = id
        table(table)[id] = values
        return id
    }

    // ---- What a test does, as someone using the app ----

    fun list(title: String) = table("lists").entries.first { it.value["title"] == title }.key
    fun find(title: String) = table("tasks").entries.firstOrNull { it.value["title"] == title }?.let { Row(it.key, it.value) }
    fun titles(list: String) = list(list).let { id -> table("tasks").values.filter { it["list_id"] == id }.map { it["title"] as String }.toSet() }
    fun change(title: String, vararg values: Pair<String, Any>) = change(find(title)!!.id, mapOf(*values))
    fun tagsOf(task: Long) = table("task_tags").values.filter { it["task_id"] == task }.map { table("tags").getValue(it["tag_id"] as Long)["name"] }.toSet()

    // ---- The interface ----

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        require(selection == null && selectionArgs == null && sortOrder == null) { "SQL is not supported" }
        val (table, id) = parts(uri)
        val columns = COLUMNS.getValue(table)
        val wantedIds = uri.getQueryParameters("_id")
        var rows = table(table).filterKeys { wantedIds.isEmpty() || it.toString() in wantedIds }.map { Row(it.key, it.value + ("_id" to it.key)) }
        if (id != null) {
            require(uri.queryParameterNames.isEmpty()) { "An item takes no parameters" }
            rows = rows.filter { it.id == id }
        }
        for (name in uri.queryParameterNames - setOf("limit", "offset")) {
            require(name in FILTERS.getValue(table)) { "Unknown parameter $name for $table" }
            val wanted = uri.getQueryParameters(name)
            rows = rows.filter { it.values.getValue(name).toString() in wanted }
        }
        val limit = (uri.getQueryParameter("limit")?.toInt() ?: 100).coerceAtMost(1000)
        val shown = projection?.toList()?.onEach { require(it in columns) { "Unknown column $it" } } ?: columns
        return MatrixCursor(shown.toTypedArray()).apply {
            rows.drop(uri.getQueryParameter("offset")?.toInt() ?: 0).take(limit).forEach { row ->
                val values = if (table == "tasks") row.values + derived(row.id) else row.values
                addRow(shown.map { values.getValue(it) })
            }
            extras = bundleOf(ContentResolver.EXTRA_TOTAL_COUNT to rows.size)
        }
    }

    private fun derived(task: Long): Map<String, Any> {
        val children = table("tasks").values.filter { it["parent_id"] == task }
        return mapOf(
            "tag_ids" to table("task_tags").values.filter { it["task_id"] == task }.joinToString(",") { it["tag_id"].toString() },
            "child_count" to children.size.toLong(), "uncompleted_child_count" to children.count { it["completed_at"] == 0L }.toLong(), "is_read_only" to 0L,
        )
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        val (table, id) = parts(uri)
        require(id == null) { "Insert needs a collection" }
        val given = checked(table, values!!, insert = true)
        val added = when (table) {
            "tasks" -> {
                beforeInsert()
                val title = (given["title"] as? String)?.trim()
                require(!title.isNullOrEmpty()) { "A task needs a title" }
                val list = given["list_id"] as Long? ?: 1L
                require(list in table("lists")) { "No list $list" }
                val now = clock++
                val task = add("tasks", EMPTY_TASK + mapOf("title" to title, "list_id" to list, "created_at" to now, "modified_at" to now))
                change(task, given - "title" - "list_id")
                task
            }
            "tags" -> table("tags").entries.firstOrNull { (it.value["name"] as String).equals(given["name"] as String, ignoreCase = true) }?.key
                ?: add("tags", mapOf("color" to 0L, "icon" to "", "order" to 0L) + given.also { require((it["name"] as String).isNotEmpty()) })
            "task_tags" -> {
                require(given["task_id"] in table("tasks") && given["tag_id"] in table("tags")) { "No such task or tag" }
                table("task_tags").entries.firstOrNull { it.value == given }?.key ?: add(table, given)
            }
            "reminders" -> {
                val task = table("tasks")[given["task_id"]] ?: throw IllegalArgumentException("No such task")
                when (given["type"]) {
                    "date_time" -> require("trigger_at" in given && "offset_ms" !in given && "repeat_count" !in given) { "date_time takes trigger_at" }
                    "relative_start" -> require("offset_ms" in given && task["start_date"] != 0L) { "The task has no start date" }
                    "relative_due" -> require("offset_ms" in given && task["due_date"] != 0L) { "The task has no due date" }
                    else -> throw IllegalArgumentException("Unknown type")
                }
                if ((given["repeat_count"] as Long? ?: 0) > 0) require((given["interval_ms"] as Long? ?: 0) >= 60_000) { "At least a minute" }
                val row = mapOf<String, Any>("trigger_at" to 0L, "offset_ms" to 0L, "repeat_count" to 0L, "interval_ms" to 0L, "place_id" to 0L) + given
                table("reminders").entries.firstOrNull { it.value == row }?.key ?: add(table, row)
            }
            "lists" -> {
                require((given["title"] as? String)?.isNotEmpty() == true && given["account_id"] in table("accounts")) { "A list needs a title and an account" }
                add("lists", mapOf<String, Any>("color" to 0L, "icon" to "", "order" to 0L, "access" to "owner") + given)
            }
            else -> throw IllegalArgumentException("Insert is not supported on $table")
        }
        return ContentUris.withAppendedId(uri, added)
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        require(selection == null && selectionArgs == null)
        val (table, id) = parts(uri)
        requireNotNull(id) { "Update needs an item" }
        val given = checked(table, values!!, insert = false)
        if (id !in table(table)) return 0
        if (table == "tasks") change(id, given) else table(table)[id] = table(table).getValue(id) + given
        return 1
    }

    private fun change(id: Long, given: Map<String, Any>) {
        val tasks = table("tasks")
        val before = tasks.getValue(id)
        var task = before
        for ((name, value) in given - "completed_at" - "title") task = task + (name to value)
        given["title"]?.let { title -> task = task + ("title" to (title as String).trim().also { require(it.isNotEmpty()) { "A task needs a title" } }) }
        val rule = task["recurrence"] as String
        require(rule.isEmpty() || Regex("(^|;)FREQ=[A-Z]+").containsMatchIn(rule)) { "$rule is not a rule" }
        if ("list_id" in given && given["list_id"] != before["list_id"]) {
            require(given["list_id"] in table("lists")) { "No such list" }
            if ("parent_id" !in given) task = task + ("parent_id" to 0L)
            below(id).forEach { tasks[it] = tasks.getValue(it) + ("list_id" to given.getValue("list_id")) }
        }
        if ("parent_id" in given && given["parent_id"] != 0L) require(given["parent_id"] in tasks && given["parent_id"] !in below(id) + id) { "Not a parent" }
        if ("due_date" in given && "start_date" !in given && before["start_date"] == before["due_date"] && before["due_date"] != 0L) task = task + ("start_date" to task.getValue("due_date"))
        if (rule.isNotEmpty() && task["due_date"] == 0L) {
            task = task + mapOf("due_date" to LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), "due_all_day" to 1L)
        }
        if (task["due_date"] == 0L) task = task + ("due_all_day" to 0L)
        if (task["start_date"] == 0L) task = task + ("start_all_day" to 0L)
        tasks[id] = task + ("modified_at" to clock++)
        table("reminders").entries.removeAll {
            it.value["task_id"] == id && (it.value["type"] == "relative_due" && task["due_date"] == 0L || it.value["type"] == "relative_start" && task["start_date"] == 0L)
        }
        (given["completed_at"] as Long?)?.let { complete(id, it) }
    }

    private fun complete(id: Long, at: Long) {
        val tasks = table("tasks")
        if (at > 0) {
            for (task in below(id) + id) {
                val row = tasks.getValue(task)
                if (row["completed_at"] != 0L) continue
                tasks[task] = if (row["recurrence"] == "") row + ("completed_at" to at) else row + ("due_date" to (row["due_date"] as Long) + 86_400_000L)
            }
        } else for (task in below(id) + above(id) + id) tasks[task] = tasks.getValue(task) + ("completed_at" to 0L)
    }

    private fun below(id: Long): List<Long> = table("tasks").filter { it.value["parent_id"] == id }.keys.toList().flatMap { listOf(it) + below(it) }
    private fun above(id: Long): List<Long> = generateSequence(table("tasks")[id]?.get("parent_id") as Long?) { table("tasks")[it]?.get("parent_id") as Long? }.takeWhile { it != 0L }.toList()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        require(selection == null && selectionArgs == null)
        val (table, id) = parts(uri)
        if (table == "task_tags" && id == null) {
            val task = uri.getQueryParameter("task_id")!!.toLong()
            val tag = uri.getQueryParameter("tag_id")!!.toLong()
            return if (table(table).entries.removeAll { it.value["task_id"] == task && it.value["tag_id"] == tag }) 1 else 0
        }
        requireNotNull(id) { "Delete needs an item" }
        when (table) {
            "tasks" -> (below(id) + id).forEach { deleteTask(it) }
            "lists" -> table("tasks").filter { it.value["list_id"] == id }.keys.toList().forEach { deleteTask(it) }
        }
        return if (table(table).remove(id) != null || table == "tasks") 1 else 0
    }

    private fun deleteTask(id: Long) {
        table("tasks").remove(id)
        table("reminders").entries.removeAll { it.value["task_id"] == id }
        table("task_tags").entries.removeAll { it.value["task_id"] == id }
    }

    /** All or nothing. */
    override fun applyBatch(operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> {
        require(operations.none { it.uri.pathSegments[1] == "lists" }) { "Lists can not be written in a batch" }
        val before = tables.mapValues { it.value.toSortedMap() }
        val results = arrayOfNulls<ContentProviderResult>(operations.size)
        try {
            operations.forEachIndexed { index, operation -> results[index] = operation.apply(this, results, index) }
        } catch (e: Throwable) {
            tables.clear()
            before.forEach { tables[it.key] = it.value }
            throw e
        }
        @Suppress("UNCHECKED_CAST")
        return results as Array<ContentProviderResult>
    }

    private fun parts(uri: Uri): Pair<String, Long?> {
        val path = uri.pathSegments
        require(path[0] == "v0" && path[1] in COLUMNS && path.size <= 3) { "Unknown URI $uri" }
        return path[1] to path.getOrNull(2)?.toLong()
    }

    private fun checked(table: String, values: ContentValues, insert: Boolean): Map<String, Any> = values.keySet().associateWith { name ->
        require(name in WRITABLE.getValue(table) || insert && name in INSERTABLE[table].orEmpty()) { "$name can not be written to $table" }
        when (val value = values[name]) {
            is Int -> value.toLong()
            null -> throw IllegalArgumentException("Not used here")
            else -> value
        }
    }

    private companion object {
        val EMPTY_TASK = mapOf<String, Any>(
            "notes" to "", "priority" to "none", "due_date" to 0L, "due_all_day" to 0L, "start_date" to 0L, "start_all_day" to 0L, "completed_at" to 0L,
            "recurrence" to "", "repeat_from" to "due_date", "parent_id" to 0L, "place_id" to 0L,
        )
        val WRITABLE = mapOf(
            "tasks" to EMPTY_TASK.keys + setOf("title", "list_id"), "lists" to setOf("title", "color", "icon"), "tags" to setOf("name", "color", "icon"),
            "reminders" to setOf("trigger_at", "offset_ms", "repeat_count", "interval_ms"), "task_tags" to emptySet(), "accounts" to emptySet(),
        )
        val INSERTABLE = mapOf("lists" to setOf("account_id"), "reminders" to setOf("task_id", "type", "place_id"), "task_tags" to setOf("task_id", "tag_id"))
        val COLUMNS = mapOf(
            "tasks" to listOf("_id", "title") + EMPTY_TASK.keys + listOf("list_id", "created_at", "modified_at", "tag_ids", "child_count", "uncompleted_child_count", "is_read_only"),
            "lists" to listOf("_id", "title", "color", "icon", "order", "access", "account_id"),
            "tags" to listOf("_id", "name", "color", "icon", "order"),
            "task_tags" to listOf("_id", "task_id", "tag_id"),
            "reminders" to listOf("_id", "task_id", "type", "trigger_at", "offset_ms", "repeat_count", "interval_ms", "place_id"),
            "accounts" to listOf("_id", "name", "type", "url"),
        )
        val FILTERS = mapOf(
            "tasks" to setOf("_id", "list_id", "parent_id"), "lists" to setOf("_id", "account_id"), "tags" to setOf("_id"),
            "task_tags" to setOf("tag_id"), "reminders" to setOf("task_id", "type"), "accounts" to emptySet(),
        )
    }
}
