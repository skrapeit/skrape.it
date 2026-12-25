plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
}

dependencies {
    add("androidLintTool", platform(libs.bouncycastle.bom))
}

kotlin {
    jvmToolchain(17)
    jvm()
    android {
        namespace = "it.skrape.parser.consumer"
        compileSdk = 37
        minSdk = 26
    }
    js { nodejs() }
    wasmJs { nodejs() }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmWasi { wasmtime() }
    iosArm64()
    iosSimulatorArm64()
    iosX64()
    macosArm64()
    linuxArm64()
    linuxX64()
    mingwX64()
    tvosArm64()
    tvosSimulatorArm64()
    watchosArm64()
    watchosDeviceArm64()
    watchosSimulatorArm64()

    sourceSets {
        val version = providers.gradleProperty("skrapeitVersion").getOrElse("2.0.0-SNAPSHOT")
        commonMain.dependencies {
            implementation("it.skrape:skrapeit-html-parser:$version")
        }
        jvmTest.dependencies {
            implementation(libs.junit.jupiter)
            runtimeOnly(libs.junit.platform.launcher)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
