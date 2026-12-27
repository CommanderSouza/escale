// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.content.Context
import androidx.annotation.StringRes
import local.escale.automations.core.Automation
import local.escale.automations.core.Condition
import local.escale.automations.core.Rules
import local.escale.automations.core.Step

/** Ready to be added, and off until the user turns them on. */
enum class Example(@StringRes val label: Int, @StringRes val text: Int, private val automation: Context.() -> Automation) {
    Night(R.string.auto_ex_night, R.string.auto_ex_night_text, {
        Automation(
            "", conditions = listOf(Condition(Condition.TIME, mapOf("from" to "22:30", "to" to "07:00"))),
            steps = listOf(Step("dnd", mapOf("state" to "on"))), endSteps = listOf(Step("dnd", mapOf("state" to "off"))),
        )
    }),
    Full(R.string.auto_ex_full, R.string.auto_ex_full_text, {
        Automation(
            "", conditions = listOf(Condition(Condition.POWER, mapOf("how" to Rules.ANY)), Condition(Condition.BATTERY, mapOf("side" to Rules.ABOVE, "level" to "80"))),
            steps = listOf(Step("notify", mapOf("title" to getString(R.string.auto_ex_full_notice), "text" to getString(R.string.auto_ex_full_notice_text)))),
        )
    }),
    Low(R.string.auto_ex_low, R.string.auto_ex_low_text, {
        Automation(
            "", conditions = listOf(Condition(Condition.BATTERY, mapOf("side" to "below", "level" to "30")), Condition(Condition.POWER, mapOf("how" to Rules.ANY), not = true)),
            steps = listOf(Step("saver", mapOf("state" to "on"))), endSteps = listOf(Step("saver", mapOf("state" to "off"))),
        )
    }),
    Meeting(R.string.auto_ex_meeting, R.string.auto_ex_meeting_text, {
        Automation(
            "", conditions = listOf(Condition(Condition.CALENDAR)),
            steps = listOf(Step("ringer", mapOf("mode" to "vibrate"))), endSteps = listOf(Step("ringer", mapOf("mode" to "normal"))),
        )
    }),
    Away(R.string.auto_ex_away, R.string.auto_ex_away_text, {
        Automation(
            "", conditions = listOf(Condition(Condition.WIFI, not = true)),
            steps = listOf(Step("tunnel", mapOf("state" to "on"))), endSteps = listOf(Step("tunnel", mapOf("state" to "off"))),
        )
    }),
    Sync(R.string.auto_ex_sync, R.string.auto_ex_sync_text, {
        Automation("", conditions = listOf(Condition(Condition.POWER, mapOf("how" to Rules.ANY)), Condition(Condition.WIFI)), steps = listOf(Step("sync")), pause = 60)
    }),
    Script(R.string.auto_ex_script, R.string.auto_ex_script_text, {
        Automation("", conditions = listOf(Condition(Condition.NTFY)), steps = listOf(Step("speak", mapOf("text" to "{{event.title}} {{event.text}}"))), again = local.escale.automations.core.Again.Queue)
    }),
    Morning(R.string.auto_ex_morning, R.string.auto_ex_morning_text, {
        Automation(
            "", conditions = listOf(Condition(Condition.AT, mapOf("time" to "07:00", "days" to "12345"))),
            steps = listOf(Step("brightness", mapOf("level" to "80")), Step("speak", mapOf("text" to getString(R.string.auto_ex_morning_say)))),
        )
    });

    fun make(context: Context) = context.automation().copy(id = Automations.newId(), name = context.getString(label), enabled = false)
}
