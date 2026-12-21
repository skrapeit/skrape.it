import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat

plugins { kotlin("multiplatform") version "2.5.0" }

val localSdk = providers.gradleProperty("quickJsRepository").orNull
val development = localSdk == null && providers.gradleProperty("VERSION_NAME")
    .map { it.endsWith("-SNAPSHOT") }.getOrElse(true)
val sdkVersion = if (development) "0.18.0-1-SNAPSHOT" else "0.18.0-2"

repositories {
    if (development || localSdk != null) {
        exclusiveContent {
            forRepository {
                maven(localSdk ?: "https://central.sonatype.com/repository/maven-snapshots/") {
                    mavenContent { if (development) snapshotsOnly() else releasesOnly() }
                }
            }
            filter { includeModule("it.skrape", "quickjs-ng-kt") }
        }
    }
    mavenCentral()
}

// Pin every archive before extracting native code, including the host bytecode compiler.
val sdkHashes = mapOf(
    "macosArm64" to "85c6f4ac1eb2ca912186b888a1c9cbb1e9097fbf5154adc4292eef8af79b5282",
    "linuxArm64" to "a63432afc28c865c27ac8359de53d3ae22816a6ee0bc1c92ea454e88f4233404",
    "linuxX64" to "99b7db5605974fe0e17e5405058f892f4cb5c7831b992ba9349a4c0d75c8e450",
)
val resolveQuickJs by tasks.registering
for ((target, hash) in sdkHashes) {
    val sdk = configurations.create("quickJs" + target.replaceFirstChar(Char::uppercase))
    dependencies.add(sdk.name, "it.skrape:quickjs-ng-kt:$sdkVersion:$target@zip")
    val unpack = tasks.register<Sync>(sdk.name) {
        from(provider {
            val archive = sdk.singleFile
            val digest = MessageDigest.getInstance("SHA-256")
            DigestInputStream(archive.inputStream(), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
            check(HexFormat.of().formatHex(digest.digest()) == hash) { "Unexpected QuickJS SDK for $target" }
            zipTree(archive)
        })
        into(layout.buildDirectory.dir("sdk/$target"))
        filesMatching("qjsc") { permissions { unix("755") } }
    }
    resolveQuickJs.configure { dependsOn(unpack) }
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
