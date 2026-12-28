plugins { alias(libs.plugins.kotlinMultiplatform) }

val dom = providers.gradleProperty("cliDom").orNull
require(dom == null || dom in setOf("companion", "embedded"))
val http = providers.gradleProperty("cliHttp").orNull
require(http == null || http in listOf("public", "fixture"))
val staged = providers.gradleProperty("skrapeitVersion")
require(dom == null || staged.isPresent) { "Use explicit staged coordinates for the DOM build." }
require(http == null || staged.isPresent) { "HTTP requires explicit staged Native coordinates." }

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
        if (dom != null) {
            val directory = rootProject.layout.buildDirectory.dir("dom/$dom/${platform.name}")
            platform.compilations.getByName("main").cinterops.create("image") {
                definitionFile.set(file("src/nativeInterop/cinterop/image.def"))
                includeDirs(directory.get().asFile)
                tasks.named(interopProcessingTaskName) { inputs.dir(directory) }
            }
        }
        platform.binaries.executable {
            baseName = when {
                dom != null && http != null -> "skrape-$dom-$http"
                dom != null -> "skrape-$dom"
                http != null -> "skrape-$http"
                else -> "skrape"
            }
            entryPoint = "it.skrape.cli.main"
        }
        platform.binaries.executable("probe") {
            baseName = "probe"
            entryPoint = "it.skrape.cli.probe"
        }
    }
    sourceSets {
        commonMain { kotlin.srcDir(buildInfo) }
        if (http != null) {
            nativeTest {
                kotlin.srcDir("src/httpTest/kotlin")
                dependencies { implementation(kotlin("test")) }
            }
        }
        commonMain.dependencies {
            implementation(project(":engine"))
            implementation(libs.clikt.core)
            implementation(libs.okio)
        }
        nativeMain {
            if (dom == null) {
                kotlin.srcDir("src/inertMain/kotlin")
            } else {
                kotlin.srcDir("src/domMain/kotlin")
                kotlin.srcDir(if (http == null) "src/domOnlyMain/kotlin" else "src/domHttpMain/kotlin")
                dependencies {
                    implementation("it.skrape:skrapeit-browser-dom:${staged.get()}")
                    implementation(libs.kotlinx.coroutines.core)
                }
            }
            if (http == null) {
                kotlin.srcDir("src/offlineMain/kotlin")
            } else {
                kotlin.srcDir("src/httpMain/kotlin")
                kotlin.srcDir("src/${http}Main/kotlin")
                dependencies {
                    implementation("it.skrape:skrapeit-fetcher-async:${staged.get()}")
                    implementation("io.ktor:ktor-client-curl:${libs.versions.ktor.get()}")
                    implementation("io.ktor:ktor-network:${libs.versions.ktor.get()}")
                    implementation(libs.kotlinx.coroutines.core)
                }
            }
        }
    }
}
