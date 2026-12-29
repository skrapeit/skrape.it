plugins { alias(libs.plugins.kotlinMultiplatform) }

val dom = providers.gradleProperty("cliDom").orNull
require(dom == null || dom in setOf("companion", "embedded"))
val http = providers.gradleProperty("cliHttp").orNull
require(http == null || http in listOf("public", "fixture"))
val staged = providers.gradleProperty("skrapeitVersion")
require(dom == null || staged.isPresent) { "Use explicit staged coordinates for the DOM build." }
require(http == null || staged.isPresent) { "HTTP requires explicit staged Native coordinates." }
val localVersion = providers.gradleProperty("cliRelease").orNull
if (localVersion != null) {
    require(localVersion.length <= 64)
    require(http == null && dom == null && !staged.isPresent) { "A local preview must be built offline from source." }
    require(Regex("""(?:0|[1-9][0-9]*)[.](?:0|[1-9][0-9]*)[.](?:0|[1-9][0-9]*)""").matches(localVersion))
}

// Keep staged parser versions distinguishable from a local composite build.
val buildInfo = tasks.register("buildInfo") {
    val version = providers.gradleProperty("skrapeitVersion").orElse("checkout")
    val generated = layout.buildDirectory.dir("generated/buildInfo")
    inputs.property("parserVersion", version)
    val preview = localVersion ?: "0.1.0-dev"
    inputs.property("previewVersion", preview)
    outputs.dir(generated)
    doLast {
        val source = generated.get().file("BuildInfo.kt").asFile
        source.parentFile.mkdirs()
        val bytes = version.get().toByteArray().joinToString()
        source.writeText(
            "package it.skrape.cli\ninternal val parserVersion = byteArrayOf($bytes).decodeToString()\n" +
                "internal const val previewVersion = \"$preview\"\n"
        )
    }
}

kotlin {
    jvmToolchain(25)
    for (platform in listOf(macosArm64(), linuxX64())) {
        val target = platform.name
        val compile = platform.compilations.getByName("main").compileDependencyConfigurationName
        val external = configurations.getByName(compile).incoming.artifacts.resolvedArtifacts.map { artifacts ->
            artifacts.mapNotNull { artifact ->
                val module = artifact.id.componentIdentifier as? ModuleComponentIdentifier
                module?.let { "${it.group}:${it.module}:${it.version}" }
            }.distinct().sorted()
        }
        tasks.register("${target}Components") {
            val components = layout.buildDirectory.file("components/$target.txt")
            inputs.property("external", external)
            outputs.file(components)
            doLast {
                components.get().asFile.writeText(external.get().joinToString("\n", postfix = "\n"))
            }
        }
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
