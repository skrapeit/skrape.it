package it.skrape.publishing

import org.gradle.api.Project
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.kotlin.dsl.getByType
import org.gradle.process.CommandLineArgumentProvider

internal class TapArguments(settings: SkrapePublishing) : CommandLineArgumentProvider {
    @get:Input val tap = settings.homebrew.tap
    @get:Input val executable = settings.executable

    override fun asArguments() = listOf(tap.get(), executable.get())
}

internal class AgentArguments(settings: SkrapePublishing, @get:Input val channel: String) : CommandLineArgumentProvider {
    @get:Input val executable = settings.executable
    @get:Input val scope = settings.npm.scope
    @get:Input val server = settings.mcp.name
    @get:Input @get:Optional val registryVersion = settings.mcp.registryVersion

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val pin = settings.release

    override fun asArguments() = buildList {
        addAll(listOf(channel, pin.get().asFile.absolutePath, executable.get(), scope.get(), server.get()))
        if (channel != "npm") registryVersion.orNull?.let { add(it) }
    }
}

internal fun Project.stageAgentChannel(task: String, channel: String) {
    val settings = extensions.getByType<SkrapePublishing>()
    releaseCommand(task, "AgentPackagesKt") {
        argumentProviders.add(AgentArguments(settings, channel))
    }
}
