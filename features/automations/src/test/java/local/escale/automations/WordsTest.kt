// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.app.Application
import local.escale.automations.core.Check
import local.escale.automations.core.Compare
import local.escale.automations.core.Condition
import local.escale.automations.core.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class WordsTest {
    private val app = RuntimeEnvironment.getApplication()
    private val words = Words(app) { from, value -> if (from == Field.Source.Tunnel && value == "1") "Home" else null }

    @Test
    fun `says what it waits for`() {
        assertEquals("10:00 PM to 7:00 AM, Mon Fri", words.short(Condition(Condition.TIME, mapOf("from" to "22:00", "to" to "07:00", "days" to "15"))))
        assertEquals("Not: Wi-Fi Casa", words.short(Condition(Condition.WIFI, mapOf("names" to "Casa"), not = true)))
        assertEquals("Battery below 30%", words.short(Condition(Condition.BATTERY, mapOf("level" to "30"))))
        assertEquals("home is not empty", words.short(Condition(Condition.VARIABLE, mapOf("name" to "home", "how" to "NotEmpty", "value" to "left over"))))
        assertEquals("Not known to this version", words.short(Condition("tomorrow")))
    }

    @Test
    fun `says what a step does`() {
        assertEquals("Home · On", words.summary(Step("tunnel", mapOf("tunnel" to "1", "state" to "on"))))
        assertEquals("? · On", words.summary(Step("tunnel", mapOf("tunnel" to "2"))))
        assertEquals("Not filled in yet", words.summary(Step("tunnel")))
        assertEquals("2 min 5 s · Only if {{x}} is more than 3", words.summary(Step("wait", mapOf("minutes" to "2", "seconds" to "5"), only = Check("{{x}}", Compare.More, "3"))))
        // The token itself never shows.
        assertFalse("abc" in words.summary(Step("http", mapOf("link" to "https://example.org", "token" to "abc"))))
    }

    @Test
    @Config(qualifiers = "pt-rBR")
    fun `in Portuguese`() = assertEquals("Não: Bateria acima de 80%", words.short(Condition(Condition.BATTERY, mapOf("side" to "above", "level" to "80"), not = true)))

    @Test
    fun `examples are off, and made of what there is`() {
        for (example in Example.entries) {
            val automation = example.make(app)
            assertFalse(example.name, automation.enabled)
            assertTrue(automation.name.isNotEmpty() && automation.steps.isNotEmpty())
            for (condition in automation.conditions) assertNotNull(ConditionKind.of(condition))
            for (step in automation.steps + automation.endSteps) {
                val kind = StepKind.of(step)!!
                // Each value belongs to a field, and each choice is one of its options.
                for ((key, value) in step.values) {
                    val field = kind.fields.single { it.key == key }
                    if (field is Field.Choice) assertTrue("$key=$value", field.options.any { it.first == value })
                }
            }
        }
    }
}
