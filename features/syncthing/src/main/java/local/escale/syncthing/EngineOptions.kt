// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import com.nutomic.syncthingandroid.model.Gui
import com.nutomic.syncthingandroid.model.Options
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.service.SyncthingService
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.mindrot.jbcrypt.BCrypt
import java.io.File
import kotlin.coroutines.resume

/** The options of the engine itself that can be changed here; the web GUI has them all. */
data class EngineOptions(
    val deviceName: String = "",
    val usageReporting: Boolean = false,
    val listenAddresses: String = "default",
    val incomingLimit: Int = 0,
    val outgoingLimit: Int = 0,
    val nat: Boolean = false,
    val localDiscovery: Boolean = false,
    val globalDiscovery: Boolean = false,
    val relays: Boolean = false,
    val globalServers: String = "default",
    val webPort: Int = Constants.DEFAULT_WEBGUI_TCP_PORT,
    val webRemote: Boolean = false,
    val webUser: String = "syncthing",
    val crashReporting: Boolean = true,
) {
    internal fun applyTo(options: Options, gui: Gui) {
        options.listenAddresses = split(listenAddresses)
        options.maxRecvKbps = incomingLimit
        options.maxSendKbps = outgoingLimit
        options.natEnabled = nat
        options.localAnnounceEnabled = localDiscovery
        options.globalAnnounceEnabled = globalDiscovery
        options.relaysEnabled = relays
        options.globalAnnounceServers = split(globalServers)
        options.crashReportingEnabled = crashReporting
        gui.address = (if (webRemote) "0.0.0.0" else LOCALHOST) + ":" + webPort
        gui.user = webUser
    }

    internal companion object {
        const val LOCALHOST = "127.0.0.1"

        fun split(text: String): Array<String> =
            text.split(Regex("[,\\s]+")).filter { it.isNotEmpty() }.ifEmpty { listOf("default") }.toTypedArray()

        fun of(name: String, usageReporting: Boolean, options: Options, gui: Gui) = EngineOptions(
            deviceName = name, usageReporting = usageReporting,
            listenAddresses = options.listenAddresses.orEmpty().joinToString(),
            incomingLimit = options.maxRecvKbps, outgoingLimit = options.maxSendKbps, nat = options.natEnabled,
            localDiscovery = options.localAnnounceEnabled, globalDiscovery = options.globalAnnounceEnabled,
            relays = options.relaysEnabled, globalServers = options.globalAnnounceServers.orEmpty().joinToString(),
            webPort = gui.bindPort.toIntOrNull() ?: Constants.DEFAULT_WEBGUI_TCP_PORT, webRemote = gui.bindAddress != LOCALHOST,
            webUser = gui.user.orEmpty(), crashReporting = options.crashReportingEnabled,
        )
    }
}

/** Null while Syncthing does not run: only it can change them. */
fun SyncthingEngine.options(): EngineOptions? {
    val api = api ?: return null
    return EngineOptions.of(api.localDevice?.name.orEmpty(), api.isUsageReportingAccepted, api.options ?: return null, api.gui ?: return null)
}

/** Saves [new], and a new password of the web GUI when there is one. */
fun SyncthingEngine.setOptions(new: EngineOptions, webPassword: String? = null) {
    val api = api ?: return
    if (new.usageReporting != api.isUsageReportingAccepted) api.setUsageReporting(new.usageReporting)
    val options = api.options ?: return
    val gui = api.gui ?: return
    val restart = options.localAnnounceEnabled != new.localDiscovery
    new.applyTo(options, gui)
    if (webPassword != null) {
        // The engine keeps only the hash; the web GUI screen signs in with what is kept here.
        gui.password = BCrypt.hashpw(webPassword, BCrypt.gensalt(4))
        preferences.edit().putString(Constants.PREF_WEBUI_PASSWORD, webPassword).apply()
    }
    api.editSettings(gui, options)
    api.localDevice?.takeIf { it.name != new.deviceName && new.deviceName.isNotBlank() }?.let {
        it.name = new.deviceName.trim()
        api.updateDevice(it)
    }
    // Whether multicast is allowed is decided when the engine starts, from the saved config.
    api.sendConfig(if (restart) ({ SyncthingControl.changed(); command(SyncthingService.ACTION_RESTART) }) else null)
}

/** Deletes the old versions Syncthing kept in the folder at [path]. */
fun deleteVersions(path: String) {
    val folder = File(path)
    val versions = File(folder, Constants.FOLDER_NAME_STVERSIONS)
    // A link would lead out of the folder.
    if (!versions.isDirectory || versions.canonicalFile != File(folder.canonicalFile, Constants.FOLDER_NAME_STVERSIONS)) return
    versions.listFiles()?.forEach { if (it.name != ".nomedia") it.deleteRecursively() }
}

suspend fun SyncthingEngine.supportBundle(target: File): Boolean = withTimeoutOrNull(120_000) {
    val api = api ?: return@withTimeoutOrNull false
    suspendCancellableCoroutine { continuation ->
        api.downloadSupportBundle(target) { if (continuation.isActive) continuation.resume(it) }
    }
} ?: false
