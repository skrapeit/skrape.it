import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
}

plugins.withType<YarnPlugin> {
    extensions.configure<YarnRootExtension> {
        lockFileDirectory = file("../../kotlin-js-store")
    }
}

kotlin {
    jvmToolchain(17)
    jvm()
    android {
        namespace = "it.skrape.consumer"
        compileSdk = 37
        minSdk = 26
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
        withHostTestBuilder {
            sourceSetTreeName = "test"
        }
    }
    iosArm64 {
        binaries.framework()
    }
    iosSimulatorArm64()
    js {
        browser {
            testTask {
                useKarma {
                    useChromeHeadless()
                }
            }
        }
        nodejs()
    }

    sourceSets {
        commonMain.dependencies {
            val version = providers.gradleProperty("skrapeitVersion").getOrElse("2.0.0-SNAPSHOT")
            implementation("it.skrape:skrapeit:$version")
        }
        jvmTest.dependencies {
            implementation(libs.strikt.core)
        }
        commonTest.dependencies {
            val version = providers.gradleProperty("skrapeitVersion").getOrElse("2.0.0-SNAPSHOT")
            implementation("it.skrape:skrapeit-assertions-kotlinx-html:$version")
            implementation("it.skrape:skrapeit-browser-remote:$version")
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
