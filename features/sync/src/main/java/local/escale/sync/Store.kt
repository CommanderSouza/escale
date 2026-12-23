// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** sync/pairs.json in Escale's files: the pairs and the upload folder. No login: that is the WebDAV account's. */
internal class Store(private val dir: File) {
    private val file get() = File(dir, "pairs.json")

    fun load(): SyncConfig {
        val file = file
        if (!file.exists()) return SyncConfig()
        return runCatching { parse(file.readText()) }.getOrDefault(SyncConfig())
    }

    fun save(config: SyncConfig) {
        dir.mkdirs()
        val temp = File(dir, "pairs.json.tmp")
        temp.writeText(write(config))
        temp.renameTo(file)
    }

    /** Each pair's hashes, ETags, base copies and listing cache. */
    fun stateDir(name: String) = File(dir, "state/$name")

    companion object {
        fun parse(text: String): SyncConfig {
            val root = JSONObject(text)
            val pairs = root.optJSONArray("pairs") ?: JSONArray()
            return SyncConfig(
                (0 until pairs.length()).map { pairs.getJSONObject(it) }.map {
                    val ignore = it.optJSONArray("ignore") ?: JSONArray()
                    SyncPair(
                        name = it.getString("name"),
                        local = it.getString("local"),
                        remote = it.getString("remote"),
                        interval = it.optInt("interval", 120),
                        hidden = it.optBoolean("hidden", false),
                        ignore = (0 until ignore.length()).map { i -> ignore.getString(i) },
                        paused = it.optBoolean("paused", false),
                    )
                },
                root.optString("uploadFolder", SyncConfig().uploadFolder),
            )
        }

        fun write(config: SyncConfig): String {
            val root = JSONObject()
            root.put("pairs", JSONArray(config.pairs.map {
                JSONObject().put("name", it.name).put("local", it.local).put("remote", it.remote)
                    .put("interval", it.interval).put("hidden", it.hidden).put("ignore", JSONArray(it.ignore))
                    .put("paused", it.paused)
            }))
            root.put("uploadFolder", config.uploadFolder)
            return root.toString(2)
        }
    }
}
