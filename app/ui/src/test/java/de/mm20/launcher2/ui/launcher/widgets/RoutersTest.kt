// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.net.Uri
import android.os.Bundle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import local.escale.integrations.Answer
import local.escale.integrations.Companions
import local.escale.integrations.Integrations
import local.escale.integrations.RouterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val NAME = "local.luci.android.debug"

/** What Router answers, as its ShareWithEscale.kt does: the first look finds the second router gone. */
class PretendRouter : ContentProvider() {
    private var looked = false
    private val told = CountDownLatch(1)

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        // Looking takes longer than telling what is known.
        if (method == "refresh" && !looked) {
            told.await(10, TimeUnit.SECONDS)
            looked = true
            context!!.contentResolver.notifyChange(Uri.parse("content://$NAME.escale"), null)
        }
        return Bundle().apply {
            putBoolean("ready", true)
            putStringArray("ids", arrayOf("a", "b"))
            putStringArray("names", arrayOf("casa", ""))
            putBooleanArray("reachable", booleanArrayOf(true, !looked))
            putIntArray("internet", intArrayOf(1, -1))
            putIntArray("clients", intArrayOf(3, -1))
            putLongArray("uptimes", longArrayOf(60, -1))
            putLongArray("times", longArrayOf(100_000, 0))
        }.also { if (method == "status") told.countDown() }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, a: Array<String>?, b: String?, c: Array<String>?, d: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, a: String?, b: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, a: String?, b: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class RoutersTest {
    private val app = RuntimeEnvironment.getApplication()

    // A debug Escale takes the apps that are signed as it is.
    private fun install(name: String) = shadowOf(app.packageManager).installPackage(PackageInfo().apply {
        packageName = name
        applicationInfo = ApplicationInfo().apply { packageName = name; enabled = true; flags = ApplicationInfo.FLAG_INSTALLED }
        @Suppress("DEPRECATION")
        signatures = arrayOf(Signature("0a"))
    })

    private fun integrations(): Integrations {
        app.applicationInfo.flags = app.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE
        install(app.packageName)
        return Integrations(Companions(app))
    }

    @Test
    fun `the routers come at once, and again after Router looked`() = runBlocking {
        install(NAME)
        Robolectric.buildContentProvider(PretendRouter::class.java).create(ProviderInfo().apply { authority = "$NAME.escale"; packageName = NAME })
        val answers = withTimeout(20_000) { integrations().routers().take(2).toList() }.map { (it as Answer.Ready).value }
        val casa = RouterState("a", "casa", reachable = true, internet = true, clients = 3, started = 40_000, time = 100_000)
        assertEquals(listOf(casa, RouterState("b", "", reachable = true, internet = null, clients = null, started = null, time = 0)), answers[0])
        assertEquals(listOf(true, false), answers[1].map { it.reachable })
    }

    @Test
    fun `without Router there is nothing to ask`() = runBlocking {
        assertTrue(withTimeout(20_000) { integrations().routers().first() } is Answer.Missing)
    }
}
