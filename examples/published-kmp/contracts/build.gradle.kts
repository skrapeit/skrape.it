plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

kotlin {
    macosArm64()
    linuxX64()
    linuxArm64()

    val version = providers.gradleProperty("skrapeitVersion").get()
    sourceSets {
        commonTest {
            // Exercise the same public imports and scenarios as the regular KMP consumer.
            kotlin.srcDir("../src/commonTest/kotlin")
            kotlin.include("**/PublishedDomTest.kt")
            dependencies {
                implementation("it.skrape:skrapeit-browser-dom:$version")
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}
