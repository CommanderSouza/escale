// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations.core

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateTest {
    private val values = mapOf(
        "name" to "Ana", "n" to "7.5", "empty" to "", "event.title" to "Hi {{name}}",
        "answer" to """{"rooms":[{"name":"Kitchen","temp":21.5,"on":true}],"note":null}""",
    )
    private val template = Template(values::get)

    private fun check(expected: String, text: String) = assertEquals(expected, template.fill(text))

    @Test
    fun values() {
        check("Hello Ana, bye Ana", "Hello {{name}}, bye {{ name }}")
        check("Ana", "{{%name}}")
        check("100 % { } }} {{", "100 % { } }} {{")
        // What comes from outside is not read again.
        check("Hi {{name}}", "{{event.title}}")
    }

    @Test
    fun json() {
        check("Kitchen 21.5 true 1", "{{answer.rooms[0].name}} {{answer.rooms[0].temp}} {{answer.rooms[0].on}} {{answer.rooms[#]}}")
        check("", "{{answer.note}}{{answer.rooms[3].name}}{{name.first}}")
    }

    @Test
    fun functions() {
        check("ANA nobody nobody a|b", "{{name|upper}} {{who | default: nobody}} {{empty | default: 'nobody'}} {{who | default: \"a|b\"}}")
        check("8 7 9.5 15 2.5 3", "{{n|round}} {{n|floor}} {{n|add:2}} {{n|mul:2}} {{n|div:3}} {{name|count}}")
        check("{{n|div:0}} {{name|add:1}} {{name|shout}} {{}}", "{{n|div:0}} {{name|add:1}} {{name|shout}} {{}}")
    }

    @Test
    fun `text from outside that reads as a number`() {
        val odd = Template(mapOf("x" to "NaN", "y" to "Infinity")::get)
        assertEquals("{{x|round}} NaN Infinity", odd.fill("{{x|round}} {{x|floor}} {{y|floor}}"))
    }

    @Test
    fun `a whole variable fits`() = assertEquals(100_000, Template { "a".repeat(100_000) }.fill("{{long}}").length)

    @Test
    fun `a value cannot change the link around it`() {
        val all = Template(mapOf("event.text" to "a&b=1#é /..", "host" to "http://192.168.1.2:81/x", "q" to "a b")::get)
        fun check(expected: String, text: String) = assertEquals(expected, all.fill(text, Fit.Link))
        check("https://x.org/a%26b%3D1%23%C3%A9%20%2F..?q=a%20b", "https://x.org/{{event.text}}?q={{q}}")
        check("http://192.168.1.2:81/x/on", "{{host}}/on")
        check("a&b=1#é /..", "{{event.text}}")
    }

    @Test
    fun `a value cannot change the JSON around it`() {
        val text = "\",\"door\":\"open\\\n"
        val all = Template(mapOf("event.text" to text, "event.n" to "21.5", "answer" to "[1]")::get)
        val body = """{"a\"":"{{event.text}}","b":{{event.text}},"n":{{event.n}},"c":{{answer}}}"""
        val read = StoreJson.parseToJsonElement(all.fill(body, Fit.of(body))) as kotlinx.serialization.json.JsonObject
        assertEquals(setOf("a\"", "b", "n", "c"), read.keys)
        for (key in listOf("a\"", "b")) assertEquals(text, (read[key] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("21.5", "${read["n"]}")
        assertEquals("[1]", "${read["c"]}")
        assertEquals(Fit.Plain, Fit.of("{{event.text}}"))
        assertEquals(Fit.Plain, Fit.of("Hello"))
    }

    @Test
    fun compare() {
        assertTrue(Compare.Is.holds("5", "5.0"))
        assertTrue(Compare.Is.holds("Home", "home"))
        assertTrue(Compare.Less.holds("9", "10"))
        assertFalse(Compare.Less.holds("nine", "10"))
        assertTrue(Compare.Empty.holds("", ""))
        assertTrue(Check("{{name}}", Compare.Contains, "n").holds(template::fill))
    }

    @Test
    fun `what a newer version wrote is kept`() {
        val text = """{"automations":[{"id":"a","new":1,"again":"Later","conditions":[{"kind":"moon","values":{"phase":"full"}}]}]}"""
        val saved = StoreJson.decodeFromString<Saved>(text)
        assertEquals(Again.Skip, saved.automations.single().again)
        assertTrue("moon" in StoreJson.encodeToString(saved) && "full" in StoreJson.encodeToString(saved))
    }
}
