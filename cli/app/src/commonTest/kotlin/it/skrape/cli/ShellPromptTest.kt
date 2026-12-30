package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.test.*

class ShellPromptTest {
    private val prompt = ShellPrompt()
    private val handles = listOf("A", "B").associateWith { name ->
        buildJsonObject {
            put("session", "handle-$name")
            put("revision", if (name == "A") 1 else 2)
        }
    }

    @Test
    fun explicitTargetDoesNotSelectIt() {
        prompt.select("A")
        val act = prompt.command("@B act 5", handles)
        assertEquals("handle-B", act.text("session"))
        assertEquals(JsonPrimitive(2), act["ifRevision"])
        assertEquals(JsonPrimitive(5), act["step"])
        assertEquals("handle-A", prompt.command("status", handles).text("session"))
    }

    @Test
    fun missingSelectionNeverTargetsAnotherPage() {
        assertNull(prompt.command("close", handles).text("session"))
        prompt.select("A")
        assertNull(prompt.command("act 1", handles - "A").text("session"))
        assertNull(prompt.command("@unknown close", handles).text("session"))
        assertEquals("r12", prompt.command("inspect r12", handles).text("ref"))
    }
}
