// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.automations

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.locals.LocalBackStack
import local.escale.automations.ConditionKind
import local.escale.automations.Example
import local.escale.automations.Field
import local.escale.automations.Need
import local.escale.automations.StepKind
import local.escale.automations.Words
import local.escale.automations.core.Automation
import local.escale.automations.core.Check
import local.escale.automations.core.Compare
import local.escale.automations.core.Condition
import local.escale.automations.core.Outcome
import local.escale.automations.core.Run
import local.escale.automations.core.Step
import org.junit.Test
import org.robolectric.RuntimeEnvironment

class AutomationsScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private val context get() = RuntimeEnvironment.getApplication()
    private val words by lazy { Words(context) { from, value -> if (from == Field.Source.Tunnel) "Home" else value } }

    private fun page(file: String, content: @Composable () -> Unit) = shoot(file) {
        CompositionLocalProvider(LocalBackStack provides NavBackStack<NavKey>(AutomationsRoute)) { Surface(Modifier.fillMaxSize(), content = content) }
    }

    private val night = Example.Night.let {
        Automation(
            "night", "Quiet at night", true, listOf(Condition(Condition.TIME, mapOf("from" to "22:30", "to" to "07:00"))),
            listOf(Step("dnd", mapOf("state" to "on")), Step("volume", mapOf("of" to "music", "level" to "20"))), listOf(Step("dnd", mapOf("state" to "off"))),
        )
    }
    private val away = Automation("away", "Tunnel away from home", true, listOf(Condition(Condition.WIFI, mapOf("names" to "Casa"), not = true)), listOf(Step("tunnel", mapOf("tunnel" to "1", "state" to "on"))))
    private val alarm = Automation(
        "alarm", "Home server", true,
        listOf(Condition(Condition.NTFY, mapOf("topic" to "homeserver")), Condition(Condition.BATTERY, mapOf("side" to "above", "level" to "15"))),
        listOf(
            Step("set", mapOf("name" to "count", "value" to "{{count | default: 0 | add: 1}}")),
            Step("speak", mapOf("text" to "{{event.title}}"), only = Check("{{count}}", Compare.Less, "4")),
            Step("tunnel", mapOf("state" to "on")),
        ),
    )
    private val hand = Automation("hand", "Leaving the house", steps = listOf(Step("sync"), Step("wifi", mapOf("state" to "off"))))
    private val now = System.currentTimeMillis()
    private val runs = listOf(
        Run("away", "Tunnel away from home", now - 120_000, Outcome.Failed, lines = listOf(Run.Line("WireGuard tunnel: Not allowed yet: Android's yes to a VPN", false))),
        Run("night", "Quiet at night", now - 7_200_000, Outcome.Done, lines = listOf(Run.Line("Do Not Disturb"), Run.Line("Change a volume"))),
        Run("night", "Quiet at night", now - 40_000_000, Outcome.Done, end = true, lines = listOf(Run.Line("Do Not Disturb"))),
        Run("alarm", "Home server", now - 90_000_000, Outcome.Skipped, lines = listOf(Run.Line("Too soon after the last time", false))),
    )

    @Composable
    private fun List(all: List<Automation>, needs: List<Need> = emptyList()) =
        AutomationsPage(all, runs, emptySet(), setOf("night"), words, { NeedList(needs, {}, {}, {}) }, {}, {}, { _, _ -> }, {}, {}, {}, {}, {})

    @Test
    fun list() = page("automations_list") { List(listOf(night, away, alarm, hand)) }

    @Test
    fun empty() = page("automations_empty") { List(emptyList()) }

    @Test
    fun needs() = page("automations_needs") { List(listOf(away), listOf(Need.Location, Need.LocationAlways, Need.LocationOn, Need.Battery)) }

    @Composable
    private fun One(automation: Automation) = AutomationPage(automation, false, words, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {})

    @Test
    fun one() = page("automations_one") { One(night) }

    @Test
    fun moments() = page("automations_moments") { One(alarm) }

    @Test
    fun fresh() = page("automations_new") { One(Automation("new", enabled = true)) }

    @Test
    fun addCondition() = page("automations_add_condition") { ChoicePreview(Part.When) }

    @Test
    fun addStep() = page("automations_add_step") { ChoicePreview(Part.Do) }

    private fun condition(file: String, condition: Condition) = page(file) { ConditionPage(condition, words, night, {}, {}, {}) }

    @Test
    fun between() = condition("automations_between", night.conditions.first().let { it.copy(values = it.values + ("days" to "12345")) })

    @Test
    fun place() = condition("automations_place", ConditionKind.Place.make().let { it.copy(values = it.values + mapOf("latitude" to "-22.2521", "longitude" to "-45.7036", "radius" to "300")) })

    @Test
    fun sun() = condition("automations_sun", ConditionKind.Sun.make())

    @Test
    fun step() = page("automations_step") { StepPage(alarm.steps[1], words, alarm, false, false, {}, {}, {}, {}, {}, {}) }

    @Test
    fun web() = page("automations_web") { StepPage(StepKind.Web.make().let { it.copy(values = it.values + ("method" to "POST")) }, words, night, true, true, {}, {}, {}, {}, {}, {}) }

    @Test
    fun log() = page("automations_log") { LogPage(runs) {} }

    @Test
    fun variables() = page("automations_variables") { VariablesPage(mapOf("count" to "3", "home" to "", "answer" to """{"rooms":[{"name":"kitchen","temperature":21.5}]}"""), { _, _ -> }, {}) }

    @Test
    fun pick() = page("automations_pick") {
        PickList("Networks", listOf(Option("Casa", "The one in use: Casa")), setOf("Casa", "Trabalho"), true, "Any network", local.escale.automations.R.string.auto_wifi_add, false, null, { it }, { true }, {}, {})
    }
}
