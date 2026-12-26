import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
}

kotlin {
    jvmToolchain(17)
    jvm()
    android {
        namespace = "it.skrape.consumer.moli"
        compileSdk = 37
        minSdk = 28
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
    iosArm64 { binaries.framework { isStatic = true } }
    iosSimulatorArm64()

    sourceSets {
        val version = providers.gradleProperty("skrapeitVersion").getOrElse("2.0.0-SNAPSHOT")
        commonMain.dependencies {
            implementation("it.skrape:skrapeit-browser-moli:$version")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
