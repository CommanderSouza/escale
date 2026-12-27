// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class JudgeTest {
    private val now = ZonedDateTime.parse("2026-12-27T12:00:00-03:00[America/Sao_Paulo]")
    private val charging = Automation("a", "Charging", true, listOf(Condition(Condition.POWER)))
    private val plugged = Facts(power = Power.Usb)
    private val unplugged = Facts(power = Power.None)

    private fun Judge.Verdict.names() = decisions.map { it::class.simpleName + " " + it.automation.id }

    @Test
    fun `starts once and ends once`() {
        val start = Judge.look(listOf(charging), plugged, Memory(), now)
        assertEquals(listOf("Start a"), start.names())
        assertTrue(Judge.look(listOf(charging), plugged, start.memory, now).decisions.isEmpty())
        // Nothing known, as just after Escale's process came back: it stays as it is.
        val blind = Judge.look(listOf(charging), Facts(), start.memory, now)
        assertEquals(start.memory to emptyList<Decision>(), blind.memory to blind.decisions)
        val end = Judge.look(listOf(charging), unplugged, start.memory, now)
        assertEquals(listOf("End a"), end.names())
        assertTrue(end.memory.active.isEmpty())
    }

    @Test
    fun `turning it off ends it, removing it does not`() {
        val memory = Judge.look(listOf(charging), plugged, Memory(), now).memory
        assertEquals(listOf("End a"), Judge.look(listOf(charging.copy(enabled = false)), plugged, memory, now).names())
        val gone = Judge.look(emptyList(), plugged, memory, now)
        assertEquals(Memory() to emptyList<Decision>(), gone.memory to gone.decisions)
    }

    @Test
    fun `one that does not hold settles it even if others are not known`() {
        val both = charging.copy(conditions = charging.conditions + Condition(Condition.HEADPHONES))
        val memory = Memory(active = mapOf("a" to true))
        assertEquals(listOf("End a"), Judge.look(listOf(both), unplugged, memory, now).names())
        assertTrue(Judge.look(listOf(both), plugged, memory, now).decisions.isEmpty())
    }

    @Test
    fun `too soon neither starts nor ends`() {
        val rarely = charging.copy(pause = 30)
        val first = Judge.look(listOf(rarely), plugged, Memory(), now).memory
        val off = Judge.look(listOf(rarely), unplugged, first, now).memory
        val again = Judge.look(listOf(rarely), plugged, off, now.plusMinutes(29))
        assertEquals(listOf("TooSoon a"), again.names())
        assertTrue(Judge.look(listOf(rarely), unplugged, again.memory, now.plusMinutes(29)).decisions.isEmpty())
        assertEquals(listOf("Start a"), Judge.look(listOf(rarely), plugged, off, now.plusMinutes(30)).names())
    }

    @Test
    fun `a moment counts only while the rest holds`() {
        val tag = Condition(Condition.TAG, mapOf("tag" to "04"))
        val both = Automation("t", "Tag at night", true, listOf(tag, Condition(Condition.POWER)))
        val scan = Event(Condition.TAG, mapOf("tag" to "04"))
        assertEquals(listOf("Start t"), Judge.happen(listOf(both), plugged, Memory(), scan, now).names())
        assertTrue(Judge.happen(listOf(both), unplugged, Memory(), scan, now).decisions.isEmpty())
        assertTrue(Judge.happen(listOf(both), Facts(), Memory(), scan, now).decisions.isEmpty())
        // The same moment twice is two runs, and the state alone never starts it.
        assertEquals(2, (1..2).sumOf { Judge.happen(listOf(both), plugged, Memory(), scan, now).decisions.size })
        assertTrue(Judge.look(listOf(both), plugged, Memory(), now).decisions.isEmpty())
    }

    @Test
    fun `one that is held stays as it is`() {
        val on = Memory(active = mapOf("a" to true))
        assertEquals(on to emptyList<Decision>(), Judge.look(listOf(charging), unplugged, on, now, setOf("a")).let { it.memory to it.decisions })
        assertTrue(Judge.look(listOf(charging), plugged, Memory(), now, setOf("a")).decisions.isEmpty())
    }

    @Test
    fun `by hand only without conditions`() = assertTrue(Judge.look(listOf(charging.copy(conditions = emptyList())), plugged, Memory(), now).decisions.isEmpty())

    @Test
    fun `an alarm rings once, also a bit late, but not hours later`() {
        val alarm = Automation("m", "Morning", true, listOf(Condition(Condition.AT, mapOf("time" to "07:00"))))
        val seven = now.withHour(7)
        val before = Memory(checked = seven.minusHours(3).millis)
        val rung = Judge.tick(listOf(alarm), Facts(), before, seven)
        assertEquals(listOf("Start m"), rung.names())
        assertTrue(Judge.tick(listOf(alarm), Facts(), rung.memory, seven.plusSeconds(5)).decisions.isEmpty())
        assertEquals(1, Judge.tick(listOf(alarm), Facts(), before, seven.plusMinutes(4)).decisions.size)
        assertTrue(Judge.tick(listOf(alarm), Facts(), before, seven.plusHours(2)).decisions.isEmpty())
        assertEquals(seven.plusDays(1), Judge.next(listOf(alarm), Facts(), seven))
        assertEquals(null, Judge.next(listOf(alarm.copy(enabled = false), charging), Facts(), seven))
    }

    @Test
    fun `next to a moment, a window wakes nobody`() {
        val window = Condition(Condition.TIME, mapOf("from" to "22:00", "to" to "23:00"))
        val seven = now.withHour(7)
        assertEquals(22, Judge.next(listOf(Automation("w", enabled = true, conditions = listOf(window))), Facts(), seven)!!.hour)
        assertEquals(null, Judge.next(listOf(Automation("w", enabled = true, conditions = listOf(window, Condition(Condition.NTFY)))), Facts(), seven))
    }

    @Test
    fun `a clock that was set back does not hold up a pause`() {
        val rarely = charging.copy(pause = 60)
        val memory = Memory(started = mapOf("a" to now.plusHours(5).millis))
        assertEquals(listOf("Start a"), Judge.look(listOf(rarely), plugged, memory, now).names())
    }
}
