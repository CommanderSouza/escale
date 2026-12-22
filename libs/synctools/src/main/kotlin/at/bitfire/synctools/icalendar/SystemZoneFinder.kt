/* Part of Escale. GPL-3.0-or-later. */
package at.bitfire.synctools.icalendar

import net.fortuna.ical4j.model.ZoneRulesBuilder
import net.fortuna.ical4j.model.component.VTimeZone
import net.fortuna.ical4j.transform.compliance.TzHelper
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.zone.ZoneRules
import java.util.Collections

/**
 * Finds the system timezone that stands for a VTIMEZONE whose TZID the system does not know. Repeating events
 * need one: a point in time would not follow daylight saving.
 */
internal object SystemZoneFinder {

    /** By the text of the VTIMEZONE. A calendar tends to repeat the same ones in every event. */
    private val found: MutableMap<String, ZoneId> = Collections.synchronizedMap(object : LinkedHashMap<String, ZoneId>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ZoneId>?) = size > 32
    })

    fun find(definition: VTimeZone): ZoneId? {
        val text = definition.toString()
        return found[text] ?: search(definition)?.also { found[text] = it }
    }

    private fun search(definition: VTimeZone): ZoneId? {
        val name = definition.timeZoneId?.value ?: return null
        return byName(name) ?: try {
            byRules(ZoneRulesBuilder().vTimeZone(definition).build(), Instant.now())
        } catch (_: RuntimeException) {
            null // not a valid definition
        }
    }

    /** From names like `/freeassociation.sourceforge.net/Tzfile/Europe/Vienna` and the names Windows uses. */
    fun byName(name: String): ZoneId? =
        ZoneId.getAvailableZoneIds().filter { '/' in it && name.endsWith("/$it") }.maxByOrNull { it.length }?.let { ZoneId.of(it) }
            ?: TzHelper.getCorrectedTimeZoneIdFrom(name)?.takeIf { it in ZoneId.getAvailableZoneIds() }?.let { ZoneId.of(it) }

    /** The timezone that agrees with [rules] most often around [now]. The device's own wins a tie. */
    fun byRules(rules: ZoneRules, now: Instant): ZoneId? {
        val offsets = (-104L..156L).map { now + Duration.ofDays(7 * it) }.map { it to rules.getOffset(it) }
        val own = ZoneId.systemDefault()
        val others = ZoneId.getAvailableZoneIds().filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }.sorted().map { ZoneId.of(it) }
        return (listOf(own) + others).maxByOrNull { zone -> offsets.count { (time, offset) -> zone.rules.getOffset(time) == offset } }
    }
}
