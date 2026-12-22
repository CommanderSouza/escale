package local.escale.localsend

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.IntentCompat
import local.escale.localsend.core.Outgoing
import java.io.File
import java.io.IOException
import java.util.UUID

/** What another app shared, ready to be sent. */
class Shared(val items: List<Outgoing>, private val release: () -> Unit) {
    /** Lets go of the files, sent or not. */
    fun close() = release()

    companion object {
        /**
         * Reads a share intent. The permission to read its files ends with the activity it was sent
         * to, so they are opened here, before that; null when there is nothing to send.
         */
        fun from(context: Context, intent: Intent): Shared? {
            val uris = when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else -> emptyList()
            }
            if (uris.isEmpty()) {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() } ?: return null
                return Shared(listOf(Outgoing("text.txt", text.toByteArray().size.toLong(), "text/plain", text) { text.byteInputStream() })) {}
            }
            val open = ArrayList<ParcelFileDescriptor>()
            val items = uris.mapNotNull { uri ->
                try {
                    read(context, uri)?.let { (item, file) -> open += file; item }
                } catch (e: Exception) { // whatever the other app's provider throws
                    Log.w(LocalSend.TAG, "Cannot read a shared file", e)
                    null
                }
            }
            return if (items.isEmpty()) null else Shared(items) { open.forEach { runCatching { it.close() } } }
        }

        private fun read(context: Context, uri: Uri): Pair<Outgoing, ParcelFileDescriptor>? {
            if (uri.scheme != "content") return null
            // Another app may name a private file of Escale's own here, to have it sent off.
            if (uri.authority == "${context.packageName}.fileprovider" && uri.pathSegments.firstOrNull() == "cache") return null
            val resolver = context.contentResolver
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
            var file = resolver.openFileDescriptor(uri, "r") ?: return null
            if (file.statSize < 0) {
                // A stream of unknown length: LocalSend wants the size first, so it is copied.
                val copy = File(context.cacheDir, "localsend-" + UUID.randomUUID())
                try {
                    ParcelFileDescriptor.AutoCloseInputStream(file).use { from -> copy.outputStream().use { from.copyTo(it) } }
                    file = ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
                } catch (e: IOException) {
                    copy.delete()
                    throw e
                }
                copy.delete() // gone when it is closed
            }
            val type = resolver.getType(uri) ?: "application/octet-stream"
            return Outgoing(name, file.statSize, type) { ParcelFileDescriptor.AutoCloseInputStream(file) } to file
        }
    }
}
