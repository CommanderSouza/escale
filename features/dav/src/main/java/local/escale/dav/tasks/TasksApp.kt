package local.escale.dav.tasks

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.RemoteException
import androidx.core.content.contentValuesOf
import androidx.core.net.toUri
import java.io.IOException

/**
 * Tasks.org, through the interface it has for other apps (since 15.12):
 * https://github.com/tasks/tasks/blob/main/CONTENT_PROVIDER.md
 *
 * Tasks.org also keeps lists for sync apps in an OpenTasks store, but it shows only those of the apps it knows
 * by name. So Escale's lists are local lists of Tasks.org, and Escale remembers what it synced ([TaskStore]).
 *
 * Every call may take a while, and throws a [SecurityException] without the permission. An answer that is not
 * complete, or not as expected, is an error too: a task that is missing would count as deleted.
 */
internal open class TasksApp(private val context: Context) {
    open val isUsable get() = isInstalled(context) && isAllowed(context)

    private val resolver: ContentResolver get() = context.contentResolver

    class TaskList(val id: Long, val title: String, val color: Int, val account: Long)
    class Account(val id: Long, val type: String, val url: String)

    /** @param created tells a task from another one that got its id later */
    class Task(val id: Long, val list: Long, val created: Long, val fields: TaskFields)

    // ---- Lists ----

    fun accounts(): List<Account> = query("accounts") { Account(long("_id"), string("type"), string("url")) }

    fun lists(): List<TaskList> = query("lists") { TaskList(long("_id"), string("title"), long("color").toInt(), long("account_id")) }

    fun createList(account: Long, title: String, color: Int): Long =
        insert("lists", contentValuesOf("account_id" to account, "title" to title, "color" to color))

    fun updateList(id: Long, title: String, color: Int) {
        resolver.update(uri("lists", id), contentValuesOf("title" to title, "color" to color), null, null)
    }

    /** Also deletes the tasks in it. */
    fun deleteList(id: Long) {
        resolver.delete(uri("lists", id), null, null)
    }

    // ---- Tasks ----

    fun tasks(list: Long): List<Task> = tasks(uri("tasks").buildUpon().appendQueryParameter("list_id", list.toString()).build())

    fun task(id: Long): Task? = tasks(uri("tasks").buildUpon().appendQueryParameter("_id", id.toString()).build(), only = id).firstOrNull()

    private fun tasks(uri: Uri, only: Long? = null): List<Task> {
        class Row(val task: Task, val tags: List<Long>)

        val rows = query(uri) {
            val fields = TaskFields(
                title = string("title"),
                notes = string("notes"),
                priority = PRIORITIES[string("priority")] ?: TaskPriority.None,
                due = date("due_date", "due_all_day"),
                start = date("start_date", "start_all_day"),
                completed = long("completed_at"),
                recurrence = string("recurrence"),
                parent = long("parent_id"),
            )
            Row(Task(long("_id"), long("list_id"), long("created_at"), fields), string("tag_ids").split(",").mapNotNull { it.trim().toLongOrNull() })
        }
        if (rows.isEmpty()) return emptyList()
        val tags = if (rows.all { it.tags.isEmpty() }) emptyMap() else tags().associate { it.first to it.second }
        val ids = rows.map { it.task.id }.toSet()
        val reminders = reminders(only).filter { it.task in ids }.groupBy({ it.task }, { it.reminder })
        return rows.map { row ->
            Task(
                row.task.id, row.task.list, row.task.created,
                row.task.fields.copy(tags = row.tags.mapNotNull { tags[it] }.toSet(), reminders = reminders[row.task.id].orEmpty().toSet()),
            )
        }
    }

    private fun Cursor.date(time: String, allDay: String) = long(time).takeIf { it > 0 }?.let { TaskDate(it, long(allDay) != 0L) }

    private fun tags(): List<Pair<Long, String>> = query("tags") { long("_id") to string("name") }

    private class ReminderRow(val id: Long, val task: Long, val reminder: TaskReminder)

    /** The reminders of kinds that are synced. */
    private fun reminders(task: Long? = null): List<ReminderRow> {
        val uri = uri("reminders").buildUpon().apply {
            KINDS.keys.forEach { appendQueryParameter("type", it) }
            if (task != null) appendQueryParameter("task_id", task.toString())
        }.build()
        return query(uri) {
            val kind = KINDS.getValue(string("type"))
            ReminderRow(
                long("_id"), long("task_id"),
                if (kind == TaskReminder.Kind.At) TaskReminder(kind, long("trigger_at"))
                else TaskReminder(kind, long("offset_ms"), long("repeat_count").toInt(), long("interval_ms")),
            )
        }
    }

    /** Adds a task with its tags and reminders, all or nothing, and answers its id. */
    fun create(list: Long, fields: TaskFields): Long {
        val operations = arrayListOf<ContentProviderOperation>()
        operations += ContentProviderOperation.newInsert(uri("tasks")).withValues(values(TaskFields.Field.entries.toSet(), fields)).withValue("list_id", list).build()
        addTags(operations, fields.tags) { withValueBackReference("task_id", 0) }
        addReminders(operations, fields.reminders) { withValueBackReference("task_id", 0) }
        return ContentUris.parseId(apply(operations)[0].uri ?: throw IOException("Tasks.org did not say which task it added"))
    }

    /** Changes a task where [to] is not the same as [from], what it says now. False when it is gone. */
    fun update(id: Long, from: TaskFields, to: TaskFields): Boolean {
        val changed = from.changes(to)
        val operations = arrayListOf<ContentProviderOperation>()
        val values = values(changed, to)
        if (values.size() > 0) operations += ContentProviderOperation.newUpdate(uri("tasks", id)).withValues(values).withExpectedCount(1).build()
        if (TaskFields.Field.Tags in changed) {
            val names = to.tags.map { it.lowercase() }
            val gone = from.tags.filter { it.lowercase() !in names }
            if (gone.isNotEmpty()) tags().filter { it.second in gone }.forEach { (tag, _) ->
                operations += ContentProviderOperation.newDelete(
                    uri("task_tags").buildUpon().appendQueryParameter("task_id", id.toString()).appendQueryParameter("tag_id", tag.toString()).build()
                ).build()
            }
            addTags(operations, to.tags.filter { tag -> from.tags.none { it.equals(tag, ignoreCase = true) } }) { withValue("task_id", id) }
        }
        if (TaskFields.Field.Reminders in changed) {
            reminders(id).filter { it.reminder !in to.reminders }.forEach { operations += ContentProviderOperation.newDelete(uri("reminders", it.id)).build() }
            addReminders(operations, to.reminders - from.reminders) { withValue("task_id", id) }
        }
        if (operations.isEmpty()) return true
        return try {
            apply(operations)
            true
        } catch (e: OperationApplicationException) {
            if (task(id) != null) throw e
            false
        }
    }

    /** Deletes only this task: Tasks.org would delete its subtasks too, so they become tasks of their own first. */
    fun delete(id: Long) {
        subtasks(id).forEach { resolver.update(uri("tasks", it), contentValuesOf("parent_id" to 0L), null, null) }
        resolver.delete(uri("tasks", id), null, null)
    }

    fun subtasks(id: Long): List<Long> = query(uri("tasks").buildUpon().appendQueryParameter("parent_id", id.toString()).build()) { long("_id") }

    private fun values(changed: Set<TaskFields.Field>, to: TaskFields) = ContentValues().apply {
        for (field in changed) when (field) {
            TaskFields.Field.Title -> put("title", to.title)
            TaskFields.Field.Notes -> put("notes", to.notes)
            TaskFields.Field.Priority -> put("priority", PRIORITIES.entries.first { it.value == to.priority }.key)
            // Together, as Tasks.org moves the start date with the due date.
            TaskFields.Field.Due, TaskFields.Field.Start -> {
                put("due_date", to.due?.millis ?: 0L)
                put("due_all_day", if (to.due?.allDay == true) 1 else 0)
                put("start_date", to.start?.millis ?: 0L)
                put("start_all_day", if (to.start?.allDay == true) 1 else 0)
            }
            TaskFields.Field.Completed -> put("completed_at", to.completed)
            TaskFields.Field.Recurrence -> put("recurrence", to.recurrence)
            TaskFields.Field.Parent -> put("parent_id", to.parent)
            TaskFields.Field.Tags, TaskFields.Field.Reminders -> {}
        }
        // Tasks.org moves a repeating task to its next date instead of completing it.
        if (TaskFields.Field.Completed in changed && to.completed > 0) put("recurrence", "")
    }

    /** Adding a tag that is there already answers the one that is there. */
    private fun addTags(operations: MutableList<ContentProviderOperation>, tags: Collection<String>, task: ContentProviderOperation.Builder.() -> Unit) {
        for (tag in tags) {
            operations += ContentProviderOperation.newInsert(uri("tags")).withValue("name", tag).build()
            val added = operations.lastIndex
            operations += ContentProviderOperation.newInsert(uri("task_tags")).apply(task).withValueBackReference("tag_id", added).build()
        }
    }

    private fun addReminders(operations: MutableList<ContentProviderOperation>, reminders: Collection<TaskReminder>, task: ContentProviderOperation.Builder.() -> Unit) {
        for (reminder in reminders) operations += ContentProviderOperation.newInsert(uri("reminders")).apply(task).apply {
            withValue("type", KINDS.entries.first { it.value == reminder.kind }.key)
            if (reminder.kind == TaskReminder.Kind.At) withValue("trigger_at", reminder.value)
            else {
                withValue("offset_ms", reminder.value)
                withValue("repeat_count", reminder.repeat)
                withValue("interval_ms", reminder.interval)
            }
        }.build()
    }

    private fun apply(operations: ArrayList<ContentProviderOperation>) = try {
        resolver.applyBatch(AUTHORITY, operations)
    } catch (e: RemoteException) {
        throw IOException("Tasks.org did not answer", e)
    }

    private fun insert(path: String, values: ContentValues): Long =
        ContentUris.parseId(resolver.insert(uri(path), values) ?: throw IOException("Tasks.org did not answer"))

    private fun <T> query(path: String, row: Cursor.() -> T): List<T> = query(uri(path), row)

    /** Every row, in pages: Tasks.org gives no more than 1000 at once. */
    private fun <T> query(uri: Uri, row: Cursor.() -> T): List<T> {
        val rows = mutableListOf<T>()
        while (true) {
            val page = uri.buildUpon().appendQueryParameter("limit", PAGE.toString()).appendQueryParameter("offset", rows.size.toString()).build()
            val total = resolver.query(page, null, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) rows += cursor.row()
                if (cursor.count == 0 && rows.size < cursor.extras.getInt(ContentResolver.EXTRA_TOTAL_COUNT)) throw IOException("Tasks.org did not tell every row")
                cursor.extras.getInt(ContentResolver.EXTRA_TOTAL_COUNT, -1)
            } ?: throw IOException("Tasks.org did not answer")
            if (rows.size == total) return rows
            // Rows came or went between two pages.
            if (rows.size > total) throw IOException("Tasks.org told ${rows.size} rows of $total")
        }
    }

    private fun Cursor.long(column: String) = getLong(getColumnIndexOrThrow(column))
    private fun Cursor.string(column: String): String = getString(getColumnIndexOrThrow(column)).orEmpty()

    companion object {
        const val AUTHORITY = "org.tasks.api"
        val CONTENT: Uri = "content://$AUTHORITY/v0".toUri()
        private const val PACKAGE = "org.tasks"
        const val LOCAL = "local"
        private const val PAGE = 1000

        /** These two are Tasks.org's own, so they are only there when it is installed. */
        val PERMISSIONS = listOf("org.tasks.permission.READ_TASKS", "org.tasks.permission.WRITE_TASKS")

        /** Whether there is a Tasks.org new enough to sync with. */
        fun isInstalled(context: Context) = context.packageManager.resolveContentProvider(AUTHORITY, 0)?.packageName == PACKAGE

        fun isAllowed(context: Context) = PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        private fun uri(path: String, id: Long? = null): Uri = CONTENT.buildUpon().appendPath(path).apply { if (id != null) appendPath(id.toString()) }.build()

        private val PRIORITIES = mapOf("high" to TaskPriority.High, "medium" to TaskPriority.Medium, "low" to TaskPriority.Low, "none" to TaskPriority.None)
        private val KINDS = mapOf("date_time" to TaskReminder.Kind.At, "relative_start" to TaskReminder.Kind.FromStart, "relative_due" to TaskReminder.Kind.FromDue)
    }
}
