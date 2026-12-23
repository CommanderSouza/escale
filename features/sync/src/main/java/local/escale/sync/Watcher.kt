// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import android.os.FileObserver
import java.io.File

/**
 * Watches a folder and every folder below it (FileObserver watches one folder only), calling
 * [changed] when anything is created, written, moved or deleted. New subfolders are watched as
 * they appear. From Navette's Watcher.
 */
internal class Watcher(private val root: File, private val include: (String) -> Boolean, private val changed: () -> Unit) {
    private val observers = mutableMapOf<String, FileObserver>()

    private val mask = FileObserver.CLOSE_WRITE or FileObserver.CREATE or FileObserver.DELETE or
        FileObserver.MOVED_FROM or FileObserver.MOVED_TO or FileObserver.DELETE_SELF or FileObserver.MOVE_SELF

    @Synchronized
    fun start() {
        watch(root, "")
    }

    @Synchronized
    fun stop() {
        observers.values.forEach { it.stopWatching() }
        observers.clear()
    }

    private fun watch(folder: File, prefix: String) {
        if (prefix in observers) return
        // The String form, as the File one needs Android 10.
        @Suppress("DEPRECATION")
        val observer = object : FileObserver(folder.path, mask) {
            override fun onEvent(event: Int, path: String?) = handle(folder, prefix, event, path)
        }
        observers[prefix] = observer
        observer.startWatching()
        folder.listFiles()?.filter { it.isDirectory }?.forEach { child ->
            val relative = prefix + child.name + "/"
            if (include(relative)) watch(child, relative)
        }
    }

    @Synchronized
    private fun handle(folder: File, prefix: String, event: Int, name: String?) {
        val kind = event and FileObserver.ALL_EVENTS
        if (kind == FileObserver.DELETE_SELF || kind == FileObserver.MOVE_SELF) {
            observers.remove(prefix)?.stopWatching()
            if (prefix.isNotEmpty()) changed()
            return
        }
        if (name == null) return
        val child = File(folder, name)
        val isFolder = child.isDirectory
        val relative = prefix + name + if (isFolder) "/" else ""
        if (!include(relative)) return
        if (isFolder && (kind == FileObserver.CREATE || kind == FileObserver.MOVED_TO)) watch(child, relative)
        if (isFolder && kind == FileObserver.CREATE) return // empty until files arrive in it
        changed()
    }
}

/**
 * Files deleted on the server leave this phone through the sync trash, in Escale's folder on
 * shared storage (Android/data/local.escale.android/files/Trash), kept for 30 days.
 */
internal class Trash(private val folder: File?) {
    fun move(pair: String, file: File, path: String): Boolean {
        if (folder == null || !file.exists()) return false
        val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss"))
        val target = File(folder, "$stamp/$pair/$path")
        target.parentFile?.mkdirs()
        if (file.renameTo(target)) return true
        return runCatching { file.copyTo(target, overwrite = true); file.delete() }.getOrDefault(false)
    }

    fun purge() {
        val limit = System.currentTimeMillis() - DAYS * 24 * 3600 * 1000
        folder?.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.deleteRecursively() }
    }

    private companion object {
        const val DAYS = 30L
    }
}
