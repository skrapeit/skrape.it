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
