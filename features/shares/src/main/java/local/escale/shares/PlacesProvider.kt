// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shares

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Log
import de.mm20.launcher2.webdav.WebDav
import local.escale.integrations.ForFiles
import org.koin.core.component.inject
import java.io.IOException

/**
 * Tells Files of the network shares and the WebDAV folder, and lets it open them, so that nobody has to pick each one in Android's own
 * picker first (docs/integrations.md).
 */
class PlacesProvider : ForFiles() {
    private val repository: SharesRepository by inject()

    override fun answer(method: String, arg: String?): Bundle? = when (method) {
        "places" -> answer(places(repository.shares.value, repository.webdav.account()?.let { repository.webdav.title(it) to it.user })) { tree ->
            try {
                context!!.grantUriPermission(files, tree, ACCESS)
                true
            } catch (e: SecurityException) {
                Log.w("Escale", "Files was not let into a share", e)
                false
            }
        }
        "free" -> Bundle().apply { putLong("free", arg?.let(DocumentPath::parse)?.let(::free) ?: -1) }
        else -> null
    }

    /** The bytes that are free where [at] is, or -1 when the server doesn't tell. */
    private fun free(at: DocumentPath): Long = try {
        if (at.share == WebDav.DOCUMENT_ROOT) repository.webdav.free(at.path) else repository.smb(at.share)?.free() ?: -1
    } catch (e: IOException) {
        Log.w("Escale", "How much is free is not known", e)
        -1
    }

    private fun answer(places: List<SharedPlace>, letIn: (Uri) -> Boolean): Bundle {
        val open = places.map { DocumentsContract.buildTreeDocumentUri(repository.authority, it.document) to it }.filter { (tree, _) -> letIn(tree) }
        return Bundle().apply {
            putStringArray("trees", open.map { (tree, _) -> tree.toString() }.toTypedArray())
            putStringArray("titles", open.map { (_, place) -> place.title }.toTypedArray())
            putStringArray("details", open.map { (_, place) -> place.detail }.toTypedArray())
            putBooleanArray("clouds", open.map { (_, place) -> place.cloud }.toBooleanArray())
        }
    }

    private companion object {
        /** For good, as Android's own picker gives it, until the share is removed. */
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
    }
}

/** A share or the WebDAV folder, as Files shows it; [document] is its top folder. */
internal data class SharedPlace(val document: String, val title: String, val detail: String, val cloud: Boolean)

/** The cloud first, given as its title and user, then the shares as they are in the settings. */
internal fun places(shares: List<Share>, cloud: Pair<String, String>?): List<SharedPlace> =
    listOfNotNull(cloud?.let { (title, user) -> SharedPlace("${WebDav.DOCUMENT_ROOT}/", title, user, true) }) +
        shares.map { SharedPlace("${it.id}/", it.name, it.address.host, false) }
