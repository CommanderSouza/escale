// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shares

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Log
import de.mm20.launcher2.webdav.WebDav
import local.escale.integrations.CompanionApp
import local.escale.integrations.Companions
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Tells Files, the family's file manager, of the network shares and the WebDAV folder, and lets it open them, so that nobody has to pick
 * each one in Android's own picker first. It answers only the genuine Files.
 */
class PlacesProvider : ContentProvider(), KoinComponent {
    private val repository: SharesRepository by inject()
    private val companions: Companions by inject()

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val files = companions.packageOf(CompanionApp.Files)
        // Android checked that the name belongs to the caller
        if (method != "places" || callingPackage != files || !companions.isInstalled(CompanionApp.Files)) throw SecurityException("Only for Files")
        val caller = Binder.clearCallingIdentity()
        try {
            val places = places(repository.shares.value, repository.webdav.account()?.let { repository.webdav.title(it) to it.user })
            return answer(places) { tree ->
                try {
                    context!!.grantUriPermission(files, tree, ACCESS)
                    true
                } catch (e: SecurityException) {
                    Log.w("Escale", "Files was not let into a share", e)
                    false
                }
            }
        } finally {
            Binder.restoreCallingIdentity(caller)
        }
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

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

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
