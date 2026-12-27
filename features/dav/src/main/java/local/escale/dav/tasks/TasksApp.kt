package local.escale.dav.tasks

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.core.content.contentValuesOf
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import local.escale.integrations.Companions
import java.io.IOException

/**
 * The tasks in Calendar, Escale's companion app, which keeps them for itself and lets only Escale read and write them.
 * Its side is `local/escale/tasks/TasksProvider.kt` there. Writing changes just what is written.
 *
 * Every call may take a while. One without an answer is an error: a task that is missing would count as deleted.
 *
 * @param find where the tasks are, or null when there is no Calendar that keeps them
 */
internal class TasksApp(private val context: Context, private val find: () -> Uri? = Companions(context)::tasks) {
    val content: Uri? get() = find()
    val isUsable get() = content != null

    private fun uri(path: String): Uri = Uri.parse("${content ?: throw IOException("Calendar is not there")}/$path")

    /** @param key tells which list on a server it is; empty for one that is only in Calendar */
    data class TaskList(val id: Long, val title: String, val color: Int, val account: String, val key: String, val readOnly: Boolean)

    /** @param created tells a task from another one that got its id after Calendar lost its data */
    class Task(val id: Long, val list: Long, val created: Long, val fields: TaskFields)

    // ---- Lists ----

    fun lists(): List<TaskList> = query("lists") {
        TaskList(long("_id"), string("title"), long("color").toInt(), string("account"), string("key"), long("read_only") != 0L)
    }

    /** Adds a list, whose id does not count, and answers its own. */
    fun createList(list: TaskList): Long = insert("lists", values(list))

    fun updateList(list: TaskList) {
        context.contentResolver.update(uri("lists/${list.id}"), values(list), null, null)
    }

    private fun values(list: TaskList) =
        contentValuesOf("title" to list.title, "color" to list.color, "account" to list.account, "key" to list.key, "read_only" to if (list.readOnly) 1 else 0)

    /** Also deletes the tasks in it. */
    fun deleteList(id: Long) {
        context.contentResolver.delete(uri("lists/$id"), null, null)
    }

    // ---- Tasks ----

    fun tasks(list: Long): List<Task> = query("tasks?list_id=$list") { task() }

    fun task(id: Long): Task? = query("tasks/$id") { task() }.firstOrNull()

    private fun Cursor.task() = Task(
        long("_id"), long("list_id"), long("created"),
        TaskFields(
            title = string("title"),
            notes = string("notes"),
            priority = TaskPriority.entries.getOrElse(long("priority").toInt()) { TaskPriority.None },
            due = date("due", "due_all_day"),
            start = date("start", "start_all_day"),
            completed = long("completed"),
            recurrence = string("recurrence"),
            parent = long("parent_id"),
            tags = json.decodeFromString<List<String>>(string("tags")).toSet(),
            reminders = json.decodeFromString<List<TaskReminder>>(string("reminders")).toSet(),
        ),
    )

    private fun Cursor.date(time: String, allDay: String) = long(time).takeIf { it != 0L }?.let { TaskDate(it, long(allDay) != 0L) }

    /** Adds a task and answers its id. */
    fun create(list: Long, fields: TaskFields): Long =
        insert("tasks", values(TaskFields.Field.entries.toSet(), fields).apply { put("list_id", list) })

    /** Changes a task where [to] is not the same as [from], what it says now. */
    fun update(id: Long, from: TaskFields, to: TaskFields) {
        val values = values(from.changes(to), to)
        if (values.size() > 0) context.contentResolver.update(uri("tasks/$id"), values, null, null)
    }

    /** Deletes only this task. Its subtasks become tasks of their own. */
    fun delete(id: Long) {
        context.contentResolver.delete(uri("tasks/$id"), null, null)
    }

    private fun values(changed: Set<TaskFields.Field>, to: TaskFields) = ContentValues().apply {
        for (field in changed) when (field) {
            TaskFields.Field.Title -> put("title", to.title)
            TaskFields.Field.Notes -> put("notes", to.notes)
            TaskFields.Field.Priority -> put("priority", to.priority.ordinal)
            TaskFields.Field.Due -> put("due", to.due)
            TaskFields.Field.Start -> put("start", to.start)
            TaskFields.Field.Completed -> put("completed", to.completed)
            TaskFields.Field.Recurrence -> put("recurrence", to.recurrence)
            TaskFields.Field.Parent -> put("parent_id", to.parent)
            TaskFields.Field.Tags -> put("tags", json.encodeToString(to.tags.toList()))
            TaskFields.Field.Reminders -> put("reminders", json.encodeToString(to.reminders.toList()))
        }
    }

    private fun ContentValues.put(column: String, date: TaskDate?) {
        put(column, date?.millis ?: 0L)
        put("${column}_all_day", if (date?.allDay == true) 1 else 0)
    }

    private fun insert(path: String, values: ContentValues): Long =
        ContentUris.parseId(context.contentResolver.insert(uri(path), values) ?: throw IOException("Calendar did not answer"))

    private fun <T> query(path: String, row: Cursor.() -> T): List<T> =
        context.contentResolver.query(uri(path), null, null, null, null)?.use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.row()) } }
            ?: throw IOException("Calendar did not answer")

    private fun Cursor.long(column: String) = getLong(getColumnIndexOrThrow(column))
    private fun Cursor.string(column: String): String = getString(getColumnIndexOrThrow(column)).orEmpty()

    private companion object {
        /** Calendar reads every field, also the ones that are as usual. */
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
