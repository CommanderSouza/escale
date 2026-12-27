// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.UserHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator

/** What an app may do while it is not on the screen. Android's settings call it battery use. */
enum class Background {
    /** Android decides, by how often the app is used. */
    Normal,

    /** Battery saving leaves it alone. */
    Unrestricted,

    /** Only while it is on the screen. */
    Never,
}

/** An app, as the app manager shows it. */
data class PhoneApp(
    val name: String,
    val label: String,
    val version: String = "",
    /** Came with the phone. */
    val system: Boolean = false,
    /** False for an app that came with the phone and was taken away; its file is still there. */
    val installed: Boolean = true,
    val frozen: Boolean = false,
    val background: Background = Background.Normal,
    val usesNetwork: Boolean = true,
    /** Why it has to stay on; null when it does not have to. */
    val keep: Keep? = null,
    val risk: Risk? = null,
) {
    val isOff get() = frozen || !installed

    /** Also for a part of Android that adb froze: it is better on. What the phone turned off is out of reach. */
    val mayUnfreeze get() = installed && frozen && keep != Keep.Elsewhere

    /** Whether its background work, its permissions and its data are the user's to decide. */
    val isOpen get() = installed && keep !in setOf(Keep.Escale, Keep.Shizuku, Keep.Android, Keep.Elsewhere)
}

/** The apps of this phone, and what adb's rights can change about them. Work profiles are left alone. */
class PhoneApps(private val context: Context, private val shizuku: ShizukuAccess) {
    private val packages = context.packageManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Every app but Escale, by name. Overlays, which only hold colours and sizes for Android, are not apps. */
    suspend fun all(): List<PhoneApp> = withContext(Dispatchers.IO) {
        val inUse = InUse.of(context, shizuku.manager())
        val order = Collator.getInstance()
        packages.getInstalledPackages(FLAGS).filter { it.packageName != context.packageName && it.isApp() }
            .map { it.read(inUse) }.sortedWith { a, b -> order.compare(a.label, b.label) }
    }

    suspend fun one(name: String): PhoneApp? = withContext(Dispatchers.IO) { find(name)?.takeIf { it.isApp() }?.read(InUse.of(context, shizuku.manager())) }

    /** The apps that Android itself keeps out of battery saving, so that nothing can hold them back. Empty without Shizuku. */
    suspend fun exempted(): Set<String> {
        var names = emptySet<String>()
        if (shizuku.isReady) shizuku.use { names = exempted().lines().toSet(); null }
        return names
    }

    /** Whether an app can be frozen from its menu, without a question: only what the user installed, see [Keep]. */
    fun mayFreeze(packageName: String, user: UserHandle): Boolean {
        if (user != Process.myUserHandle()) return false
        val app = find(packageName)?.applicationInfo ?: return false
        return app.flags and ApplicationInfo.FLAG_SYSTEM == 0 && InUse.of(context, shizuku.manager()).keep(app.traits(setting(packageName))) == null
    }

    // Each of these gives null, or what went wrong.

    /** Turns an app off until it is unfrozen. */
    suspend fun freeze(name: String, frozen: Boolean) = change(name, { if (frozen) it.keep == null else it.mayUnfreeze }) { freeze(name, frozen) }

    /** Freezes without waiting. [onDone] gets the answer on the main thread. */
    fun freeze(name: String, onDone: (String?) -> Unit) {
        scope.launch {
            val error = freeze(name, true)
            withContext(Dispatchers.Main) { onDone(error) }
        }
    }

    /** Uninstalls an app with its data. One that came with the phone can be [restore]d, without the data. */
    suspend fun remove(name: String) = change(name, { it.keep == null }) { remove(name) }

    suspend fun restore(name: String) = change(name, { it.system }) { restore(name) }

    suspend fun background(name: String, use: Background) =
        change(name, { it.isOpen }) { background(name, use != Background.Never, use == Background.Unrestricted) }

    suspend fun stop(name: String) = change(name, { it.isOpen }) { stop(name) }

    /** Deletes everything the app keeps. Nothing brings that back. */
    suspend fun clear(name: String) = change(name, { it.isOpen }) { clear(name) }

    /** Empties the caches of all apps, and tells how much space that made in [onFreed]. */
    suspend fun clearCaches(onFreed: (Long) -> Unit): String? {
        val before = context.dataDir.usableSpace
        val error = shizuku.use { clearCaches() }
        if (error == null) onFreed((context.dataDir.usableSpace - before).coerceAtLeast(0))
        return error
    }

    /** What the app may see and do beyond itself, as far as Android asks the user about it. */
    suspend fun permissions(name: String): List<AppPermission> = withContext(Dispatchers.IO) { find(name)?.let(packages::permissionsOf).orEmpty() }

    /** Takes a permission back or gives it. Android keeps some as they are and does not say so, hence the second look. */
    suspend fun permit(name: String, permission: AppPermission, granted: Boolean): String? {
        val names = if (granted) permission.basic else permission.names
        change(name, { it.isOpen }) { names.firstNotNullOfOrNull { permit(name, it, granted) } }?.let { return it }
        val now = permissions(name).firstOrNull { it.group == permission.group }?.granted
        return if (now == granted) null else context.getString(R.string.appman_permission_fixed)
    }

    /** Looks again first: since the page was drawn, the app may have become the keyboard in use. */
    private suspend fun change(name: String, may: (PhoneApp) -> Boolean, action: IHelper.() -> String?): String? {
        val app = one(name) ?: return context.getString(R.string.appman_gone)
        return if (may(app)) shizuku.use(action) else context.getString(R.string.appman_refused, app.label)
    }

    private fun find(name: String): PackageInfo? = try {
        packages.getPackageInfo(name, FLAGS)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun setting(name: String) = try {
        packages.getApplicationEnabledSetting(name)
    } catch (_: IllegalArgumentException) { // uninstalled meanwhile, or taken away
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
    }

    private fun PackageInfo.read(inUse: InUse): PhoneApp {
        val app = applicationInfo!!
        val installed = app.flags and ApplicationInfo.FLAG_INSTALLED != 0
        val traits = app.traits(if (installed && !app.enabled) setting(packageName) else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        return PhoneApp(
            packageName, app.loadLabel(packages).toString(), versionName.orEmpty(), traits.system, installed,
            frozen = installed && !app.enabled,
            background = if (installed) background(app) else Background.Normal,
            usesNetwork = requestedPermissions?.contains(Manifest.permission.INTERNET) == true,
            keep = inUse.keep(traits), risk = inUse.risk(traits),
        )
    }

    private fun background(app: ApplicationInfo): Background {
        val operation = if (Build.VERSION.SDK_INT >= 28) "android:run_any_in_background" else "android:run_in_background"
        val mode = try {
            context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(operation, app.uid, app.packageName)
        } catch (_: IllegalArgumentException) { // an operation this Android does not know
            AppOpsManager.MODE_ALLOWED
        }
        return when {
            mode != AppOpsManager.MODE_ALLOWED -> Background.Never
            context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName) -> Background.Unrestricted
            else -> Background.Normal
        }
    }

    private companion object {
        const val FLAGS = PackageManager.GET_PERMISSIONS or PackageManager.MATCH_DISABLED_COMPONENTS or
            PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES

        /** Also leaves out what the user uninstalled but whose data Android still keeps. */
        fun PackageInfo.isApp(): Boolean {
            val app = applicationInfo ?: return false
            val system = app.flags and ApplicationInfo.FLAG_SYSTEM != 0
            return if (system) app.flags and ApplicationInfo.FLAG_HAS_CODE != 0 else app.flags and ApplicationInfo.FLAG_INSTALLED != 0
        }
    }
}
