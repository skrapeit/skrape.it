package it.skrape.publishing

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PublishingTest {
    @TempDir lateinit var checkout: File

    private fun file(path: String, contents: String) {
        checkout.resolve(path).apply {
            parentFile.mkdirs()
            writeText(contents.trimIndent())
        }
    }

    private fun fixture(channels: List<String>): GradleRunner {
        file("tools/automation/settings.gradle.kts", """
            rootProject.name = "tools"
            include(":distribution")
            project(":distribution").projectDir = file("../../cli/release")
        """)
        file("tools/automation/build.gradle.kts", """
            plugins { id("skrapeit.publishing.central") }
        """)
        file("cli/release/build.gradle.kts", """
            plugins {
                ${channels.joinToString("\n") { "id(\"skrapeit.publishing.$it\")" }}
            }
            dependencies { releaseTools(project(":")) }
            skrapePublishing {
                executable = "skrape"
                release = layout.projectDirectory.file("pin.json")
                homebrew { tap = "example/tap" }
                npm { scope = "@example" }
                mcp { name = "io.github.example/skrape" }
            }
        """)
        file("cli/release/pin.json", "{}")
        for (entry in listOf("BrewTestKt", "AgentPackagesKt", "CentralBundleKt")) {
            file("tools/automation/src/main/java/$entry.java", """
                public class $entry {
                    public static void main(String[] args) {
                        System.out.println("$entry(" + String.join(",", args) + ")");
                    }
                }
            """)
        }
        return GradleRunner.create().withProjectDir(checkout.resolve("tools/automation")).withPluginClasspath()
    }

    @Test
    fun pluginsShareTheRuntimeAndUseTheConfiguredReleaseIdentity() {
        val runner = fixture(listOf("native", "homebrew", "mcp", "npm")).withArguments(
            "--offline", "--configuration-cache", "stageCliAgents", "checkCliBrew", "prepareCentral", "installTools",
        )
        val result = runner.build()
        val pin = checkout.resolve("cli/release/pin.json").canonicalPath
        assertTrue(result.output.contains("AgentPackagesKt(agents,$pin,skrape,@example,io.github.example/skrape)"))
        assertTrue(result.output.contains("BrewTestKt(example/tap,skrape)"))
        assertTrue(result.output.contains("CentralBundleKt()"))
        assertTrue(checkout.resolve("tools/automation/build/runtime/CentralBundleKt.class").isFile)
        assertFalse(result.tasks.any { it.path.contains("publish", ignoreCase = true) })
        assertTrue(runner.build().output.contains("Reusing configuration cache"))
    }

    @Test
    fun individualChannelsDoNotEnableEachOtherOrPublish() {
        val runner = fixture(listOf("npm"))
        val result = runner.withArguments("--offline", "stageCliNpm").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":distribution:stageCliNpm")?.outcome)
        val tasks = runner.withArguments("--offline", ":distribution:tasks", "--all").build().output
        for (other in listOf("stageCliAgents", "stageCliMcp", "checkCliBrew", "publishToMavenLocal", "packagePreview")) {
            assertFalse(tasks.contains(other), other)
        }
    }
}
