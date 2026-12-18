plugins { kotlin("multiplatform") version "2.5.0" }

repositories { mavenCentral() }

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
