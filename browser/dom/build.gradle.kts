import dev.detekt.gradle.Detekt
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import java.io.OutputStream
import java.net.URI
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat

plugins {
    id("kotlin-multiplatform-library-convention")
    id("desktop-contract-targets")
}

val domTests = providers.gradleProperty("domTests").orNull == "true"

val nativeContracts = providers.gradleProperty("nativeContracts").orNull == "true"

kotlin {
    if (nativeContracts) {
        // Use the very same sandbox profile as the bundled JVM launcher.
        val profile = providers.fileContents(layout.projectDirectory.file("src/jvmMain/resources/it/skrape/dom/native.sb")).asText
        val generated = layout.buildDirectory.dir("generated/worker")
        val sandbox = tasks.register("generateWorkerSandbox") {
            inputs.property("profile", profile)
            outputs.dir(generated)
            doLast {
                val value = profile.get().replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
                generated.get().file("profile.h").asFile.writeText("#define WORKER_PROFILE \"$value\"\n")
            }
        }
        applyDefaultHierarchyTemplate()
        val desktop = sourceSets.create("desktopMain") {
            dependsOn(sourceSets.commonMain.get())
            dependencies { implementation(libs.okio) }
        }
        for (name in listOf("macosArm64", "linuxX64", "linuxArm64")) {
            val main = (targets.getByName(name) as KotlinNativeTarget).compilations.getByName("main")
            main.defaultSourceSet.dependsOn(desktop)
            main.cinterops.create("launcher") {
                val sources = file("src/desktopMain/c")
                definitionFile.set(sources.resolve("launcher.def"))
                includeDirs(sources, generated.get().asFile)
                tasks.named(interopProcessingTaskName) {
                    dependsOn(sandbox)
                    inputs.files(sources, generated)
                }
            }
        }
    }
    sourceSets {
        commonMain { kotlin.srcDir("protocol") }
        commonMain.dependencies {
            api(projects.browser)
            implementation(libs.ktor.http)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmMain {
            resources.srcDir("worker/build/bundle")
            dependencies { implementation(projects.fetcher.async) }
        }
        jvmTest {
            if (!domTests) kotlin.exclude("**/TodoMvcTest.kt")
            dependencies {
                implementation(projects.testUtils)
                implementation(projects.assertions.kotlinxHtml)
                implementation(projects.browser.playwright)
                if (domTests) implementation(libs.browser.fixtures)
            }
        }
    }
}

// Detekt reads the source directories even when the Kotlin compilation excludes an optional fixture.
tasks.withType<Detekt>().configureEach {
    if (name == "detektTestJvm") exclude(kotlin.sourceSets.jvmTest.get().kotlin.excludes)
}

// Use the original prebuilt applications and libraries only in the native compatibility suite.
val chromiumTests = providers.gradleProperty("playwrightTests").orNull == "true"

fun fixture(name: String, property: String, path: String, url: String, sha256: String) {
    val target = layout.buildDirectory.file(path).get().asFile
    val offline = gradle.startParameter.isOffline
    val prepare = tasks.register("prepare$name") {
        inputs.property("sha256", sha256)
        outputs.file(target)
        doLast {
            val file = if (target.exists()) target else {
                check(!offline) { "Run prepare$name once online to cache $target" }
                val pending = temporaryDir.resolve(target.name)
                URI(url).toURL().openConnection().apply {
                    connectTimeout = 15_000
                    readTimeout = 60_000
                }.getInputStream().use { input -> pending.outputStream().use(input::copyTo) }
                pending
            }
            val digest = MessageDigest.getInstance("SHA-256")
            DigestInputStream(file.inputStream(), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
            check(HexFormat.of().formatHex(digest.digest()) == sha256) { "Invalid $name fixture at $file" }
            if (file != target) file.copyTo(target)
        }
    }
    if (domTests) tasks.named<Test>("jvmTest") {
        dependsOn(prepare)
        inputs.file(target)
        systemProperty(property, target.absolutePath)
    }
}

val todoMvcRevision = "ff43b02e59dfa604386bb382034b2cd07c2bcd8a"
fixture(
    "TodoMvc", "todoMvc.archive", "todomvc/$todoMvcRevision.zip",
    "https://codeload.github.com/tastejs/todomvc/zip/$todoMvcRevision",
    "84191ea0f12d060ee7d95414a06e3b4e54c28854cf9c9c3799b0c854593a9de8",
)
fixture(
    "ChartJs", "chartJs.script", "libraries/chart-4.5.1.js",
    "https://cdn.jsdelivr.net/npm/chart.js@4.5.1/dist/chart.umd.js",
    "ecc3cd1eeb8c34d2178e3f59fd63ec5a3d84358c11730af0b9958dc886d7652a",
)
fixture(
    "XxHash", "xxHash.script", "libraries/xxhash-wasm-1.1.0.js",
    "https://cdn.jsdelivr.net/npm/xxhash-wasm@1.1.0/umd/xxhash-wasm.js",
    "299c8de3e0cdb288c96d8213e71529550a1e4cdb488445926fd75491a6d6d4b9",
)

tasks.named<Test>("jvmTest") {
    // A renderer has a fixed per-script deadline. Keep real browser launches and
    // CPU-heavy canvas fixtures from competing for the runner's cores.
    if (domTests) systemProperty("junit.jupiter.execution.parallel.enabled", false)
    useJUnitPlatform {
        if (!domTests) excludeTags("dom-runtime")
        if (!chromiumTests) excludeTags("playwright-runtime")
    }
}

// Standalone, test-only JVM harness. Its process tree must not include the Gradle daemon.
tasks.register<Sync>("bundleWorkerTrial") {
    dependsOn("jvmTestClasses")
    from(tasks.named<Test>("jvmTest").get().classpath)
    exclude("playwright-*.jar", "driver-*.jar")
    into(layout.buildDirectory.dir("worker-trial"))
}

// Release builds cross-compile the three workers on Apple Silicon before publishing.
val verifyWorkers = tasks.register("verifyWorkers") {
    val directory = layout.projectDirectory.dir("worker/build/bundle/it/skrape/dom")
    inputs.dir(directory)
    doLast {
        val required = listOf(
            "linuxArm64", "linuxX64", "macosArm64", "SHA256SUMS",
            "QUICKJS-LICENSE", "POLYWASM-LICENSE", "THIRD-PARTY-NOTICES.txt", "NATIVE-NOTICES.txt",
        )
        for (name in required) {
            check(directory.file(name).asFile.length() > 0) {
                "Missing $name. Run ./gradlew -p browser/dom/worker bundleWorkers before publishing"
            }
        }
    }
}

tasks.withType<AbstractPublishToMaven>().configureEach { dependsOn(verifyWorkers) }
