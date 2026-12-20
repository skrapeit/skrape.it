package it.skrape.conformance

import it.skrape.internal.parser.nodes.*
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.*

private const val TIMEOUT_SECONDS = 5L

/** Called only after checking the exact script input against the committed SHA-256 list. */
internal fun runFixtureScript(document: Document, script: Element): String {
    val elements = document.stream().drop(1).toList()
    val snapshot = buildJsonArray {
        add(script.data())
        addJsonArray {
            for (element in elements) addJsonArray {
                add(element.tagName())
                add(element.id())
            }
        }
    }
    val host = ProcessBuilder("node", "host.mjs").redirectError(ProcessBuilder.Redirect.INHERIT).start()
    try {
        host.outputStream.bufferedWriter().use { it.write(snapshot.toString()) }
        check(host.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS) && host.exitValue() == 0) { "Script failed" }
        return buildString {
            host.inputStream.bufferedReader().forEachLine { line ->
                val args = line.split(' ')
                when (args.first()) {
                    "write" -> append(decode(args[1]))
                    "attr" -> elements[args[1].toInt()].attr(decode(args[2]), decode(args[3]))
                    "remove" -> elements[args[1].toInt()].remove()
                    "append" -> document.appendChild(elements[args[1].toInt()])
                    else -> error("Unknown script command $line")
                }
            }
        }
    } finally {
        host.destroyForcibly()
    }
}

private fun decode(encoded: String) = Base64.getDecoder().decode(encoded).decodeToString()
