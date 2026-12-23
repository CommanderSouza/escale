// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import android.content.Context
import android.os.Process
import androidx.annotation.Keep
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs in a process of its own that Shizuku starts with the rights of adb. It only knows the few commands below, and those
 * for permissions only touch Escale itself ([context] belongs to it).
 */
@Keep
class Helper(context: Context) : IHelper.Stub() {
    private val escale = context.packageName
    private val user = (Process.myUid() / 100_000).toString()

    override fun destroy(): Unit = exitProcess(0)

    // The power key, so that Android locks as it would by hand
    override fun lockScreen() = run("input", "keyevent", "KEYCODE_POWER")

    // What the Recents button does
    override fun recents() = run("input", "keyevent", "KEYCODE_APP_SWITCH")

    override fun grant(permission: String) = run("pm", "grant", "--user", user, escale, permission)

    override fun allow(operation: String) = run("cmd", "appops", "set", "--user", user, escale, operation, "allow")

    override fun listenToNotifications(service: String) = own(service) {
        allow(RESTRICTED) ?: run("cmd", "notification", "allow_listener", service, user)
    }

    // Taken away first: Android only writes the settings behind the role when its holder changes
    override fun setAssistant(packageName: String) = checked(packageName) {
        run("cmd", "role", "clear-role-holders", "--user", user, ASSISTANT)
            ?: run("cmd", "role", "add-role-holder", "--user", user, ASSISTANT, packageName)
    }

    override fun freeze(packageName: String, frozen: Boolean) = checked(packageName) {
        if (frozen) run("pm", "disable-user", "--user", user, packageName) else run("pm", "enable", "--user", user, packageName)
    }

    private fun own(service: String, action: () -> String?) =
        if (service.startsWith("$escale/")) action() else "Not a service of Escale: $service"

    private fun checked(packageName: String, action: () -> String?) =
        if (packageName.matches(Regex("[A-Za-z0-9_.]+"))) action() else "Not a package: $packageName"

    private fun run(vararg command: String): String? {
        val (code, text) = output(*command)
        return if (code == 0) null else text.trim().lines().first().ifEmpty { "${command[0]}: $code" }
    }

    private fun output(vararg command: String): Pair<Int, String> {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        process.outputStream.close()
        val text = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(10, TimeUnit.SECONDS)) process.destroy()
        return process.waitFor() to text
    }

    private companion object {
        const val RESTRICTED = "ACCESS_RESTRICTED_SETTINGS"
        const val ASSISTANT = "android.app.role.ASSISTANT"
    }
}
