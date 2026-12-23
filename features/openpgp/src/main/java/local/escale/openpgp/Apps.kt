// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.openpgp

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/** The apps that may use the keys, each with the certificate it was signed with, so that another app cannot take its name. */
class Apps(private val context: Context, private val file: File) {
    private val state = MutableStateFlow(runCatching { Json.decodeFromString<Map<String, String>>(file.readText()) }.getOrDefault(emptyMap()))
    val allowed: StateFlow<Map<String, String>> = state.asStateFlow()

    fun isAllowed(packageName: String) = certificate(packageName).let { it != null && state.value[packageName] == it }

    @Synchronized
    fun allow(packageName: String) {
        change(state.value + (packageName to (certificate(packageName) ?: return)))
    }

    @Synchronized
    fun refuse(packageName: String) = change(state.value - packageName)

    private fun change(new: Map<String, String>) {
        file.parentFile?.mkdirs()
        file.writeText(Json.encodeToString(new))
        state.value = new
    }

    private fun certificate(packageName: String): String? = try {
        @Suppress("DEPRECATION")
        val signers = if (Build.VERSION.SDK_INT >= 28)
            context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        else context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        signers?.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHex() }?.sorted()?.joinToString("+")?.ifEmpty { null }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
