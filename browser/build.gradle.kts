import dev.detekt.gradle.Detekt

plugins {
    id("kotlin-multiplatform-library-convention")
    id("desktop-contract-targets")
}

// Detekt flattens KMP source sets into one module (https://github.com/detekt/detekt/issues/9602).
// Use the JVM annotation directly for type resolution. Source-set checks still see both originals.
tasks.withType<Detekt>().configureEach {
    if (name == "detektMainJvm" || name == "detektMainAndroid") {
        exclude("**/it/skrape/browser/Language.kt", "**/it/skrape/browser/Language.jvm.kt")
        source("config/detekt/it/skrape/browser/BrowserLanguage.kt")
    }
}

kotlin {
    // Language is an optional expectation with a JVM typealias for IntelliJ language injection.
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.fetcher.base)
            api(projects.htmlParser)
            implementation(projects.dsl)
            implementation(libs.ktor.http)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmMain.dependencies {
            compileOnly(libs.jetbrains.annotations)
        }
    }
}
