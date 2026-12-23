// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.webdav

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The one WebDAV account of file search: its login, kept encrypted, and how its server is searched.
 * A server that answers SEARCH is asked directly; for any other, the names are kept in an index
 * in the cache, renewed in the background when it is older than [INDEX_AGE].
 */
class WebDav(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val client by lazy { WebDavApi.createClient() }

    private val _account = MutableStateFlow<WebDavAccount?>(null)
    /** Null when there is no account, or until it is read. */
    val account: StateFlow<WebDavAccount?> = _account.asStateFlow()
    private val _showInFiles = MutableStateFlow(false)
    /** Whether the folder shows in Android's Files app and file pickers, through the shares provider. */
    val showInFiles: StateFlow<Boolean> = _showInFiles.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private var preferences: SharedPreferences? = null
    private val mutex = Mutex()

    @Volatile private var index: WebDavIndex? = null
    private var building: Deferred<WebDavIndex?>? = null
    @Volatile private var failedAt = 0L

    init {
        scope.launch {
            // The login tokens of the Nextcloud and ownCloud integrations, which WebDAV replaced.
            context.deleteSharedPreferences("nextcloud")
            context.deleteSharedPreferences("owncloud")
            _account.value = read()
            _loaded.value = true
        }
    }

    /** Opening encrypted preferences takes a key from the keystore, which can be slow: never on the main thread. */
    private fun prefs(): SharedPreferences = preferences ?: try {
        create()
    } catch (e: Exception) {
        // A key that no longer opens the file, as after a restore on another phone.
        Log.w(TAG, "Could not open the WebDAV login, starting over", e)
        context.deleteSharedPreferences(FILE)
        create()
    }.also { preferences = it }

    private fun create(): SharedPreferences {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            context, FILE, key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private fun read(): WebDavAccount? = try {
        val prefs = prefs()
        val url = prefs.getString(KEY_URL, null)
        val user = prefs.getString(KEY_USER, null)
        val password = prefs.getString(KEY_PASSWORD, null)
        _showInFiles.value = prefs.getBoolean(KEY_FILES, true)
        if (url != null && user != null && password != null) WebDavAccount(url, user, password) else null
    } catch (e: Exception) {
        Log.w(TAG, "Could not read the WebDAV login", e)
        null
    }

    /** Checks the folder and the login without saving them. */
    suspend fun check(url: String, user: String, password: String): CheckResult {
        val address = WebDavApi.normalizeUrl(url) ?: return CheckResult.InvalidUrl
        return withContext(Dispatchers.IO) { WebDavApi.check(client, WebDavAccount(address, user, password)) }
    }

    /** Checks the account and saves it when it works. */
    suspend fun checkAndSave(url: String, user: String, password: String): CheckResult {
        val result = check(url, user, password)
        if (result != CheckResult.Ok) return result
        val account = WebDavAccount(WebDavApi.normalizeUrl(url)!!, user, password)
        // On by default for a new account; a changed login keeps the choice.
        val files = _account.value == null || _showInFiles.value
        withContext(Dispatchers.IO) {
            mutex.withLock {
                forgetIndex()
                prefs().edit(commit = true) {
                    clear()
                    putString(KEY_URL, account.url)
                    putString(KEY_USER, account.user)
                    putString(KEY_PASSWORD, account.password)
                    putBoolean(KEY_FILES, files)
                }
            }
            _showInFiles.value = files
            _account.value = account
        }
        // Find out now how the server searches, so that the first search does not wait for it.
        scope.launch { prepare(account) }
        return result
    }

    fun setShowInFiles(show: Boolean) {
        _showInFiles.value = show
        scope.launch { mutex.withLock { prefs().edit(commit = true) { putBoolean(KEY_FILES, show) } } }
    }

    /** The path of [url] inside the account folder when the folder shows in Files, else null. */
    fun documentPath(url: String): String? {
        val account = _account.value ?: return null
        if (!_showInFiles.value) return null
        return DavPath.relative(account.url, url)
    }

    /** Waits until the login is read; then [account] is current. */
    suspend fun awaitLoaded() {
        _loaded.first { it }
    }

    fun signOut() {
        _showInFiles.value = false
        _account.value = null
        scope.launch {
            mutex.withLock {
                forgetIndex()
                prefs().edit(commit = true) { clear() }
            }
        }
    }

    /** Up to [limit] files and folders whose names contain [query]. Empty when offline or without an account. */
    suspend fun search(query: String, limit: Int): List<DavEntry> = withContext(Dispatchers.IO) {
        _loaded.first { it }
        val account = _account.value ?: return@withContext emptyList()
        when (val mode = mode(account) ?: return@withContext emptyList()) {
            MODE_INDEX -> searchIndex(account, query, limit)
            else -> when (val outcome = WebDavApi.search(client, account, mode, query, limit)) {
                is SearchOutcome.Found -> outcome.entries.take(limit)
                SearchOutcome.Failed -> emptyList()
                SearchOutcome.Unsupported -> {
                    // The server changed; find out again next time.
                    setMode(account, null)
                    emptyList()
                }
            }
        }
    }

    /** Downloads the file at [url] with the account's login. Throws when it fails. */
    suspend fun download(url: String, target: File, progress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        _loaded.first { it }
        val account = _account.value ?: throw java.io.IOException("No WebDAV account")
        WebDavApi.download(client, account, url, target, progress)
    }

    /** The address SEARCH goes to, [MODE_INDEX], or null when the server could not be reached to find out. */
    private suspend fun mode(account: WebDavAccount): String? {
        mutex.withLock { prefs().getString(KEY_MODE, null) }?.let { return it }
        for (arbiter in WebDavApi.searchArbiters(account.url)) {
            when (WebDavApi.search(client, account, arbiter, "escale", 1)) {
                is SearchOutcome.Found -> return arbiter.also { setMode(account, it) }
                SearchOutcome.Failed -> return null
                SearchOutcome.Unsupported -> {}
            }
        }
        setMode(account, MODE_INDEX)
        return MODE_INDEX
    }

    private suspend fun setMode(account: WebDavAccount, mode: String?) = mutex.withLock {
        // Only for the account it was found for: it may have been replaced meanwhile.
        if (_account.value != account) return@withLock
        Log.i(TAG, "Search mode: ${mode ?: "unknown"}")
        prefs().edit(commit = true) { if (mode == null) remove(KEY_MODE) else putString(KEY_MODE, mode) }
    }

    private suspend fun prepare(account: WebDavAccount) {
        if (mode(account) == MODE_INDEX) refresh(account)
    }

    private suspend fun searchIndex(account: WebDavAccount, query: String, limit: Int): List<DavEntry> {
        val file = indexFile()
        val current = index ?: WebDavIndex.read(file)?.also { index = it }
        if (current == null) return refresh(account).await()?.search(query, limit).orEmpty()
        if (System.currentTimeMillis() - file.lastModified() > INDEX_AGE) refresh(account)
        return current.search(query, limit)
    }

    /** Builds the index in the background, once at a time, and not again soon after it failed. */
    @Synchronized
    private fun refresh(account: WebDavAccount): Deferred<WebDavIndex?> {
        building?.takeIf { it.isActive }?.let { return it }
        if (System.currentTimeMillis() - failedAt < RETRY_AFTER) return scope.async { null }
        return scope.async {
            try {
                val built = WebDavIndex(WebDavApi.walk(client, account))
                mutex.withLock {
                    if (_account.value != account) return@async null
                    indexFile().also { it.parentFile?.mkdirs() }.let { built.write(it) }
                    index = built
                }
                built
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Could not index the WebDAV folder: ${e.message}")
                failedAt = System.currentTimeMillis()
                null
            }
        }.also { building = it }
    }

    private fun forgetIndex() {
        building?.cancel()
        building = null
        index = null
        failedAt = 0
        File(context.cacheDir, INDEX_DIR).deleteRecursively()
    }

    private fun indexFile() = File(File(context.cacheDir, INDEX_DIR), "index.tsv")

    companion object {
        private const val TAG = "WebDav"

        /** Opens a file: Escale downloads it and hands it to an app. Extras: [EXTRA_URL], [EXTRA_NAME], [EXTRA_TYPE]. */
        const val ACTION_OPEN = "local.escale.action.OPEN_WEBDAV"
        const val EXTRA_URL = "url"
        const val EXTRA_NAME = "name"
        const val EXTRA_TYPE = "type"

        /** The root of the WebDAV folder in the shares provider: document ids are `webdav/<path>`. */
        const val DOCUMENT_ROOT = "webdav"
        const val FILE = "webdav"
        private const val KEY_URL = "url"
        private const val KEY_USER = "user"
        private const val KEY_PASSWORD = "password"
        private const val KEY_MODE = "mode"
        private const val KEY_FILES = "files"
        private const val MODE_INDEX = "index"
        private const val INDEX_DIR = "webdav-index"
        const val INDEX_AGE = 6 * 60 * 60 * 1000L
        private const val RETRY_AFTER = 10 * 60 * 1000L
    }
}
