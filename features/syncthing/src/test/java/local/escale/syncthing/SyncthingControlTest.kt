// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import android.Manifest
import android.app.Application
import android.content.pm.PackageInfo
import org.robolectric.RuntimeEnvironment
import com.nutomic.syncthingandroid.SyncthingApp
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.service.SyncthingService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Android 10, where file access is a permission the test can give. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [29])
class SyncthingControlTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    private fun turnOn() {
        shadowOf(context).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        SyncthingApp.preferences(context).edit().putBoolean(SyncthingControl.PREF_ENABLED, true).commit()
    }

    private fun installRelais() = shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = "local.relais.android" })

    private fun threads() = Thread.getAllStackTraces().keys.filter { it.name == "Syncthing" }.toSet()

    private val started get() = shadowOf(context).nextStartedService

    @Test
    fun nothingHappensWhileItIsOff() = runBlocking {
        val before = threads() // of tests before this one
        shadowOf(context).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        val syncthing = Syncthing(context)
        syncthing.ensureRunning()
        assertEquals(SyncthingStatus(), syncthing.status.first())
        assertFalse(syncthing.isEnabled())
        assertFalse(SyncthingControl.startService(context))
        assertNull(started)
        assertFalse(File(context.noBackupFilesDir, "syncthing").exists(), "files were made")
        assertEquals(before, threads(), "the thread was started")
        assertTrue(context.getSystemService(android.app.NotificationManager::class.java).notificationChannels.isEmpty())
        assertTrue(context.getSystemService(android.app.job.JobScheduler::class.java).allPendingJobs.isEmpty())
    }

    @Test
    fun itStartsWhenItIsOn() {
        turnOn()
        assertTrue(SyncthingControl.startService(context))
        assertEquals(SyncthingService::class.java.name, assertNotNull(started).component?.className)
    }

    @Test
    fun itDoesNotStartWhileRelaisIsInstalled() {
        turnOn()
        installRelais()
        assertFalse(SyncthingControl.startService(context))
        assertNull(started)
        assertEquals("package:local.relais.android", RelaisGuard.page(context)?.dataString)
    }

    @Test
    fun itDoesNotStartWithoutTheFiles() {
        SyncthingApp.preferences(context).edit().putBoolean(SyncthingControl.PREF_ENABLED, true).commit()
        shadowOf(context).denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertFalse(SyncthingControl.startService(context))
        assertNull(started)
    }

    @Test
    fun anImportReplacesTheSetupAndLeavesItOff() {
        val old = File(Constants.getHomeDir(context), "index-v2/main.db").apply { parentFile!!.mkdirs(); writeText("old index") }
        val files = setOf("config.xml", "cert.pem").associateWith { javaClass.getResourceAsStream("/$it")!!.readBytes() } +
            ("key.pem" to "-----BEGIN PRIVATE KEY-----".toByteArray())
        val setup = SyncthingBackup.setup(files, mapOf(Constants.PREF_RUN_ON_WIFI to false))
        val result = SyncthingEngine(context).install(setup)

        assertEquals(setup.deviceId, result.deviceId)
        assertEquals(listOf("Notes"), result.missing)
        assertTrue(result.insideRelais.isEmpty())
        assertFalse(old.exists())
        assertEquals(files.keys, Constants.getHomeDir(context).list()!!.toSet())
        assertEquals(1, Constants.getHomeDir(context).parentFile!!.list()!!.size, "a temporary copy was left")
        val preferences = SyncthingApp.preferences(context)
        assertFalse(preferences.getBoolean(Constants.PREF_RUN_ON_WIFI, true))
        assertTrue(preferences.getBoolean(Constants.PREF_CHECK_FOLDERS_AT_START, false))
        assertFalse(SyncthingControl.isEnabled(context))
        assertNull(started)
    }

    @Test
    fun foldersInsideRelaisAreFound() {
        assertTrue(isInsideRelais("/storage/emulated/0/Android/data/local.relais.android/files/Camera"))
        assertTrue(isInsideRelais("/storage/emulated/0/Android/media/local.relais.android"))
        assertFalse(isInsideRelais("/storage/emulated/0/DCIM"))
        assertFalse(isInsideRelais(null))
    }
}
