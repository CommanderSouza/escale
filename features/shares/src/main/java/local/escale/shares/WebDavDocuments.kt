// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shares

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import de.mm20.launcher2.webdav.DavEntry
import de.mm20.launcher2.webdav.DavPath
import de.mm20.launcher2.webdav.HttpStatusException
import de.mm20.launcher2.webdav.WebDav
import de.mm20.launcher2.webdav.WebDavAccount
import de.mm20.launcher2.webdav.WebDavApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import local.escale.theme.ThemePublisher
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID

/** A row of the provider's cursor. */
internal data class DocumentRow(val id: String, val name: String, val type: String, val size: Long?, val modified: Long?, val flags: Int)

/** How the WebDAV folder's entries become documents. Without Android's classes, for the tests. */
internal object WebDavRows {
    /** The document id of [path] inside the folder. */
    fun id(path: String) = "${WebDav.DOCUMENT_ROOT}/$path"

    /** [title] names the top folder. [typeOf] guesses a type from a file name. */
    fun row(path: String, entry: DavEntry, title: String, typeOf: (String) -> String): DocumentRow {
        val type = when {
            entry.isDirectory -> Document.MIME_TYPE_DIR
            entry.contentType != null && entry.contentType != "application/octet-stream" -> entry.contentType!!
            else -> typeOf(entry.name)
        }
        var flags = if (entry.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_COPY
        if (path.isNotEmpty()) flags = flags or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or
            Document.FLAG_SUPPORTS_MOVE or Document.FLAG_SUPPORTS_REMOVE
        if (type.startsWith("image/")) flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
        return DocumentRow(
            id = id(path),
            name = if (path.isEmpty()) title else path.substringAfterLast('/'),
            type = type,
            size = entry.size.takeUnless { entry.isDirectory },
            modified = entry.modified,
            flags = flags,
        )
    }

    /** The entries of a listing with their paths, leaving out the ones the provider cannot name. */
    fun children(accountUrl: String, entries: List<DavEntry>): List<Pair<String, DavEntry>> = entries.mapNotNull { entry ->
        val path = DavPath.relative(accountUrl, entry.href)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        if (DocumentPath.parse(id(path)) == null) null else path to entry
    }
}

/**
 * The WebDAV account of file search as a root of the shares provider. Files are fetched whole into
 * the cache when opened, as apps expect to seek; what is written goes back with PUT when the app
 * closes the file. A save that fails is logged and shown as a notification.
 */
internal class WebDavDocuments(
    private val context: Context,
    private val webDav: WebDav,
    private val themes: ThemePublisher,
    private val scope: CoroutineScope,
    private val changed: (DocumentPath) -> Unit,
) {
    private val folder = File(context.cacheDir, "webdav-files")
    private val thread by lazy { HandlerThread("WebDAV files").apply { start() } }

    /** The account, when it shows in Files. */
    fun account(): WebDavAccount? {
        runBlocking { webDav.awaitLoaded() }
        return webDav.account.value?.takeIf { webDav.showInFiles.value }
    }

    fun title(account: WebDavAccount): String = account.url.substringAfter("://").substringBefore('/').substringAfterLast('@').substringBefore(':')

    private fun need() = account() ?: throw FileNotFoundException("No WebDAV folder")

    private fun url(account: WebDavAccount, path: String, folder: Boolean = false) = DavPath.child(account.url, path, folder)

    fun list(path: String): List<Pair<String, DavEntry>> = dav { account ->
        WebDavRows.children(account.url, WebDavApi.list(webDav.client, account, url(account, path, folder = true)))
    }

    fun entry(path: String): DavEntry = dav { account ->
        if (path.isEmpty()) DavEntry(account.url, title(account), true, null, null, null, null)
        else WebDavApi.entry(webDav.client, account, url(account, path)) ?: throw FileNotFoundException(path)
    }

    /** The bytes that are free in the folder of [path], or -1 when the server doesn't tell. */
    fun free(path: String): Long = dav { account -> WebDavApi.free(webDav.client, account, url(account, path, folder = true)) }

    /** The first [limit] bytes of a file, or all of a smaller one. */
    fun start(path: String, limit: Int): ByteArray = dav { account -> WebDavApi.start(webDav.client, account, url(account, path), limit) }

    fun exists(path: String): Boolean = dav { account -> WebDavApi.entry(webDav.client, account, url(account, path)) != null }

    fun create(path: String, folder: Boolean) = dav { account ->
        if (folder) WebDavApi.createFolder(webDav.client, account, url(account, path, folder = true))
        else WebDavApi.put(webDav.client, account, url(account, path), null, create = true)
    }

    fun delete(path: String) {
        val folder = entry(path).isDirectory
        dav { account -> WebDavApi.delete(webDav.client, account, url(account, path, folder)) }
    }

    /** Moves or copies on the server. Never replaces what is at [to]. */
    fun transfer(from: String, to: String, copy: Boolean) {
        val folder = entry(from).isDirectory
        dav { account -> WebDavApi.transfer(webDav.client, account, url(account, from, folder), url(account, to, folder), copy) }
    }

    fun open(at: DocumentPath, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val account = need()
        val write = 'w' in mode
        val truncate = mode == "w" || 't' in mode
        clean()
        folder.mkdirs()
        val file = File(folder, UUID.randomUUID().toString())
        try {
            if (truncate) file.createNewFile()
            else dav { _ ->
                coroutineScope {
                    val download = async { WebDavApi.download(webDav.client, account, url(account, at.path), file) { _, _ -> } }
                    signal?.setOnCancelListener { download.cancel() }
                    download.await()
                }
            }
            if (!write) return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).also { file.delete() }
            val length = file.length()
            val modified = file.lastModified()
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode), Handler(thread.looper)) { error ->
                if (error != null || (!truncate && file.length() == length && file.lastModified() == modified)) {
                    if (error != null) Log.w(TAG, "An app closed a WebDAV file with an error", error)
                    file.delete()
                } else scope.launch { upload(account, at, file) }
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    private suspend fun upload(account: WebDavAccount, at: DocumentPath, file: File) {
        try {
            WebDavApi.put(webDav.client, account, url(account, at.path), file)
            changed(at.parent)
        } catch (e: Exception) {
            Log.w(TAG, "Could not save ${at.name} to the WebDAV folder: ${e.message}")
            failed(at.name, e)
        } finally {
            file.delete()
        }
    }

    /** Left behind by a crash: nothing is open that long. */
    private fun clean() {
        val now = System.currentTimeMillis()
        folder.listFiles()?.filter { now - it.lastModified() > DAY }?.forEach { it.delete() }
    }

    private fun failed(name: String, e: Exception) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.webdav_channel)).build()
        )
        manager.notify(
            name, NOTIFICATION,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(de.mm20.launcher2.base.R.drawable.sync_problem_24px)
                .setColor(themes.accent)
                .setContentTitle(context.getString(R.string.webdav_save_failed, name))
                .setContentText(problem(e))
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun problem(e: Exception): String = when (val status = (e as? HttpStatusException)?.status) {
        401, 403 -> context.getString(R.string.webdav_error_unauthorized)
        404, 409 -> context.getString(R.string.webdav_error_not_found)
        507 -> context.getString(R.string.webdav_save_full)
        null -> context.getString(R.string.webdav_error_unreachable, e.message.orEmpty())
        else -> context.getString(R.string.webdav_error_other, status)
    }

    /** Only a FileNotFoundException reaches the app that asked. */
    private fun <T> dav(block: suspend (WebDavAccount) -> T): T {
        val account = need()
        return try {
            runBlocking(Dispatchers.IO) { block(account) }
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: HttpStatusException) {
            throw FileNotFoundException(problem(e)).initCause(e)
        } catch (e: IOException) {
            throw FileNotFoundException(problem(e)).initCause(e)
        } catch (e: IllegalArgumentException) {
            throw FileNotFoundException(e.message).initCause(e)
        }
    }

    private companion object {
        const val TAG = "Escale"
        const val CHANNEL = "webdav"
        const val NOTIFICATION = 5400
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
