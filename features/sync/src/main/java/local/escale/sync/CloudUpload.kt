// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import de.mm20.launcher2.webdav.WebDav as WebDavAccounts
import de.mm20.launcher2.webdav.WebDavAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import local.escale.theme.ThemePublisher
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** A file shared from another app; [size] is -1 when not known. [open] can be called once. */
class UploadItem(val name: String, val size: Long, val open: () -> InputStream)

/**
 * "Upload to cloud": puts files shared from other apps into a folder of the WebDAV account. A taken
 * name is never replaced: the file gets a number instead. A foreground service keeps Escale
 * running until the files are up.
 */
class CloudUpload(private val context: Context, private val accounts: WebDavAccounts, themes: ThemePublisher) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val notes = Notifications(context, themes)
    private val mutex = Mutex()
    private val pending = AtomicInteger(0)
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    }

    /** Where the upload under way is: file [index] (from 0) of [count], [bytes] of its [size]. */
    data class Progress(val folder: String, val index: Int, val count: Int, val name: String, val bytes: Long, val size: Long)

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress

    /** Uploads [items] into [folder] (relative to the account), one share after the other, then calls [release]. */
    fun upload(folder: String, items: List<UploadItem>, release: () -> Unit) {
        pending.incrementAndGet()
        _progress.value = _progress.value ?: Progress(folder, 0, items.size, items.firstOrNull()?.name.orEmpty(), 0, 0)
        try {
            ContextCompat.startForegroundService(context, Intent(context, UploadService::class.java))
        } catch (e: IllegalStateException) {
            Log.i(FolderSync.TAG, "Not allowed to start the upload service now", e)
        }
        scope.launch {
            try {
                mutex.withLock { run(folder.trim('/'), items) }
            } finally {
                release()
                if (pending.decrementAndGet() == 0) _progress.value = null
            }
        }
    }

    private suspend fun run(folder: String, items: List<UploadItem>) {
        accounts.awaitLoaded()
        val account = accounts.account.value
        val failures = mutableListOf<String>()
        var error = ""
        if (account == null) {
            error = context.getString(R.string.sync_no_account)
            failures += items.map { it.name }
        } else {
            try {
                makeFolders(account, folder)
            } catch (e: IOException) {
                error = e.message ?: e.toString()
                failures += items.map { it.name }
            }
            if (failures.isEmpty()) items.forEachIndexed { index, item ->
                _progress.value = Progress(folder, index, items.size, item.name, 0, item.size)
                try {
                    put(account, folder, item) { bytes -> _progress.value = Progress(folder, index, items.size, item.name, bytes, item.size) }
                } catch (e: IOException) {
                    Log.w(FolderSync.TAG, "Could not upload ${item.name}", e)
                    error = e.message ?: e.toString()
                    failures += item.name
                }
            }
        }
        val place = "/$folder"
        val done = items.size - failures.size
        val notification = if (failures.isEmpty()) {
            notes.build(Notifications.UPLOADS, context.resources.getQuantityString(R.plurals.upload_done, done, done, place), null)
        } else {
            val text = context.resources.getQuantityString(R.plurals.upload_failed_text, failures.size, failures.size, error) +
                "\n" + failures.take(5).joinToString("\n")
            notes.build(Notifications.PROBLEMS, context.getString(R.string.upload_failed, place), text.substringBefore('\n'))
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        notes.show(Notifications.UPLOAD_DONE_ID, notification.setAutoCancel(true).build())
    }

    private fun base(account: WebDavAccount): HttpUrl {
        val url = account.url.toHttpUrl()
        return if (url.pathSegments.lastOrNull() == "") url.newBuilder().removePathSegment(url.pathSize - 1).build() else url
    }

    private fun urlOf(account: WebDavAccount, path: List<String>): HttpUrl =
        base(account).newBuilder().apply { path.forEach { addPathSegment(it) } }.build()

    private fun request(account: WebDavAccount, url: HttpUrl) =
        Request.Builder().url(url).header("Authorization", Credentials.basic(account.user, account.password))

    /** Creates [folder] and the folders above it where missing. */
    private fun makeFolders(account: WebDavAccount, folder: String) {
        val parts = folder.split('/').filter { it.isNotEmpty() }
        for (i in parts.indices) {
            val url = urlOf(account, parts.subList(0, i + 1)).newBuilder().addPathSegment("").build()
            client.newCall(request(account, url).method("MKCOL", null).build()).execute().use {
                // 405: it is there already.
                if (!it.isSuccessful && it.code != 405) throw IOException(context.getString(R.string.upload_http_error, it.code))
            }
        }
    }

    /** PUT with If-None-Match, so nothing is replaced: a taken name becomes "name (2).ext", and so on. */
    private fun put(account: WebDavAccount, folder: String, item: UploadItem, onBytes: (Long) -> Unit) {
        val parts = folder.split('/').filter { it.isNotEmpty() }
        val stream = item.open()
        stream.use {
            var n = 1
            while (n < 100) {
                val name = numbered(item.name, n)
                val body = object : RequestBody() {
                    override fun contentType(): MediaType? = null
                    override fun contentLength() = item.size
                    override fun isOneShot() = true
                    override fun writeTo(sink: BufferedSink) {
                        var sent = 0L
                        var told = 0L
                        val source = stream.source()
                        while (true) {
                            val read = source.read(sink.buffer, 65536)
                            if (read < 0) break
                            sink.emit()
                            sent += read
                            if (sent - told >= 256 * 1024) {
                                told = sent
                                onBytes(sent)
                            }
                        }
                        onBytes(sent)
                    }
                }
                // Ask first, as the stream can be sent only once.
                val there = client.newCall(request(account, urlOf(account, parts + name)).head().build()).execute().use { it.isSuccessful }
                if (there) {
                    n++
                    continue
                }
                client.newCall(request(account, urlOf(account, parts + name)).header("If-None-Match", "*").put(body).build()).execute().use {
                    if (!it.isSuccessful) throw IOException(context.getString(R.string.upload_http_error, it.code))
                }
                return
            }
            throw IOException(context.getString(R.string.upload_http_error, 412))
        }
    }

    private companion object {
        fun numbered(name: String, n: Int): String {
            if (n == 1) return name
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            return name.substring(0, dot) + " ($n)" + name.substring(dot)
        }
    }
}

/** Keeps Escale running while files go up, with their progress. A "data sync" service: uploads are short. */
class UploadService : Service() {
    private val upload: CloudUpload by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var notes: Notifications

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        notes = Notifications(this, get())
        ServiceCompat.startForeground(
            this, Notifications.UPLOAD_ID, notification(upload.progress.value),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        scope.launch {
            // Android drops notifications that change too often.
            upload.progress.sample(500).collect { progress ->
                if (progress == null) {
                    ServiceCompat.stopForeground(this@UploadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else notes.show(Notifications.UPLOAD_ID, notification(progress))
            }
        }
    }

    private fun notification(progress: CloudUpload.Progress?) = notes.build(
        Notifications.UPLOADS,
        getString(R.string.upload_title, "/" + (progress?.folder ?: "")),
        progress?.let { getString(R.string.upload_progress, it.name, it.index + 1, it.count) },
    ).setOngoing(true).apply {
        if (progress != null && progress.size > 0) setProgress(1000, (progress.bytes * 1000 / progress.size).toInt(), false)
        else setProgress(0, 0, true)
    }.build()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY
    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
