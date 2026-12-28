plugins { alias(libs.plugins.kotlinMultiplatform) }

// Keep staged parser versions distinguishable from a local composite build.
val buildInfo = tasks.register("buildInfo") {
    val version = providers.gradleProperty("skrapeitVersion").orElse("checkout")
    val generated = layout.buildDirectory.dir("generated/buildInfo")
    inputs.property("parserVersion", version)
    outputs.dir(generated)
    doLast {
        val source = generated.get().file("BuildInfo.kt").asFile
        source.parentFile.mkdirs()
        val bytes = version.get().toByteArray().joinToString()
        source.writeText("package it.skrape.cli\ninternal val parserVersion = byteArrayOf($bytes).decodeToString()\n")
    }
}

kotlin {
    jvmToolchain(25)
    for (platform in listOf(macosArm64(), linuxX64())) {
        platform.compilations.getByName("main").cinterops.create("localFiles")
        platform.binaries.executable {
            baseName = "skrape"
            entryPoint = "it.skrape.cli.main"
        }
        platform.binaries.executable("probe") {
            baseName = "probe"
            entryPoint = "it.skrape.cli.probe"
        }
    }
    sourceSets {
        commonMain { kotlin.srcDir(buildInfo) }
        commonMain.dependencies {
            implementation(project(":engine"))
            implementation(libs.clikt.core)
        }
    }
}
