import java.time.Duration

plugins {
    id("skrapeit.kotlin-multiplatform")
    id("desktop-contract-targets")
}

kotlin {
    applyDefaultHierarchyTemplate()
    sourceSets {
        if (providers.gradleProperty("nativeContracts").orNull == "true") {
            val desktopMain = create("desktopMain") { dependsOn(nativeMain.get()) }
            macosArm64Main.get().dependsOn(desktopMain)
            linuxMain.get().dependsOn(desktopMain)
        }

        val okHttpMain by creating {
            dependsOn(commonMain.get())
        }
        jvmMain.get().dependsOn(okHttpMain)
        named("androidMain") { dependsOn(okHttpMain) }

        commonMain.dependencies {
            api(projects.fetcher.base)
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.engine.defaults)
        }
        jsMain.dependencies {
            // Ktor 3.6.3 still declares ws 8.20.1. Export the patched version to Kotlin/JS consumers.
            npm("ws", libs.versions.npmWs.get())
        }
        jvmTest.dependencies {
            implementation(projects.testUtils)
        }
    }
}

val verifyHttpExit by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Verify that the shared HTTP clients let a standalone JVM exit promptly."
    val tests = tasks.named<Test>("jvmTest").get()
    classpath = tests.classpath
    javaLauncher.set(tests.javaLauncher)
    mainClass.set("it.skrape.fetcher.HttpFetcherExitKt")
    timeout.set(Duration.ofSeconds(25))
}

tasks.named("check") { dependsOn(verifyHttpExit) }
