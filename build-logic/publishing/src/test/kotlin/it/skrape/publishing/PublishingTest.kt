package it.skrape.publishing

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isTrue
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
                ${if ("homebrew" in channels) "homebrew { tap = \"example/tap\" }" else ""}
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
    suspend fun pluginsShareTheRuntimeAndUseTheConfiguredReleaseIdentity() {
        val runner = fixture(listOf("native", "homebrew", "mcp", "npm")).withArguments(
            "--offline", "--configuration-cache", "stageCliAgents", "checkCliBrew", "prepareCentral", "installTools",
        )
        val result = runner.build()
        val pin = checkout.resolve("cli/release/pin.json").canonicalPath
        expectThat(result.output).contains("AgentPackagesKt(agents,$pin,skrape,@example,io.github.example/skrape)")
        expectThat(result.output).contains("BrewTestKt(example/tap,skrape)")
        expectThat(result.output).contains("CentralBundleKt()")
        expectThat(checkout.resolve("tools/automation/build/runtime/CentralBundleKt.class").isFile).isTrue()
        expectThat(result.tasks.any { it.path.contains("publish", ignoreCase = true) }).isFalse()
        expectThat(runner.build().output).contains("Reusing configuration cache")
    }

    @Test
    suspend fun registryVersionAppliesOnlyToTasksThatGenerateServerMetadata() {
        val runner = fixture(listOf("npm", "mcp"))
        checkout.resolve("cli/release/build.gradle.kts").appendText("\nskrapePublishing.mcp.registryVersion.set(\"0.2.0-2\")\n")
        val result = runner.withArguments("--offline", "stageCliMcp", "stageCliAgents", "stageCliNpm").build()
        val identity = checkout.resolve("cli/release/pin.json").canonicalPath + ",skrape,@example,io.github.example/skrape"
        expectThat(result.output).contains("AgentPackagesKt(mcp,$identity,0.2.0-2)")
        expectThat(result.output).contains("AgentPackagesKt(agents,$identity,0.2.0-2)")
        expectThat(result.output).contains("AgentPackagesKt(npm,$identity)")
    }

    @Test
    suspend fun individualChannelsDoNotEnableEachOtherOrPublish() {
        val runner = fixture(listOf("npm"))
        val result = runner.withArguments("--offline", "stageCliNpm").build()
        expectThat(result.task(":distribution:stageCliNpm")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val tasks = runner.withArguments("--offline", ":distribution:tasks", "--all").build().output
        for (other in listOf("stageCliAgents", "stageCliMcp", "checkCliBrew", "publishToMavenLocal", "packagePreview")) {
            expectThat(tasks.contains(other)).isFalse()
        }
    }
}
