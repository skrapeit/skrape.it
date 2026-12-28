package it.skrape.cli

import it.skrape.core.htmlDocument
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Validate a v1 plan envelope and step budget. Throws [DefinitionException] before any document is read. */
public fun planSteps(plan: JsonObject): JsonArray {
    if (plan.keys != setOf("planVersion", "steps")) reject("")
    if (plan["planVersion"].countAt("/planVersion") != 1L) reject("/planVersion", PreflightCode.UNSUPPORTED_VERSION)
    val steps = plan["steps"] as? JsonArray ?: reject("/steps")
    if (steps.size !in 1..32) reject("/steps", PreflightCode.INVALID_LIMIT)
    return steps
}

private val element = Regex("#[A-Za-z][A-Za-z0-9_-]{0,63}")
private val condition = Regex("""(?:#[A-Za-z][A-Za-z0-9_-]{0,63}|[a-z][a-z0-9-]{0,31})(\[data-[a-z][a-z0-9-]{0,31}=[A-Za-z0-9_-]{1,64}]){0,4}""")

/** Only IDs may be mutated. Conditions also accept a tag and exact data attributes. */
public fun validTarget(selector: String, mutation: Boolean): Boolean =
    if (mutation) element.matches(selector) else condition.matches(selector)

/** Count exact, case-sensitive light DOM matches. Return null for invalid or over-budget observations. */
public fun targetCount(html: String, selector: String): Int? {
    if (!validTarget(selector, mutation = false)) return null
    val document = try {
        htmlDocument(html)
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (!document.withinBudget()) return null
    val parts = selector.split('[')
    val anchor = parts.first()
    val tests = parts.drop(1).map { it.substringBefore('=') to it.substringAfter('=').removeSuffix("]") }
    val id = anchor.takeIf { it.startsWith("#") }?.drop(1)
    return document.findAll(if (id == null) anchor else "[id]").count { node ->
        (id == null || node.attribute("id") == id) &&
            tests.all { (key, value) -> node.attribute(key) == value }
    }
}
