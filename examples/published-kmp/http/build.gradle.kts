plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

kotlin {
    val jvm = jvm()
    jvmToolchain(17)
    listOf(macosArm64(), linuxX64(), linuxArm64()).forEach {
        it.binaries.executable {
            entryPoint = "it.skrape.consumer.main"
        }
    }

    val version = providers.gradleProperty("skrapeitVersion").get()
    sourceSets {
        commonMain.dependencies {
            implementation("it.skrape:skrapeit-fetcher-async:$version")
        }
        jvmMain.dependencies {
            // Access the OkHttp TLS configuration for the caller-owned test client.
            implementation(libs.ktor.client.engine.defaults)
        }
    }

    val runtime = jvm.compilations.getByName("main").runtimeDependencyFiles
    tasks.register<Sync>("installJvm") {
        from(tasks.named("jvmJar"), runtime)
        into(layout.buildDirectory.dir("jvm"))
    }
}

// Check the selected graph, including the actual engine inherited from the staged KMP module.
val expectedKtor = libs.versions.ktor.get()
mapOf(
    "linuxArm64CompileKlibraries" to "ktor-client-curl-linuxarm64",
    "linuxX64CompileKlibraries" to "ktor-client-curl-linuxx64",
    "macosArm64CompileKlibraries" to "ktor-client-darwin-macosarm64",
    "jvmRuntimeClasspath" to "ktor-client-okhttp-jvm",
).forEach { (configuration, engine) ->
    configurations.named(configuration) {
        incoming.afterResolve {
            val modules = resolutionResult.allComponents.mapNotNull { it.moduleVersion }.filter { it.group == "io.ktor" }
            check(modules.any { it.name == engine } && modules.all { it.version == expectedKtor }) {
                "Expected $engine and Ktor $expectedKtor in $configuration, got $modules"
            }
        }
    }
}
