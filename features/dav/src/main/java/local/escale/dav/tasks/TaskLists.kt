package local.escale.dav.tasks

import android.content.Context
import local.escale.dav.DEFAULT_COLOR
import local.escale.dav.DavAccount
import local.escale.dav.DavCollection
import local.escale.dav.R

/** The lists in Calendar that belong to our accounts. */
internal class TaskLists(private val context: Context, private val app: TasksApp = TasksApp(context), private val store: TaskStore = TaskStore(context)) {
    /** The accounts with lists here, also those that are gone. */
    val owners: Set<String> get() = store.allLists().map { it.account }.toSet()

    fun has(account: String) = store.lists(account).isNotEmpty()

    /** Takes away the lists of [account] that are not [wanted] any more. */
    fun release(account: String, wanted: List<DavCollection> = emptyList()) {
        for (list in store.lists(account)) if (wanted.none { it.url == list.url }) release(list)
    }

    private fun release(list: TaskStore.ListRow) {
        val present = if (app.isUsable) find(list) else null
        if (present != null) {
            val local = open(list, readOnly = false).also { it.scan() }
            // A change that the server does not have is only here. Then the list stays, as one of Calendar's own.
            if (local.hasUnsent) {
                local.keepChanged()
                giveAway(present)
            } else app.deleteList(list.id)
        }
        store.remove(list.account, list.url)
    }

    /** Makes a list one that is only in Calendar. */
    private fun giveAway(list: TasksApp.TaskList) = app.updateList(list.copy(account = "", key = "", readOnly = false))

    /** The list for [collection], scanned. It is made when it is not there. */
    fun list(account: DavAccount, collection: DavCollection): LocalTaskList {
        val key = key(account.id, collection.url)
        val known = store.lists(account.id).find { it.url == collection.url }
        val present = app.lists().find { it.key == key }
        fun wanted(id: Long) = TasksApp.TaskList(id, collection.name, collection.color ?: present?.color ?: DEFAULT_COLOR, account.name, key, collection.readOnly)
        val row = if (known != null && present?.id == known.id) {
            if (present != wanted(known.id)) app.updateList(wanted(known.id))
            known
        } else {
            // New, or one of the two apps lost its data: that must not count as deleted tasks.
            store.forgetTasks(account.id, collection.url)
            // An empty one is from a sync that was cut off. Others are kept, as nobody knows what the server has of them.
            val empty = present?.takeIf { app.tasks(it.id).isEmpty() }
            if (present != null && empty == null) giveAway(present)
            val id = empty?.id?.also { app.updateList(wanted(it)) } ?: app.createList(wanted(0))
            TaskStore.ListRow(account.id, collection.url, id, state = null).also { store.put(it) }
        }
        return open(row, collection.readOnly).also { it.scan() }
    }

    private fun find(list: TaskStore.ListRow) = app.lists().find { it.id == list.id && it.key == key(list.account, list.url) }

    private fun key(account: String, url: String) = "$account|$url"

    /** Whether something was changed in Calendar that a sync would send. */
    fun hasChanges(account: DavAccount, wanted: List<DavCollection>): Boolean = store.lists(account.id).any { list ->
        wanted.any { it.url == list.url && !it.readOnly } && find(list) != null && open(list, readOnly = false).also { it.scan() }.hasChanges
    }

    private fun open(list: TaskStore.ListRow, readOnly: Boolean) = LocalTaskList(app, store, list, readOnly, context.getString(R.string.dav_untitled))
}
