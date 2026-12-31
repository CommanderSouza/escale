// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.integrations

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Something of Escale that Files, the family's file manager, may ask for: calls that only the genuine Files gets an answer to. */
abstract class ForFiles : ContentProvider(), KoinComponent {
    private val companions: Companions by inject()
    protected val files get() = companions.packageOf(CompanionApp.Files)

    /** Answers one call as Escale itself, on a background thread. Null means the call is not known. */
    protected abstract fun answer(method: String, arg: String?): Bundle?

    final override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        awaitStart()
        // Android checked that the name belongs to the caller
        if (callingPackage != files || !companions.isInstalled(CompanionApp.Files)) throw SecurityException("Only for Files")
        val caller = Binder.clearCallingIdentity()
        try {
            return answer(method, arg)
        } finally {
            Binder.restoreCallingIdentity(caller)
        }
    }

    final override fun onCreate() = true
    final override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor? = null
    final override fun getType(uri: Uri): String? = null
    final override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    final override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    final override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
