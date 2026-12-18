import java.io.OutputStream
import java.net.URI
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat

plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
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
        jvmTest.dependencies { implementation(projects.testUtils) }
    }
}

// The native compatibility suite uses the original, prebuilt examples without running their build tools.
val todoMvcRevision = "ff43b02e59dfa604386bb382034b2cd07c2bcd8a"
val todoMvcArchive = layout.buildDirectory.file("todomvc/$todoMvcRevision.zip")
val prepareTodoMvc = tasks.register("prepareTodoMvc") {
    val digest = "84191ea0f12d060ee7d95414a06e3b4e54c28854cf9c9c3799b0c854593a9de8"
    val url = "https://codeload.github.com/tastejs/todomvc/zip/$todoMvcRevision"
    val offline = gradle.startParameter.isOffline
    val archive = todoMvcArchive.get().asFile
    inputs.property("sha256", digest)
    outputs.file(archive)
    doLast {
        val file = if (archive.exists()) archive else {
            check(!offline) { "Run prepareTodoMvc once online to cache $archive" }
            val pending = temporaryDir.resolve("todomvc.zip")
            URI(url).toURL().openConnection().apply {
                connectTimeout = 15_000
                readTimeout = 60_000
            }.getInputStream().use { input -> pending.outputStream().use(input::copyTo) }
            pending
        }
        val sha = MessageDigest.getInstance("SHA-256")
        DigestInputStream(file.inputStream(), sha).use { it.transferTo(OutputStream.nullOutputStream()) }
        check(HexFormat.of().formatHex(sha.digest()) == digest) { "Invalid TodoMVC archive at $file" }
        if (file != archive) file.copyTo(archive)
    }
}

val domTests = providers.gradleProperty("domTests").orNull == "true"
tasks.named<Test>("jvmTest") {
    if (domTests) {
        dependsOn(prepareTodoMvc)
        inputs.file(todoMvcArchive)
        systemProperty("todoMvc.archive", todoMvcArchive.get().asFile.absolutePath)
    }
    useJUnitPlatform {
        if (!domTests) excludeTags("dom-runtime")
    }
}

// Release builds cross-compile the three workers on Apple Silicon before publishing.
val verifyWorkers = tasks.register("verifyWorkers") {
    val directory = layout.projectDirectory.dir("worker/build/bundle/it/skrape/dom")
    inputs.dir(directory)
    doLast {
        listOf("linuxArm64", "linuxX64", "macosArm64", "SHA256SUMS", "QUICKJS-LICENSE", "POLYWASM-LICENSE", "THIRD-PARTY-NOTICES.txt")
            .forEach { name ->
                check(directory.file(name).asFile.length() > 0) {
                    "Run bash browser/dom/worker/build.sh before publishing"
                }
            }
    }
}

tasks.withType<AbstractPublishToMaven>().configureEach {
    dependsOn(verifyWorkers)
}
