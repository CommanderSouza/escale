// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * When something is so, do something.
 *
 * Its [conditions] are of two sorts, see [Condition]. With only lasting ones it is active while all of them hold: the
 * [steps] run when that begins, the [endSteps] when it is over. With a moment among them, the steps run each time one
 * of the moments comes while the lasting ones hold, and there is no end. Without any, it runs by hand only.
 */
@Serializable
data class Automation(
    val id: String,
    val name: String = "",
    val enabled: Boolean = false,
    val conditions: List<Condition> = emptyList(),
    val steps: List<Step> = emptyList(),
    val endSteps: List<Step> = emptyList(),
    val again: Again = Again.Skip,
    /** At most one start in so many minutes; 0 for no limit. */
    val pause: Int = 0,
) {
    /** Whether it is something that lasts, and so has an end. */
    val lasts get() = conditions.isNotEmpty() && conditions.none { it.isMoment }
}

/** What to do when it starts again while its steps still run. */
@Serializable
enum class Again { Skip, Restart, Queue }

/** Something to look at. The kinds are in `ConditionKind`, those that this version does not know are kept but never hold. */
@Serializable
data class Condition(val kind: String, val values: Map<String, String> = emptyMap(), val not: Boolean = false) {
    /** A moment, such as an alarm or a notification, and not something that lasts. */
    val isMoment get() = kind in MOMENTS

    operator fun get(key: String): String = values[key].orEmpty()

    companion object {
        const val TIME = "time"
        const val DARK = "dark"
        const val POWER = "power"
        const val BATTERY = "battery"
        const val WIFI = "wifi"
        const val ONLINE = "online"
        const val BLUETOOTH = "bluetooth"
        const val HEADPHONES = "headphones"
        const val SCREEN = "screen"
        const val APP = "app"
        const val PLACE = "place"
        const val CALENDAR = "calendar"
        const val MODE = "mode"
        const val VARIABLE = "variable"

        const val AT = "at"
        const val SUN = "sun"
        const val EVERY = "every"
        const val NOTIFICATION = "notification"
        const val NTFY = "ntfy"
        const val TAG = "tag"
        const val BOOT = "boot"

        /** Those that a clock brings. */
        val CLOCK = setOf(AT, SUN, EVERY)
        val MOMENTS = CLOCK + setOf(NOTIFICATION, NTFY, TAG, BOOT)
    }
}

/** Something to do. The kinds are in `StepKind`. */
@Serializable
data class Step(
    val kind: String,
    val values: Map<String, String> = emptyMap(),
    /** Left out when this does not hold at that point. */
    val only: Check? = null,
    /** Whether the next step also comes when this one fails. */
    val goOn: Boolean = false,
) {
    operator fun get(key: String): String = values[key].orEmpty()
}

/** Compares two texts, with their `{{names}}` filled in. */
@Serializable
data class Check(val left: String = "", val how: Compare = Compare.Is, val right: String = "") {
    fun holds(fill: (String) -> String) = how.holds(fill(left).trim(), fill(right).trim())
}

@Serializable
enum class Compare(val needsRight: Boolean = true) {
    Is, IsNot, Contains, Less, More, Empty(false), NotEmpty(false);

    fun holds(left: String, right: String): Boolean {
        val a = left.toDoubleOrNull()
        val b = right.toDoubleOrNull()
        val same = if (a != null && b != null) a == b else left.equals(right, ignoreCase = true)
        return when (this) {
            Is -> same
            IsNot -> !same
            Contains -> left.contains(right, ignoreCase = true)
            Less -> a != null && b != null && a < b
            More -> a != null && b != null && a > b
            Empty -> left.isEmpty()
            NotEmpty -> left.isNotEmpty()
        }
    }
}

/** Everything the user made, as it is stored and backed up. */
@Serializable
data class Saved(val automations: List<Automation> = emptyList(), val variables: Map<String, String> = emptyMap()) {
    operator fun get(id: String) = automations.find { it.id == id }

    fun with(automation: Automation) = copy(
        automations = if (get(automation.id) == null) automations + automation else automations.map { if (it.id == automation.id) automation else it },
    )

    fun without(id: String) = copy(automations = automations.filter { it.id != id })
}

/** Something that happened, with what is known about it: a step can use a value as `{{event.name}}`. */
data class Event(val kind: String, val values: Map<String, String> = emptyMap())

/** What came of a run. */
@Serializable
enum class Outcome { Done, Failed, Skipped, Stopped }

/** A line of the log. */
@Serializable
data class Run(
    val automation: String,
    val name: String,
    val start: Long,
    val outcome: Outcome,
    /** How long it took, in milliseconds. */
    val took: Long = 0,
    /** Whether these were the steps for the end. */
    val end: Boolean = false,
    val lines: List<Line> = emptyList(),
) {
    /** What went wrong or why nothing happened. */
    val reason get() = lines.lastOrNull { !it.ok }?.text.orEmpty()

    /** [text] is what went wrong if not [ok]. */
    @Serializable
    data class Line(val text: String, val ok: Boolean = true)
}

val StoreJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}
