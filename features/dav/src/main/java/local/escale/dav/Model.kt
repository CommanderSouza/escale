package local.escale.dav

import kotlinx.serialization.Serializable

/** Everything the module remembers. Passwords are not here: Android's account manager keeps them. */
@Serializable
data class DavState(
    val accounts: List<DavAccount> = emptyList(),
    val subscriptions: List<Subscription> = emptyList(),
    /** Hours between two syncs. */
    val every: Int = 4,
    val unmeteredOnly: Boolean = false,
)

/** A CalDAV and CardDAV account. A calendar that can hold tasks too is there twice, as a calendar and as a task list. */
@Serializable
data class DavAccount(
    val id: String,
    /** The name of the Android account, unique among ours. An e-mail address when the server told one. */
    val name: String,
    val user: String,
    /** The address that was typed in, for showing and for searching again. */
    val url: String,
    /** Folders that hold calendars or address books. */
    val homes: List<String> = emptyList(),
    val collections: List<DavCollection> = emptyList(),
    val groups: ContactGroups = ContactGroups.Categories,
    /** Only events that ended up to this many days ago; null for all. */
    val pastDays: Int? = 90,
    /** When the list of collections was last read from the server. */
    val listed: Long = 0,
    val synced: Long = 0,
    /** A problem with the account as a whole. */
    val problem: Problem? = null,
) {
    val calendars get() = collections.filter { it.kind == CollectionKind.Calendar }
    val addressBooks get() = collections.filter { it.kind == CollectionKind.AddressBook }
    val taskLists get() = collections.filter { it.kind == CollectionKind.TaskList }

    /** The account's own problem, or the first one among its collections. */
    val anyProblem get() = problem ?: collections.firstNotNullOfOrNull { collection -> collection.problem.takeIf { collection.sync } }
}

enum class CollectionKind { Calendar, AddressBook, TaskList }

/** How a server stores contact groups. */
enum class ContactGroups {
    /** As categories of each contact, as Nextcloud does. */
    Categories,

    /** As vCards of their own, as iCloud does. */
    Cards,
}

@Serializable
data class DavCollection(
    val url: String,
    val kind: CollectionKind,
    val name: String,
    val color: Int? = null,
    val timeZone: String? = null,
    /** The server allows no changes. */
    val readOnly: Boolean = false,
    val sync: Boolean = false,
    val problem: Problem? = null,
) {
    /** Tells it from the others of the account. */
    val key get() = "$kind $url"
}

/** A calendar file on the web, shown read-only. */
@Serializable
data class Subscription(
    val id: String,
    val url: String,
    val name: String,
    val color: Int,
    /** Keep the reminders that come with the events. */
    val reminders: Boolean = true,
    val etag: String? = null,
    val modified: String? = null,
    val synced: Long = 0,
    val problem: Problem? = null,
)

/** Why a sync failed. */
@Serializable
data class Problem(val kind: Kind, val detail: String? = null) {
    enum class Kind {
        Network, Login, Server, Permission, NotFound, NotACalendar, Storage,

        /** Tasks.org is not there, or it is too old. */
        TasksMissing,

        /** Tasks.org has no local lists yet, where ours would go. */
        TasksLocal,

        /** Tasks.org has the same list from somewhere else. */
        TasksTwice,
    }

    /** Whether trying again later can help without anyone doing something. */
    val passing get() = kind == Kind.Network || kind == Kind.Server
}

/** For calendars whose server gives them none. */
const val DEFAULT_COLOR = 0xFF4C6FBF.toInt()
