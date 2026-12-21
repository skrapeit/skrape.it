@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

import java.security.MessageDigest
import java.util.HexFormat
import org.jetbrains.kotlin.gradle.internal.testing.TCServiceMessagesTestExecutionSpec
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTestFramework
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension
import org.jetbrains.kotlin.gradle.utils.processes.ProcessLaunchOptions

plugins {
    kotlin("multiplatform") version "2.5.0"
    id("com.android.kotlin.multiplatform.library") version "9.5.3"
}

group = "it.skrape"

// Kotlin 2.5 supplies Mocha's manifest. Apply fixed transitive versions before generating the test lock.
plugins.withType<YarnPlugin> {
    extensions.configure<YarnRootExtension> {
        resolution("diff", "8.0.3")
        resolution("glob", "14.0.6")
        resolution("minimatch", "11.0.20")
        resolution("serialize-javascript", "7.1.5")
    }
}

val engine = "it.skrape:quickjs-ng-kt:0.18.0-3"
repositories {
    val staging = providers.gradleProperty("quickJsRepository").orNull
    if (staging != null) exclusiveContent {
        forRepository { maven(staging) { mavenContent { releasesOnly() } } }
        filter { includeModuleByRegex("it[.]skrape", "quickjs-ng-kt(-.*)?") }
    }
    mavenCentral()
    google()
}

val worker = file("../worker")
val tools = layout.buildDirectory.dir("tools")
val npm = tasks.register<Exec>("installTools") {
    val packages = files(worker.resolve("package.json"), worker.resolve("package-lock.json"))
    inputs.files(packages)
    outputs.dir(tools)
    doFirst {
        val dir = tools.get().asFile.apply { mkdirs() }
        packages.forEach { it.copyTo(dir.resolve(it.name), overwrite = true) }
    }
    commandLine("npm", "ci", "--prefix", tools.get().asFile, "--ignore-scripts", "--include=dev", "--no-audit", "--no-fund")
}

fun bundle(name: String, entry: File) = tasks.register<Exec>("bundle$name") {
    dependsOn(npm)
    val esbuild = tools.get().file("node_modules/esbuild-wasm/bin/esbuild").asFile
    val output = layout.buildDirectory.file("scripts/$name.js").get().asFile
    inputs.files(esbuild, entry)
    outputs.file(output)
    commandLine("node", esbuild, entry, "--bundle", "--minify", "--platform=neutral",
        "--target=es2022", "--format=iife", "--outfile=$output")
}

val web = bundle("Web", worker.resolve("bootstrap.ts"))
web.configure { inputs.dir(worker.resolve("web")) }
val js = file("host/build/compileSync/js/main/productionExecutable/kotlin")
val host = bundle("Host", js.resolve("skrapeit-dom-portable-host.mjs"))
host.configure {
    dependsOn(":host:jsProductionExecutableCompileSync")
    inputs.files(fileTree(js) { include("*.mjs") })
}

val scripts = tasks.register("embedRuntime") {
    dependsOn(web, host)
    val dir = layout.buildDirectory.dir("scripts").get().asFile
    val generated = layout.buildDirectory.dir("generated/portable").get().asFile
    inputs.dir(dir)
    outputs.dir(generated)
    doLast {
        // Keep individual constants below the JVM constant pool limit.
        val source = "globalThis.installDom=()=>{" + dir.resolve("Web.js").readText() + "};\n" +
            dir.resolve("Host.js").readText()
        check(source.length < 1_048_576)
        generated.mkdirs()
        generated.resolve("Runtime.kt").printWriter().use { out ->
            out.println("package it.skrape.browser.dom.portable")
            out.println("internal val runtime: String by lazy { buildString(${source.length}) {")
            for (chunk in source.chunked(12000)) {
                val literal = chunk.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
                    .replace("\n", "\\n").replace("\r", "\\r")
                out.println("append(\"$literal\")")
            }
            out.println("} }")
        }
    }
}

kotlin {
    explicitApi()
    jvmToolchain(25)
    jvm { compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    android {
        namespace = "it.skrape.browser.dom.portable"
        compileSdk = 37
        minSdk = 26
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    js { nodejs() }
    wasmJs { nodejs() }
    wasmWasi { wasmtime() }
    val natives = listOf(
        macosArm64(), linuxX64(), linuxArm64(), mingwX64(),
        iosArm64(), iosSimulatorArm64(), iosX64(), tvosArm64(), tvosSimulatorArm64(),
        watchosArm64(), watchosDeviceArm64(), watchosSimulatorArm64(),
    )
    sourceSets {
        commonMain {
            kotlin.srcDir(scripts)
            resources.srcDir("../../../html-parser/src/commonMain/resources")
            dependencies { implementation(engine) }
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
    tasks.register("linkNativeTests") {
        dependsOn(natives.map { "linkDebugTest" + it.name.replaceFirstChar(Char::uppercase) })
    }
}

val sdk = configurations.create("wasiReactor")
dependencies.add(sdk.name, "$engine:wasmWasi@zip")
val reactor = layout.buildDirectory.file("wasi/quickjs.wasm")
val unpackReactor = tasks.register<Sync>("unpackReactor") {
    from(provider {
        val archive = sdk.singleFile
        val digest = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
        check(HexFormat.of().formatHex(digest) == "f0a503872caa2efa0d36d73f11d5d13fbf6ae038da7ea16160ecc27f60b8a6b2")
        zipTree(archive)
    })
    into(layout.buildDirectory.dir("wasi"))
}

// Kotlin 2.5 exposes Wasmtime flags on run tasks only. Keep its native test reporter.
tasks.withType<KotlinJsTest>().matching { it.name == "wasmWasiWasmtimeTest" }.configureEach {
    dependsOn(unpackReactor)
    inputs.file(reactor)
    doFirst {
        val delegate = checkNotNull(testFramework)
        val preload = listOf("--preload", "quickjs=${reactor.get().asFile.absolutePath}")
        testFramework = object : KotlinJsTestFramework by delegate {
            override fun createTestExecutionSpec(
                task: KotlinJsTest, launchOpts: ProcessLaunchOptions, nodeJsArgs: MutableList<String>, debug: Boolean,
            ): TCServiceMessagesTestExecutionSpec {
                val spec = delegate.createTestExecutionSpec(task, launchOpts, nodeJsArgs, debug) as TCServiceMessagesTestExecutionSpec
                return TCServiceMessagesTestExecutionSpec(launchOpts, preload + spec.processArgs, spec.checkExitCode,
                    spec.clientSettings, preload + spec.dryRunArgs.orEmpty())
            }
        }
    }
}
