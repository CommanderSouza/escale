// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.content.Context
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.text.format.DateFormat
import androidx.core.net.toUri
import local.escale.automations.core.Automation
import local.escale.automations.core.Compare
import local.escale.automations.core.Condition
import local.escale.automations.core.Place
import local.escale.automations.core.Rules
import local.escale.automations.core.Step
import local.escale.automations.core.entries
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Says in a few words what an automation, a condition or a step is about. */
class Words(
    private val context: Context,
    /** The name behind an ID, null when there is none (any more). */
    private val known: (Field.Source, String) -> String?,
) {
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)

    fun title(automation: Automation): String = automation.name.ifBlank { text(R.string.auto_unnamed) }

    /** What it waits for, in one line. */
    fun conditions(automation: Automation): String =
        if (automation.conditions.isEmpty()) text(R.string.auto_by_hand) else automation.conditions.joinToString(" · ", transform = ::short)

    /** A condition with its most important value. */
    fun short(condition: Condition): String {
        val kind = ConditionKind.of(condition) ?: return text(R.string.auto_unknown)
        val label = text(kind.label)
        val said = if (condition.isIncomplete()) label else when (kind) {
            ConditionKind.At -> onDays(time(condition["time"]), condition)
            ConditionKind.Sun -> text(if (condition["which"] == "rise") R.string.auto_sunrise else R.string.auto_sunset)
            ConditionKind.Every -> text(R.string.auto_every_minutes, condition["minutes"].toIntOrNull() ?: 60)
            ConditionKind.Between -> range(condition)
            ConditionKind.Battery -> text(if (condition["side"] == Rules.ABOVE) R.string.auto_battery_above else R.string.auto_battery_below, condition["level"].toIntOrNull() ?: 20)
            ConditionKind.Wifi -> (text(R.string.auto_wifi) + " " + condition["names"].entries().joinToString()).trim()
            ConditionKind.App -> condition["apps"].entries().joinToString(transform = ::app)
            ConditionKind.Mode -> value(kind.fields.first(), condition.values) ?: label
            ConditionKind.Variable -> value(condition)
            ConditionKind.Bluetooth -> condition["devices"].entries().joinToString { name(Field.Source.Bluetooth, it) }.ifEmpty { text(R.string.auto_bluetooth) }
            else -> label
        }
        return if (condition.not) text(R.string.auto_not, said) else said
    }

    fun title(condition: Condition): String {
        val label = text(ConditionKind.of(condition)?.label ?: R.string.auto_unknown)
        return if (condition.not) text(R.string.auto_not, label) else label
    }

    fun title(step: Step): String = text(StepKind.of(step)?.label ?: R.string.auto_unknown)

    /** Its values, or what is still to be filled in. */
    fun summary(condition: Condition): String {
        val kind = ConditionKind.of(condition) ?: return condition.kind
        return when {
            condition.isIncomplete() -> text(R.string.auto_missing)
            kind == ConditionKind.Between -> range(condition)
            kind == ConditionKind.Variable -> value(condition)
            else -> values(kind.fields, condition.values)
        }
    }

    fun summary(step: Step): String {
        val kind = StepKind.of(step) ?: return step.kind
        if (step.isIncomplete()) return text(R.string.auto_missing)
        val values = when (kind) {
            StepKind.Wait -> listOfNotNull(step["minutes"].toIntOrNull()?.takeIf { it > 0 }?.let { text(R.string.auto_minutes, it) }, step["seconds"].toIntOrNull()?.takeIf { it > 0 }?.let { text(R.string.auto_seconds, it) }).joinToString(" ")
            StepKind.Set -> "${step["name"]} = ${step["value"]}"
            StepKind.Brightness -> if (step["auto"] == "true") text(R.string.auto_brightness_auto) else values(kind.fields.drop(1), step.values)
            else -> values(kind.fields, step.values)
        }
        val only = step.only?.let { text(R.string.auto_only) + " " + "${it.left} ${text(COMPARE_LABELS.getValue(it.how))} ${if (it.how.needsRight) it.right else ""}".trim() }
        return listOf(values, only.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun range(condition: Condition) = onDays(text(R.string.auto_time_range, time(condition["from"]), time(condition["to"])), condition)

    private fun onDays(time: String, condition: Condition) = if (Rules.parseDays(condition["days"]).size in 1..6) time + ", " + days(condition["days"]) else time

    private fun value(condition: Condition): String {
        val how = Compare.entries.find { it.name == condition["how"] } ?: Compare.Is
        return listOf(condition["name"], text(COMPARE_LABELS.getValue(how)), if (how.needsRight) condition["value"] else "").filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun values(fields: List<Field>, values: Map<String, String>) = fields.mapNotNull { value(it, values)?.replace('\n', ' ')?.take(80) }.joinToString(" · ")

    /** What a field says now; null when it says nothing worth telling. */
    fun value(field: Field, values: Map<String, String>): String? {
        val value = values[field.key].orEmpty()
        return when (field) {
            is Field.Text -> value.takeIf { it.isNotBlank() }?.let { if (field.lines > 1 && !field.filled) it.entries().joinToString() else it.trim() }
            is Field.Secret -> if (value.isEmpty()) null else text(R.string.auto_secret_set)
            is Field.Number -> number(field, value.toIntOrNull() ?: field.start.toInt())
            is Field.Choice -> text((field.options.find { it.first == value } ?: field.options.first()).second)
            is Field.Switch -> if (value == "true") text(field.label) else null
            is Field.Time -> time(value)
            Field.Days -> days(value)
            is Field.Circle -> Place.of(values)?.let { place ->
                listOfNotNull(String.format(Locale.ROOT, "%.4f, %.4f", place.latitude, place.longitude), if (field.withRadius) text(R.string.auto_metres, place.radius.toInt()) else null).joinToString(" · ")
            }
            is Field.Pick -> value.entries().joinToString { name(field.from, it) }.ifEmpty { field.none?.let { text(it) } }
        }
    }

    fun number(field: Field.Number, value: Int): String = when {
        field.unit != R.string.auto_offset_minutes -> text(field.unit, value)
        value == 0 -> text(R.string.auto_offset_none)
        value < 0 -> text(R.string.auto_offset_before, -value)
        else -> text(R.string.auto_offset_after, value)
    }

    /** What something chosen is called. */
    fun name(from: Field.Source, value: String): String = when (from) {
        Field.Source.App -> app(value)
        Field.Source.Sound -> runCatching { RingtoneManager.getRingtone(context, value.toUri())?.getTitle(context) }.getOrNull() ?: "?"
        // What is gone by now has no name any more.
        Field.Source.Tunnel, Field.Source.Automation -> known(from, value) ?: "?"
        else -> known(from, value) ?: value
    }

    fun app(name: String): String = try {
        context.packageManager.run { getApplicationInfo(name, 0).loadLabel(this).toString() }
    } catch (_: PackageManager.NameNotFoundException) {
        name
    }

    /** As the phone shows its own clock. */
    fun time(value: String): String {
        val time = Rules.time(value) ?: LocalTime.MIDNIGHT
        return time.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.getDefault()))
    }

    fun days(value: String): String {
        val days = Rules.parseDays(value)
        return if (days.isEmpty() || days.size == 7) text(R.string.auto_every_day) else days.sorted().joinToString(" ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
    }
}
