// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations.core

import kotlinx.serialization.Serializable
import java.time.ZonedDateTime

/** What has to outlive Escale's process, or an automation would start again each time Android restarts Escale. */
@Serializable
data class Memory(
    /** The automations that are active, and whether their steps really ran: without that, there is nothing to end. */
    val active: Map<String, Boolean> = emptyMap(),
    /** When each last started, for [Automation.pause]. */
    val started: Map<String, Long> = emptyMap(),
    /** Until when the clock's moments have been dealt with. */
    val checked: Long = 0,
    /** How often the phone had started when Escale last heard of it. */
    val boots: Int? = null,
)

sealed interface Decision {
    val automation: Automation

    data class Start(override val automation: Automation, val event: Event? = null) : Decision

    /** It is over: what still runs of it stops, and its steps for the end come. */
    data class End(override val automation: Automation) : Decision

    /** It would have started, but for its [Automation.pause]. */
    data class TooSoon(override val automation: Automation) : Decision
}

/** Decides what starts and what ends. It changes nothing itself: each answer has the new [Memory]. */
object Judge {
    data class Verdict(val memory: Memory, val decisions: List<Decision> = emptyList())

    /** After something about the phone or the automations changed. Those that are [held] stay as they are. */
    fun look(automations: List<Automation>, facts: Facts, memory: Memory, now: ZonedDateTime, held: Set<String> = emptySet()): Verdict {
        var active = memory.active
        var started = memory.started
        val decisions = mutableListOf<Decision>()
        for (automation in automations) {
            if (automation.id in held) continue
            val was = active[automation.id]
            val holds = when {
                !automation.enabled || !automation.lasts -> false
                else -> all(automation.conditions, facts, now) ?: continue
            }
            if (holds == (was != null)) continue
            if (!holds) {
                active = active - automation.id
                if (was == true) decisions += Decision.End(automation)
            } else if (tooSoon(automation, started, now)) {
                active = active + (automation.id to false)
                decisions += Decision.TooSoon(automation)
            } else {
                active = active + (automation.id to true)
                started = started + (automation.id to now.millis)
                decisions += Decision.Start(automation)
            }
        }
        val ids = automations.map { it.id }.toSet()
        return Verdict(memory.copy(active = active.filterKeys { it in ids }, started = started.filterKeys { it in ids }), decisions)
    }

    /** After something happened. */
    fun happen(automations: List<Automation>, facts: Facts, memory: Memory, event: Event, now: ZonedDateTime): Verdict =
        moments(automations, facts, memory, now) { condition -> event.takeIf { Rules.fits(condition, it) } }

    /** After the clock went on: the moments since [Memory.checked], if they are not long gone, as when the phone was off. */
    fun tick(automations: List<Automation>, facts: Facts, memory: Memory, now: ZonedDateTime): Verdict {
        val since = maxOf(memory.checked, now.millis - LATE).coerceAtMost(now.millis)
        val from = now.minusNanos((now.millis - since) * 1_000_000)
        return moments(automations, facts, memory.copy(checked = now.millis), now) { condition ->
            if (Rules.nextMoment(condition, from)?.let { it <= now } == true) Event(condition.kind) else null
        }
    }

    private fun moments(automations: List<Automation>, facts: Facts, memory: Memory, now: ZonedDateTime, find: (Condition) -> Event?): Verdict {
        var started = memory.started
        val decisions = mutableListOf<Decision>()
        for (automation in automations) {
            if (!automation.enabled) continue
            val (moments, lasting) = automation.conditions.partition { it.isMoment }
            val event = moments.firstNotNullOfOrNull(find) ?: continue
            // What is not known does not hold: it has to be so at this very moment.
            if (lasting.isNotEmpty() && all(lasting, facts, now) != true) continue
            if (tooSoon(automation, started, now)) decisions += Decision.TooSoon(automation) else {
                started = started + (automation.id to now.millis)
                decisions += Decision.Start(automation, event)
            }
        }
        return Verdict(memory.copy(started = started), decisions)
    }

    /** When the clock could next matter to any of them; null when it never does. */
    fun next(automations: List<Automation>, facts: Facts, now: ZonedDateTime): ZonedDateTime? =
        automations.filter { it.enabled }.flatMap { automation ->
            // Next to a moment, what lasts only counts when the moment comes: its own changes need not wake the phone.
            automation.conditions.mapNotNull { if (automation.lasts) Rules.nextChange(it, facts, now) else Rules.nextMoment(it, now) }
        }.minOrNull()

    /** One that does not hold settles it, even if others are not known. */
    private fun all(conditions: List<Condition>, facts: Facts, now: ZonedDateTime): Boolean? {
        val each = conditions.map { Rules.holds(it, facts, now) }
        return if (false in each) false else if (null in each) null else true
    }

    private fun tooSoon(automation: Automation, started: Map<String, Long>, now: ZonedDateTime): Boolean {
        val last = started[automation.id] ?: return false
        // A clock that was set back must not hold it up for long.
        return automation.pause > 0 && now.millis - last in 0 until automation.pause * 60_000L
    }

    /** How late a moment of the clock may be dealt with, in milliseconds. */
    private const val LATE = 10 * 60_000L
}
