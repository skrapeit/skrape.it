@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

import java.security.MessageDigest
import java.util.HexFormat
import org.jetbrains.kotlin.gradle.internal.testing.TCServiceMessagesTestExecutionSpec
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTestFramework
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension
import org.jetbrains.kotlin.gradle.utils.processes.ProcessLaunchOptions

buildscript {
    dependencies {
        classpath(platform(libs.bouncycastle.bom))
    }
}

plugins {
    kotlin("multiplatform") version "2.5.0"
    alias(libs.plugins.androidKmpLibrary)
}

dependencies {
    add("androidLintTool", platform(libs.bouncycastle.bom))
}

group = "it.skrape"

// Kotlin 2.5 supplies Mocha's manifest. Apply fixed transitive versions before generating the test lock.
plugins.withType<YarnPlugin> {
    extensions.configure<YarnRootExtension> {
        resolution("diff", "8.0.3")
        resolution("**/mocha/glob", libs.versions.npmGlob.get())
        resolution("minimatch", "11.0.26")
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

val web = gradle.includedBuild("dom-web")
val webOutput = web.projectDir.resolve("build")
val bundleHost by tasks.registering(Exec::class) {
    dependsOn(web.task(":installTools"), ":host:jsProductionExecutableCompileSync")
    val js = file("host/build/compileSync/js/main/productionExecutable/kotlin")
    val esbuild = webOutput.resolve("tools/node_modules/esbuild-wasm")
    val output = layout.buildDirectory.file("scripts/Host.js").get().asFile
    inputs.files(esbuild, fileTree(js) { include("*.mjs") })
    outputs.file(output)
    commandLine("node", esbuild.resolve("bin/esbuild"), js.resolve("skrapeit-dom-portable-host.mjs"),
        "--bundle", "--minify", "--platform=neutral", "--target=es2022", "--format=iife", "--outfile=$output")
}

val scripts = tasks.register("embedRuntime") {
    dependsOn(web.task(":bundleWeb"))
    val bootstrap = webOutput.resolve("web.js")
    val host = bundleHost.map { it.outputs.files.singleFile }
    val generated = layout.buildDirectory.dir("generated/portable").get().asFile
    inputs.files(bootstrap, host)
    outputs.dir(generated)
    doLast {
        // Keep individual constants below the JVM constant pool limit.
        val source = "globalThis.installDom=()=>{" + bootstrap.readText() + "};\n" + host.get().readText()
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
