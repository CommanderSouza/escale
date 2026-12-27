// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Bundle
import android.provider.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import local.escale.automations.core.Again
import local.escale.automations.core.Automation
import local.escale.automations.core.Check
import local.escale.automations.core.Condition
import local.escale.automations.core.Event
import local.escale.automations.core.Outcome
import local.escale.automations.core.Step
import local.escale.ntfy.core.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections

/** From what the phone tells to the steps, with steps that only write down that they ran. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class AutomationsTest {
    private val app = RuntimeEnvironment.getApplication()
    private val notifications = MutableSharedFlow<de.mm20.launcher2.notifications.Notification>(extraBufferCapacity = 8)
    private val messages = MutableSharedFlow<Message>(extraBufferCapacity = 8)
    private val done: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val doer = Doer { step, here ->
        when (step.kind) {
            "log" -> done += here.fill(step["text"])
            "wait" -> here.wait(step["millis"].toLong())
            "set" -> here.set(step["name"], here.fill(step["value"]))
            "automation" -> here.other(step["automation"], step["do"])
            "http" -> throw Failed("no")
            "copy" -> error("a bug")
        }
    }

    private fun make() = Automations(app, Phone(app) { true }, doer, notifications, messages)
    private val automations by lazy { make() }

    private fun say(text: String) = Step("log", mapOf("text" to text))
    private fun wait(millis: Long) = Step("wait", mapOf("millis" to "$millis"))
    private fun known(vararg all: Automation) = runBlocking {
        automations.saved.filterNotNull().first()
        all.forEach(automations::save)
        delay(200)
    }

    private fun power(plugged: Int, level: Int = 50) = @Suppress("DEPRECATION") app.sendStickyBroadcast(
        Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_PLUGGED, plugged).putExtra(BatteryManager.EXTRA_LEVEL, level).putExtra(BatteryManager.EXTRA_SCALE, 100),
    )

    /** Lets the main thread and the engine's work until [what] is so. */
    private fun until(what: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!what()) { shadowOf(app.mainLooper).idle(); delay(20) } } }

    private fun runs() = automations.runs.value.map { it.name to it.outcome }

    @Before
    fun unplugged() = power(0)

    @Test
    fun `charging starts it and unplugging ends it`() {
        known(Automation("a", "Desk", true, listOf(Condition(Condition.POWER)), listOf(say("on")), listOf(say("off"))))
        until { automations.service.value != null }
        assertEquals(emptyList<String>(), done)
        power(BatteryManager.BATTERY_PLUGGED_USB)
        until { done == listOf("on") }
        assertEquals(setOf("a"), automations.active.value)
        // Another percent is not another start.
        power(BatteryManager.BATTERY_PLUGGED_USB, 51)
        power(0)
        until { done == listOf("on", "off") }
        until { automations.runs.value.size == 2 }
        assertEquals(listOf(true, false), automations.runs.value.map { it.end })
    }

    @Test
    fun `turning it off ends it and lets Escale sleep`() {
        known(Automation("a", "Desk", true, listOf(Condition(Condition.POWER)), listOf(say("on")), listOf(say("off"))))
        power(BatteryManager.BATTERY_PLUGGED_USB)
        until { done == listOf("on") }
        automations.setEnabled("a", false)
        until { done == listOf("on", "off") && automations.service.value == null }
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, app.packageManager.getComponentEnabledSetting(ComponentName(app, ClockReceiver::class.java)))
        assertNull(alarm())
    }

    @Test
    fun `what was going on is still so after Escale was ended`() {
        known(Automation("a", "Desk", true, listOf(Condition(Condition.POWER)), listOf(say("on")), listOf(say("off"))))
        power(BatteryManager.BATTERY_PLUGGED_USB)
        until { done == listOf("on") }
        until { automations.runs.value.size == 1 }
        val next = make()
        until { next.active.value == setOf("a") }
        runBlocking { delay(300) }
        assertEquals(listOf("on"), done)
        assertEquals("Desk", next.runs.value.single().name)
    }

    @Test
    fun `an open page holds it back`() {
        val release = automations.hold("a")
        known(Automation("a", "Desk", true, listOf(Condition(Condition.POWER)), listOf(say("on"))))
        power(BatteryManager.BATTERY_PLUGGED_USB)
        until { automations.service.value != null }
        runBlocking { delay(300) }
        assertEquals(emptyList<String>(), done)
        release()
        until { done == listOf("on") }
    }

    private fun alarm() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.firstOrNull()

    @Test
    fun `a clock needs no service, only an alarm`() {
        known(Automation("a", "Morning", true, listOf(Condition(Condition.AT, mapOf("time" to "07:00"))), listOf(say("up"))))
        until { alarm() != null }
        assertNull(automations.service.value)
        assertEquals(emptyList<String>(), done)
        automations.setEnabled("a", false)
        until { alarm() == null }
    }

    @Test
    fun `a time that has just passed is not made up for`() {
        val time = java.time.LocalTime.now().minusMinutes(2).let { "%02d:%02d".format(it.hour, it.minute) }
        known(Automation("a", "Just now", true, listOf(Condition(Condition.AT, mapOf("time" to time))), listOf(say("late"))))
        until { alarm() != null }
        runBlocking { automations.ring() }
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `texts know the event and variables stay`() {
        known(
            Automation("n", "Mail", true, listOf(Condition(Condition.NOTIFICATION, mapOf("text" to "code"))), listOf(say("{{event.title}}: {{event.text | upper}}"), Step("set", mapOf("name" to "count", "value" to "{{count | default: 0 | add: 1}}")))),
        )
        arrive("Bank", "your code")
        until { automations.runs.value.size == 1 && automations.running.value.isEmpty() }
        assertEquals(listOf("Bank: YOUR CODE"), done)
        // The same again is only an update, another text is not.
        arrive("Bank", "your code")
        arrive("Bank", "nothing")
        arrive("Bank", "a new code")
        until { done.size == 2 && automations.saved.value!!.variables["count"] == "2" }
        val next = make()
        until { next.saved.value?.variables?.get("count") == "2" }
    }

    private fun arrive(title: String, text: String) {
        until { notifications.subscriptionCount.value > 0 }
        val extras = Bundle().apply { putCharSequence(Notification.EXTRA_TITLE, title); putCharSequence(Notification.EXTRA_TEXT, text) }
        notifications.tryEmit(de.mm20.launcher2.notifications.Notification(1, "key", "org.example", 0, true, true, 0, 0, null, extras, 0, null))
    }

    @Test
    fun `an ntfy message starts it`() {
        known(Automation("m", "Script", true, listOf(Condition(Condition.NTFY, mapOf("topic" to "https://ntfy.sh/home"))), listOf(say("{{event.topic}} {{event.text}}"))))
        messages.tryEmit(Message("1", System.currentTimeMillis() / 1000, topic = "other", message = "no", server = "https://ntfy.sh"))
        messages.tryEmit(Message("2", System.currentTimeMillis() / 1000, topic = "home", message = "yes", server = "https://ntfy.sh"))
        until { done == listOf("home yes") }
    }

    @Test
    fun `a message that comes hours late starts nothing`() {
        known(Automation("m", "Script", true, listOf(Condition(Condition.NTFY)), listOf(say("{{event.text}}"))))
        val now = System.currentTimeMillis() / 1000
        messages.tryEmit(Message("1", now - 3600, topic = "home", message = "old", server = "https://ntfy.sh"))
        messages.tryEmit(Message("2", now - 60, topic = "home", message = "new", server = "https://ntfy.sh"))
        until { done == listOf("new") }
    }

    @Test
    fun `many messages at once do not turn it off`() {
        known(Automation("m", "Script", true, listOf(Condition(Condition.NTFY)), listOf(say("{{event.text}}"))))
        for (i in 1..30) {
            messages.tryEmit(Message("$i", System.currentTimeMillis() / 1000, topic = "home", message = "$i", server = "https://ntfy.sh"))
            runBlocking { delay(30) }
        }
        until { automations.runs.value.any { it.outcome == Outcome.Skipped } && automations.running.value.isEmpty() }
        assertEquals((1..20).map { "$it" }, done)
        assertTrue(automations.saved.value!!.automations.single().enabled)
    }

    @Test
    fun `a step that fails ends the run unless it may`() {
        known(
            Automation("a", "Stops", steps = listOf(Step("http"), say("never"))),
            Automation("b", "Goes on", steps = listOf(Step("http", goOn = true), Step("copy", goOn = true), say("still"))),
        )
        automations.run("a")
        automations.run("b")
        until { automations.runs.value.size == 2 }
        assertEquals(listOf("still"), done)
        assertTrue(runs().all { it.second == Outcome.Failed })
        assertTrue(automations.runs.value.any { it.reason.endsWith("a bug") })
    }

    @Test
    fun `a check leaves a step out, and stop ends it`() {
        known(Automation("a", "Checks", steps = listOf(say("one").copy(only = Check("{{none}}", right = "x")), say("two").copy(only = Check("{{none}}")), Step("stop"), say("three"))))
        automations.run("a")
        until { runs() == listOf("Checks" to Outcome.Done) }
        assertEquals(listOf("two"), done)
    }

    @Test
    fun `again while it runs`() {
        val steps = listOf(say("start"), wait(400), say("end"))
        known(Automation("s", "Skip", steps = steps), Automation("r", "Restart", steps = steps, again = Again.Restart), Automation("q", "Queue", steps = steps, again = Again.Queue))
        fun twice(id: String): List<String> {
            done.clear()
            automations.run(id)
            until { done.size == 1 }
            automations.run(id)
            until { id !in automations.running.value }
            return done.toList()
        }
        assertEquals(listOf("start", "end"), twice("s"))
        assertEquals(Outcome.Skipped, automations.runs.value.first { it.outcome != Outcome.Done }.outcome)
        assertEquals(listOf("start", "start", "end"), twice("r"))
        assertEquals(listOf("start", "end", "start", "end"), twice("q"))
    }

    @Test
    fun `the end stops what still runs`() {
        known(Automation("a", "Desk", true, listOf(Condition(Condition.POWER)), listOf(say("on"), wait(120_000), say("never")), listOf(say("off"))))
        power(BatteryManager.BATTERY_PLUGGED_USB)
        until { done == listOf("on") && alarm() != null } // the long wait has an alarm of its own
        power(0)
        until { done == listOf("on", "off") }
        until { automations.runs.value.size == 2 }
        assertEquals(listOf(Outcome.Done, Outcome.Stopped), automations.runs.value.map { it.outcome })
        until { alarm() == null }
    }

    @Test
    fun `one that starts itself is turned off`() {
        known(Automation("a", "Mirror", true, listOf(Condition(Condition.NTFY)), listOf(Step("automation", mapOf("automation" to "a", "do" to "run"))), again = Again.Queue))
        automations.run("a")
        until { automations.runs.value.any { it.outcome == Outcome.Failed } }
        runBlocking { delay(500) }
        assertTrue(automations.runs.value.size < 60)
        assertTrue(automations.running.value.isEmpty())
    }

    @Test
    fun `two that bring each other about are turned off`() {
        fun flip(id: String, to: String) = Automation(id, id, true, listOf(Condition(Condition.VARIABLE, mapOf("name" to "x", "value" to id))), listOf(Step("set", mapOf("name" to "x", "value" to to))))
        known(flip("1", "2"), flip("2", "1"))
        automations.setVariable("x", "1")
        until { automations.saved.value!!.automations.any { !it.enabled } }
        runBlocking { delay(300) }
        val count = automations.runs.value.size
        runBlocking { delay(300) }
        assertEquals(count, automations.runs.value.size)
    }

    @Test
    fun `a backup brings them back`() {
        known(Automation("a", "Desk", true, listOf(Condition(Condition.POWER)), listOf(say("on"))), Automation("b", "Hand"))
        automations.setVariable("home", "yes")
        until { automations.saved.value!!.variables.isNotEmpty() }
        val folder = File(app.cacheDir, "backup").apply { mkdirs() }
        runBlocking { automations.backup(folder) }
        val before = automations.saved.value
        automations.delete("a")
        automations.removeVariable("home")
        runBlocking { automations.restore(folder) }
        assertEquals(before, automations.saved.value)
        // A folder without the file, as from an older Escale, changes nothing.
        runBlocking { automations.restore(File(app.cacheDir, "none")) }
        assertEquals(before, automations.saved.value)
    }

    @Test
    fun `what was active before a backup came back does not end later`() {
        val desk = Automation("a", "Desk", false, listOf(Condition(Condition.POWER)), listOf(say("on")), listOf(say("off")))
        known(desk)
        val folder = File(app.cacheDir, "off").apply { mkdirs() }
        runBlocking { automations.backup(folder) }
        automations.setEnabled("a", true)
        power(BatteryManager.BATTERY_PLUGGED_USB)
        until { done == listOf("on") }
        runBlocking { automations.restore(folder); delay(300) }
        val next = make()
        until { next.saved.value != null }
        runBlocking { delay(300) }
        assertEquals(listOf("on"), done)
    }

    @Test
    fun `a tag and a start of the phone`() {
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 7)
        known(
            Automation("t", "Door", true, listOf(Condition(Condition.TAG, mapOf("tag" to "04AB"))), listOf(say("door"))),
            Automation("b", "Boot", true, listOf(Condition(Condition.BOOT)), listOf(say("boot"))),
        )
        until { app.packageManager.getComponentEnabledSetting(ComponentName(app as Context, TagActivity::class.java)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED }
        runBlocking {
            automations.happen(Event(Condition.TAG, mapOf("tag" to "FF")))
            automations.happen(Event(Condition.TAG, mapOf("tag" to "04ab")))
        }
        until { done == listOf("door") }
        // Android also says this after Escale was stopped in the settings, but then the phone was not started.
        runBlocking { automations.booted() }
        assertEquals(listOf("door"), done)
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 8)
        runBlocking { automations.booted() }
        until { done == listOf("door", "boot") }
        runBlocking { automations.booted() }
        assertEquals(listOf("door", "boot"), done)
        assertNull(automations.service.value)
    }
}
