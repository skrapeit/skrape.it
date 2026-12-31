package it.skrape.publishing

import org.gradle.api.Action
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register

abstract class Homebrew {
    abstract val tap: Property<String>
}

abstract class Npm {
    abstract val scope: Property<String>
}

abstract class Mcp {
    abstract val name: Property<String>
}

abstract class SkrapePublishing {
    abstract val executable: Property<String>
    abstract val release: RegularFileProperty
    @get:Nested abstract val homebrew: Homebrew
    @get:Nested abstract val npm: Npm
    @get:Nested abstract val mcp: Mcp

    fun homebrew(configure: Action<Homebrew>) = configure.execute(homebrew)
    fun npm(configure: Action<Npm>) = configure.execute(npm)
    fun mcp(configure: Action<Mcp>) = configure.execute(mcp)
}

fun Project.releaseCommand(
    name: String,
    entry: String,
    runtime: FileCollection = configurations.getByName("releaseRuntime"),
    configure: JavaExec.() -> Unit = {},
): TaskProvider<JavaExec> {
    val checkout = rootDir.parentFile.parentFile
    return tasks.register<JavaExec>(name) {
        group = "distribution"
        classpath = runtime
        mainClass.set(entry)
        workingDir(checkout)
        maxHeapSize = "768m"
        configure()
    }
}
