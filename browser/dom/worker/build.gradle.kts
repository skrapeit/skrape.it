import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat

plugins { kotlin("multiplatform") version "2.5.0" }

repositories {
    val localSdk = providers.gradleProperty("quickJsRepository").orNull
    if (localSdk != null) {
        exclusiveContent {
            forRepository { maven(localSdk) { mavenContent { releasesOnly() } } }
            filter { includeModule("it.skrape", "quickjs-ng-kt") }
        }
    }
    mavenCentral()
}

object Checksum {
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(file.inputStream(), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
        return HexFormat.of().formatHex(digest.digest())
    }
}

// Pin every archive before extracting native code, including the host bytecode compiler.
val quickJs = "it.skrape:quickjs-ng-kt:0.18.0-3"
val sdkHashes = mapOf(
    "macosArm64" to "85c6f4ac1eb2ca912186b888a1c9cbb1e9097fbf5154adc4292eef8af79b5282",
    "linuxArm64" to "a63432afc28c865c27ac8359de53d3ae22816a6ee0bc1c92ea454e88f4233404",
    "linuxX64" to "99b7db5605974fe0e17e5405058f892f4cb5c7831b992ba9349a4c0d75c8e450",
)
for ((target, hash) in sdkHashes) {
    val sdk = configurations.create("quickJs" + target.replaceFirstChar(Char::uppercase))
    dependencies.add(sdk.name, "$quickJs:$target@zip")
    tasks.register<Sync>(sdk.name) {
        from(provider {
            val archive = sdk.singleFile
            check(Checksum.sha256(archive) == hash) { "Unexpected QuickJS SDK for $target" }
            zipTree(archive)
        })
        into(layout.buildDirectory.dir("sdk/$target"))
        filesMatching("qjsc") { permissions { unix("755") } }
    }
}

kotlin {
    jvmToolchain(25)
    jvm()
    for (platform in listOf(macosArm64(), linuxArm64(), linuxX64())) {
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
            kotlin.srcDir("../protocol")
        }
        commonMain.dependencies { implementation(project(":runtime")) }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

// Opt-in experiment only. Keep the ordinary worker and JVM resource bundle independent.
if (providers.gradleProperty("selfHostPoc").orNull == "true") {
    val profile = file("../src/jvmMain/resources/it/skrape/dom/native.sb")
    val source = layout.buildDirectory.dir("generated/selfHost")
    val embedProfile = tasks.register("embedProfile") {
        inputs.file(profile)
        outputs.dir(source)
        doLast {
            source.get().file("Profile.kt").asFile.writeText(
                "package it.skrape.poc\ninternal const val PROFILE = \"\"\"${profile.readText()}\"\"\"\n",
            )
        }
    }
    kotlin {
        targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
            compilations.getByName("main") {
                defaultSourceSet.kotlin.srcDir(embedProfile)
                defaultSourceSet.kotlin.srcDir("self-host/kotlin")
                cinterops.create("launcher") {
                    definitionFile.set(file("self-host/launcher.def"))
                    includeDirs(file("self-host"))
                    tasks.named(interopProcessingTaskName) { inputs.file("self-host/launcher.h") }
                }
            }
            binaries.executable("selfHost") {
                baseName = "skrape"
                entryPoint = "it.skrape.poc.main"
            }
        }
    }
}

val web = gradle.includedBuild("dom-web")
val webOutput = web.projectDir.resolve("build")
val macSdk = layout.buildDirectory.dir("sdk/macosArm64")

fun bytecode(script: String, symbol: String) {
    val name = script.replaceFirstChar(Char::uppercase)
    tasks.register<Exec>("compile$name") {
        dependsOn("quickJsMacosArm64", web.task(":bundle$name"))
        val compiler = macSdk.get().file("qjsc").asFile
        val input = webOutput.resolve("$script.js")
        val header = layout.buildDirectory.file("headers/$script.h").get().asFile
        inputs.files(compiler, input)
        outputs.file(header)
        commandLine(compiler, "-C", "-s", "-n", "$symbol.js", "-N", "${symbol}_js", "-o", header, input)
    }
}

bytecode("bootstrap", "host")
bytecode("wasm", "wasm")

// Keep the distribution's notices with the exact native runtime used to link the workers.
val nativeNotices by tasks.registering {
    dependsOn("quickJsMacosArm64", "downloadKotlinNativeDistribution")
    val sdk = macSdk.get().file("NOTICES.txt").asFile
    val notices = providers.fileContents(layout.buildDirectory.file("konan.txt")).asText.map { home ->
        val licenses = File(home.trim()).resolve("licenses")
        listOf("COPYRIGHT.txt", "LICENSE.txt", "NOTICE.txt").map(licenses::resolve) +
            listOf(
                "harmony_NOTICE.txt", "threetenbp_license.txt", "boost_LICENSE.txt",
                "libbacktrace_LICENSE.txt", "llvm_license.txt", "unicode_LICENSE.txt",
            ).map(licenses.resolve("third_party")::resolve)
    }
    val output = layout.buildDirectory.file("notices/NATIVE-NOTICES.txt")
    inputs.files(sdk, notices)
    outputs.file(output)
    doLast {
        output.get().asFile.bufferedWriter().use { out ->
            out.write(sdk.readText())
            for (file in notices.get()) {
                out.write("--- Kotlin/Native · ${file.name} ---\n\n${file.readText().trim()}\n\n")
            }
        }
    }
}

tasks.register<Sync>("bundleWorkers") {
    dependsOn("jvmTest", "macosArm64Test", web.task(":installTools"))
    val targets = listOf("linuxX64", "linuxArm64", "macosArm64")
    for (target in targets) {
        dependsOn("linkReleaseExecutable${target.replaceFirstChar(Char::uppercase)}")
        from(layout.buildDirectory.file("bin/$target/releaseExecutable/renderer.kexe")) {
            rename { target }
        }
    }
    val licenses = mapOf(
        file("QUICKJS-LICENSE") to macSdk.get().file("QUICKJS-LICENSE").asFile,
        file("POLYWASM-LICENSE") to webOutput.resolve("tools/node_modules/polywasm/LICENSE.md"),
    )
    inputs.files(licenses.values)
    doFirst {
        licenses.forEach { (expected, actual) ->
            check(expected.readText() == actual.readText()) { "Unexpected license at $actual" }
        }
    }
    from(licenses.keys)
    from(nativeNotices)
    from("../../../html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt")
    val destination = layout.buildDirectory.dir("bundle/it/skrape/dom").get().asFile
    into(destination)
    doLast {
        destination.resolve("SHA256SUMS").bufferedWriter().use { out ->
            for (target in targets) out.write("${Checksum.sha256(destination.resolve(target))}  $target\n")
        }
    }
}
