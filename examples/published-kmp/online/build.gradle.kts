plugins { alias(libs.plugins.kotlinMultiplatform) }

kotlin {
    jvmToolchain(17)
    val jvm = jvm()
    for (target in listOf(macosArm64(), linuxX64(), linuxArm64())) {
        target.binaries.executable {
            entryPoint = "it.skrape.consumer.main"
        }
    }

    val version = providers.gradleProperty("skrapeitVersion").get()
    sourceSets {
        commonMain {
            // Exercise the real CLI recipe engine against the same staged parser as both library providers.
            kotlin.srcDir("engine/kotlin")
            dependencies {
                implementation("it.skrape:skrapeit-browser-dom:$version")
                implementation("it.skrape:skrapeit-fetcher-async:$version")
                implementation("it.skrape:skrapeit-html-parser:$version")
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        nativeMain.dependencies { implementation(libs.okio) }
    }

    val runtime = jvm.compilations.getByName("main").runtimeDependencyFiles
    tasks.register<Sync>("installJvm") {
        from(tasks.named("jvmJar"), runtime)
        into(layout.buildDirectory.dir("jvm"))
    }
}
