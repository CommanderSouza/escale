// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.notes

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import de.mm20.launcher2.crashreporter.CrashReporter
import java.io.IOException

/** A file from Android's file picker. */
internal class DocumentNote(private val context: Context, private val uri: Uri) : NoteFile {
    override fun read(): String? = try {
        // One byte more than a note may have, to see that there is more
        context.contentResolver.openInputStream(uri)?.use { NoteSync.decode(it.readUpTo(NoteSync.MAX_BYTES + 1)) }
    } catch (e: Exception) {
        // Catch-all because for some reason the content resolver can throw all sorts of exceptions
        CrashReporter.logException(e)
        null
    }

    override fun write(text: String) {
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Nothing to write to")
        stream.use { it.write(text.toByteArray()) }
    }

    /** The name of the file, or null when its app does not say. */
    fun name(): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        CrashReporter.logException(e)
        null
    }

    /** Keeps the access that came with picking the file. False when it cannot be kept, or not for writing. */
    fun keepAccess(): Boolean = try {
        context.contentResolver.takePersistableUriPermission(uri, ACCESS)
        true
    } catch (e: SecurityException) {
        CrashReporter.logException(e)
        false
    }

    fun releaseAccess() {
        try {
            context.contentResolver.releasePersistableUriPermission(uri, ACCESS)
        } catch (e: SecurityException) {
            CrashReporter.logException(e)
        }
    }

    private companion object {
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}

private fun java.io.InputStream.readUpTo(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (out.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (count < 0) break
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}

/** Many file managers do not know Markdown and call it a file of any kind. */
internal val NoteFileTypes = arrayOf("text/*", "application/octet-stream")

/** Picks an existing file to link. Never "create document", which offers to replace the file that is picked. */
@Composable
internal fun rememberNotePicker(onPick: (Uri) -> Unit): ManagedActivityResultLauncher<Array<String>, Uri?> =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) onPick(it) }
