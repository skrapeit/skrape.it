plugins { kotlin("multiplatform") }

repositories { mavenCentral() }

kotlin {
    jvmToolchain(25)
    jvm()
    val platforms = mapOf(macosArm64() to "mac", linuxArm64() to "linux", linuxX64() to "x64")
    for ((platform, folder) in platforms) {
        val objects = rootProject.file("build/$folder")
        val main = platform.compilations.getByName("main")
        main.defaultSourceSet.kotlin.srcDir("src/renderer/kotlin")
        main.cinterops.create("worker") {
            definitionFile.set(rootProject.file("worker.def"))
            includeDirs(rootProject.file("c"))
            extraOpts("-libraryPath", objects.absolutePath)
            tasks.named(interopProcessingTaskName) { inputs.file(objects.resolve("libworker.a")) }
        }
    }
}
