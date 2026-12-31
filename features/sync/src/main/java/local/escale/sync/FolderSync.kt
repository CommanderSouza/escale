// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import androidx.core.content.ContextCompat
import de.mm20.launcher2.webdav.WebDav as WebDavAccounts
import de.mm20.launcher2.webdav.WebDavAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.integrations.Answer
import local.escale.integrations.Integrations
import local.navette.sync.Conflict
import local.navette.sync.Event
import local.navette.sync.Options
import local.navette.sync.Progress
import local.navette.sync.WebDav
import local.navette.sync.changeTime
import local.navette.sync.conflicts
import local.navette.sync.included
import local.navette.sync.resolveConflict
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Two-way sync of folders on the phone with folders in the WebDAV account, as Navette for Android
 * did (its Hub): syncs a few seconds after local changes settle, checks the server on the pair's
 * interval, and once more when the network comes back. The pairs are watched while [SyncService]
 * runs, which it does while there is an account and a pair that is not paused.
 */
class FolderSync(
    private val context: Context,
    private val accounts: WebDavAccounts,
    private val integrations: Integrations,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(context.filesDir, "sync")
    private val store = Store(dir)
    private val trash = Trash(context.getExternalFilesDir(null)?.let { File(it, "Trash") })
    val journal = Journal(File(dir, "log.jsonl"))

    private val _config = MutableStateFlow(store.load())
    val config: StateFlow<SyncConfig> = _config
    private val _status = MutableStateFlow(_config.value.pairs.associate { it.name to PairStatus(if (it.paused) PairStatus.State.Paused else PairStatus.State.Idle) })
    val status: StateFlow<Map<String, PairStatus>> = _status
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online
    // Each pair's conflict copies waiting to be settled, found again after each of its runs.
    private val _conflicts = MutableStateFlow<Map<String, List<Conflict>>>(emptyMap())
    val conflicts: StateFlow<Map<String, List<Conflict>>> = _conflicts
    private val loggedLinks = mutableMapOf<String, List<String>>() // per pair: links already in the log
    private val workers = mutableMapOf<String, Worker>()
    /** Whether the service runs and has the pairs watched. */
    @Volatile var watching = false
        private set
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    /** The WebDAV login, shared with file search and Files; null without one. */
    val account: StateFlow<WebDavAccount?> get() = accounts.account

    init {
        changeTime = { file ->
            val found = try {
                Os.stat(file.path)
            } catch (failure: ErrnoException) {
                throw IOException(failure)
            }
            val ctime = if (Build.VERSION.SDK_INT >= 27) found.st_ctim.tv_sec * 1_000_000_000 + found.st_ctim.tv_nsec
            else found.st_ctime * 1_000_000_000
            found.st_size to ctime
        }
        scope.launch {
            journal.load()
            _config.value.pairs.forEach(::findConflicts)
        }
        // Files shows the state beside the folders; how far a run is doesn't matter there.
        scope.launch {
            overview().map { all -> all.folders.map { listOf(it.name, it.state, it.error, it.lastSync, it.conflicts) } }.distinctUntilChanged().drop(1)
                .collect { context.contentResolver.notifyChange(Uri.parse("content://${context.packageName}.synced"), null) }
        }
        // The service runs while there is something to watch; a new login syncs every pair.
        scope.launch {
            accounts.awaitLoaded()
            combine(_config, accounts.account) { config, account -> account != null && config.pairs.any { !it.paused } }
                .distinctUntilChanged().collect { if (it) ensureRunning() else stopService() }
        }
        scope.launch {
            accounts.awaitLoaded()
            accounts.account.drop(1).distinctUntilChanged().collect { if (it != null && watching) syncAll() }
        }
    }

    /** Every pair, for the sync widget and the line under the clock. */
    fun overview(): Flow<SyncStatus> = combine(_config, _status, _online, _conflicts, accounts.account) { config, status, online, conflicts, account ->
        SyncStatus(account != null, online, config.pairs.map { pair ->
            val s = status[pair.name] ?: PairStatus()
            SyncFolder(pair.name, s.state, s.error, s.lastSync, s.done, s.total, conflicts[pair.name].orEmpty().size)
        })
    }.distinctUntilChanged()

    /** Waits for the login, then starts the service when there is something to watch. */
    suspend fun start() {
        accounts.awaitLoaded()
        ensureRunning()
    }

    /** Starts the service when there is something to watch. It may not be allowed from the background; then it starts later. */
    fun ensureRunning() {
        if (SyncService.running || accounts.account.value == null || _config.value.pairs.all { it.paused }) return
        try {
            ContextCompat.startForegroundService(context, Intent(context, SyncService::class.java))
        } catch (e: IllegalStateException) {
            Log.i(TAG, "Not allowed to start the sync service now", e)
        }
    }

    private fun stopService() {
        if (SyncService.running) context.stopService(Intent(context, SyncService::class.java))
    }

    private fun findConflicts(pair: SyncPair) {
        val found = runCatching { conflicts(File(pair.local), include(pair)) }.getOrDefault(emptyList())
        _conflicts.update { it + (pair.name to found) }
    }

    /**
     * Settles a conflict here: keeps the file (the copy goes) or puts the copy in its place.
     * What goes is moved to the sync trash; the sync that follows carries it to the server.
     */
    fun resolve(name: String, conflict: Conflict, useCopy: Boolean) {
        val pair = _config.value.pairs.firstOrNull { it.name == name } ?: return
        scope.launch {
            try {
                resolveConflict(File(pair.local), conflict, useCopy) { file, path -> trash.move(name, file, path) }
            } catch (failure: Exception) {
                journal.add(name, listOf(Event(Event.Kind.Error, conflict.copy, failure.message ?: failure.toString())))
            }
            findConflicts(pair)
            if (!pair.paused) syncNow(name)
        }
    }

    /** Called by the service: watch every pair and the network. */
    @Synchronized
    internal fun startWatching() {
        if (watching) return
        watching = true
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var validated = true

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                // Android's own check of the connection only says when to try again: a VPN or a
                // filtering DNS can make it fail for good while the server is within reach.
                val now = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                val checked = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val back = (now && !_online.value) || (checked && !validated)
                _online.value = now
                validated = checked
                if (back) syncAll()
            }

            override fun onLost(network: Network) {
                _online.value = false
            }
        }
        _online.value = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        connectivity.registerDefaultNetworkCallback(callback)
        networkCallback = callback
        scope.launch { trash.purge() }
        rebuild()
    }

    @Synchronized
    internal fun stopWatching() {
        watching = false
        networkCallback?.let { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        networkCallback = null
        workers.values.forEach { it.stop() }
        workers.clear()
    }

    /** Workers for the current pairs: new ones start, removed or changed ones stop. */
    @Synchronized
    private fun rebuild() {
        val pairs = _config.value.pairs.associateBy { it.name }
        for ((name, worker) in workers.toMap()) {
            if (pairs[name] != worker.pair) {
                worker.stop()
                workers.remove(name)
            }
        }
        if (!watching) return
        for (pair in pairs.values) {
            if (pair.paused || pair.name in workers) continue
            workers[pair.name] = Worker(pair).also { it.start() }
        }
    }

    private fun setStatus(name: String, change: (PairStatus) -> PairStatus) =
        _status.update { it + (name to change(it[name] ?: PairStatus())) }

    fun syncNow(name: String, force: Boolean = false) {
        val pair = _config.value.pairs.firstOrNull { it.name == name } ?: return
        (synchronized(this) { workers[name] } ?: Worker(pair)).request(0, force)
    }

    fun syncAll() = _config.value.pairs.filter { !it.paused }.forEach { syncNow(it.name) }

    @Synchronized
    private fun saveConfig(change: (SyncConfig) -> SyncConfig) {
        val config = change(_config.value)
        store.save(config)
        _config.value = config
        _status.update { status ->
            config.pairs.associate { pair ->
                val old = status[pair.name] ?: PairStatus()
                pair.name to when {
                    pair.paused -> old.copy(state = PairStatus.State.Paused)
                    old.state == PairStatus.State.Paused -> old.copy(state = PairStatus.State.Idle)
                    else -> old
                }
            }
        }
        rebuild()
    }

    fun setPaused(name: String, paused: Boolean) =
        saveConfig { c -> c.copy(pairs = c.pairs.map { if (it.name == name) it.copy(paused = paused) else it }) }

    fun setUploadFolder(folder: String) = saveConfig { it.copy(uploadFolder = folder.trim('/')) }

    fun savePair(previousName: String?, pair: SyncPair) {
        saveConfig { c ->
            val others = c.pairs.filter { it.name != previousName && it.name != pair.name }
            c.copy(pairs = (others + pair).sortedBy { it.name.lowercase() })
        }
        if (previousName != null && previousName != pair.name) {
            store.stateDir(previousName).renameTo(store.stateDir(pair.name))
            _conflicts.update { it - previousName }
        }
        scope.launch { findConflicts(pair) }
        if (!pair.paused) syncNow(pair.name)
    }

    /** Forgets a pair; its files stay on both sides. */
    fun removePair(name: String) {
        saveConfig { c -> c.copy(pairs = c.pairs.filter { it.name != name }) }
        store.stateDir(name).deleteRecursively()
        journal.forget(name)
        _conflicts.update { it - name }
    }

    /**
     * Takes over the pairs of the Navette app, paused, so that they do not sync while Navette
     * still does.
     */
    suspend fun importFromNavette(): ImportOutcome {
        accounts.awaitLoaded()
        val account = accounts.account.value ?: return ImportOutcome.NoAccount
        return when (val answer = integrations.navettePairs()) {
            Answer.Missing -> ImportOutcome.Missing
            Answer.Silent -> ImportOutcome.Silent
            Answer.SetUp -> ImportOutcome.Empty
            is Answer.Ready -> {
                val plan = planImport(answer.value, account.url, account.user, _config.value.pairs)
                if (plan.added.isNotEmpty()) saveConfig { c -> c.copy(pairs = (c.pairs + plan.added).sortedBy { it.name.lowercase() }) }
                plan.added.forEach { pair -> scope.launch { findConflicts(pair) } }
                ImportOutcome.Done(plan)
            }
        }
    }

    /** The folders inside [path] of the account, as paths relative to it. Throws when the server cannot be asked. */
    suspend fun remoteFolders(path: String): List<String> = withContext(Dispatchers.IO) {
        accounts.awaitLoaded()
        val account = accounts.account.value ?: throw IOException(context.getString(R.string.sync_no_account))
        WebDav(account.url, account.user, account.password) { true }.folders(path)
    }

    fun include(pair: SyncPair): (String) -> Boolean = { included(it, pair.hidden, pair.ignore) }

    /** The rules [include] follows for a pair, as text: equal keys, equal choices. */
    private fun filterKey(pair: SyncPair) = (listOf(if (pair.hidden) "hidden" else "visible") + pair.ignore).joinToString("\n")

    /** One pair's watcher, timers and runs. */
    private inner class Worker(val pair: SyncPair) {
        private var watcher: Watcher? = null
        private var periodic: Job? = null
        private var debounce: Job? = null
        private val running = AtomicBoolean(false)
        @Volatile private var dirty = false

        fun start() {
            watcher = Watcher(File(pair.local), include(pair)) { changed() }.also { it.start() }
            periodic = scope.launch {
                while (isActive) {
                    delay(pair.interval * 1000L)
                    request(0)
                }
            }
            request(0)
        }

        fun stop() {
            watcher?.stop()
            periodic?.cancel()
            debounce?.cancel()
        }

        private fun changed() {
            if (running.get()) dirty = true else request(3) // let a burst of saves settle first
        }

        @Synchronized
        fun request(seconds: Int, force: Boolean = false) {
            debounce?.cancel()
            debounce = scope.launch {
                delay(seconds * 1000L)
                scope.launch { runSync(force) } // not cancelled by the next request
            }
        }

        private suspend fun runSync(force: Boolean) {
            if (!running.compareAndSet(false, true)) {
                dirty = true
                return
            }
            try {
                accounts.awaitLoaded()
                sync(force)
            } catch (failure: Exception) {
                setStatus(pair.name) { it.copy(state = PairStatus.State.Error, error = failure.message ?: failure.toString()) }
            } finally {
                running.set(false)
            }
            if (dirty) {
                // Files written by the sync itself show up as changes; another run settles them.
                dirty = false
                request(3)
            }
        }

        private fun sync(force: Boolean) {
            val name = pair.name
            val account = accounts.account.value
            if (account == null) {
                setStatus(name) { it.copy(state = PairStatus.State.Error, error = context.getString(R.string.sync_no_account)) }
                return
            }
            if (!_online.value) {
                setStatus(name) { it.copy(state = PairStatus.State.Offline) }
                return
            }
            val stateDir = store.stateDir(name)
            val url = urlFor(account.url, pair.remote)
            val remote = WebDav(url, account.user, account.password, include(pair))
                .apply { useListingCache(File(stateDir, "listing.json"), filterKey(pair)) }
            val report = local.navette.sync.run(File(pair.local), stateDir, remote, Options(
                include = include(pair),
                allowMassDelete = force,
                identity = pair.local + "\n" + url.trimEnd('/'),
                trash = { file, path -> trash.move(name, file, path) },
                progress = { p ->
                    p.event?.let { journal.add(name, listOf(it)) } // live, file by file
                    setStatus(name) {
                        it.copy(state = if (p.phase == Progress.Phase.Listing) PairStatus.State.Listing else PairStatus.State.Syncing,
                            done = p.done, total = p.total, path = p.path, bytes = p.bytes, size = p.size, action = p.action)
                    }
                },
            ))
            journal.add(name, report.notices.map { Event(Event.Kind.Info, "", it) })
            // Symbolic links are left out on every run: each goes in the log once.
            synchronized(loggedLinks) {
                val logged = loggedLinks[name].orEmpty()
                journal.add(name, report.links.filter { it !in logged }.map { Event(Event.Kind.Info, it, "symbolic link, not synced") })
                if (report.error.isEmpty() || report.links.isNotEmpty()) loggedLinks[name] = report.links.toList()
            }
            findConflicts(pair)
            setStatus(name) {
                when {
                    report.massDelete -> it.copy(state = PairStatus.State.Stopped, error = report.error)
                    report.error.isNotEmpty() -> it.copy(state = PairStatus.State.Error, error = report.error)
                    else -> it.copy(state = PairStatus.State.Idle, error = "", lastSync = System.currentTimeMillis())
                }.copy(done = 0, total = 0, path = "", bytes = 0, size = 0, action = Progress.Action.None)
            }
            if (report.error.isNotEmpty() && !report.massDelete && pair.interval > 30) request(30)
        }
    }

    internal companion object {
        const val TAG = "FolderSync"
    }
}

/** What "Import from Navette" did. */
sealed interface ImportOutcome {
    /** Navette is not installed, or not the real one. */
    data object Missing : ImportOutcome

    /** Navette did not answer: a version from before the import. */
    data object Silent : ImportOutcome

    /** Navette has no account set up, so nothing to take. */
    data object Empty : ImportOutcome

    /** Escale has no WebDAV account to sync with. */
    data object NoAccount : ImportOutcome
    data class Done(val plan: ImportPlan) : ImportOutcome
}
