plugins { kotlin("multiplatform") version "2.5.0" }

repositories { mavenCentral() }

kotlin {
    jvmToolchain(25)
    jvm()
    macosArm64 {
        compilations.getByName("main").cinterops.create("worker") {
            definitionFile.set(project.file("worker.def"))
            includeDirs(project.file("c"))
            extraOpts("-libraryPath", project.file("build/mac").absolutePath)
            tasks.named(interopProcessingTaskName) { inputs.file(project.file("build/mac/libworker.a")) }
        }
        binaries.all { linkerOpts("-framework", "JavaScriptCore", "-framework", "CoreFoundation") }
        binaries.executable {
            baseName = "renderer"
            entryPoint = "it.skrape.script.host.main"
        }
    }
    listOf(linuxArm64(), linuxX64()).forEach { target -> with(target) {
        val objects = if (name == "linuxX64") "build/x64" else "build/linux"
        compilations.getByName("main").cinterops.create("worker") {
            definitionFile.set(project.file("worker.def"))
            includeDirs(project.file("c"))
            extraOpts("-libraryPath", project.file("$objects").absolutePath)
            tasks.named(interopProcessingTaskName) { inputs.file(project.file("$objects/libworker.a")) }
        }
        binaries.executable {
            baseName = "renderer"
            entryPoint = "it.skrape.script.host.main"
        }
    } }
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
