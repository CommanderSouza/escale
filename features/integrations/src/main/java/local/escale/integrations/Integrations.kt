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

/** A folder pair of the Navette app, for Escale's folder sync to take over; [remote] is relative to [NavettePairs.url]. */
data class NavettePair(
    val name: String, val local: String, val remote: String, val interval: Int, val hidden: Boolean, val ignore: List<String>, val paused: Boolean,
)

/** Navette's account address and user (never its password) and its pairs. */
data class NavettePairs(val url: String, val user: String, val pairs: List<NavettePair>)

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

/**
 * A video in Video: left at [position] of its [duration] (both in ms, 0 when it is not known), or the [next] part of a series
 * after one that was watched.
 */
data class Video(val id: String, val title: String, val folder: String, val position: Long, val duration: Long, val next: Boolean)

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

/**
 * Something in Music. [id] opens and plays it there, [detail] is a line about it, [path] is a song's file (else empty), and
 * [cover] says whether there may be a picture.
 */
data class MusicItem(val id: String, val kind: Kind, val title: String, val detail: String, val path: String, val cover: Boolean) {
    /** In the order of Music's numbers for them. */
    enum class Kind { Song, Album, Artist, Genre, Playlist }
}

/** An installed app with a newer [version], which may have no name. */
data class AppUpdate(val packageName: String, val name: String, val version: String)

/** The first of the updates that Store found, and how many there are. */
data class AppUpdates(val some: List<AppUpdate>, val count: Int)

/** A document opened lately in Documents; [path] is its place on the phone, or the address another app gave for it. */
data class RecentDocument(val path: String, val name: String, val folder: String, val kind: Kind, val opened: Long, val star: Boolean) {
    enum class Kind { Pdf, Words, Sheet, Slides, Text, Web }
}

/**
 * What Calculator makes of the [query] typed into the search: the [formula] and its [result] ready to show, and the result
 * to [copy]. [degrees] is how it read the angles, or null without any.
 */
data class Calculation(val query: String, val formula: String, val result: String, val copy: String, val degrees: Boolean?)

/** A finished recording in Recorder; [time] and [length] are in ms, and [length] is 0 while Android has not read the file. */
data class SoundRecording(val id: Long, val name: String, val time: Long, val length: Long)

/** The newest recordings, and the one that is being made. */
data class Recordings(val recent: List<SoundRecording>, val now: Now?) {
    /**
     * [elapsed] ms were recorded at [since], on the clock of `SystemClock.elapsedRealtime()`. It [runs], or is paused: by a
     * call when it is still [wanted], else by hand.
     */
    data class Now(val runs: Boolean, val wanted: Boolean, val saving: Boolean, val elapsed: Long, val since: Long)
}

/**
 * The forecast of the first place in Weather, by the hour (or by more where the source has no more detail). [taken] is in ms, and
 * [link] leads to who made it.
 */
data class SharedForecast(val place: String, val source: String, val link: String, val taken: Long, val hours: List<Hour>) {
    /**
     * [icon] is one of Escale's own numbers. Metric units: °C, mm in an hour, m/s, degrees the wind comes from, hPa, percent. Null
     * where the source does not tell.
     */
    data class Hour(
        val time: Long, val icon: Int, val condition: String, val night: Boolean, val temperature: Double, val rain: Double?, val chance: Int?,
        val wind: Double?, val direction: Double?, val pressure: Double?, val uv: Double?, val humidity: Int?, val clouds: Int?,
    )
}

sealed interface CopyResult {
    data object Copied : CopyResult

    /** The vault has to be unlocked or the item confirmed first, on Coffret's [page], which then copies. */
    data class Ask(val page: PendingIntent) : CopyResult
    data object Failed : CopyResult
}

/** What the apps in [CompanionApp] share with Escale: notes, the month, photos, messages and the rest, each documented in docs/integrations.md. */
class Integrations(val companions: Companions) {
    /**
     * Follows [app]: asks again when it says something changed, when it is installed or removed, and
     * whenever [also] emits.
     */
    internal fun <T> follow(
        app: CompanionApp, method: String, arg: String? = null, extras: Bundle? = null, also: Flow<*> = emptyFlow<Unit>(),
        read: (Bundle) -> T,
    ): Flow<Answer<T>> =
        companions.installed.map { app in it }.distinctUntilChanged().flatMapLatest { here ->
            if (!here) flowOf(Answer.Missing)
            else merge(companions.changes(app), also).conflate().map { answer(companions.ask(app, method, arg, extras), read) }.conflate()
        }.distinctUntilChanged()

    /** Carnet only hears of its own edits, so this also asks again whenever [also] emits, such as after each folder sync. */
    fun recentNotes(limit: Int, also: Flow<*> = emptyFlow<Unit>()): Flow<Answer<List<Note>>> = follow(
        CompanionApp.Carnet, "recent", extras = Bundle().apply { putInt("limit", limit) }, also = also, read = ::readNotes,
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

    /** Pictures of photos, videos and music, up to 32 MB of them. */
    private val thumbnails = object : LruCache<String, Bitmap>(32 shl 20) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    /** The picture of a photo or video, about [size] pixels wide; null when there is none. */
    suspend fun thumbnail(id: String, size: Int): Bitmap? = thumbnail(CompanionApp.Gallery, id, size, "$id-$size")

    private suspend fun thumbnail(app: CompanionApp, id: String, size: Int, key: String): Bitmap? {
        thumbnails[key]?.let { return it }
        val answer = companions.ask(app, "thumbnail", id, Bundle().apply { putInt("size", size) }) ?: return null
        return BundleCompat.getParcelable(answer, "thumbnail", Bitmap::class.java)?.also { thumbnails.put(key, it) }
    }

    /** Videos that were left in the middle and the next parts of series, the latest first. */
    fun goingVideos(limit: Int): Flow<Answer<List<Video>>> =
        follow(CompanionApp.Video, "going", extras = Bundle().apply { putInt("limit", limit) }, read = ::readVideos)

    suspend fun searchVideos(query: String, limit: Int = 20): List<Video> {
        val found = companions.ask(CompanionApp.Video, "search", query, Bundle().apply { putInt("limit", limit) })
        return (answer(found, ::readVideos) as? Answer.Ready)?.value.orEmpty()
    }

    /** The frame where [video] was left, or one that stands for it. */
    suspend fun thumbnail(video: Video, size: Int): Bitmap? = thumbnail(CompanionApp.Video, video.id, size, "video-${video.id}-${video.position}-$size")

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

    /** Artists, albums, playlists and songs on the phone, up to [limit] of each. */
    suspend fun searchMusic(query: String, limit: Int = 3): List<MusicItem> {
        val found = companions.ask(CompanionApp.Music, "search", query, Bundle().apply { putInt("limit", limit) })
        return (answer(found, ::readMusic) as? Answer.Ready)?.value.orEmpty()
    }

    /** The cover of [item], about [size] pixels wide; null when there is none. */
    suspend fun cover(item: MusicItem, size: Int): Bitmap? {
        if (!item.cover) return null
        val key = "music-${item.id}-$size"
        thumbnails[key]?.let { return it }
        val answer = companions.ask(CompanionApp.Music, "cover", item.id, Bundle().apply { putInt("size", size) }) ?: return null
        return BundleCompat.getParcelable(answer, "cover", Bitmap::class.java)?.also { thumbnails.put(key, it) }
    }

    fun appUpdates(limit: Int): Flow<Answer<AppUpdates>> =
        follow(CompanionApp.Store, "updates", extras = Bundle().apply { putInt("limit", limit) }, read = ::readUpdates)

    /** The starred documents first, then the ones opened last. */
    fun recentDocuments(limit: Int): Flow<Answer<List<RecentDocument>>> =
        follow(CompanionApp.Documents, "recent", extras = Bundle().apply { putInt("limit", limit) }, read = ::readDocuments)

    /** Null when [query] is nothing to calculate; a result with more digits than [room] ends in an ellipsis. */
    suspend fun calculate(query: String, room: Int = 20): Calculation? {
        val found = companions.ask(CompanionApp.Calculator, "calculate", query, Bundle().apply { putInt("room", room) })
        return (answer(found) { readCalculation(query, it) } as? Answer.Ready)?.value
    }

    fun recordings(limit: Int): Flow<Answer<Recordings>> =
        follow(CompanionApp.Recorder, "recent", extras = Bundle().apply { putInt("limit", limit) }, read = ::readRecordings)

    /** Recorder's way to begin a recording: a page that has to open for a moment, as Android gives the microphone only to an app on the screen. */
    suspend fun record(): PendingIntent? =
        companions.ask(CompanionApp.Recorder, "record")?.let { BundleCompat.getParcelable(it, "ask", PendingIntent::class.java) }

    suspend fun pauseRecording(on: Boolean) {
        companions.ask(CompanionApp.Recorder, if (on) "pause" else "resume")
    }

    /** Ends the recording, which Recorder then saves. */
    suspend fun stopRecording() {
        companions.ask(CompanionApp.Recorder, "stop")
    }

    /** What Weather has now. It asks its source again by itself when that is old, and then says so in [forecastChanges]. */
    suspend fun forecast(): Answer<SharedForecast> {
        if (!companions.isInstalled(CompanionApp.Weather)) return Answer.Missing
        return answer(companions.ask(CompanionApp.Weather, "forecast"), ::readForecast)
    }

    /** Emits at once while Weather is here, and again at each new forecast. */
    fun forecastChanges(): Flow<Unit> = companions.installed.map { CompanionApp.Weather in it }.distinctUntilChanged()
        .flatMapLatest { here -> if (here) companions.changes(CompanionApp.Weather) else emptyFlow() }

    /** The budget of [month] (`YYYY-MM`), or of the current month. */
    fun month(month: String? = null): Flow<Answer<Month>> = follow(CompanionApp.Tirelire, "month", month, read = ::readMonth)

    /** The Navette app's folder pairs, for Escale's folder sync to take over once. */
    suspend fun navettePairs(): Answer<NavettePairs> {
        if (!companions.isInstalled(CompanionApp.Navette)) return Answer.Missing
        return answer(companions.ask(CompanionApp.Navette, "pairs"), ::readNavettePairs)
    }

    fun open(app: CompanionApp): Intent = companions.intent(app, Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    fun openNote(note: Note): Intent = companions.intent(CompanionApp.Carnet, "local.carnet.action.OPEN").putExtra("path", note.path)
    fun openVault(entry: VaultEntry): Intent = companions.intent(CompanionApp.Coffret, "local.coffret.action.OPEN").putExtra("id", entry.id)
    fun openPrivateContact(contact: PrivateContact): Intent = companions.intent(CompanionApp.Contacts, "local.contacts.action.OPEN").putExtra("id", contact.id)

    fun openConversation(conversation: Conversation): Intent = companions.intent(CompanionApp.Messages, "local.messages.action.OPEN")
        .putExtra("id", conversation.id).putExtra("title", conversation.title).putExtra("message", conversation.message)
    fun newMessage(): Intent = companions.intent(CompanionApp.Messages, "local.messages.action.NEW")
    fun openMail(mail: Mail): Intent = companions.intent(CompanionApp.Courrier, "local.courrier.action.OPEN").putExtra("id", mail.id)
    fun newMail(): Intent = companions.intent(CompanionApp.Courrier, "local.courrier.action.COMPOSE")

    /** Shows an album, an artist or a playlist, and plays a song. */
    fun openMusic(item: MusicItem): Intent = companions.intent(CompanionApp.Music, "local.music.action.OPEN").putExtra("id", item.id)

    /** Plays all of [item] at once. */
    fun playMusic(item: MusicItem): Intent = companions.intent(CompanionApp.Music, "local.music.action.PLAY").putExtra("id", item.id)

    fun openUpdates(): Intent = companions.intent(CompanionApp.Store, "local.echoppe.action.UPDATES")
    fun openInStore(update: AppUpdate): Intent = companions.intent(CompanionApp.Store, Intent.ACTION_SHOW_APP_INFO).putExtra(Intent.EXTRA_PACKAGE_NAME, update.packageName)

    fun openDocument(document: RecentDocument): Intent = companions.intent(CompanionApp.Documents, "local.documents.action.OPEN").putExtra("path", document.path)
    fun pickDocument(): Intent = companions.intent(CompanionApp.Documents, "local.documents.action.PICK")
    fun pdfTools(): Intent = companions.intent(CompanionApp.Documents, "local.documents.action.TOOL")

    fun openCalculation(calculation: Calculation): Intent =
        companions.intent(CompanionApp.Calculator, "local.calculator.action.OPEN").putExtra("formula", calculation.query)

    fun playRecording(recording: SoundRecording): Intent = companions.intent(CompanionApp.Recorder, "local.recorder.action.PLAY").putExtra("id", recording.id)

    /** Calls [number] at once if [now], for which Escale needs the permission to call, or puts it on the dialpad. */
    fun call(number: String, now: Boolean): Intent = Intent(if (now) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
    fun dialpad(): Intent = Intent(Intent.ACTION_DIAL)
    fun openPhoto(photo: Photo): Intent = openInGallery(photo.path)
    fun openAlbum(album: Album): Intent = openInGallery(album.path)
    private fun openInGallery(path: String) = companions.intent(CompanionApp.Gallery, "local.gallery.action.OPEN").putExtra("path", path)
    fun openVideo(video: Video): Intent = companions.intent(CompanionApp.Video, "local.video.action.OPEN").putExtra("id", video.id)
    fun quickNote(): Intent = companions.intent(CompanionApp.Carnet, "local.carnet.action.CAPTURE")
    fun addPurchase(): Intent = companions.intent(CompanionApp.Tirelire, "local.tirelire.action.ADD")
    fun openMonth(): Intent = companions.intent(CompanionApp.Tirelire, "local.tirelire.action.MONTH")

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

    private fun readMusic(b: Bundle): List<MusicItem> {
        val kinds = b.getIntArray("kinds")!!
        val titles = b.getStringArray("titles")!!
        val details = b.getStringArray("details")!!
        val paths = b.getStringArray("paths")!!
        val covers = b.getBooleanArray("covers")!!
        return b.getStringArray("ids")!!.mapIndexed { i, id ->
            MusicItem(id, MusicItem.Kind.entries.getOrElse(kinds[i]) { MusicItem.Kind.Song }, titles[i], details[i], paths[i], covers[i])
        }
    }

    private fun readUpdates(b: Bundle): AppUpdates {
        val names = b.getStringArray("names")!!
        val versions = b.getStringArray("versions")!!
        return AppUpdates(b.getStringArray("packages")!!.mapIndexed { i, name -> AppUpdate(name, names[i], versions[i]) }, b.getInt("count"))
    }

    private fun readDocuments(b: Bundle): List<RecentDocument> {
        val names = b.getStringArray("names")!!
        val folders = b.getStringArray("folders")!!
        val kinds = b.getStringArray("kinds")!!
        val opened = b.getLongArray("opened")!!
        val stars = b.getBooleanArray("stars")!!
        return b.getStringArray("paths")!!.mapIndexed { i, path ->
            RecentDocument(path, names[i], folders[i], RecentDocument.Kind.entries.firstOrNull { it.name == kinds[i] } ?: RecentDocument.Kind.Text, opened[i], stars[i])
        }
    }

    private fun readCalculation(query: String, b: Bundle): Calculation? {
        val result = b.getString("result") ?: return null
        return Calculation(query, b.getString("formula")!!, result, b.getString("copy")!!, if (b.containsKey("degrees")) b.getBoolean("degrees") else null)
    }

    private fun readRecordings(b: Bundle): Recordings {
        val names = b.getStringArray("names")!!
        val times = b.getLongArray("times")!!
        val lengths = b.getLongArray("lengths")!!
        val phase = b.getInt("phase") // 0 nothing, 1 recording, 2 paused, 3 saving
        return Recordings(
            b.getLongArray("ids")!!.mapIndexed { i, id -> SoundRecording(id, names[i], times[i], lengths[i]) },
            if (phase == 0) null else Recordings.Now(phase == 1, b.getBoolean("wanted"), phase == 3, b.getLong("elapsed"), b.getLong("since")),
        )
    }

    private fun readForecast(b: Bundle): SharedForecast {
        val icons = b.getIntArray("icons")!!
        val conditions = b.getStringArray("conditions")!!
        val nights = b.getBooleanArray("nights")!!
        fun numbers(name: String): (Int) -> Double? = b.getDoubleArray(name)!!.let { list -> { i -> list[i].takeUnless(Double::isNaN) } }
        fun counts(name: String): (Int) -> Int? = b.getIntArray(name)!!.let { list -> { i -> list[i].takeIf { it >= 0 } } }
        val temperatures = numbers("temperatures")
        val rain = numbers("rain")
        val winds = numbers("winds")
        val directions = numbers("directions")
        val pressures = numbers("pressures")
        val uv = numbers("uv")
        val chances = counts("chances")
        val humidities = counts("humidities")
        val clouds = counts("clouds")
        val hours = b.getLongArray("times")!!.mapIndexed { i, time ->
            SharedForecast.Hour(
                time, icons[i], conditions[i], nights[i], temperatures(i)!!, rain(i), chances(i), winds(i), directions(i), pressures(i), uv(i), humidities(i), clouds(i),
            )
        }
        return SharedForecast(b.getString("place")!!, b.getString("source")!!, b.getString("link").orEmpty(), b.getLong("taken"), hours)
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

    private fun readVideos(b: Bundle): List<Video> {
        val titles = b.getStringArray("titles")!!
        val folders = b.getStringArray("folders")!!
        val durations = b.getLongArray("durations")!!
        // What was searched for has neither
        val positions = b.getLongArray("positions")
        val nexts = b.getBooleanArray("nexts")
        return b.getStringArray("ids")!!.mapIndexed { i, id -> Video(id, titles[i], folders[i], positions?.get(i) ?: 0, durations[i], nexts?.get(i) ?: false) }
    }

    private fun readMonth(b: Bundle) = Month(
        month = b.getString("month")!!,
        previous = b.getString("previous")!!,
        next = b.getString("next")!!,
        current = b.getBoolean("current"),
        amounts = b.getBundle("amounts")?.let { a -> a.keySet().associateWith { a.getString(it).orEmpty() } },
    )

    private fun readNavettePairs(b: Bundle): NavettePairs {
        val locals = b.getStringArray("locals")!!
        val remotes = b.getStringArray("remotes")!!
        val intervals = b.getIntArray("intervals")!!
        val hidden = b.getBooleanArray("hidden")!!
        val ignores = b.getStringArray("ignores")!!
        val paused = b.getBooleanArray("paused")!!
        return NavettePairs(b.getString("url").orEmpty(), b.getString("user").orEmpty(), b.getStringArray("names")!!.mapIndexed { i, name ->
            NavettePair(name, locals[i], remotes[i], intervals[i], hidden[i], ignores[i].split('\n').filter { it.isNotBlank() }, paused[i])
        })
    }
}
