// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import local.escale.automations.core.Automation
import local.escale.automations.core.Condition
import local.escale.automations.core.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KindsTest {
    @Test
    fun `each has an id of its own and can be made`() {
        assertEquals(ConditionKind.entries.size, ConditionKind.entries.map { it.id }.toSet().size)
        assertEquals(StepKind.entries.size, StepKind.entries.map { it.id }.toSet().size)
        for (kind in ConditionKind.entries) assertEquals(kind, ConditionKind.of(kind.make()))
        for (kind in StepKind.entries) assertEquals(kind, StepKind.of(kind.make()))
        assertEquals(Condition.MOMENTS, ConditionKind.entries.filter { it.group == Group.Moments }.map { it.id }.toSet())
    }

    @Test
    fun `asks only for what it needs`() {
        fun needs(condition: Condition) = Automation("a", conditions = listOf(condition)).needs()
        assertEquals(emptySet<Need>(), needs(Condition(Condition.WIFI)))
        assertEquals(setOf(Need.Location, Need.LocationAlways, Need.LocationOn), needs(Condition(Condition.WIFI, mapOf("names" to "Home"))))
        fun needs(step: Step) = Automation("a", steps = listOf(step)).needs()
        assertEquals(emptySet<Need>(), needs(Step("http", mapOf("link" to "https://example.org/a"))))
        assertEquals(setOf(Need.LocalNetwork), needs(Step("http", mapOf("link" to "http://192.168.1.5:8123/api"))))
        assertEquals(emptySet<Need>(), needs(Step("tunnel", mapOf("state" to "off"))))
        assertEquals(setOf(Need.Shizuku), needs(Step("wifi", mapOf("state" to "off"))))
        // Steps for an end that never comes need nothing.
        assertEquals(emptySet<Need>(), Automation("a", endSteps = listOf(Step("wifi"))).needs())
    }

    @Test
    fun `knows home addresses`() {
        for (link in listOf("http://10.0.0.1", "http://172.20.1.1/x", "http://nas/", "https://user@box.local:80/a", "http://ha.home.arpa")) assertTrue(link, isLocal(link))
        for (link in listOf("https://example.org", "http://172.40.0.1", "https://110.0.0.1", "")) assertFalse(link, isLocal(link))
    }

    @Test
    fun `stays awake only for what has to be watched`() {
        fun watching(vararg kinds: String, on: Boolean = true) = Automation("a", enabled = on, conditions = kinds.map { Condition(it) }).needsWatching()
        assertFalse(watching())
        assertFalse(watching(Condition.AT, Condition.TIME, Condition.TAG, Condition.NOTIFICATION, Condition.VARIABLE))
        assertTrue(watching(Condition.AT, Condition.WIFI))
        assertFalse(watching(Condition.WIFI, on = false))
        // Whatever has to be watched is watched.
        for (kind in ConditionKind.entries) assertEquals(kind.name, watching(kind.id), Watch.of(kind.make().copy(values = mapOf("latitude" to "1", "longitude" to "1"))) != null)
    }

    @Test
    fun `brightness follows Android's slider`() {
        assertEquals(1, Actions.brightness(0))
        assertEquals(22, Actions.brightness(50))
        assertEquals(255, Actions.brightness(100))
        assertTrue((0..99).all { Actions.brightness(it) <= Actions.brightness(it + 1) })
    }

    @Test
    fun `looks less often from far away`() {
        assertEquals(60_000, Phone.pauseAt(300.0, false))
        assertTrue(Phone.pauseAt(8_000.0, false) > 60_000)
        assertTrue(Phone.pauseAt(30_000.0, null) > Phone.pauseAt(8_000.0, false))
    }
}
