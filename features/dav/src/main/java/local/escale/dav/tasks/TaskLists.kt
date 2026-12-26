package local.escale.dav.tasks

import android.content.Context
import local.escale.dav.DEFAULT_COLOR
import local.escale.dav.DavAccount
import local.escale.dav.DavCollection
import local.escale.dav.Problem
import local.escale.dav.R

/** The lists in Tasks.org that belong to our accounts. */
internal class TaskLists(private val context: Context, private val app: TasksApp = TasksApp(context), private val store: TaskStore = TaskStore(context)) {

    /** Something that someone has to do in Tasks.org first. */
    class Refused(val kind: Problem.Kind) : Exception()

    /** The accounts with lists here, also those that are gone. */
    val owners: Set<String> get() = store.allLists().map { it.account }.toSet()

    fun has(account: String) = store.lists(account).isNotEmpty()

    /** Takes away the lists of [account] that are not [wanted] any more. */
    fun release(account: String, wanted: List<DavCollection> = emptyList()) {
        for (list in store.lists(account)) if (wanted.none { it.url == list.url }) release(list)
    }

    private fun release(list: TaskStore.ListRow) {
        if (app.isUsable && isOurs(list, app.lists().find { it.id == list.id })) {
            val local = open(list, readOnly = false).also { it.scan() }
            // A change that the server does not have is only here. Then the list stays, as one of Tasks.org's own.
            if (local.hasUnsent) local.keepChanged() else app.deleteList(list.id)
        }
        store.remove(list.account, list.url)
    }

    /** The list for [collection], scanned. It is made when it is not there. */
    fun list(account: DavAccount, collection: DavCollection): LocalTaskList {
        val lists = app.lists()
        val known = store.lists(account.id).find { it.url == collection.url }
        val present = known?.let { row -> lists.find { it.id == row.id } }
        val row = if (known != null && isOurs(known, present)) {
            // A new name on the server. One given in Tasks.org stays.
            if (known.title != collection.name) app.updateList(known.id, collection.name, collection.color ?: present!!.color)
            TaskStore.ListRow(account.id, collection.url, known.id, collection.name, known.state).also { if (known.title != collection.name) store.put(it) }
        } else {
            // New, or Tasks.org lost its data: that must not count as deleted tasks.
            store.forgetTasks(account.id, collection.url)
            TaskStore.ListRow(account.id, collection.url, present?.takeIf { it.title == collection.name }?.id ?: create(collection, lists), collection.name, null).also { store.put(it) }
        }
        return open(row, collection.readOnly).also { it.scan() }
    }

    private fun create(collection: DavCollection, lists: List<TasksApp.TaskList>): Long {
        val accounts = app.accounts()
        val local = accounts.filter { it.type == TasksApp.LOCAL }.map { it.id }
        val same = lists.filter { it.title.equals(collection.name, ignoreCase = true) }
        // The same list twice in Tasks.org would show every task twice.
        if (same.any { it.account !in local }) throw Refused(Problem.Kind.TasksTwice)
        val taken = store.allLists().map { it.id }
        // One without tasks may be from a sync that was cut off.
        return same.find { it.id !in taken && app.tasks(it.id).isEmpty() }?.id
            ?: app.createList(local.firstOrNull() ?: throw Refused(Problem.Kind.TasksLocal), collection.name, collection.color ?: DEFAULT_COLOR)
    }

    /**
     * Whether [present] is still the list that was synced. After Tasks.org was installed again or its data was deleted,
     * its ids start over. What was synced is then not there, though nobody deleted it.
     */
    private fun isOurs(list: TaskStore.ListRow, present: TasksApp.TaskList?): Boolean {
        if (present == null) return false
        val rows = store.tasks(list.account, list.url).filter { it.task != null }
        val there = app.tasks(list.id).associateBy { it.id }
        if (rows.any { there[it.task]?.created == it.created }) return true
        return present.title == list.title && rows.size < MANY &&
            // Tasks.org never gives an id again, unless it starts over.
            rows.maxOfOrNull { it.task!! }.let { last -> last == null || there.keys.none { it <= last } }
    }

    /** Whether something was changed in Tasks.org that a sync would send. */
    fun hasChanges(account: DavAccount, wanted: List<DavCollection>): Boolean = store.lists(account.id).any { list ->
        wanted.any { it.url == list.url && !it.readOnly } &&
            isOurs(list, app.lists().find { it.id == list.id }) && open(list, readOnly = false).also { it.scan() }.hasChanges
    }

    private fun open(list: TaskStore.ListRow, readOnly: Boolean) = LocalTaskList(app, store, list, readOnly, context.getString(R.string.dav_untitled))

    private companion object {
        /** So many tasks are not all deleted by hand between two syncs. */
        const val MANY = 5
    }
}
