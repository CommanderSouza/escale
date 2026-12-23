// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import local.navette.sync.Event
import org.json.JSONObject
import java.io.File

/** The activity log: sync/log.jsonl in Escale's files, the newest entries also in memory. From Navette's Journal. */
class Journal internal constructor(private val file: File) {
    private var next = 0L // a unique id per entry, for the lists
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries

    /** The last [count] files that were synced, each once, the newest first. */
    fun recentFiles(count: Int): Flow<List<LogEntry>> = entries.map { recentFiles(it, count) }.distinctUntilChanged()

    @Synchronized
    internal fun load() {
        if (!file.exists()) return
        val read = file.readLines().takeLast(KEEP).mapNotNull { line ->
            runCatching {
                val o = JSONObject(line)
                LogEntry(next++, o.getLong("time"), o.getString("pair"), Event.Kind.of(o.getString("kind")), o.optString("path"),
                    o.optString("detail"), o.optBoolean("created"))
            }.getOrNull()
        }
        _entries.update { (read + it).takeLast(KEEP) }
    }

    @Synchronized
    fun add(pair: String, events: List<Event>) {
        if (events.isEmpty()) return
        val now = System.currentTimeMillis()
        val added = events.map { LogEntry(next++, now, pair, it.kind, it.path, it.detail, it.created) }
        file.parentFile?.mkdirs()
        file.appendText(added.joinToString("") {
            JSONObject().put("time", it.time).put("pair", it.pair).put("kind", it.kind.label).put("path", it.path)
                .put("detail", it.detail).put("created", it.created).toString() + "\n"
        })
        _entries.update { (it + added).takeLast(KEEP) }
        // Keep the file from growing without end: trim it back when it doubles.
        if (file.length() > 2_000_000) {
            file.writeText(file.readLines().takeLast(KEEP).joinToString("\n", postfix = "\n"))
        }
    }

    @Synchronized
    fun forget(pair: String) {
        _entries.update { list -> list.filter { it.pair != pair } }
    }

    internal companion object {
        private const val KEEP = 2000

        fun recentFiles(entries: List<LogEntry>, count: Int): List<LogEntry> = entries.asReversed().asSequence()
            .filter { it.path.isNotEmpty() && it.kind != Event.Kind.Error && it.kind != Event.Kind.Info }
            .distinctBy { it.pair to it.path }.take(count).toList()
    }
}
