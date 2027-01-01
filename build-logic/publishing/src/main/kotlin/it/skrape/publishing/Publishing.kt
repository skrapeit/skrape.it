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

/** The tap identity recorded in the bottle and used by the disposable install test. */
public abstract class Homebrew {
    public abstract val tap: Property<String>
}

/** Namespace of the launcher and both exact-version optional packages. */
public abstract class Npm {
    public abstract val scope: Property<String>
}

/** Registry identity shared by server.json and the npm launcher. */
public abstract class Mcp {
    public abstract val name: Property<String>

    /** Optional listing revision. The underlying npm package always uses the pinned release. */
    public abstract val registryVersion: Property<String>
}

/**
 * Release inputs supplied by the CLI project. The npm and MCP tasks need both
 * identities because each manifest refers to the other distribution channel.
 */
public abstract class SkrapePublishing {
    public abstract val executable: Property<String>
    public abstract val release: RegularFileProperty
    @get:Nested public abstract val homebrew: Homebrew
    @get:Nested public abstract val npm: Npm
    @get:Nested public abstract val mcp: Mcp

    public fun homebrew(configure: Action<Homebrew>): Unit = configure.execute(homebrew)
    public fun npm(configure: Action<Npm>): Unit = configure.execute(npm)
    public fun mcp(configure: Action<Mcp>): Unit = configure.execute(mcp)
}

internal fun Project.releaseCommand(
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
