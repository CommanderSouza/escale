package local.escale.shares

import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Point
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import de.mm20.launcher2.webdav.DavEntry
import de.mm20.launcher2.webdav.WebDav
import androidx.core.content.getSystemService
import local.escale.integrations.awaitStart
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/** Shows the shares in Android's Files app and in the file picker of every app. */
class SharesProvider : DocumentsProvider(), KoinComponent {
    private val repository by lazy { awaitStart(); get<SharesRepository>() }

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: ROOT).apply {
        for (share in repository.shares.value) newRow()
            .add(Root.COLUMN_ROOT_ID, share.id)
            .add(Root.COLUMN_DOCUMENT_ID, "${share.id}/")
            .add(Root.COLUMN_TITLE, share.name)
            .add(Root.COLUMN_SUMMARY, share.address.host)
            .add(Root.COLUMN_ICON, de.mm20.launcher2.base.R.mipmap.ic_launcher)
            .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_IS_CHILD or if (share.readOnly) 0 else Root.FLAG_SUPPORTS_CREATE)
        repository.webdav.account()?.let { account ->
            newRow()
                .add(Root.COLUMN_ROOT_ID, WebDav.DOCUMENT_ROOT)
                .add(Root.COLUMN_DOCUMENT_ID, "${WebDav.DOCUMENT_ROOT}/")
                .add(Root.COLUMN_TITLE, repository.webdav.title(account))
                .add(Root.COLUMN_SUMMARY, account.user)
                .add(Root.COLUMN_ICON, de.mm20.launcher2.base.R.drawable.cloud_24px)
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_SUPPORTS_CREATE)
        }
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val at = path(documentId)
        if (at.dav) return MatrixCursor(projection ?: DOCUMENT).apply { add(davRow(at.path, repository.webdav.entry(at.path))) }
        // The top folder is known without asking, so that a share that is off still has a name.
        val entry = if (at.path.isEmpty()) Smb.Entry("", true, 0, 0) else smb(at) { it.entry(at.path) }
        return MatrixCursor(projection ?: DOCUMENT).apply { add(at, entry) }
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val at = path(parentDocumentId)
        val cursor = object : MatrixCursor(projection ?: DOCUMENT) {
            var problem: String? = null
            override fun getExtras(): Bundle = Bundle().apply { problem?.let { putString(DocumentsContract.EXTRA_ERROR, it) } }
        }
        try {
            if (at.dav) for ((path, entry) in repository.webdav.list(at.path)) cursor.add(davRow(path, entry))
            else for (entry in smb(at) { it.list(at.path) }) cursor.add(at.child(entry.name), entry)
        } catch (e: FileNotFoundException) {
            cursor.problem = e.message
        } catch (e: IOException) {
            cursor.problem = (e.cause as? ProblemException)?.problem.let { it ?: Problem.Other }.text(context!!)
        }
        cursor.setNotificationUri(context!!.contentResolver, childrenUri(at))
        return cursor
    }

    override fun getDocumentType(documentId: String): String {
        val at = path(documentId)
        if (at.dav) return davRow(at.path, repository.webdav.entry(at.path)).type
        return if (at.path.isEmpty()) Document.MIME_TYPE_DIR else type(smb(at) { it.entry(at.path) })
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String) = path(parentDocumentId).contains(path(documentId))

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val at = path(documentId)
        val access = ParcelFileDescriptor.parseMode(mode)
        val write = 'w' in mode
        // Such a descriptor would start at the beginning, and overwrite it.
        if ('a' in mode) throw UnsupportedOperationException("Cannot append")
        if (write) writable(at)
        if (at.dav) return repository.webdav.open(at, mode, signal)
        return smb(at) { smb ->
            // Apps that open a file with "w" count on it being empty, and cannot shorten it themselves.
            val file = smb.open(at.path, write, truncate = mode == "w" || 't' in mode)
            val thread = HandlerThread("Shared file")
            try {
                thread.start()
                val shared = SharedFile(smb, file, thread) { changed(at.parent) }
                context!!.getSystemService<StorageManager>()!!
                    .openProxyFileDescriptor(access and ParcelFileDescriptor.MODE_READ_WRITE, shared, Handler(thread.looper))
            } catch (e: Exception) {
                thread.quitSafely()
                smb.release(file)
                throw e
            }
        }
    }

    /** The small picture inside a photo, or a small copy of a picture that is not too large to fetch. */
    override fun openDocumentThumbnail(documentId: String, sizeHint: Point, signal: CancellationSignal?): AssetFileDescriptor {
        val at = path(documentId)
        val picture = if (at.dav) davPicture(at, sizeHint) else smb(at) { smb ->
            val file = smb.open(at.path, write = false, truncate = false)
            try {
                fun read(limit: Int): ByteArray {
                    val bytes = ByteArray(limit)
                    var length = 0
                    while (length < limit) {
                        signal?.throwIfCanceled()
                        val count = file.read(bytes, length.toLong(), length, limit - length)
                        if (count <= 0) break
                        length += count
                    }
                    return bytes.copyOf(length)
                }
                val size = file.fileInformation.standardInformation.endOfFile
                val start = read(minOf(size, EXIF).toInt())
                runCatching { ExifInterface(ByteArrayInputStream(start)).thumbnailBytes }.getOrNull()
                    ?: if (size <= PICTURE && Build.VERSION.SDK_INT >= 28) shrink(read(size.toInt()), sizeHint) else null
            } finally {
                smb.release(file)
            }
        } ?: throw FileNotFoundException("No thumbnail")
        val (reader, writer) = ParcelFileDescriptor.createPipe()
        thread { runCatching { ParcelFileDescriptor.AutoCloseOutputStream(writer).use { it.write(picture) } } }
        return AssetFileDescriptor(reader, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    /** Of a cloud, which may be far away, only the start of a photo is fetched, or a picture that fits in as much. */
    private fun davPicture(at: DocumentPath, sizeHint: Point): ByteArray? {
        val start = repository.webdav.start(at.path, EXIF.toInt())
        return runCatching { ExifInterface(ByteArrayInputStream(start)).thumbnailBytes }.getOrNull()
            ?: if (start.size < EXIF && Build.VERSION.SDK_INT >= 28) shrink(start, sizeHint) else null
    }

    @androidx.annotation.RequiresApi(28)
    private fun shrink(picture: ByteArray, hint: Point): ByteArray? = try {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(picture))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(maxOf(1, minOf(info.size.width / maxOf(hint.x, 1), info.size.height / maxOf(hint.y, 1))))
        }
        ByteArrayOutputStream().also { bitmap.compress(if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    } catch (_: IOException) {
        null
    }

    // ---- Changes ----

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = path(parentDocumentId).also { writable(it) }
        val folder = mimeType == Document.MIME_TYPE_DIR
        val wanted = DocumentPath.cleanName(displayName).let { name ->
            // As Android's own storage does: the name gets the ending of its type.
            val ending = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
            if (folder || ending == null || type(name) == mimeType) name else "$name.$ending"
        }
        if (parent.dav) {
            val at = parent.child(DocumentPath.freeName(wanted, folder) { repository.webdav.exists(parent.child(it).path) })
            repository.webdav.create(at.path, folder)
            changed(parent)
            return at.toString()
        }
        return smb(parent) { smb ->
            val at = parent.child(DocumentPath.freeName(wanted, folder) { smb.exists(parent.child(it).path) })
            if (folder) smb.createFolder(at.path) else smb.createFile(at.path)
            changed(parent)
            at.toString()
        }
    }

    override fun deleteDocument(documentId: String) {
        val at = path(documentId).also { writable(it) }
        if (at.path.isEmpty()) throw FileNotFoundException("A share cannot be deleted")
        if (at.dav) repository.webdav.delete(at.path)
        else smb(at) { it.delete(at.path, it.entry(at.path).folder) }
        revokeDocumentPermission(documentId)
        changed(at.parent)
    }

    override fun removeDocument(documentId: String, parentDocumentId: String) = deleteDocument(documentId)

    override fun renameDocument(documentId: String, displayName: String): String {
        val at = path(documentId).also { writable(it) }
        return move(at, at.parent.child(DocumentPath.cleanName(displayName)))
    }

    override fun moveDocument(sourceDocumentId: String, sourceParentDocumentId: String, targetParentDocumentId: String): String {
        val at = path(sourceDocumentId).also { writable(it) }
        return move(at, path(targetParentDocumentId).child(at.name))
    }

    private fun move(from: DocumentPath, to: DocumentPath): String {
        // Android copies between shares by itself when this fails.
        if (from.path.isEmpty() || from.share != to.share) throw FileNotFoundException("Not in the same share")
        if (from.dav) repository.webdav.transfer(from.path, to.path, copy = false)
        else smb(from) { it.rename(from.path, to.path) }
        changed(from.parent)
        changed(to.parent)
        return to.toString()
    }

    override fun copyDocument(sourceDocumentId: String, targetParentDocumentId: String): String {
        val from = path(sourceDocumentId)
        val parent = path(targetParentDocumentId).also { writable(it) }
        if (from.share != parent.share) throw FileNotFoundException("Not in the same share")
        if (from.dav) {
            val to = parent.child(DocumentPath.freeName(from.name, folder = false) { repository.webdav.exists(parent.child(it).path) })
            repository.webdav.transfer(from.path, to.path, copy = true)
            changed(parent)
            return to.toString()
        }
        return smb(from) { smb ->
            val to = parent.child(DocumentPath.freeName(from.name, folder = false) { smb.exists(parent.child(it).path) })
            smb.copy(from.path, to.path)
            changed(parent)
            to.toString()
        }
    }

    // ---- Helpers ----

    private fun MatrixCursor.add(at: DocumentPath, entry: Smb.Entry) {
        val share = repository.share(at.share) ?: return
        val type = type(entry)
        var flags = 0
        if (!share.readOnly) {
            if (at.path.isNotEmpty()) flags = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_MOVE or Document.FLAG_SUPPORTS_REMOVE
            flags = flags or if (entry.folder) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
        }
        if (!entry.folder) flags = flags or Document.FLAG_SUPPORTS_COPY
        if (type.startsWith("image/")) flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
        newRow()
            .add(Document.COLUMN_DOCUMENT_ID, at.toString())
            .add(Document.COLUMN_DISPLAY_NAME, if (at.path.isEmpty()) share.name else entry.name)
            .add(Document.COLUMN_MIME_TYPE, type)
            .add(Document.COLUMN_SIZE, entry.size.takeUnless { entry.folder })
            .add(Document.COLUMN_LAST_MODIFIED, entry.modified.takeIf { it > 0 })
            .add(Document.COLUMN_FLAGS, flags)
    }

    private fun MatrixCursor.add(row: DocumentRow) {
        newRow()
            .add(Document.COLUMN_DOCUMENT_ID, row.id)
            .add(Document.COLUMN_DISPLAY_NAME, row.name)
            .add(Document.COLUMN_MIME_TYPE, row.type)
            .add(Document.COLUMN_SIZE, row.size)
            .add(Document.COLUMN_LAST_MODIFIED, row.modified)
            .add(Document.COLUMN_FLAGS, row.flags)
    }

    private fun davRow(path: String, entry: DavEntry): DocumentRow {
        val title = repository.webdav.account()?.let { repository.webdav.title(it) } ?: entry.name
        return WebDavRows.row(path, entry, title, ::type)
    }

    private val DocumentPath.dav get() = share == WebDav.DOCUMENT_ROOT

    private fun type(entry: Smb.Entry) = if (entry.folder) Document.MIME_TYPE_DIR else type(entry.name)
    private fun type(name: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    private fun path(documentId: String) = DocumentPath.parse(documentId)
        ?.takeIf { if (it.dav) repository.webdav.account() != null else repository.share(it.share) != null }
        ?: throw FileNotFoundException(documentId)

    private fun writable(at: DocumentPath) {
        if (at.dav) return
        if (repository.share(at.share)?.readOnly != false) throw UnsupportedOperationException("The share is read-only")
    }

    /** Only a FileNotFoundException reaches the app that asked. */
    private fun <T> smb(at: DocumentPath, block: (Smb) -> T): T = try {
        block(repository.smb(at.share) ?: throw FileNotFoundException(at.toString()))
    } catch (e: ProblemException) {
        throw FileNotFoundException(e.problem.text(context!!)).initCause(e)
    }

    private fun changed(folder: DocumentPath) = repository.changed(folder)
    private fun childrenUri(folder: DocumentPath): Uri = DocumentsContract.buildChildDocumentsUri(repository.authority, folder.toString())

    private companion object {
        val ROOT = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_ICON, Root.COLUMN_FLAGS)
        val DOCUMENT = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )
        const val EXIF = 128 * 1024L
        const val PICTURE = 12 * 1024 * 1024L
    }
}
