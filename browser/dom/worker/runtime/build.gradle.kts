plugins { kotlin("multiplatform") }

repositories { mavenCentral() }

kotlin {
    jvmToolchain(25)
    jvm()
    for (platform in listOf(macosArm64(), linuxArm64(), linuxX64())) {
        val sdk = rootProject.file("build/sdk/${platform.name}")
        val main = platform.compilations.getByName("main")
        main.defaultSourceSet.kotlin.srcDir("src/renderer/kotlin")
        main.cinterops.create("worker") {
            definitionFile.set(rootProject.file("worker.def"))
            val sources = rootProject.file("c")
            val headers = rootProject.file("build/headers")
            includeDirs(sources, headers, sdk)
            extraOpts("-libraryPath", sdk.absolutePath)
            tasks.named(interopProcessingTaskName) {
                dependsOn(":compileBootstrap", ":compileWasm", ":quickJs${platform.name.replaceFirstChar(Char::uppercase)}")
                inputs.files(sources, headers, sdk)
            }
        }
    }
}
