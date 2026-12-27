// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView

/** Why an app has to stay on: without it the phone would be hard to use, or could not even start. */
enum class Keep {
    Escale,
    Shizuku,

    /** A part of Android itself. */
    Android,
    Keyboard,
    Admin,

    /** The home screen in use, or the app behind Recents and the gestures. */
    Home,

    /** The phone app in use. */
    Phone,

    /** The phone turned it off by itself, and adb's rights do not reach that. */
    Elsewhere,
}

/** What may stop without an app that can be turned off. */
enum class Risk { Hardware, Emergency }

/** What the rules look at in an app. */
internal data class Traits(
    val name: String,
    val uid: Int,
    /** Came with the phone, updated since or not. */
    val system: Boolean = false,
    val persistent: Boolean = false,
    /** Where its file is. */
    val source: String = "",
    /** Turned off by the phone, not by the user. */
    val turnedOff: Boolean = false,
)

/** What the phone uses right now. */
internal class InUse(
    private val escale: String,
    private val shizuku: String?,
    private val keyboards: Set<String> = emptySet(),
    private val admins: Set<String> = emptySet(),
    private val home: Set<String> = emptySet(),
    private val phone: String? = null,
    private val emergency: String? = null,
    parts: () -> Set<String> = { emptySet() },
) {
    /** Only asked for when a system app is looked at, as it takes a few questions to Android. */
    private val parts by lazy(parts)

    fun keep(app: Traits): Keep? = when {
        app.name == escale -> Keep.Escale
        app.name == shizuku -> Keep.Shizuku
        app.turnedOff -> Keep.Elsewhere
        app.system && isPart(app) -> Keep.Android
        app.name in keyboards -> Keep.Keyboard
        app.name in admins -> Keep.Admin
        app.name in home -> Keep.Home
        app.name == phone -> Keep.Phone
        else -> null
    }

    fun risk(app: Traits): Risk? = when {
        !app.system -> null
        app.name == emergency || app.name == SOS -> Risk.Emergency
        VENDOR.any { app.source.startsWith(it) } || MAKERS.any { app.name.startsWith(it) } -> Risk.Hardware
        else -> null
    }

    /**
     * Whatever shares an ID with Android's core (settings, telephony, Bluetooth, NFC, the shell), always runs, comes in
     * one of Android's modules, or does a job that others count on.
     */
    private fun isPart(app: Traits) = app.uid % 100_000 < Process.FIRST_APPLICATION_UID || app.persistent ||
        app.source.startsWith("/apex/") || app.name in ALWAYS || app.name in parts

    companion object {
        /** Emergency information, and the call for help from the power button. */
        private const val SOS = "com.android.emergency"
        private val VENDOR = listOf("/vendor/", "/odm/", "/system/vendor/")

        /** The same, for ROMs that put them elsewhere: calls over 4G and Wi-Fi, the SIM, the sensors. */
        private val MAKERS = listOf("com.qualcomm.", "com.qti.", "vendor.", "org.codeaurora.", "com.android.ims", "com.android.carrierconfig")

        /** Android does not start without most of these, and it has no question that would lead to them. */
        private val ALWAYS = setOf(
            "android", "android.ext.shared", "android.ext.services", "com.android.location.fused", "com.android.systemui",
            // Asks before a VPN starts, Escale's network protection included.
            "com.android.vpndialogs",
            // Draws the share sheet and "Open with" for every app.
            "com.android.intentresolver",
        )

        /** Who keeps what other apps ask for: files, contacts, calendars, downloads. */
        private val PROVIDERS = listOf(
            "media", "downloads", "com.android.contacts", "com.android.calendar", "com.android.externalstorage.documents", "com.android.blockednumber",
        )

        fun of(context: Context, shizuku: String?): InUse {
            val packages = context.packageManager
            val keyboards = context.getSystemService(InputMethodManager::class.java).inputMethodList
            // A password has to be typed before the phone is unlocked, and only some keyboards work by then.
            val early = keyboards.filter { it.serviceInfo.directBootAware }.map { it.packageName }.distinct().singleOrNull()
            val inUse = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty().substringBefore('/')
            val telecom = context.getSystemService(TelecomManager::class.java)
            return InUse(
                context.packageName, shizuku,
                keyboards = setOfNotNull(early, inUse),
                admins = context.getSystemService(DevicePolicyManager::class.java).activeAdmins.orEmpty().map { it.packageName }.toSet(),
                home = setOfNotNull(packages.homeInUse(), recents()),
                phone = telecom?.defaultDialerPackage,
                emergency = if (Build.VERSION.SDK_INT >= 29) telecom?.systemDialerPackage else null,
                parts = { packages.parts() },
            )
        }

        private fun PackageManager.homeInUse() =
            resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

        /** Android's own launcher draws Recents and the gestures, whichever home screen is in use. */
        private fun recents(): String? = Resources.getSystem().run {
            val id = getIdentifier("config_recentsComponentName", "string", "android")
            if (id == 0) null else getString(id).substringBefore('/').ifEmpty { null }
        }

        private fun PackageManager.parts(): Set<String> {
            // The same questions as Android asks when it starts, and it gives up without an answer.
            val jobs = listOf(
                Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(Uri.parse("content://com.example/foo.apk"), "application/vnd.android.package-archive"),
                Intent(Intent.ACTION_UNINSTALL_PACKAGE).setData(Uri.fromParts("package", "foo.bar", null)),
                Intent("android.intent.action.MANAGE_PERMISSIONS"),
                // Not at the start, but no app could open or save a file without it.
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
            )
            val answers = jobs.flatMap { queryIntentActivities(it, PackageManager.MATCH_SYSTEM_ONLY).map(ResolveInfo::owner) }
            val providers = PROVIDERS.mapNotNull { resolveContentProvider(it, PackageManager.MATCH_SYSTEM_ONLY)?.packageName }
            return (answers + providers + listOfNotNull(WebView.getCurrentWebViewPackage()?.packageName)).toSet()
        }
    }
}

private val ResolveInfo.owner: String get() = activityInfo.packageName

internal fun ApplicationInfo.traits(setting: Int) = Traits(
    packageName, uid,
    system = flags and ApplicationInfo.FLAG_SYSTEM != 0,
    persistent = flags and ApplicationInfo.FLAG_PERSISTENT != 0,
    source = sourceDir.orEmpty(),
    turnedOff = setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED || setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED,
)
