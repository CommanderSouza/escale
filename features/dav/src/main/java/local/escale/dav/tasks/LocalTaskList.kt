package local.escale.dav.tasks

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import local.escale.dav.local.LocalCollection
import local.escale.dav.local.LocalResource
import local.escale.dav.local.SyncState
import java.util.Optional
import java.util.UUID

/**
 * One of our lists in Calendar. Calendar does not tell what was changed in it, so [scan] compares it with what
 * [TaskStore] remembers.
 *
 * What was changed here is never overwritten or deleted by a sync, only merged: a task has no other copy.
 */
internal class LocalTaskList(
    private val app: TasksApp,
    private val store: TaskStore,
    private val list: TaskStore.ListRow,
    override val readOnly: Boolean,
    private val untitled: String,
) : LocalCollection<LocalTask> {
    private val tasks = linkedMapOf<Long, LocalTask>()

    override var lastSyncState: SyncState? = SyncState.fromString(list.state)
        set(state) {
            field = state
            store.setState(list.account, list.url, state?.toString())
        }

    /** Whether something was changed here that the server does not have yet. */
    val hasChanges get() = tasks.values.any { it.dirty || it.deleted }

    /** Whether there are tasks here, or changes of them, that would be lost with the list. */
    val hasUnsent get() = tasks.values.any { it.dirty }

    /** Deletes the tasks that the server has too, and leaves the others. */
    fun keepChanged() = tasks.values.filter { !it.dirty && !it.deleted }.forEach { app.delete(it.row.task!!) }

    /** Finds what was added, changed and deleted in Calendar. */
    fun scan() {
        val live = app.tasks(list.id).associateBy { it.id }.toMutableMap()
        tasks.clear()
        val rows = store.tasks(list.account, list.url)
        for (row in rows.filter { it.task != null }) {
            val now = live.remove(row.task)?.takeIf { it.created == row.created }
                // Before it counts as deleted, ask for the task itself: it may have come or gone while the list was read.
                ?: app.task(row.task!!)?.takeIf { it.created == row.created && it.list == list.id }
            add(LocalTask(row, now?.fields, deleted = now == null))
        }
        for (row in rows.filter { it.task == null }) {
            // The app stopped while this one was being added. It is there already, or the server's file is read again.
            val added = live.values.find { it.fields.title == row.synced.title && it.fields.due == row.synced.due && it.fields.notes == row.synced.notes }
            lastSyncState = null
            if (added == null) store.delete(row)
            else {
                live.remove(added.id)
                add(LocalTask(row.copy(task = added.id, created = added.created, etag = null, synced = added.fields).also { store.update(it) }, added.fields))
            }
        }
        for (task in live.values) add(LocalTask(newRow(task), task.fields))
        // The server's file has to be read first.
        if (tasks.values.any { it.row.file != null && it.row.etag == null }) lastSyncState = null
    }

    /** A task that was made here. One moved here from another list takes along what only the server's file says. */
    private fun newRow(task: TasksApp.Task): TaskStore.TaskRow {
        val moved = store.elsewhere(list.account, list.url, task.id, task.created)
        return store.add(
            list.account, list.url,
            TaskStore.TaskRow(0, task.id, task.created, UUID.randomUUID().toString(), file = null, etag = null, flags = 0, text = moved?.text, parentUid = null, synced = TaskFields()),
        )
    }

    private fun add(task: LocalTask) {
        tasks[task.row.id] = task
    }

    private fun byUid(uid: String?) = uid?.let { tasks.values.find { task -> task.row.uid == it && !task.deleted } }
    private fun byTask(id: Long) = id.takeIf { it != 0L }?.let { tasks.values.find { task -> task.row.task == it } }

    override fun findDeleted(): Flow<LocalTask> = flow { tasks.values.filter { it.deleted }.forEach { emit(it) } }

    /** Parents before their subtasks. Without one whose file on the server is not known: it is read and merged first. */
    override fun findDirty(): Flow<LocalTask> = flow {
        fun depth(task: LocalTask, seen: Int = 0): Int = if (seen > 50) seen else byTask(task.now?.parent ?: 0)?.let { depth(it, seen + 1) } ?: seen
        tasks.values.filter { it.dirty && (it.row.file == null || it.row.etag != null) }.sortedBy { depth(it) }.forEach { emit(it) }
    }

    override suspend fun findByName(name: String): LocalTask? = tasks.values.find { it.row.file == name && !it.deleted }

    /** Marks all of them, to find out which ones the server still has. */
    override suspend fun markNotDirty(flags: Int): Int = tasks.values.onEach { it.updateFlags(flags) }.size

    override suspend fun removeNotDirtyMarked(flags: Int): Int = withContext(Dispatchers.IO) {
        val gone = tasks.values.filter { it.row.file != null && it.row.flags == flags && !it.deleted }
        for (task in gone) {
            task.refresh()
            // Changed here and deleted on the server: the change wins, and the task goes up again.
            if (task.dirty) task.put(task.row.copy(file = null, etag = null)) else task.deleteLocal()
        }
        gone.size
    }

    /**
     * Stores a file of the server. Where the task was changed here too, each side's changes are kept; where both changed
     * the same, this side's.
     */
    suspend fun store(fileName: String, eTag: String, remote: RemoteTask) = withContext(Dispatchers.IO) {
        val known = findByName(fileName)?.also { it.refresh() }
        // Deleted here a moment ago: the next sync tells the server.
        if (known?.deleted == true) return@withContext
        val fields = remote.fields(parent = byUid(remote.parentUid)?.row?.task ?: 0).let { if (it.title.isEmpty()) it.copy(title = untitled) else it }
        val row = (known?.row ?: TaskStore.TaskRow(0, null, 0, "", fileName, null, 0, null, null, fields)).copy(
            uid = remote.uid ?: fileName, etag = eTag, flags = LocalResource.FLAG_REMOTELY_PRESENT, text = remote.text, parentUid = remote.parentUid,
        )
        if (known == null) {
            // Remembered first: if this is cut off, the task must not count as one that was made here.
            val pending = store.add(list.account, list.url, row)
            val id = app.create(list.id, fields)
            val added = app.task(id) ?: throw IllegalStateException("The task is gone")
            add(LocalTask(pending, added.fields).also { it.put(pending.copy(task = id, created = added.created, synced = added.fields)) })
        } else {
            val now = known.now!!
            val changedHere = now.changes(row.synced)
            app.update(row.task!!, now, fields.with(changedHere, now))
            known.refresh()
            val after = known.now ?: return@withContext
            // Except for what was changed here: that still has to go up.
            known.put(row.copy(synced = after.with(changedHere, fields)))
        }
    }

    /** After the server's tasks are here: puts subtasks under tasks that came later. */
    fun settle() {
        val live = app.tasks(list.id).associateBy { it.id }
        for (task in tasks.values.filter { !it.deleted }) {
            val now = live[task.row.task]?.fields ?: continue
            task.now = now
            if (task.row.file == null) continue
            val parent = byUid(task.row.parentUid)?.row?.task ?: 0
            if (parent == 0L || parent == now.parent || now.parent != task.row.synced.parent || parent == task.row.task) continue
            app.update(task.row.task!!, now, now.copy(parent = parent))
            task.now = now.copy(parent = parent)
            task.put(task.row.copy(synced = task.row.synced.copy(parent = parent)))
        }
    }

    /** @param now what Calendar says; null when it was deleted there */
    inner class LocalTask(row: TaskStore.TaskRow, var now: TaskFields?, var deleted: Boolean = false) : LocalResource {
        var row = row
            private set

        val dirty get() = !deleted && (row.file == null || now?.changes(row.synced)?.isNotEmpty() == true)

        fun put(row: TaskStore.TaskRow) {
            this.row = row
            store.update(row)
        }

        /** Reads it again: someone may be editing it while it is synced. */
        fun refresh() {
            val task = app.task(row.task ?: return)?.takeIf { it.created == row.created && it.list == list.id }
            now = task?.fields
            deleted = task == null
        }

        override val id get() = row.id
        override val fileName get() = row.file
        override val eTag get() = row.etag
        override val scheduleTag: String? get() = null
        override val flags get() = row.flags

        private var sent: Pair<TaskFields, RemoteTask>? = null

        /** The server's file with what was changed here, or a new one. */
        fun toUpload(): RemoteTask {
            refresh()
            val now = this.now ?: throw IllegalStateException("The task is gone")
            val old = row.text?.let { RemoteTask.parse(it) }
            val changed = if (row.file == null) TaskFields.Field.entries.toSet() else now.changes(row.synced)
            val file = (old ?: RemoteTask.create(row.uid, row.created))
                .changed(changed, now, byTask(now.parent)?.row?.uid, uid = row.uid.takeIf { row.file == null })
            sent = now to file
            return file
        }

        override suspend fun clearDirty(fileName: Optional<String>, eTag: String?, scheduleTag: String?) = withContext(Dispatchers.IO) {
            val (fields, file) = sent ?: (row.synced to null)
            when {
                fileName.isPresent && file != null ->
                    put(row.copy(file = fileName.get(), etag = eTag, flags = LocalResource.FLAG_REMOTELY_PRESENT, text = file.text, parentUid = file.parentUid, synced = fields))
                // The server does not take the change: its version replaces this one. One that it never had stays.
                row.file != null -> put(row.copy(etag = null, synced = now ?: row.synced))
                else -> {}
            }
        }

        /** The server has this new task already, from a sync that was cut off. Its file is merged with what is here. */
        fun adopt(fileName: String) = put(row.copy(file = fileName, etag = null, synced = TaskFields()))

        override suspend fun updateFlags(flags: Int) {
            if (flags != row.flags) put(row.copy(flags = flags))
        }

        /** The UID is given when the task is found, and SEQUENCE is in the file. */
        override suspend fun updateUid(uid: String) {}
        override suspend fun updateSequence(sequence: Int) {}

        override suspend fun deleteLocal() = withContext(Dispatchers.IO) {
            if (!deleted) {
                val id = row.task!!
                val children = tasks.values.filter { it.now?.parent == id && !it.deleted }
                app.delete(id)
                for (child in children) {
                    child.now = child.now!!.copy(parent = 0)
                    if (child.row.synced.parent == id) child.put(child.row.copy(synced = child.row.synced.copy(parent = 0)))
                }
            }
            store.delete(row)
            tasks.remove(row.id)
            Unit
        }

        /** Comes back with the server's version, as a new task. */
        override suspend fun resetDeleted() {
            store.delete(row)
            tasks.remove(row.id)
        }
    }
}

internal typealias LocalTask = LocalTaskList.LocalTask
