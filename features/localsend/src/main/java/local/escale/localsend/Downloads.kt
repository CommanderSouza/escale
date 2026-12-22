package local.escale.localsend

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import local.escale.localsend.core.FileInfo
import local.escale.localsend.core.safePath
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Saves received files in the phone's Download folder, where file search and other apps find them. */
internal class Downloads(private val context: Context) {
    interface Target {
        val stream: OutputStream
        fun finish(): Uri
        fun discard()
    }

    fun create(file: FileInfo): Target {
        val (folders, name) = safePath(file.fileName)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) inMediaStore(folders, name) else inFolder(folders, name)
    }

    /** By the name's extension: the sender's word for it could disguise what the file is. */
    private fun typeOf(name: String) =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun inMediaStore(folders: List<String>, name: String): Target {
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, typeOf(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, (listOf(Environment.DIRECTORY_DOWNLOADS) + folders).joinToString("/"))
            put(MediaStore.MediaColumns.IS_PENDING, 1) // hidden from others until it is whole
        }) ?: throw IOException("Could not create $name")
        val out = try {
            resolver.openOutputStream(uri) ?: throw IOException("Could not write $name")
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
        return object : Target {
            override val stream = out
            override fun finish(): Uri {
                out.close()
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                return uri
            }

            override fun discard() {
                runCatching { out.close() }
                resolver.delete(uri, null, null)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun inFolder(folders: List<String>, name: String): Target {
        val folder = folders.fold(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), ::File)
        folder.mkdirs()
        val stem = name.substringBeforeLast('.', name)
        val extension = name.removePrefix(stem)
        val file = generateSequence(0) { it + 1 }.map { File(folder, if (it == 0) name else "$stem ($it)$extension") }.first { it.createNewFile() }
        val out = file.outputStream()
        return object : Target {
            override val stream = out
            override fun finish(): Uri {
                out.close()
                MediaScannerConnection.scanFile(context, arrayOf(file.path), null, null)
                return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }

            override fun discard() {
                runCatching { out.close() }
                file.delete()
            }
        }
    }
}
