// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** What is on the phone of a list. */
@Serializable
data class ListState(
    val url: String,
    val names: Int = 0,
    /** When it was last fetched or found unchanged, in milliseconds since 1970. */
    val checked: Long = 0,
    val etag: String? = null,
    val failed: Boolean = false,
)

/** Fetches the lists and compiles them, in the launcher's process. */
internal class Lists(private val store: NetworkStore, private val fetch: (String, String?) -> Fetched = ::fetch) {
    private val index = File(store.lists, "index.json")
    private val format = MapSerializer(String.serializer(), ListState.serializer())
    private val mutable = MutableStateFlow(read())
    private val busy = MutableStateFlow(emptySet<String>())
    private val one = Mutex()

    val states: StateFlow<Map<String, ListState>> = mutable.asStateFlow()
    val loading: StateFlow<Set<String>> = busy.asStateFlow()

    private fun read(): Map<String, ListState> =
        runCatching { NetworkStore.json.decodeFromString(format, index.readText()) }.getOrDefault(emptyMap())

    /**
     * Fetches the lists that are on: those that are missing, or all of them. True when a file changed.
     * A list that cannot be fetched keeps what it had.
     */
    suspend fun refresh(sources: List<ListSource>, all: Boolean): Boolean = one.withLock {
        withContext(Dispatchers.IO) {
            store.lists.mkdirs()
            var changed = false
            for (source in sources.filter { it.enabled }) {
                val old = mutable.value[source.id]?.takeIf { it.url == source.url && store.listFile(source.id).exists() }
                if (old != null && !all && !old.failed) continue
                busy.update { it + source.id }
                val new = try {
                    val fetched = fetch(source.url, old?.etag)
                    if (fetched.body == null && old != null) old.copy(checked = System.currentTimeMillis(), failed = false)
                    else {
                        val body = fetched.body ?: throw IOException("Empty answer")
                        val names = body.bufferedReader().use { BlockList.compile(it, store.listFile(source.id)) }
                        // A login page or an error in place of a list.
                        if (names == 0) store.listFile(source.id).delete()
                        changed = true
                        ListState(source.url, names, System.currentTimeMillis(), fetched.etag, failed = names == 0)
                    }
                } catch (e: IOException) {
                    Log.w("NetworkLists", "Cannot fetch ${source.url}", e)
                    (old ?: ListState(source.url)).copy(failed = true)
                } finally {
                    busy.update { it - source.id }
                }
                mutable.update { it + (source.id to new) }
            }
            // What belongs to no list any more.
            val known = sources.map { it.id }.toSet()
            for (id in mutable.value.keys - known) store.listFile(id).delete()
            mutable.update { it.filterKeys { id -> id in known } }
            NetworkStore.replace(index) { it.writeText(NetworkStore.json.encodeToString(format, mutable.value)) }
            changed
        }
    }
}

/** A list's text, or no body when it is still the one with the same etag. */
internal class Fetched(val body: InputStream?, val etag: String?)

private const val MOST = 64L * 1024 * 1024

private fun fetch(address: String, etag: String?): Fetched {
    val connection = URL(address).openConnection() as? HttpURLConnection ?: throw IOException("No web address")
    connection.connectTimeout = 20_000
    connection.readTimeout = 30_000
    if (etag != null) connection.setRequestProperty("If-None-Match", etag)
    return when (val status = connection.responseCode) {
        HttpURLConnection.HTTP_NOT_MODIFIED -> Fetched(null, etag)
        HttpURLConnection.HTTP_OK -> Fetched(Limited(connection.inputStream), connection.getHeaderField("ETag"))
        else -> throw IOException("HTTP $status")
    }
}

/** Gives up on an answer that is far too long for a list. */
private class Limited(source: InputStream) : FilterInputStream(source) {
    private var left = MOST

    private fun take(count: Int): Int {
        if (count > 0) left -= count
        if (left < 0) throw IOException("Too long")
        return count
    }

    override fun read(): Int = super.read().also { if (it >= 0) take(1) }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = take(super.read(buffer, offset, length))
}

/** Looks for newer lists once a day, on Wi-Fi. */
internal class ListWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters), KoinComponent {
    private val network: Network by inject()

    override suspend fun doWork(): Result {
        network.refreshLists(all = true)
        return Result.success()
    }

    companion object {
        private const val NAME = "network-lists"

        fun schedule(context: Context, on: Boolean) {
            val manager = WorkManager.getInstance(context)
            if (!on) {
                manager.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<ListWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()).build()
            manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
