package local.escale.dav

import android.Manifest
import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.getSystemService
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import at.bitfire.dav4jvm.ktor.exception.DavException
import at.bitfire.dav4jvm.ktor.exception.HttpException
import at.bitfire.dav4jvm.ktor.exception.UnauthorizedException
import at.bitfire.synctools.exception.InvalidResourceException
import at.bitfire.synctools.vcard.GroupMethod
import de.mm20.launcher2.backup.Backupable
import io.ktor.client.HttpClient
import io.ktor.http.Url
import local.escale.theme.ThemePublisher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import local.escale.dav.local.CalendarSpec
import local.escale.dav.local.LocalCalendar
import local.escale.dav.local.addressBook
import local.escale.dav.local.matchCalendars
import local.escale.dav.local.storage
import local.escale.dav.remote.CalDavCollection
import local.escale.dav.remote.CalendarQueryFilter
import local.escale.dav.remote.CardDavCollection
import local.escale.dav.sync.CalendarSync
import local.escale.dav.sync.ContactsSync
import local.escale.dav.sync.TaskSync
import local.escale.dav.tasks.LocalTaskList
import local.escale.dav.tasks.TaskLists
import local.escale.dav.tasks.TasksApp
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.TimeUnit

/** The calendar, contact and task accounts and the subscriptions, and their sync into Android's own storage and Tasks.org. */
class DavRepository internal constructor(private val context: Context, themes: ThemePublisher) : Backupable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accounts = Accounts(context)
    private val notifications = Notifications(context, themes)
    private val taskLists by lazy { TaskLists(context) }
    private val json = Json { ignoreUnknownKeys = true }
    private val file = AtomicFile(File(context.filesDir, "dav.json"))

    private val _state = MutableStateFlow<DavState?>(null)

    /** Null until read from the disk. */
    val state: StateFlow<DavState?> = _state.asStateFlow()

    private val _syncing = MutableStateFlow<Set<String>>(emptySet())

    /** The ids of the accounts and subscriptions being synced now. */
    val syncing: StateFlow<Set<String>> = _syncing.asStateFlow()

    private val writing = Mutex()

    /** Android's storage is one, and an edit during a sync asks for another sync. */
    private val oneAtATime = Mutex()

    init {
        scope.launch {
            _state.value = runCatching { json.decodeFromString<DavState>(file.readFully().decodeToString()) }.getOrNull() ?: DavState()
            launch { state.filterNotNull().map { state -> state.accounts.any { it.taskLists.any { list -> list.sync } } }.distinctUntilChanged().collect { if (it) watchTasks() } }
            launch {
                state.filterNotNull().map { Triple(it.accounts.isNotEmpty() || it.subscriptions.isNotEmpty(), it.every, it.unmeteredOnly) }
                    .distinctUntilChanged().collect { (on, every, unmetered) -> schedule(on, every, unmetered) }
            }
            // An account can also be removed in Android's settings.
            AccountManager.get(context).addOnAccountsUpdatedListener({ scope.launch { forgetRemoved() } }, null, true)
        }
    }

    private fun schedule(on: Boolean, every: Int, unmetered: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!on) work.cancelUniqueWork(WORK)
        else work.enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<DavWorker>(every.toLong(), TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(if (unmetered) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
                .build(),
        )
    }

    private suspend fun change(block: (DavState) -> DavState) = writing.withLock {
        val before = state.filterNotNull().first()
        val after = block(before)
        if (after == before) return@withLock
        withContext(Dispatchers.IO) {
            val stream = file.startWrite()
            try {
                stream.write(json.encodeToString(after).toByteArray())
                file.finishWrite(stream)
            } catch (e: IOException) {
                file.failWrite(stream)
                Log.e(TAG, "Could not save the accounts", e)
            }
        }
        _state.value = after
    }

    private suspend fun changeAccount(id: String, block: (DavAccount) -> DavAccount) =
        change { state -> state.copy(accounts = state.accounts.map { if (it.id == id) block(it) else it }) }

    private suspend fun changeSubscription(id: String, block: (Subscription) -> Subscription) =
        change { state -> state.copy(subscriptions = state.subscriptions.map { if (it.id == id) block(it) else it }) }

    private suspend fun account(id: String) = state.filterNotNull().first().accounts.find { it.id == id }
    private suspend fun subscription(id: String) = state.filterNotNull().first().subscriptions.find { it.id == id }

    /** Drops accounts that are gone from Android, and their address books. */
    private suspend fun forgetRemoved() = oneAtATime.withLock {
        change { state -> state.copy(accounts = state.accounts.filter { accounts.exists(it) }) }
        accounts.removeStrayBooks(state.filterNotNull().first().accounts)
        releaseTasks()
    }

    /** Takes the lists of accounts that are gone out of Tasks.org. */
    private suspend fun releaseTasks() = withContext(Dispatchers.IO) {
        val present = state.filterNotNull().first().accounts.map { it.id }
        if (context.getDatabasePath("tasks.db").exists()) (taskLists.owners - present.toSet()).forEach { id ->
            runCatching { taskLists.release(id) }.onFailure { Log.w(TAG, "Could not remove the task lists", it) }
        }
    }

    // ---- Settings ----

    fun setInterval(hours: Int) = launch { change { it.copy(every = hours) } }
    fun setUnmeteredOnly(only: Boolean) = launch { change { it.copy(unmeteredOnly = only) } }

    // ---- Accounts ----

    /** Finds what is at the address, and adds the account when the login works. The answer is its id, or what went wrong. */
    suspend fun addAccount(address: String, user: String, password: String): AddResult {
        val url = Discovery.address(address) ?: return AddResult.Failed(Problem(Problem.Kind.NotFound))
        val found = try {
            withContext(Dispatchers.IO) { DavClient.forAccount(user, password, url).use { Discovery(it).find(url) } }
        } catch (e: Exception) {
            return AddResult.Failed(problem(e))
        } ?: return AddResult.Failed(Problem(Problem.Kind.NotFound))

        return oneAtATime.withLock {
            val present = state.filterNotNull().first().accounts
            val name = found.email ?: if ('@' in user) user else "$user@${url.host}"
            val account = DavAccount(
                id = UUID.randomUUID().toString(),
                name = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name ($it)" }.first { free -> present.none { it.name == free } },
                user = user,
                url = url.toString(),
                homes = found.homes.map { it.toString() },
                collections = found.collections.sortedBy { it.name.lowercase() },
                listed = System.currentTimeMillis(),
            )
            // First ours: Android asks for a sync, and tells of new accounts, right away.
            change { it.copy(accounts = it.accounts + account) }
            if (accounts.create(account, password)) AddResult.Added(account.id)
            else {
                change { state -> state.copy(accounts = state.accounts - account) }
                AddResult.Failed(Problem(Problem.Kind.Storage))
            }
        }
    }

    sealed interface AddResult {
        data class Added(val id: String) : AddResult
        data class Failed(val problem: Problem) : AddResult
    }

    /** Changes the password, when the server takes it. Null when it did. */
    suspend fun setPassword(id: String, password: String): Problem? {
        val account = account(id) ?: return null
        val url = Url(account.url)
        try {
            withContext(Dispatchers.IO) { DavClient.forAccount(account.user, password, url).use { Discovery(it).find(url) } }
        } catch (e: Exception) {
            return problem(e)
        }
        accounts.setPassword(account, password)
        syncNow(id)
        return null
    }

    /** Removes the account and its calendars, contacts and tasks from the device. The server keeps them. */
    fun removeAccount(id: String) = launch {
        oneAtATime.withLock {
            val account = account(id) ?: return@withLock
            change { state -> state.copy(accounts = state.accounts.filter { it.id != id }) }
            accounts.remove(account)
            releaseTasks()
            notifications.clear(id)
        }
    }

    /** @param keys of the collections to sync */
    fun setCollections(id: String, keys: Set<String>) = launch {
        changeAccount(id) { account -> account.copy(collections = account.collections.map { it.copy(sync = it.key in keys, problem = null) }) }
        // The settings ask for a missing permission, and sync once they have it.
        for (kind in CollectionKind.entries) if (canUse(kind)) sync(id, only = kind)
    }

    fun setGroups(id: String, groups: ContactGroups) = launch {
        if (account(id)?.groups == groups) return@launch
        // The two ways do not mix: send what was changed here, then start over with the contacts.
        sync(id, only = CollectionKind.AddressBook)
        oneAtATime.withLock {
            val account = account(id) ?: return@withLock
            accounts.books(account).values.forEach { accounts.removeBook(it) }
            changeAccount(id) { it.copy(groups = groups) }
        }
        sync(id)
    }

    fun setPastDays(id: String, days: Int?) = launch {
        changeAccount(id) { it.copy(pastDays = days) }
        sync(id, full = true)
    }

    // ---- Subscriptions ----

    class Preview(val url: String, val name: String?, val color: Int?)

    /** Reads the calendar at an address before it is added. */
    suspend fun preview(address: String): Result<Preview> {
        val url = SubscriptionSync.address(address) ?: return Result.failure(ProblemException(Problem(Problem.Kind.NotFound)))
        return try {
            withContext(Dispatchers.IO) {
                val file = DavClient.plain().use { SubscriptionSync(it).fetch(url) }
                Result.success(Preview(url, file?.name, file?.color))
            }
        } catch (e: Exception) {
            Result.failure(ProblemException(problem(e)))
        }
    }

    class ProblemException(val problem: Problem) : Exception()

    fun addSubscription(url: String, name: String, color: Int) = launch {
        val subscription = Subscription(UUID.randomUUID().toString(), url, name, color)
        change { it.copy(subscriptions = it.subscriptions + subscription) }
        sync(subscription.id)
    }

    fun changeSubscription(id: String, name: String, color: Int, reminders: Boolean) = launch {
        // Without its ETag the file is read again.
        changeSubscription(id) { it.copy(name = name, color = color, reminders = reminders, etag = null, modified = null) }
        sync(id)
    }

    fun removeSubscription(id: String) = launch {
        change { state -> state.copy(subscriptions = state.subscriptions.filter { it.id != id }) }
        notifications.clear(id)
        oneAtATime.withLock { if (canUse(CollectionKind.Calendar)) matchSubscriptions() }
    }

    // ---- Syncing ----

    /** Syncs in the background: one account or subscription, or everything. */
    fun syncNow(id: String? = null) = launch { if (id == null) syncAll(full = true) else sync(id, full = true) }

    /** Syncs everything. False when something failed that may work later. */
    suspend fun syncAll(full: Boolean = false): Boolean {
        val state = state.filterNotNull().first()
        return (state.accounts.map { it.id } + state.subscriptions.map { it.id }).map { sync(it, full) }.all { it }
    }

    private fun mayUseNetwork(state: DavState) = !state.unmeteredOnly || context.getSystemService<ConnectivityManager>()?.isActiveNetworkMetered == false

    /** Called by Android when something of [account] was edited, or when a calendar app asks. */
    internal suspend fun syncFor(account: Account, authority: String) {
        val state = state.filterNotNull().first()
        if (!mayUseNetwork(state)) return
        if (accounts.isSubscriptions(account)) state.subscriptions.forEach { sync(it.id) }
        else accounts.ownerOf(account, state.accounts)?.let { owner ->
            sync(owner.id, only = if (authority == CalendarContract.AUTHORITY) CollectionKind.Calendar else CollectionKind.AddressBook)
        }
    }

    private var watching = false
    private var tasksChanged: Job? = null

    /** Sends what was changed in Tasks.org soon after. Android has no sync adapter for that, but Escale is running anyway. */
    private fun watchTasks() {
        if (watching || !TasksApp.isInstalled(context)) return
        val observer = object : ContentObserver(null) {
            override fun onChange(self: Boolean) = synchronized(this@DavRepository) {
                tasksChanged?.cancel()
                tasksChanged = scope.launch {
                    delay(TASKS_SETTLE)
                    // Not cancelled any more once it started.
                    scope.launch { syncChangedTasks() }
                }
            }
        }
        watching = runCatching { context.contentResolver.registerContentObserver(TasksApp.CONTENT, true, observer) }.isSuccess
    }

    /** A sync changes Tasks.org too, so first see whether there is anything to send. */
    private suspend fun syncChangedTasks() {
        val state = state.filterNotNull().first()
        if (!canUse(CollectionKind.TaskList) || !mayUseNetwork(state)) return
        for (account in state.accounts) {
            val wanted = account.taskLists.filter { it.sync }
            val changed = wanted.isNotEmpty() && oneAtATime.withLock {
                runCatching { taskLists.hasChanges(account, wanted) }.onFailure { Log.w(TAG, "Could not read the tasks", it) }.getOrDefault(false)
            }
            if (changed) sync(account.id, only = CollectionKind.TaskList)
        }
    }

    /** @param full reads the list of collections and compares everything, also what seems unchanged */
    private suspend fun sync(id: String, full: Boolean = false, only: CollectionKind? = null): Boolean = withContext(Dispatchers.IO) {
        oneAtATime.withLock {
            _syncing.update { it + id }
            try {
                // ical4j looks for its parts with the thread's class loader, which is not ours in a sync adapter.
                Thread.currentThread().contextClassLoader = context.classLoader
                val problem = if (account(id) != null) syncAccount(id, full, only) else syncSubscription(id, full)
                problem?.passing != true
            } finally {
                _syncing.update { it - id }
            }
        }
    }

    private suspend fun syncAccount(id: String, full: Boolean, only: CollectionKind?): Problem? {
        val start = account(id) ?: return null
        val password = accounts.password(start)
        if (password == null) {
            finish(id, Problem(Problem.Kind.Login))
            return Problem(Problem.Kind.Login)
        }
        DavClient.forAccount(start.user, password, Url(start.url)).use { client ->
            try {
                if (full || System.currentTimeMillis() - start.listed > LIST_AGE) refreshCollections(start, client)
            } catch (e: Exception) {
                return problem(e).also { finish(id, it) }
            }
            for (kind in CollectionKind.entries) {
                if (only != null && kind != only) continue
                val account = account(id) ?: return null
                syncKind(account, kind, client, full)
            }
        }
        finish(id, null)
        return account(id)?.anyProblem
    }

    private suspend fun finish(id: String, problem: Problem?) {
        changeAccount(id) { it.copy(problem = problem, synced = if (problem == null) System.currentTimeMillis() else it.synced) }
        account(id)?.let { notifications.show(it.id, it.name, it.anyProblem) }
    }

    /** Reads the list of collections again, keeping what was chosen for each. */
    private suspend fun refreshCollections(account: DavAccount, client: HttpClient) {
        val discovery = Discovery(client)
        val listed = account.homes.flatMap { discovery.list(Url(it)) }.associateBy { it.key }
        val kept = account.collections.mapNotNull { known ->
            // One that is not listed goes only when the server says that it is gone: its local copy goes with it.
            val now = listed[known.key] ?: return@mapNotNull known.takeUnless { discovery.isGone(Url(known.url)) }
            now.copy(sync = known.sync, problem = known.problem)
        }
        val new = listed.values.filter { found -> account.collections.none { it.key == found.key } }
        changeAccount(account.id) { current ->
            // The choice may have changed while the server was asked.
            val chosen = current.collections.filter { it.sync }.map { it.key }
            current.copy(collections = (kept + new).map { it.copy(sync = it.key in chosen) }.sortedBy { it.name.lowercase() }, listed = System.currentTimeMillis())
        }
    }

    private suspend fun syncKind(account: DavAccount, kind: CollectionKind, client: HttpClient, full: Boolean) {
        val wanted = account.collections.filter { it.kind == kind && it.sync }
        if (kind == CollectionKind.TaskList && !TasksApp.isInstalled(context)) {
            wanted.forEach { report(account, it, Problem(Problem.Kind.TasksMissing)) }
            return
        }
        if (!canUse(kind)) {
            wanted.forEach { report(account, it, Problem(Problem.Kind.Permission)) }
            return
        }
        if (kind == CollectionKind.TaskList) return syncTasks(account, wanted, client, full)
        val storage = context.storage(if (kind == CollectionKind.Calendar) CalendarContract.AUTHORITY else ContactsContract.AUTHORITY)
        if (storage == null) {
            wanted.forEach { report(account, it, Problem(Problem.Kind.Storage)) }
            return
        }
        storage.use {
            when (kind) {
                CollectionKind.Calendar -> {
                    val calendars = storage.matchCalendars(accounts.of(account), wanted.map { CalendarSpec(it.url, it.url, it.name, it.color, it.readOnly, it.timeZone) })
                    val since = account.pastDays?.let { Instant.now().minus(it.toLong(), ChronoUnit.DAYS) }
                    for (collection in wanted) attempt(account, collection) {
                        val remote = CalDavCollection(client, Url(collection.url), CalendarQueryFilter(listOf("VEVENT"), since))
                        CalendarSync(LocalCalendar(calendars.getValue(collection.url)), remote, all = since == null, full).run()
                    }
                }

                CollectionKind.AddressBook -> {
                    val books = accounts.books(account)
                    books.filter { (url, _) -> wanted.none { it.url == url } }.values.forEach { accounts.removeBook(it) }
                    val groups = if (account.groups == ContactGroups.Cards) GroupMethod.GROUP_VCARDS else GroupMethod.CATEGORIES
                    for (collection in wanted) attempt(account, collection) {
                        val book = books[collection.url] ?: accounts.createBook(account, collection) ?: throw IllegalStateException("Android refused the account")
                        ContactsSync(storage.addressBook(context, book, collection.readOnly, groups), CardDavCollection(client, Url(collection.url)), client, full).run()
                    }
                }

                CollectionKind.TaskList -> {}
            }
        }
    }

    private suspend fun syncTasks(account: DavAccount, wanted: List<DavCollection>, client: HttpClient, full: Boolean) {
        if (wanted.isEmpty() && !taskLists.has(account.id)) return
        watchTasks()
        runCatching { taskLists.release(account.id, wanted) }.onFailure { Log.w(TAG, "Could not remove a task list", it) }
        // All of them are read before one is synced: a task moved to another list is new there, and deleted here.
        val lists = mutableMapOf<String, LocalTaskList>()
        for (collection in wanted) attempt(account, collection) { lists[collection.key] = taskLists.list(account, collection) }
        for (collection in wanted) lists[collection.key]?.let { list ->
            attempt(account, collection) { TaskSync(list, CalDavCollection(client, Url(collection.url), CalendarQueryFilter(listOf("VTODO"))), full).run() }
        }
    }

    private suspend fun attempt(account: DavAccount, collection: DavCollection, block: suspend () -> Unit) {
        val problem = try {
            block()
            null
        } catch (e: Exception) {
            problem(e)
        }
        report(account, collection, problem)
    }

    private suspend fun report(account: DavAccount, collection: DavCollection, problem: Problem?) = changeAccount(account.id) { current ->
        current.copy(collections = current.collections.map { if (it.key == collection.key) it.copy(problem = problem) else it })
    }

    private suspend fun syncSubscription(id: String, full: Boolean): Problem? {
        val subscription = subscription(id)?.let { if (full) it.copy(etag = null, modified = null) else it } ?: return null
        val problem = try {
            if (!canUse(CollectionKind.Calendar)) Problem(Problem.Kind.Permission)
            else DavClient.plain().use { client ->
                val sync = SubscriptionSync(client)
                val file = sync.fetch(subscription.url, subscription.etag, subscription.modified)
                matchSubscriptions { calendars ->
                    if (file != null) {
                        sync.store(file.calendar, calendars.getValue(id), subscription.reminders)
                        changeSubscription(id) { it.copy(etag = file.etag, modified = file.modified) }
                    }
                }
                null
            }
        } catch (e: Exception) {
            problem(e)
        }
        changeSubscription(id) { it.copy(problem = problem, synced = if (problem == null) System.currentTimeMillis() else it.synced) }
        notifications.show(id, subscription.name, problem)
        return problem
    }

    /** Makes the calendars match the subscriptions, and lets [use] fill them while the storage is open. */
    private suspend fun matchSubscriptions(use: suspend (Map<String, at.bitfire.synctools.storage.calendar.AndroidCalendar>) -> Unit = {}) {
        val wanted = state.filterNotNull().first().subscriptions
        val account = accounts.subscriptions(create = wanted.isNotEmpty()) ?: return
        context.storage(CalendarContract.AUTHORITY)?.use { storage ->
            use(storage.matchCalendars(account, wanted.map { CalendarSpec(it.id, it.url, it.name, it.color, readOnly = true) }))
        } ?: throw IllegalStateException("No calendar storage")
        if (wanted.isEmpty()) accounts.removeSubscriptions()
    }

    // ---- Helpers ----

    private fun canUse(kind: CollectionKind) = (kind != CollectionKind.TaskList || TasksApp.isInstalled(context)) && permissions(kind).all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun problem(e: Exception): Problem {
        if (e is CancellationException) throw e
        Log.w(TAG, "Sync failed", e)
        return when (e) {
            is UnauthorizedException -> Problem(Problem.Kind.Login)
            is HttpException -> Problem(Problem.Kind.Server, "HTTP ${e.statusCode}")
            is SubscriptionSync.HttpStatus -> Problem(if (e.status in listOf(401, 403)) Problem.Kind.Login else if (e.status in listOf(404, 410)) Problem.Kind.NotFound else Problem.Kind.Server, "HTTP ${e.status}")
            is DavException -> Problem(Problem.Kind.NotFound, e.message)
            is InvalidResourceException -> Problem(Problem.Kind.NotACalendar)
            is IOException -> Problem(Problem.Kind.Network, e.localizedMessage)
            is SecurityException -> Problem(Problem.Kind.Permission)
            is TaskLists.Refused -> Problem(e.kind)
            else -> Problem(Problem.Kind.Storage, e.localizedMessage ?: e.javaClass.simpleName)
        }
    }

    private fun launch(block: suspend CoroutineScope.() -> Unit) {
        scope.launch(block = block)
    }

    // ---- Backup ----

    /** Subscriptions and settings are backed up. Accounts are not: they would come back without a password. */
    override suspend fun backup(toDir: File) {
        val state = state.filterNotNull().first()
        val kept = state.copy(accounts = emptyList(), subscriptions = state.subscriptions.map { it.copy(etag = null, modified = null, synced = 0, problem = null) })
        withContext(Dispatchers.IO) { File(toDir, BACKUP).writeText(json.encodeToString(kept)) }
    }

    override suspend fun restore(fromDir: File) {
        val saved = File(fromDir, BACKUP)
        if (!saved.exists()) return
        val restored = withContext(Dispatchers.IO) { runCatching { json.decodeFromString<DavState>(saved.readText()) } }.getOrNull() ?: return
        change { it.copy(subscriptions = restored.subscriptions, every = restored.every, unmeteredOnly = restored.unmeteredOnly) }
        launch { restored.subscriptions.forEach { sync(it.id) } }
    }

    companion object {
        /** What syncing a kind of collection needs from the user. */
        fun permissions(kind: CollectionKind) = when (kind) {
            CollectionKind.Calendar -> listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
            CollectionKind.AddressBook -> listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
            CollectionKind.TaskList -> TasksApp.PERMISSIONS
        }

        /** Whether the app that keeps the tasks is there. */
        fun hasTasksApp(context: Context) = TasksApp.isInstalled(context)

        private const val TAG = "Escale"
        private const val WORK = "dav"
        private const val BACKUP = "dav.0000"
        private const val LIST_AGE = 24 * 60 * 60_000L

        /** After an edit in Tasks.org, as others may follow. */
        private const val TASKS_SETTLE = 15_000L
    }
}
