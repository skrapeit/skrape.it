package it.skrape.cli

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** A validated v1 local job. Resolve every name under the caller-approved directory. */
public class Job private constructor(public val id: String, public val sources: List<Source>) {
    /** One source in input order. Names are simple IDs, never paths. */
    public class Source internal constructor(public val id: String, public val file: String, public val recipe: String)

    public companion object {
        public const val MAX_SOURCES: Int = 64

        /** Check v1 structure, IDs and local capabilities before loading any referenced file. */
        public fun parse(json: String): Job {
            val root = readDefinition(json)
            if (root.keys.any { it !in jobKeys }) reject("")
            if (root["jobVersion"].countAt("/jobVersion") != 1L) {
                reject("/jobVersion", PreflightCode.UNSUPPORTED_VERSION)
            }
            val id = root["id"].idAt("/id")
            val items = root["sources"] as? JsonArray ?: reject("/sources")
            if (items.size !in 1..MAX_SOURCES) reject("/sources")
            val seen = mutableSetOf<String>()
            val sources = items.mapIndexed { index, item ->
                val path = "/sources/$index"
                val source = item as? JsonObject ?: reject(path)
                if (source.keys.any { it !in sourceKeys }) reject(path)
                val name = source["id"].idAt("$path/id")
                if (!seen.add(name)) reject("$path/id", PreflightCode.DUPLICATE_ID)
                val recipe = source["recipe"].idAt("$path/recipe")
                if ("input" in source) {
                    if ("file" in source) reject(path)
                    source["input"].idAt("$path/input")
                    source["plan"]?.idAt("$path/plan")
                    reject("$path/input", PreflightCode.CAPABILITY_UNAVAILABLE)
                }
                if ("plan" in source) reject(path)
                Source(name, source["file"].idAt("$path/file"), recipe)
            }
            return Job(id, sources)
        }

        /** Check a caller-supplied source name with the same rules as job entries. */
        public fun validId(value: String): Boolean = identifier.matches(value)

        private val jobKeys = setOf("jobVersion", "id", "sources")
        private val sourceKeys = setOf("id", "file", "input", "recipe", "plan")
    }
}
