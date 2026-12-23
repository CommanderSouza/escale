package local.escale.integrations

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.os.Bundle
import android.provider.CallLog
import android.util.LruCache
import androidx.core.os.BundleCompat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/** What a companion app answered. */
sealed interface Answer<out T> {
    /** The app is not installed, or is not the real one. */
    data object Missing : Answer<Nothing>

    /** The app did not answer: too old, or it failed. */
    data object Silent : Answer<Nothing>

    /** The app has to be opened first, to give it access or choose its folder. */
    data object SetUp : Answer<Nothing>

    data class Ready<T>(val value: T) : Answer<T>
}

/** A note in Carnet; [path] is relative to its vault. */
data class Note(val path: String, val title: String, val excerpt: String, val modified: Long) {
    /** The folder it is in, or empty at the top of the vault. */
    val folder: String get() = path.substringBeforeLast('/', "")
}

/** A month's budget in Tirelire, `YYYY-MM`; [amounts] are ready to show, and null without a budget. */
data class Month(val month: String, val previous: String, val next: String, val current: Boolean, val amounts: Map<String, String>?)

/** One of Navette's folders. */
data class SyncFolder(
    val name: String,
    val state: State,
    val error: String,
    /** When it last finished, in ms; 0 when not since Navette started. */
    val lastSync: Long,
    val done: Int,
    val total: Int,
    val conflicts: Int,
) {
    enum class State { Idle, Listing, Syncing, Error, Stopped, Paused, Offline }

    val busy get() = state == State.Listing || state == State.Syncing
    val failed get() = state == State.Error || state == State.Stopped
}

/** Syncthing in Relais: whether it [running] or was [paused] there, with its folders and devices. */
data class RelaisStatus(val running: Boolean, val paused: Boolean, val folders: List<RelaisFolder>, val devices: List<RelaisDevice>) {
    val busy get() = folders.any { it.busy }
    val failed get() = folders.filter { it.state == RelaisFolder.State.Error }
}

/** One of Relais's folders: [completion] in percent, [lastSync] in ms (0 when not known). */
data class RelaisFolder(
    val name: String, val state: State, val error: String, val lastSync: Long, val completion: Int, val needBytes: Long,
) {
    /** Syncthing's folder states, grouped: scanning and every kind of waiting are [Checking]. */
    enum class State { Idle, Checking, Syncing, Paused, Error }

    val busy get() = state == State.Checking || state == State.Syncing
}

/** A device Relais syncs with; [completion] is how far it has what this phone shares, in percent. */
data class RelaisDevice(val name: String, val connected: Boolean, val completion: Int)

/** An item of the vault in Coffret: its name and what can be copied of it, never a secret. */
data class VaultEntry(val id: String, val name: String, val detail: String, val kind: Kind, val offers: Set<Part>) {
    /** In the order of Bitwarden's numbers for them. */
    enum class Kind { Other, Login, Note, Card, Identity, SshKey }

    enum class Part(internal val number: Int) { Password(1), User(2), Code(4) }
}

/** A photo or video in Gallery; [added] is in ms. */
data class Photo(val id: String, val path: String, val name: String, val video: Boolean, val added: Long)

/** A folder in Gallery; [cover] is the id of its newest photo. */
data class Album(val path: String, val name: String, val cover: String, val count: Int)

/** Photos and folders; nothing while Gallery is [locked] as a whole. */
data class Photos(val photos: List<Photo>, val albums: List<Album>, val locked: Boolean = false)

/** A private contact, which only Contacts has; [number] is empty without one. */
data class PrivateContact(val id: Int, val name: String, val number: String)

/** The latest of [count] calls in a row with the same [number], which is empty when it was hidden. */
data class RecentCall(val number: String, val name: String, val time: Long, val kind: Kind, val count: Int) {
    enum class Kind { Incoming, Outgoing, Missed }
}

/** A favorite in Phone; [photo] is one of Android's contact pictures, or null. */
data class Favorite(val name: String, val number: String, val photo: Uri?)

data class Calls(val recent: List<RecentCall>, val favorites: List<Favorite>)

/**
 * A conversation in Messages with its latest text, or one [message] of it that was searched for (else -1). [photo] is one
 * of Android's contact pictures, or null.
 */
data class Conversation(
    val id: Long, val message: Long, val title: String, val text: String, val time: Long,
    val unread: Int, val group: Boolean, val photo: Uri?,
)

/** The newest conversations, and how many there are with something [unread]. */
data class Conversations(val recent: List<Conversation>, val unread: Int)

/** A mail in Courrier; [id] opens it there, [color] is its account's. */
data class Mail(
    val id: String, val account: String, val color: Int, val sender: String, val subject: String, val preview: String,
    val time: Long, val unread: Boolean,
)

/** Mail of the unified inbox, unread first, and how many in it are [unread]. */
data class Mails(val recent: List<Mail>, val unread: Int)

sealed interface CopyResult {
    data object Copied : CopyResult

    /** The vault has to be unlocked or the item confirmed first, on Coffret's [page], which then copies. */
    data class Ask(val page: PendingIntent) : CopyResult
    data object Failed : CopyResult
}

data class SyncStatus(val online: Boolean, val folders: List<SyncFolder>) {
    val busy get() = folders.any { it.busy }
    val conflicts get() = folders.sumOf { it.conflicts }
    val failed get() = folders.filter { it.failed }
    val lastSync get() = folders.maxOfOrNull { it.lastSync } ?: 0L

    /** The folder to look at first: a failed one, then one with conflicts. */
    val troubled get() = failed.firstOrNull() ?: folders.firstOrNull { it.conflicts > 0 }
}

/** Notes, the month, sync, the vault, photos, private contacts, calls, messages and mail, from the apps in [CompanionApp]. */
class Integrations(val companions: Companions) {
    /**
     * Follows [app]: asks again when it says something changed, when it is installed or removed, and
     * whenever [also] emits.
     */
    private fun <T> follow(
        app: CompanionApp, method: String, arg: String? = null, extras: Bundle? = null, also: Flow<*> = emptyFlow<Unit>(),
        read: (Bundle) -> T,
    ): Flow<Answer<T>> =
        companions.installed.map { app in it }.distinctUntilChanged().flatMapLatest { here ->
            if (!here) flowOf(Answer.Missing)
            else merge(companions.changes(app), also).conflate().map { answer(companions.ask(app, method, arg, extras), read) }.conflate()
        }.distinctUntilChanged()

    /** Carnet only hears of its own edits, so this also looks after each of Navette's syncs. */
    fun recentNotes(limit: Int): Flow<Answer<List<Note>>> = follow(
        CompanionApp.Carnet, "recent", extras = Bundle().apply { putInt("limit", limit) },
        also = syncStatus().map { (it as? Answer.Ready)?.value?.lastSync }.distinctUntilChanged().drop(1),
        read = ::readNotes,
    )

    suspend fun searchNotes(query: String, limit: Int = 5): List<Note> {
        val found = companions.ask(CompanionApp.Carnet, "search", query, Bundle().apply { putInt("limit", limit) })
        return (answer(found, ::readNotes) as? Answer.Ready)?.value.orEmpty()
    }

    /** Items of the vault; none while it is locked, unless Coffret may share the names then. */
    suspend fun searchVault(query: String, limit: Int = 5): List<VaultEntry> {
        val found = companions.ask(CompanionApp.Coffret, "search", query, Bundle().apply { putInt("limit", limit) })
        return (answer(found, ::readVault) as? Answer.Ready)?.value.orEmpty()
    }

    /** Has Coffret put a part of [entry] on the clipboard, which it clears again after a while. */
    suspend fun copyFromVault(entry: VaultEntry, part: VaultEntry.Part): CopyResult {
        val answer = companions.ask(CompanionApp.Coffret, "copy", entry.id, Bundle().apply { putInt("what", part.number) }) ?: return CopyResult.Failed
        if (answer.getBoolean("done")) return CopyResult.Copied
        return BundleCompat.getParcelable(answer, "ask", PendingIntent::class.java)?.let { CopyResult.Ask(it) } ?: CopyResult.Failed
    }

    fun recentPhotos(limit: Int): Flow<Answer<Photos>> = follow(
        CompanionApp.Gallery, "recent", extras = Bundle().apply { putInt("limit", limit) },
        // Android says several things about each new photo
        also = companions.mediaChanges().drop(1).debounce(500),
        read = ::readPhotos,
    )

    suspend fun searchPhotos(query: String, limit: Int = 20): Photos? {
        val found = companions.ask(CompanionApp.Gallery, "search", query, Bundle().apply { putInt("limit", limit) })
        return (answer(found, ::readPhotos) as? Answer.Ready)?.value
    }

    private val thumbnails = LruCache<String, Bitmap>(60)

    /** The picture of a photo or video, about [size] pixels wide; null when there is none. */
    suspend fun thumbnail(id: String, size: Int): Bitmap? {
        val key = "$id-$size"
        thumbnails[key]?.let { return it }
        val answer = companions.ask(CompanionApp.Gallery, "thumbnail", id, Bundle().apply { putInt("size", size) }) ?: return null
        return BundleCompat.getParcelable(answer, "thumbnail", Bitmap::class.java)?.also { thumbnails.put(key, it) }
    }

    suspend fun searchPrivateContacts(query: String, limit: Int = 5): List<PrivateContact> {
        val found = companions.ask(CompanionApp.Contacts, "search", query, Bundle().apply { putInt("limit", limit) })
        return (answer(found, ::readPrivateContacts) as? Answer.Ready)?.value.orEmpty()
    }

    fun recentCalls(limit: Int): Flow<Answer<Calls>> =
        follow(CompanionApp.Phone, "recent", extras = Bundle().apply { putInt("limit", limit) }, read = ::readCalls)

    fun recentConversations(limit: Int): Flow<Answer<Conversations>> =
        follow(CompanionApp.Messages, "recent", extras = Bundle().apply { putInt("limit", limit) }) { Conversations(readConversations(it), it.getInt("unread")) }

    /** Conversations by name or number, then messages by what they say. */
    suspend fun searchMessages(query: String, limit: Int = 5): List<Conversation> {
        val found = companions.ask(CompanionApp.Messages, "search", query, Bundle().apply { putInt("limit", limit) })
        return (answer(found, ::readConversations) as? Answer.Ready)?.value.orEmpty()
    }

    fun recentMail(limit: Int): Flow<Answer<Mails>> =
        follow(CompanionApp.Courrier, "recent", extras = Bundle().apply { putInt("limit", limit) }) { Mails(readMail(it), it.getInt("unread")) }

    /** Mail whose senders, recipients, subject or preview hold every word, newest first. */
    suspend fun searchMail(query: String, limit: Int = 5): List<Mail> {
        val found = companions.ask(CompanionApp.Courrier, "search", query, Bundle().apply { putInt("limit", limit) })
        return (answer(found, ::readMail) as? Answer.Ready)?.value.orEmpty()
    }

    /** The budget of [month] (`YYYY-MM`), or of the current month. */
    fun month(month: String? = null): Flow<Answer<Month>> = follow(CompanionApp.Tirelire, "month", month, read = ::readMonth)

    fun syncStatus(): Flow<Answer<SyncStatus>> = follow(CompanionApp.Navette, "status", read = ::readSync)

    /** Has Navette check every folder now; false when it has to be opened for that. */
    suspend fun syncNow(): Boolean = companions.ask(CompanionApp.Navette, "sync")?.getBoolean("started") == true

    fun relaisStatus(): Flow<Answer<RelaisStatus>> = follow(CompanionApp.Relais, "status", read = ::readRelais)

    /** Has Relais rescan every folder; false when Syncthing is not running. */
    suspend fun relaisSync(): Boolean = companions.ask(CompanionApp.Relais, "sync")?.getBoolean("started") == true

    /** Stops Syncthing in Relais, or lets it run again; false when Relais has to be opened for that. */
    suspend fun relaisPause(pause: Boolean): Boolean =
        companions.ask(CompanionApp.Relais, if (pause) "pause" else "resume")?.getBoolean("done") == true

    fun open(app: CompanionApp): Intent = companions.intent(app, Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    fun openNote(note: Note): Intent = companions.intent(CompanionApp.Carnet, "local.carnet.action.OPEN").putExtra("path", note.path)
    fun openVault(entry: VaultEntry): Intent = companions.intent(CompanionApp.Coffret, "local.coffret.action.OPEN").putExtra("id", entry.id)
    fun openPrivateContact(contact: PrivateContact): Intent = companions.intent(CompanionApp.Contacts, "local.contacts.action.OPEN").putExtra("id", contact.id)

    fun openConversation(conversation: Conversation): Intent = companions.intent(CompanionApp.Messages, "local.messages.action.OPEN")
        .putExtra("id", conversation.id).putExtra("title", conversation.title).putExtra("message", conversation.message)
    fun newMessage(): Intent = companions.intent(CompanionApp.Messages, "local.messages.action.NEW")
    fun openMail(mail: Mail): Intent = companions.intent(CompanionApp.Courrier, "local.courrier.action.OPEN").putExtra("id", mail.id)
    fun newMail(): Intent = companions.intent(CompanionApp.Courrier, "local.courrier.action.COMPOSE")

    /** Calls [number] at once if [now], for which Escale needs the permission to call, or puts it on the dialpad. */
    fun call(number: String, now: Boolean): Intent = Intent(if (now) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
    fun dialpad(): Intent = Intent(Intent.ACTION_DIAL)
    fun openPhoto(photo: Photo): Intent = openInGallery(photo.path)
    fun openAlbum(album: Album): Intent = openInGallery(album.path)
    private fun openInGallery(path: String) = companions.intent(CompanionApp.Gallery, "local.gallery.action.OPEN").putExtra("path", path)
    fun quickNote(): Intent = companions.intent(CompanionApp.Carnet, "local.carnet.action.CAPTURE")
    fun addPurchase(): Intent = companions.intent(CompanionApp.Tirelire, "local.tirelire.action.ADD")
    fun openMonth(): Intent = companions.intent(CompanionApp.Tirelire, "local.tirelire.action.MONTH")
    fun openFolder(folder: SyncFolder): Intent = companions.intent(CompanionApp.Navette, "local.navette.action.PAIR").putExtra("name", folder.name)

    private fun <T> answer(bundle: Bundle?, read: (Bundle) -> T): Answer<T> = when {
        bundle == null -> Answer.Silent
        !bundle.getBoolean("ready") -> Answer.SetUp
        else -> runCatching { Answer.Ready(read(bundle)) }.getOrDefault(Answer.Silent)
    }

    private fun readNotes(b: Bundle): List<Note> {
        val titles = b.getStringArray("titles")!!
        val excerpts = b.getStringArray("excerpts")!!
        val modified = b.getLongArray("modified")!!
        return b.getStringArray("paths")!!.mapIndexed { i, path -> Note(path, titles[i], excerpts[i], modified[i]) }
    }

    private fun readVault(b: Bundle): List<VaultEntry> {
        val names = b.getStringArray("names")!!
        val details = b.getStringArray("details")!!
        val kinds = b.getIntArray("kinds")!!
        val offers = b.getIntArray("offers")!!
        return b.getStringArray("ids")!!.mapIndexed { i, id ->
            VaultEntry(
                id, names[i], details[i], VaultEntry.Kind.entries.getOrElse(kinds[i]) { VaultEntry.Kind.Other },
                VaultEntry.Part.entries.filterTo(mutableSetOf()) { it.number and offers[i] != 0 },
            )
        }
    }

    private fun readPrivateContacts(b: Bundle): List<PrivateContact> {
        val names = b.getStringArray("names")!!
        val numbers = b.getStringArray("numbers")!!
        return b.getIntArray("ids")!!.mapIndexed { i, id -> PrivateContact(id, names[i], numbers[i]) }
    }

    private fun readCalls(b: Bundle): Calls {
        val names = b.getStringArray("names")!!
        val times = b.getLongArray("times")!!
        val types = b.getIntArray("types")!!
        val counts = b.getIntArray("counts")!!
        val favoriteNumbers = b.getStringArray("favoriteNumbers")!!
        val photos = b.getStringArray("favoritePhotos")!!
        return Calls(
            b.getStringArray("numbers")!!.mapIndexed { i, number ->
                val kind = when (types[i]) {
                    CallLog.Calls.OUTGOING_TYPE -> RecentCall.Kind.Outgoing
                    CallLog.Calls.MISSED_TYPE -> RecentCall.Kind.Missed
                    else -> RecentCall.Kind.Incoming
                }
                RecentCall(number, names[i], times[i], kind, counts[i])
            },
            b.getStringArray("favoriteNames")!!.mapIndexed { i, name ->
                Favorite(name, favoriteNumbers[i], photos[i].takeIf { it.isNotEmpty() }?.let(Uri::parse))
            },
        )
    }

    private fun readConversations(b: Bundle): List<Conversation> {
        val messages = b.getLongArray("messages")!!
        val titles = b.getStringArray("titles")!!
        val texts = b.getStringArray("texts")!!
        val times = b.getLongArray("times")!!
        val unread = b.getIntArray("unreadCounts")!!
        val groups = b.getBooleanArray("groups")!!
        val photos = b.getStringArray("photos")!!
        return b.getLongArray("ids")!!.mapIndexed { i, id ->
            Conversation(id, messages[i], titles[i], texts[i], times[i], unread[i], groups[i], photos[i].takeIf { it.isNotEmpty() }?.let(Uri::parse))
        }
    }

    private fun readMail(b: Bundle): List<Mail> {
        val accounts = b.getStringArray("accounts")!!
        val colors = b.getIntArray("colors")!!
        val senders = b.getStringArray("senders")!!
        val subjects = b.getStringArray("subjects")!!
        val previews = b.getStringArray("previews")!!
        val times = b.getLongArray("times")!!
        val unread = b.getBooleanArray("unreadFlags")!!
        return b.getStringArray("ids")!!.mapIndexed { i, id ->
            Mail(id, accounts[i], colors[i], senders[i], subjects[i], previews[i], times[i], unread[i])
        }
    }

    private fun readPhotos(b: Bundle): Photos {
        if (b.getBoolean("locked")) return Photos(emptyList(), emptyList(), locked = true)
        val paths = b.getStringArray("paths").orEmpty()
        val names = b.getStringArray("names").orEmpty()
        val videos = b.getBooleanArray("videos") ?: BooleanArray(0)
        val added = b.getLongArray("added") ?: LongArray(0)
        val folderNames = b.getStringArray("folderNames").orEmpty()
        val covers = b.getStringArray("folderCovers").orEmpty()
        val counts = b.getIntArray("folderCounts") ?: IntArray(0)
        return Photos(
            b.getStringArray("ids").orEmpty().mapIndexed { i, id -> Photo(id, paths[i], names[i], videos[i], added[i]) },
            b.getStringArray("folderPaths").orEmpty().mapIndexed { i, path -> Album(path, folderNames[i], covers[i], counts[i]) },
        )
    }

    private fun readMonth(b: Bundle) = Month(
        month = b.getString("month")!!,
        previous = b.getString("previous")!!,
        next = b.getString("next")!!,
        current = b.getBoolean("current"),
        amounts = b.getBundle("amounts")?.let { a -> a.keySet().associateWith { a.getString(it).orEmpty() } },
    )

    private fun readSync(b: Bundle): SyncStatus {
        val states = b.getStringArray("states")!!
        val errors = b.getStringArray("errors")!!
        val lastSync = b.getLongArray("lastSync")!!
        val done = b.getIntArray("done")!!
        val total = b.getIntArray("total")!!
        val conflicts = b.getIntArray("conflicts")!!
        return SyncStatus(b.getBoolean("online"), b.getStringArray("names")!!.mapIndexed { i, name ->
            val state = SyncFolder.State.entries.firstOrNull { it.name.equals(states[i], ignoreCase = true) } ?: SyncFolder.State.Idle
            SyncFolder(name, state, errors[i], lastSync[i], done[i], total[i], conflicts[i])
        })
    }

    private fun readRelais(b: Bundle): RelaisStatus {
        val states = b.getStringArray("states")!!
        val errors = b.getStringArray("errors")!!
        val lastSync = b.getLongArray("lastSync")!!
        val completion = b.getIntArray("completion")!!
        val needBytes = b.getLongArray("needBytes")!!
        val folders = b.getStringArray("names")!!.mapIndexed { i, name ->
            val state = when (states[i]) {
                "idle" -> RelaisFolder.State.Idle
                "syncing" -> RelaisFolder.State.Syncing
                "paused" -> RelaisFolder.State.Paused
                "error", "unknown" -> RelaisFolder.State.Error
                else -> RelaisFolder.State.Checking
            }
            RelaisFolder(name, state, errors[i], lastSync[i], completion[i], needBytes[i])
        }
        val connected = b.getBooleanArray("connected")!!
        val deviceCompletion = b.getIntArray("deviceCompletion")!!
        val devices = b.getStringArray("deviceNames")!!.mapIndexed { i, name -> RelaisDevice(name, connected[i], deviceCompletion[i]) }
        return RelaisStatus(b.getBoolean("running"), b.getBoolean("paused"), folders, devices)
    }
}
