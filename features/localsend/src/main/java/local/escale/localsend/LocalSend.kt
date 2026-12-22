package local.escale.localsend

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import de.mm20.launcher2.preferences.localsend.LocalSendSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import local.escale.localsend.core.Client
import local.escale.localsend.core.DEFAULT_PORT
import local.escale.localsend.core.DeviceInfo
import local.escale.localsend.core.Discovery
import local.escale.localsend.core.FileInfo
import local.escale.localsend.core.Identity
import local.escale.localsend.core.Offer
import local.escale.localsend.core.Peer
import local.escale.localsend.core.Receiver
import local.escale.localsend.core.SendResult
import local.escale.localsend.core.Server
import local.escale.localsend.core.Sink
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import local.escale.theme.ThemePublisher

/**
 * LocalSend inside Escale: receives files while [LocalSendService] runs, and sends to the devices
 * it has met. The protocol itself is in `core`, which knows nothing of Android.
 */
class LocalSend(private val context: Context, private val settings: LocalSendSettings, themes: ThemePublisher) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val notes = Notifications(context, themes)
    private val downloads = Downloads(context)

    // Not in the files that are backed up: a restored phone must not answer to this one's name.
    private val identity by lazy { Identity.load(File(context.noBackupFilesDir, "localsend")) }
    private val client by lazy { Client(identity, ::info) }
    @Volatile private var alias = Build.MODEL.orEmpty()

    private val _peers = MutableStateFlow<Map<String, Peer>>(emptyMap())

    /** The devices around, by name. */
    val peers: StateFlow<Map<String, Peer>> = _peers

    private val _error = MutableStateFlow<String?>(null)

    /** Why nothing can be received, or null. */
    val error: StateFlow<String?> = _error

    private var server: Server? = null
    private var discovery: Discovery? = null

    /** The name this device goes by. */
    val name: Flow<String> = settings.alias.map { it.ifEmpty { Build.MODEL.orEmpty() } }

    private fun info() = DeviceInfo(alias, deviceModel = Build.MANUFACTURER, deviceType = "mobile", fingerprint = identity.fingerprint)

    // ---- Called by the service ----

    /** Starting, stopping and network changes, one after the other in the order they came. */
    private fun control(what: suspend () -> Unit) { inOrder.launch { turn.withLock { what() } } }
    private val inOrder = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val turn = Mutex()

    fun start() {
        control {
            alias = name.first()
            if (server != null) return@control
            try {
                server = Server(identity, ::info, Inbox()).apply { start(DEFAULT_PORT) }
                _error.value = null
            } catch (e: IOException) {
                Log.w(TAG, "Cannot listen", e)
                server = null
                // The usual reason: the LocalSend app has the port.
                _error.value = context.getString(R.string.localsend_port_taken, DEFAULT_PORT)
            }
            discovery = Discovery(identity, client, ::info) { met(it) }.apply { start() }
        }
    }

    fun stop() = control {
        discovery?.stop()
        server?.stop()
        discovery = null
        server = null
        _peers.value = emptyMap()
    }

    /** The phone is on another network: nobody met before is known to be here. */
    fun networkChanged() = control {
        _peers.value = emptyMap()
        discovery?.start()
    }

    fun announce() = control { discovery?.announce() }

    /** Takes the name chosen in the settings, and tells the others. */
    fun rename(alias: String) {
        settings.setAlias(alias)
        control {
            this.alias = settings.alias.first { it == alias.trim() }.ifEmpty { Build.MODEL.orEmpty() }
            discovery?.announce()
        }
    }

    // ---- Sending ----

    /** Calls for devices again, and drops those that no longer answer. */
    fun refresh() {
        announce()
        for (peer in _peers.value.values) scope.launch {
            val now = client.register(peer.host, peer.port, peer.fingerprint)
            if (now != null) met(now) else _peers.update { if (it[peer.fingerprint] == peer) it - peer.fingerprint else it }
        }
    }

    private fun met(peer: Peer) = _peers.update { it + (peer.fingerprint to peer) }

    private val sending = ConcurrentHashMap<Int, Client.Transfer>()

    /** Sends what was [shared] in the background, with the progress in a notification. */
    fun send(peer: Peer, shared: Shared) {
        val items = shared.items
        val id = notes.nextId()
        val transfer = client.Transfer(peer, items)
        sending[id] = transfer
        notes.waiting(id, peer)
        scope.launch {
            val result = awake {
                transfer.run { sent, total -> notes.sending(id, peer, items.size, sent, total) }
            }
            shared.close()
            sending -= id
            transfer.error?.let { if (result != SendResult.Cancelled) Log.w(TAG, "Sending failed", it) }
            notes.sent(id, peer, items.size, result)
        }
    }

    fun cancelSending(id: Int) {
        scope.launch { sending[id]?.cancel() }
    }

    // ---- Receiving ----

    private val questions = ConcurrentHashMap<String, CompletableFuture<Set<String>>>()
    private val asked = ConcurrentHashMap<String, Offer>()

    fun answer(sessionId: String, accept: Boolean) {
        val offer = asked.remove(sessionId)
        questions.remove(sessionId)?.complete(if (accept && offer != null) offer.files.map { it.id }.toSet() else emptySet())
        notes.answered(sessionId)
    }

    fun cancelReceiving(sessionId: String) = control { server?.cancel(sessionId) }

    private inner class Inbox : Receiver {
        private val progress = ConcurrentHashMap<String, Progress>()

        override fun seen(peer: Peer) = met(peer)
        override fun message(sender: Peer, text: String) { met(sender); notes.message(sender, text) }

        override fun offered(offer: Offer): CompletableFuture<Set<String>> {
            met(offer.sender)
            val answer = CompletableFuture<Set<String>>()
            asked[offer.sessionId] = offer
            questions[offer.sessionId] = answer
            notes.ask(offer)
            return answer
        }

        override fun withdrawn(offer: Offer) {
            asked -= offer.sessionId
            questions -= offer.sessionId
            notes.answered(offer.sessionId)
        }

        override fun open(offer: Offer, file: FileInfo): Sink {
            val state = progress.getOrPut(offer.sessionId) { Progress(offer) }
            val target = downloads.create(file)
            return object : Sink {
                override fun write(bytes: ByteArray, count: Int) {
                    target.stream.write(bytes, 0, count)
                    state.add(count)
                }

                override fun done() {
                    val uri = target.finish()
                    synchronized(state.saved) { state.saved += Saved(uri, file) }
                }

                override fun failed() = target.discard()
            }
        }

        override fun finished(offer: Offer, received: List<FileInfo>, cancelled: Boolean) {
            val state = progress.remove(offer.sessionId)
            state?.lock?.let { if (it.isHeld) it.release() }
            notes.received(offer, state?.saved?.let { synchronized(it) { it.toList() } }.orEmpty())
        }

        override fun cancelled(sessionId: String, host: String) = sending.values.forEach { it.cancelledBy(sessionId, host) }
    }

    class Saved(val uri: Uri, val file: FileInfo)

    private inner class Progress(private val offer: Offer) {
        val saved = ArrayList<Saved>()
        val lock = wakeLock()
        private val total = offer.files.sumOf { it.size }
        private val done = java.util.concurrent.atomic.AtomicLong()
        fun add(count: Int) = notes.receiving(offer, done.addAndGet(count.toLong()), total)
    }

    /** Keeps the processor on during a transfer, for an hour at most. */
    private fun wakeLock(): PowerManager.WakeLock =
        context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "escale:localsend")
            .apply { setReferenceCounted(false); acquire(60 * 60 * 1000L) }

    private inline fun <T> awake(what: () -> T): T {
        val lock = wakeLock()
        try { return what() } finally { if (lock.isHeld) lock.release() }
    }

    // ---- The service ----

    private val service get() = Intent(context, LocalSendService::class.java)

    /**
     * Runs the service when the setting says so. The system refuses to start one from the background,
     * so this is called whenever an activity comes to the front, and at boot.
     */
    fun ensureRunning() {
        if (LocalSendService.running) return
        scope.launch {
            if (!settings.enabled.first()) return@launch
            try {
                ContextCompat.startForegroundService(context, service)
            } catch (e: IllegalStateException) {
                Log.i(TAG, "Not allowed to start now", e)
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        settings.setEnabled(enabled)
        if (enabled) ContextCompat.startForegroundService(context, service) else context.stopService(service)
    }

    internal companion object {
        const val TAG = "LocalSend"
    }
}
