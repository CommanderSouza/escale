// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import android.content.Context
import android.os.Build
import android.os.Process
import androidx.annotation.Keep
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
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

    override fun remove(packageName: String) = checked(packageName) { run("pm", "uninstall", "--user", user, packageName) }

    override fun restore(packageName: String) = checked(packageName) { run("cmd", "package", "install-existing", "--user", user, packageName) }

    // As Android's settings do it: an app that battery saving leaves alone could still work in the background. "allow" and
    // not "default", which Android reads as a no.
    override fun background(packageName: String, allowed: Boolean, unrestricted: Boolean) = checked(packageName) {
        val mode = if (allowed) "allow" else "ignore"
        run("cmd", "deviceidle", "whitelist", (if (allowed && unrestricted) "+" else "-") + packageName)
            ?: BACKGROUND.firstNotNullOfOrNull { run("cmd", "appops", "set", "--user", user, packageName, it, mode) }
    }

    override fun stop(packageName: String) = checked(packageName) { run("am", "force-stop", "--user", user, packageName) }

    override fun permit(packageName: String, permission: String, granted: Boolean) = checked(packageName) {
        checked(permission) { run("pm", if (granted) "grant" else "revoke", "--user", user, packageName, permission) }
    }

    override fun clear(packageName: String) = checked(packageName) { run("pm", "clear", "--user", user, packageName) }

    // Asks for more space than there is. The cache of one app is out of adb's reach: "pm clear --cache-only" needs a
    // right that adb does not have, and Android then never answers.
    override fun clearCaches() = run("pm", "trim-caches", Long.MAX_VALUE.toString())

    override fun turn(part: String, on: Boolean): String? = switches(on)[part].let { if (it == null) "Not a part of the phone: $part" else run(*it) }

    // Unlike the power key it never turns the screen off
    override fun wake() = run("input", "keyevent", "KEYCODE_WAKEUP")

    override fun screenshot(file: String) =
        if (file.matches(SCREENSHOT)) run("mkdir", "-p", file.substringBeforeLast('/')) ?: run("screencap", "-p", file) else "Not a picture: $file"

    override fun restart(off: Boolean) = run("svc", "power", if (off) "shutdown" else "reboot")

    override fun allowQuiet() = run("cmd", "notification", "allow_dnd", escale, user)

    override fun exempted() = output("cmd", "deviceidle", "whitelist").second.lines()
        .filter { it.startsWith("system") }.mapNotNull { it.split(',').getOrNull(1) }.distinct().joinToString("\n")

    private fun own(service: String, action: () -> String?) =
        if (service.startsWith("$escale/")) action() else "Not a service of Escale: $service"

    private fun checked(name: String, action: () -> String?) =
        if (name.matches(Regex("[A-Za-z0-9_.]+"))) action() else "Not a name: $name"

    private fun run(vararg command: String): String? {
        val (code, text) = output(*command)
        return if (code == 0) null else complaint(text).ifEmpty { "${command[0]}: $code" }
    }

    internal companion object {
        /** What a command answers. One that hangs is ended after [seconds]; its text only ends with it. */
        fun output(vararg command: String, seconds: Long = 120): Pair<Int, String> {
            val process = ProcessBuilder(*command).redirectErrorStream(true).start()
            process.outputStream.close()
            thread(isDaemon = true) { if (!process.waitFor(seconds, TimeUnit.SECONDS)) process.destroyForcibly() }
            val text = try {
                process.inputStream.bufferedReader().readText()
            } catch (_: IOException) { // ended while it was read
                ""
            }
            return process.waitFor() to text
        }

        /** The line of a command's answer that says what went wrong, without the name of the exception. */
        fun complaint(answer: String): String {
            val lines = answer.trim().lines()
            return if (lines.first().startsWith("Exception occurred")) lines.getOrElse(1) { "" }.substringAfter("Exception: ") else lines.first()
        }

        /** The command for each part that [turn] knows. */
        internal fun switches(on: Boolean): Map<String, Array<String>> {
            val able = if (on) "enable" else "disable"
            return mapOf(
                "wifi" to arrayOf("svc", "wifi", able),
                "mobile" to arrayOf("svc", "data", able),
                "bluetooth" to arrayOf("svc", "bluetooth", able),
                "nfc" to arrayOf("svc", "nfc", able),
                "airplane" to arrayOf("cmd", "connectivity", "airplane-mode", able),
                "location" to arrayOf("cmd", "location", "set-location-enabled", "$on"),
                "saver" to arrayOf("cmd", "power", "set-mode", if (on) "1" else "0"),
                "night" to arrayOf("cmd", "uimode", "night", if (on) "yes" else "no"),
            )
        }

        private val SCREENSHOT = Regex("/storage/emulated/\\d+/Pictures/Screenshots/[A-Za-z0-9_-]+\\.png")

        private const val RESTRICTED = "ACCESS_RESTRICTED_SETTINGS"
        private const val ASSISTANT = "android.app.role.ASSISTANT"

        /** The first is for apps made for Android 7 and older, the second for all of them. */
        private val BACKGROUND = listOfNotNull("RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND".takeIf { Build.VERSION.SDK_INT >= 28 })
    }
}
