// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.os.PowerManager
import android.util.AtomicFile
import android.util.Log
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import de.mm20.launcher2.backup.Backupable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import local.escale.ntfy.core.Action
import local.escale.ntfy.core.Cursor
import local.escale.ntfy.core.Inbox
import local.escale.ntfy.core.Login
import local.escale.ntfy.core.Message
import local.escale.ntfy.core.Settings
import local.escale.ntfy.core.Topic
import local.escale.ntfy.core.Wire
import local.escale.ntfy.core.isWebLink
import local.escale.secrets.Secrets
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** How the connection to a server is. */
sealed interface Connection {
    data object Connecting : Connection
    data object Connected : Connection

    /** There is none, and it is tried again later. [status] is the server's answer, if it gave one. */
    data class Broken(val status: Int?) : Connection
}

/** Why a topic could not be added, or a text not be sent. */
enum class Problem { Address, NoConnection, NoServer, Login, Refused }

/** The topics, their messages, and the servers they come from. */
class Ntfy internal constructor(
    private val context: Context,
    private val notifications: Notifications,
    private val client: Client = Client(),
) : Backupable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val folder = File(context.filesDir, "ntfy")
    private val writing = Mutex()

    /** Null until read from the disk. */
    private val _settings = MutableStateFlow<Settings?>(null)
    val settings: StateFlow<Settings?> = _settings.asStateFlow()
    private val _inbox = MutableStateFlow<Inbox?>(null)
    val inbox: StateFlow<Inbox?> = _inbox.asStateFlow()

    /** By the server's address; empty while nothing is kept open. */
    private val _connections = MutableStateFlow<Map<String, Connection>>(emptyMap())
    val connections: StateFlow<Map<String, Connection>> = _connections.asStateFlow()

    private val _arrived = MutableSharedFlow<Message>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Each new message of a topic, muted ones too. */
    val arrived: SharedFlow<Message> = _arrived

    init {
        scope.launch {
            folder.mkdirs()
            _inbox.value = read<Inbox>(INBOX) ?: Inbox()
            _settings.value = read<Settings>(SETTINGS) ?: Settings()
            settings.filterNotNull().map { it.active to it.instant }.distinctUntilChanged().collect { (active, instant) ->
                schedule(active)
                if (active && instant) ensureRunning() else context.stopService(Intent(context, NtfyService::class.java))
            }
        }
    }

    /** Starts the service if it should run. It may not be allowed from the background; then [NtfyWorker] steps in. */
    internal suspend fun ensureRunning() {
        val settings = settings.filterNotNull().first()
        if (!settings.active || !settings.instant || NtfyService.running) return
        try {
            ContextCompat.startForegroundService(context, Intent(context, NtfyService::class.java))
        } catch (e: IllegalStateException) {
            Log.i(TAG, "Not allowed to start the ntfy service now", e)
        }
    }

    private fun schedule(active: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!active) work.cancelUniqueWork(WORK)
        else work.enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<NtfyWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }

    // ---- Receiving ----

    private fun access(settings: Settings, server: String): Client.Access? =
        settings.logins[server]?.let { login -> Secrets.decrypt(login.secret)?.let { Client.Access(login.user, it) } }

    /** Keeps a connection open to each server, until cancelled. */
    internal suspend fun listen() = try {
        // Another network, or another set of topics, needs new connections.
        combine(settings.filterNotNull().map { it.copy(topics = it.topics.map { topic -> Topic(topic.server, topic.name) }) }.distinctUntilChanged(), networks()) { settings, network -> settings to network }
            .collectLatest { (settings, network) ->
                val servers = settings.topics.groupBy { it.server }
                _connections.value = servers.mapValues { if (network == null) Connection.Broken(null) else Connection.Connecting }
                if (network != null) coroutineScope {
                    for ((server, topics) in servers) launch { listen(server, topics, access(settings, server)) }
                }
            }
    } finally {
        _connections.value = emptyMap()
    }

    private suspend fun listen(server: String, topics: List<Topic>, access: Client.Access?) {
        val wake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "escale:ntfy").apply { setReferenceCounted(false) }
        var failures = 0
        while (true) {
            _connections.update { it + (server to Connection.Connecting) }
            try {
                client.listen(server, topics, inbox.filterNotNull().first().cursors[server], access) { event ->
                    // The phone may be asleep but for this; long enough to show and save a message.
                    if (event.event == Message.MESSAGE) wake.acquire(10_000)
                    if (event.event == Message.OPEN) {
                        failures = 0
                        _connections.update { it + (server to Connection.Connected) }
                    }
                    receive(server, event)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // IOException, or what a server says that nobody expects
                Log.i(TAG, "No connection to an ntfy server: ${e.javaClass.simpleName}")
                _connections.update { it + (server to Connection.Broken((e as? RefusedException)?.status)) }
            }
            delay(Wire.pause(failures++))
        }
    }

    /** The network in use, null without one. */
    private fun networks(): Flow<Network?> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(network)
            }

            override fun onLost(network: Network) {
                trySend(null)
            }
        }
        trySend(connectivity.activeNetwork)
        connectivity.registerDefaultNetworkCallback(callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun receive(server: String, event: Message) {
        val settings = _settings.value ?: return
        lateinit var received: Inbox.Received
        change { it.receive(server, event).also { result -> received = result }.inbox }
        for (message in received.gone) notifications.cancel(message)
        val message = received.new ?: return
        val topic = settings.topics.find { it.id == message.topicId } ?: return
        _arrived.tryEmit(message)
        if (!topic.announces(message)) return notifications.cancel(message)
        notifications.show(message, topic)
        // Not waited for: the message matters more than its picture.
        message.icon?.takeIf(::isWebLink)?.let { address -> scope.launch { icon(address)?.let { notifications.addIcon(message, topic, it) } } }
    }

    /** Most messages of a topic come with the same few icons. */
    private val icons = LruCache<String, Bitmap>(16)

    private suspend fun icon(address: String): Bitmap? = icons[address] ?: try {
        client.picture(address)?.let(::decodeIcon)?.also { icons.put(address, it) }
    } catch (e: IOException) {
        Log.i(TAG, "No icon for a message: ${e.javaClass.simpleName}")
        null
    } catch (_: IllegalArgumentException) { // an address that cannot be
        null
    }

    /** Asks once for what is new on the servers there is no connection to. */
    internal suspend fun catchUp() {
        val settings = settings.filterNotNull().first()
        if (!settings.active) return
        for ((server, topics) in settings.topics.groupBy { it.server }) {
            if (connections.value[server] == Connection.Connected) continue
            try {
                // Restored from a backup, there are topics but no cursor yet; then only what is new from now on counts.
                val cursor = inbox.filterNotNull().first().cursors[server]
                val messages = client.poll(server, topics, cursor, access(settings, server))
                if (cursor == null) change { it.fill(server, messages, now()) } else messages.forEach { receive(server, it) }
            } catch (e: IOException) {
                Log.i(TAG, "Could not ask an ntfy server: ${e.javaClass.simpleName}")
            }
        }
    }

    // ---- Changing ----

    fun setEnabled(on: Boolean) = set { it.copy(enabled = on) }

    fun setInstant(on: Boolean) = set { it.copy(instant = on) }

    /**
     * Adds the topic once its server lets it be read, or changes the login of its server. A [user] without a
     * [secret], or neither, is no login. Answers with what went wrong.
     *
     * [server] may also be the topic's whole address. Then [name] is what to call it here, if there is no [label].
     */
    suspend fun add(server: String, name: String, user: String, secret: String, label: String = ""): Problem? {
        val asked = Topic.parse(server, name)
        val whole = Topic.parse("", server).takeIf { '/' in server.substringAfter("://").trimEnd('/') }?.copy(label = label.ifBlank { name }.trim())
        val topic = if (asked != null) {
            // A server can also be at such an address.
            val there = attempt { if (!client.isServer(asked.server)) return if (whole == null) Problem.NoServer else add(whole, user, secret) }
            if (there != null) return there
            asked.copy(label = label.trim())
        } else whole ?: return Problem.Address
        return add(topic, user, secret)
    }

    private suspend fun add(topic: Topic, user: String, secret: String): Problem? {
        val before = settings.filterNotNull().first()
        val login = if (secret.isEmpty()) before.logins[topic.server] else Login(user.trim(), Secrets.encrypt(secret))
        val access = if (secret.isEmpty()) access(before, topic.server) else Client.Access(user.trim(), secret)
        return attempt {
            if (!client.isServer(topic.server)) return Problem.NoServer
            val old = client.poll(topic.server, listOf(topic), null, access)
            change { it.fill(topic.server, old, now()) }
            set { settings ->
                val known = settings.topics.find { it.id == topic.id }?.let { if (topic.label.isEmpty()) it else it.copy(label = topic.label) } ?: topic
                settings.with(known).copy(enabled = true, logins = if (login == null) settings.logins else settings.logins + (topic.server to login))
            }
        }
    }

    fun update(topic: Topic) = set { settings -> if (settings.topics.any { it.id == topic.id }) settings.with(topic) else settings }

    fun remove(topic: Topic) {
        for (message in _inbox.value?.of(topic).orEmpty()) notifications.cancel(message)
        set { it.without(topic) }
        change { it.only(_settings.value?.topics.orEmpty()) }
    }

    /** Everything in [topic] has been seen. */
    fun markRead(topic: Topic) {
        for (message in _inbox.value?.of(topic).orEmpty()) if (!message.read) notifications.cancel(message)
        change { it.read(topic) }
    }

    fun delete(message: Message) {
        notifications.cancel(message)
        change { it.without(message) }
    }

    fun clear(topic: Topic) {
        for (message in _inbox.value?.of(topic).orEmpty()) notifications.cancel(message)
        change { it.without(topic) }
    }

    suspend fun send(topic: Topic, text: String): Problem? = attempt { client.send(topic, text, access(settings.filterNotNull().first(), topic.server)) }

    /** Does what an "http" button of a message asks for. */
    suspend fun act(action: Action): Problem? = attempt { client.act(action) }

    private inline fun attempt(block: () -> Unit): Problem? = try {
        block()
        null
    } catch (e: RefusedException) {
        if (e.needsLogin) Problem.Login else Problem.Refused
    } catch (e: IOException) {
        Log.i(TAG, "No connection: ${e.javaClass.simpleName}")
        Problem.NoConnection
    } catch (e: IllegalArgumentException) { // an address or header that cannot be
        Problem.Address
    }

    private fun now() = System.currentTimeMillis() / 1000

    // ---- Files ----

    private fun set(change: (Settings) -> Settings) {
        _settings.update { it?.let(change) }
        scope.launch { write(SETTINGS) { _settings.value?.let { Wire.json.encodeToString(it) } } }
    }

    /** Synchronized, as messages come from several servers at once and each must be told apart from those before. */
    @Synchronized
    private fun change(change: (Inbox) -> Inbox) {
        val before = _inbox.value ?: Inbox()
        val after = change(before)
        if (after == before) return
        _inbox.value = after
        scope.launch { write(INBOX) { _inbox.value?.let { Wire.json.encodeToString(it) } } }
    }

    /** Writes what there is by then. */
    private suspend fun write(name: String, text: () -> String?) = writing.withLock {
        val file = AtomicFile(File(folder, name))
        val bytes = text()?.toByteArray() ?: return@withLock
        try {
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                file.finishWrite(stream)
            } catch (e: IOException) {
                file.failWrite(stream)
                throw e
            }
        } catch (e: IOException) {
            Log.e(TAG, "Could not write $name", e)
        }
    }

    private inline fun <reified T> read(name: String): T? =
        runCatching { Wire.json.decodeFromString<T>(AtomicFile(File(folder, name)).readFully().decodeToString()) }.getOrNull()

    /** The topics; the logins only open on this phone, and messages are not worth keeping. */
    override suspend fun backup(toDir: File) {
        val settings = settings.filterNotNull().first()
        withContext(Dispatchers.IO) { File(toDir, BACKUP).writeText(Wire.json.encodeToString(settings)) }
    }

    override suspend fun restore(fromDir: File) {
        settings.filterNotNull().first()
        val file = File(fromDir, BACKUP)
        if (!file.exists()) return // from before ntfy, or from Kvaesitso
        val restored = withContext(Dispatchers.IO) { runCatching { Wire.json.decodeFromString<Settings>(file.readText()) } }.getOrNull() ?: return
        set { restored }
        change { it.only(restored.topics) }
    }

    private companion object {
        const val TAG = "Escale"
        const val WORK = "ntfy"
        const val SETTINGS = "settings.json"
        const val INBOX = "inbox.json"
        const val BACKUP = "ntfy.0000"
    }
}
