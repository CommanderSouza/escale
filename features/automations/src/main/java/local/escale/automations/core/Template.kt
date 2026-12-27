// SPDX-License-Identifier: GPL-3.0-or-later AND MIT
// After OpenTasker (TemplateExpressionEngine), Copyright (c) 2026 SysAdminDoc, MIT, see LICENSE-OpenTasker: its syntax and
// limits, with one way to name a value instead of four, and without its traces.
package local.escale.automations.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * Fills values into a text.
 *
 * - `{{name}}` is a variable, or something about the phone such as `{{battery}}`; `{{event.title}}` is about what
 *   started the automation.
 * - `{{answer.rooms[0].name}}` and `{{answer.rooms[#]}}` look into a variable that holds JSON.
 * - `{{name | default: nobody | upper}}` changes it: default, upper, lower, trim, round, floor, add, sub, mul, div, count.
 *
 * A name without a value becomes nothing. What cannot be read stays as it is.
 */
class Template(private val value: (String) -> String?) {
    /** The names that had no value, for the log. */
    val missing = linkedSetOf<String>()

    fun fill(text: String): String {
        if (OPEN !in text) return text
        val out = StringBuilder()
        var at = 0
        while (at < text.length && out.length < LONGEST) {
            val open = text.indexOf(OPEN, at)
            val close = if (open < 0) -1 else text.indexOf(CLOSE, open + 2)
            if (close < 0) {
                out.append(text, at, text.length)
                break
            }
            out.append(text, at, open)
            out.append(evaluate(text.substring(open + 2, close)) ?: text.substring(open, close + 2))
            at = close + 2
        }
        return out.toString().take(LONGEST)
    }

    /** Null when it makes no sense. */
    private fun evaluate(expression: String): String? {
        val parts = split(expression)
        val name = parts.first().removePrefix("%")
        if (name.isEmpty()) return null
        val first = lookUp(name)
        var now = first.orEmpty()
        for (part in parts.drop(1)) now = change(now, part.substringBefore(':').trim().lowercase(), unquote(part.substringAfter(':', "").trim())) ?: return null
        if (first == null && parts.drop(1).none { it.substringBefore(':').trim().equals("default", ignoreCase = true) }) missing += name
        return now
    }

    private fun lookUp(name: String): String? {
        value(name)?.let { return it }
        // The longest name that has a value; the rest leads into its JSON.
        val ends = name.indices.filter { name[it] == '.' || name[it] == '[' }.reversed()
        for (end in ends) {
            val text = value(name.substring(0, end)) ?: continue
            val path = STEP.findAll(name.substring(end)).toList()
            if (path.sumOf { it.value.length } != name.length - end) return null
            return follow(text, path.map { it.value.trim('.', '[', ']') to it.value.startsWith('[') })
        }
        return null
    }

    private fun follow(text: String, path: List<Pair<String, Boolean>>): String? {
        var now: JsonElement = try {
            StoreJson.parseToJsonElement(text)
        } catch (_: IllegalArgumentException) { // not JSON
            return null
        }
        for ((step, inBrackets) in path) now = when (val here = now) {
            is JsonArray if (step == "#") -> JsonPrimitive(here.size)
            is JsonArray if (inBrackets) -> step.toIntOrNull()?.let(here::getOrNull) ?: return null
            is JsonObject -> here[step] ?: return null
            else -> return null
        }
        return when (val end = now) {
            JsonNull -> ""
            is JsonPrimitive -> end.content
            else -> end.toString()
        }
    }

    private fun change(text: String, function: String, with: String): String? {
        val number = text.trim().toDoubleOrNull()
        val other = with.toDoubleOrNull()
        return when (function) {
            "default" -> text.ifEmpty { with }
            "upper" -> text.uppercase()
            "lower" -> text.lowercase()
            "trim" -> text.trim()
            "count" -> text.length.toString()
            "round" -> number?.roundToLong()?.toString()
            "floor" -> number?.let { write(floor(it)) }
            "add" -> calculate(number, other, Double::plus)
            "sub" -> calculate(number, other, Double::minus)
            "mul" -> calculate(number, other, Double::times)
            "div" -> if (other == 0.0) null else calculate(number, other, Double::div)
            else -> null
        }
    }

    private fun calculate(a: Double?, b: Double?, how: (Double, Double) -> Double) = if (a == null || b == null) null else write(how(a, b))

    private fun write(number: Double) = if (number == floor(number) && kotlin.math.abs(number) < 1e15) number.toLong().toString() else number.toString()

    /** At each | that is not in quotes. */
    private fun split(expression: String): List<String> {
        val parts = mutableListOf(StringBuilder())
        var quote: Char? = null
        for (char in expression) {
            if (quote == null && char == '|') {
                parts += StringBuilder()
                continue
            }
            if (char == quote) quote = null else if (quote == null && (char == '"' || char == '\'')) quote = char
            parts.last().append(char)
        }
        return parts.map { it.trim().toString() }
    }

    private fun unquote(text: String) = if (text.length >= 2 && text.first() == text.last() && text.first() in "\"'") text.substring(1, text.length - 1) else text

    companion object {
        private const val OPEN = "{{"
        private const val CLOSE = "}}"
        private const val LONGEST = 20_000
        private val STEP = Regex("""\.[^.\[\]]+|\[(?:\d+|#)]""")

        /** What a variable may be called. */
        val NAME = Regex("[A-Za-z_][A-Za-z0-9_]{0,39}")
    }
}
