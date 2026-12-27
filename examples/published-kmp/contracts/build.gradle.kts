plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

kotlin {
    for (target in listOf(macosArm64(), linuxX64(), linuxArm64())) {
        target.binaries.executable {
            baseName = "offline"
            entryPoint = "it.skrape.consumer.main"
        }
    }

    val version = providers.gradleProperty("skrapeitVersion").get()
    sourceSets {
        commonMain {
            kotlin.srcDir("fixtures")
            dependencies {
                implementation("it.skrape:skrapeit-browser-dom:$version")
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.okio)
            }
        }
        commonTest {
            // Exercise the same public imports and scenarios as the regular KMP consumer.
            kotlin.srcDir("../src/commonTest/kotlin")
            kotlin.include("**/PublishedDomTest.kt")
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}
