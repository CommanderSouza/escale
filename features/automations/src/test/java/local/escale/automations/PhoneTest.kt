// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.app.Application
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import local.escale.automations.core.Facts
import local.escale.automations.core.Place
import local.escale.automations.core.Screen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import java.time.Duration

/** What Android tells, as [Facts]. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class PhoneTest {
    private val app = RuntimeEnvironment.getApplication()
    private val phone = Phone(app) { true }
    private val scope = CoroutineScope(Dispatchers.Default)
    @Volatile private var facts = Facts()

    @After
    fun tearDown() = scope.cancel()

    private fun follow(watch: Watch) = scope.launch { phone.follow(watch).collect { facts = it(facts) } }

    private fun until(what: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!what()) { shadowOf(app.mainLooper).idleFor(Duration.ofMillis(200)); delay(20) } } }

    @Test
    fun `the app in front, and none with the screen off`() {
        val usage = shadowOf(app.getSystemService(UsageStatsManager::class.java))
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        fun open(name: String) = usage.addEvent(name, System.currentTimeMillis(), UsageEvents.Event.MOVE_TO_FOREGROUND)
        open("org.example.one")
        follow(Watch.AppInFront)
        until { facts.app == "org.example.one" }
        open("org.example.two")
        until { facts.app == "org.example.two" }
        power.turnScreenOn(false)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        until { facts.app == "" }
        power.turnScreenOn(true)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        until { facts.app == "org.example.two" }
    }

    @Test
    fun screen() {
        follow(Watch.Display)
        until { facts.screen == Screen.Unlocked }
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        until { facts.screen == Screen.Off }
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        until { facts.screen == Screen.Unlocked }
    }

    @Test
    fun headphones() {
        val audio = shadowOf(app.getSystemService(AudioManager::class.java))
        follow(Watch.Headphones)
        fun device(type: Int) = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
        val headset = device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        runBlocking { delay(300) }
        audio.addOutputDevice(device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), true)
        until { facts.headphones == false }
        audio.addOutputDevice(headset, true)
        until { facts.headphones == true }
        audio.removeOutputDevice(headset, true)
        until { facts.headphones == false }
    }

    @Test
    fun modes() {
        follow(Watch.Modes)
        until { facts.modes["saver"] == false }
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(true)
        app.sendBroadcast(Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        until { facts.modes["saver"] == true }
    }

    @Test
    fun `all of them can be followed and forgotten`() {
        val all = listOf(
            Watch.Charge, Watch.Headphones, Watch.Display, Watch.WifiNetwork, Watch.Internet, Watch.BluetoothDevices, Watch.AppInFront, Watch.Modes, Watch.Appointments, Watch.Position(Place(1.0, 2.0, 300.0)),
        )
        val problems = mutableListOf<Throwable>()
        val jobs = all.map { watch -> scope.launch { try { phone.follow(watch).collect { facts = it(facts) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { problems += e } } }
        until { facts.modes.isNotEmpty() && facts.screen != null }
        runBlocking { delay(300) }
        jobs.forEach { it.cancel() }
        runBlocking { delay(100) }
        shadowOf(app.mainLooper).idle()
        assertEquals(emptyList<Throwable>(), problems)
        for (watch in all) facts = phone.forget(watch)(facts)
        assertEquals(Facts(), facts)
    }

    @Test
    fun `says so when it may not`() {
        for (watch in listOf(Watch.AppInFront, Watch.BluetoothDevices, Watch.Position(Place(1.0, 2.0, 300.0)))) {
            val answer = scope.async { runCatching { Phone(app) { false }.follow(watch).collect {} } }
            until { answer.isCompleted }
            assertTrue("$watch", runBlocking { answer.await() }.exceptionOrNull() is SecurityException)
        }
    }
}
