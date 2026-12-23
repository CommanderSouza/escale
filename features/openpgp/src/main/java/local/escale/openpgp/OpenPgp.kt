// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.openpgp

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import java.io.File

/** Everything about OpenPGP in Escale: the keys, their passphrases, and the apps that may use them. */
class OpenPgp(private val context: Context) {
    private val folder = File(context.filesDir, "openpgp")
    val keyring = Keyring(folder)
    val passphrases = Passphrases(context, folder)
    val apps = Apps(context, File(folder, "apps.json"))
    val pgp = Pgp(keyring, passphrases::get)

    /** Off, the parts are off for Android too: other apps do not see that Escale could do this. */
    var enabled: Boolean
        get() = context.packageManager.getComponentEnabledSetting(parts.first()) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        set(value) {
            for (part in parts) context.packageManager.setComponentEnabledSetting(
                part,
                if (value) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP,
            )
        }

    private val parts = listOf(OpenPgpService::class.java.name, FILES).map { ComponentName(context, it) }

    /** Keeps [passphrase] if it opens [key]. */
    fun unlock(key: Key, passphrase: CharArray): Boolean =
        keyring.opens(keyring.secret(key), passphrase).also { if (it) passphrases.keep(key, passphrase) }

    fun delete(key: Key) {
        passphrases.forget(key)
        keyring.delete(key)
    }

    companion object {
        /** Opens encrypted files and keys, and encrypts what is shared. */
        const val FILES = "de.mm20.launcher2.ui.openpgp.FilesActivity"
    }
}
