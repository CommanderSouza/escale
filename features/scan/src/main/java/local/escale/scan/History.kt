package local.escale.scan

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Scanned(val code: Code, val time: Long)

/** The last codes read, newest first. Secrets are never kept, and backups leave the list out. */
class ScanHistory(context: Context) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val file = AtomicFile(File(context.noBackupFilesDir, "scans.json"))
    private val lock = Mutex()
    private val state = MutableStateFlow<List<Scanned>>(emptyList())
    val entries = state.asStateFlow()

    private val loading = scope.launch {
        val saved = try {
            json.decodeFromString<List<Scanned>>(file.readFully().decodeToString())
        } catch (_: Exception) { // none yet, or damaged
            emptyList()
        }
        state.update { now -> merge(now, saved) }
    }

    fun add(code: Code, time: Long = System.currentTimeMillis()) {
        if (!code.content.isSecret) change { merge(listOf(Scanned(code, time)), it) }
    }

    fun remove(entry: Scanned) = change { it - entry }

    fun clear() = change { emptyList() }

    private fun change(edit: (List<Scanned>) -> List<Scanned>) {
        scope.launch {
            loading.join()
            lock.withLock {
                state.update(edit)
                val out = file.startWrite()
                try {
                    out.write(json.encodeToString(state.value).toByteArray())
                    file.finishWrite(out)
                } catch (_: java.io.IOException) {
                    file.failWrite(out)
                }
            }
        }
    }

    internal companion object {
        const val LIMIT = 200
        val json = Json { ignoreUnknownKeys = true }

        /** A code read again moves to the top. */
        fun merge(newer: List<Scanned>, older: List<Scanned>) = (newer + older).distinctBy { it.code }.take(LIMIT)
    }
}
