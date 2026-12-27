package local.escale.dav.tasks

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.content.contentValuesOf
import kotlinx.serialization.json.Json

/**
 * What Android's calendar storage does for events, for tasks: which file on the server each task is, and what it
 * said when it was last synced. A task that says something else now was changed here.
 */
internal class TaskStore(context: Context, name: String? = "tasks.db") : SQLiteOpenHelper(context, name, null, 2), AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true }

    /** A list that is synced. [id] is Calendar's. */
    class ListRow(val account: String, val url: String, val id: Long, val state: String?)

    /**
     * @param task the id in Calendar; null while it is being added
     * @param created when Calendar says that it was created, as an id can be given again after Calendar lost its data
     * @param file its name on the server; null until it is there
     * @param text the server's file
     * @param synced what Calendar said after the last sync
     */
    data class TaskRow(
        val id: Long,
        val task: Long?,
        val created: Long,
        val uid: String,
        val file: String?,
        val etag: String?,
        val flags: Int,
        val text: String?,
        val parentUid: String?,
        val synced: TaskFields,
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE lists (account TEXT NOT NULL, url TEXT NOT NULL, list INTEGER NOT NULL, state TEXT, PRIMARY KEY (account, url))")
        db.execSQL(
            "CREATE TABLE tasks (id INTEGER PRIMARY KEY AUTOINCREMENT, account TEXT NOT NULL, url TEXT NOT NULL, task INTEGER, created INTEGER NOT NULL, " +
                "uid TEXT NOT NULL, file TEXT, etag TEXT, flags INTEGER NOT NULL, text TEXT, parent TEXT, synced TEXT NOT NULL)"
        )
        db.execSQL("CREATE INDEX tasks_list ON tasks (account, url)")
        db.execSQL("CREATE INDEX tasks_task ON tasks (task)")
    }

    /** The first version was about lists in Tasks.org. */
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        db.execSQL("DROP TABLE lists")
        db.execSQL("DROP TABLE tasks")
        onCreate(db)
    }

    // ---- Lists ----

    fun lists(account: String): List<ListRow> = readableDatabase.query("lists", null, "account=?", arrayOf(account), null, null, null).use { it.all { listRow() } }

    fun allLists(): List<ListRow> = readableDatabase.query("lists", null, null, null, null, null, null).use { it.all { listRow() } }

    private fun Cursor.listRow() = ListRow(text("account")!!, text("url")!!, long("list")!!, text("state"))

    fun put(list: ListRow) {
        writableDatabase.insertWithOnConflict(
            "lists", null,
            contentValuesOf("account" to list.account, "url" to list.url, "list" to list.id, "state" to list.state),
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun setState(account: String, url: String, state: String?) {
        writableDatabase.update("lists", contentValuesOf("state" to state), "account=? AND url=?", arrayOf(account, url))
    }

    /** Forgets what was synced in a list, so that everything is compared again. Nothing is deleted anywhere else. */
    fun forgetTasks(account: String, url: String) {
        writableDatabase.delete("tasks", "account=? AND url=?", arrayOf(account, url))
        setState(account, url, null)
    }

    fun remove(account: String, url: String) {
        forgetTasks(account, url)
        writableDatabase.delete("lists", "account=? AND url=?", arrayOf(account, url))
    }

    // ---- Tasks ----

    fun tasks(account: String, url: String): List<TaskRow> =
        readableDatabase.query("tasks", null, "account=? AND url=?", arrayOf(account, url), null, null, "id").use { it.all { taskRow() } }

    /** The task in another list, which it was moved out of. */
    fun elsewhere(account: String, url: String, task: Long, created: Long): TaskRow? =
        readableDatabase.query("tasks", null, "task=? AND created=? AND NOT (account=? AND url=?)", arrayOf(task.toString(), created.toString(), account, url), null, null, null)
            .use { it.all { taskRow() } }.firstOrNull()

    private fun Cursor.taskRow() = TaskRow(
        id = long("id")!!, task = long("task"), created = long("created")!!, uid = text("uid")!!, file = text("file"), etag = text("etag"),
        flags = long("flags")!!.toInt(), text = text("text"), parentUid = text("parent"), synced = json.decodeFromString(text("synced")!!),
    )

    /** Adds [row], whose id does not count, and answers it with its own. */
    fun add(account: String, url: String, row: TaskRow): TaskRow =
        row.copy(id = writableDatabase.insertOrThrow("tasks", null, row.values().apply { put("account", account); put("url", url) }))

    fun update(row: TaskRow) {
        writableDatabase.update("tasks", row.values(), "id=?", arrayOf(row.id.toString()))
    }

    fun delete(row: TaskRow) {
        writableDatabase.delete("tasks", "id=?", arrayOf(row.id.toString()))
    }

    private fun TaskRow.values(): ContentValues = contentValuesOf(
        "task" to task, "created" to created, "uid" to uid, "file" to file, "etag" to etag, "flags" to flags, "text" to text, "parent" to parentUid,
        "synced" to json.encodeToString(synced),
    )

    private fun <T> Cursor.all(row: Cursor.() -> T): List<T> = buildList { while (moveToNext()) add(row()) }
    private fun Cursor.text(column: String): String? = getString(getColumnIndexOrThrow(column))
    private fun Cursor.long(column: String): Long? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getLong(it) }
}
