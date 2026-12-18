plugins { kotlin("multiplatform") version "2.5.0" }

repositories { mavenCentral() }

kotlin {
    jvmToolchain(25)
    jvm()
    val platforms = mapOf(macosArm64() to "mac", linuxArm64() to "linux", linuxX64() to "x64")
    for ((platform, folder) in platforms) {
        val objects = project.file("build/$folder")
        platform.compilations.getByName("main").cinterops.create("worker") {
            definitionFile.set(project.file("worker.def"))
            includeDirs(project.file("c"))
            extraOpts("-libraryPath", objects.absolutePath)
            tasks.named(interopProcessingTaskName) { inputs.file(objects.resolve("libworker.a")) }
        }
        if (folder == "mac") {
            platform.binaries.all { linkerOpts("-framework", "JavaScriptCore", "-framework", "CoreFoundation") }
        }
        platform.binaries.executable {
            baseName = "renderer"
            entryPoint = "it.skrape.script.host.main"
        }
    }
    sourceSets {
        commonMain {
            // Share the parser implementation without copying sources or publishing its internals.
            kotlin.srcDir("../../../html-parser/src/commonMain/kotlin/it/skrape/internal")
            kotlin.exclude("BuiltInParser.kt")
        }
        macosArm64Main { kotlin.srcDirs("src/renderer/kotlin", "build/host-source") }
        listOf(linuxArm64Main, linuxX64Main).forEach {
            it.configure { kotlin.srcDirs("src/renderer/kotlin", "src/linuxWorker/kotlin", "build/host-source") }
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
