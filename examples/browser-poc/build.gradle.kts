plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
}

dependencies {
    add("androidLintTool", platform(libs.bouncycastle.bom))
}

val geckoEnabled = providers.gradleProperty("browserPocGecko").orNull == "true"

kotlin {
    jvmToolchain(25)

    jvm {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }

    android {
        namespace = "it.skrape.browserpoc"
        compileSdk {
            version = release(37) {
                minorApiLevel = 2
            }
        }
        minSdk = 26
        androidResources.enable = geckoEnabled
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    iosArm64()
    iosSimulatorArm64 {
        binaries.framework {
            baseName = "BrowserPoc"
            isStatic = true
        }
    }
    js {
        nodejs()
        browser()
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.browser)
            implementation(projects.browser.remote)
            implementation(projects.browser.webview)
            implementation(rootProject)
            implementation(libs.ktor.http)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(libs.junit.jupiter)
            implementation(libs.strikt.core)
            runtimeOnly(libs.junit.platform.launcher)
        }
        named("androidDeviceTest") {
            if (geckoEnabled) kotlin.srcDir("src/geckoDeviceTest/kotlin")
            dependencies {
                implementation(libs.androidx.test.junit)
                implementation(libs.androidx.test.runner)
                implementation(libs.strikt.core)
            }
        }
        androidMain {
            if (geckoEnabled) kotlin.srcDir("src/geckoMain/kotlin")
            dependencies {
                implementation(libs.kotlinx.coroutines.android)
                if (geckoEnabled) api(libs.geckoview)
            }
        }
        jvmMain.dependencies {
            implementation(libs.browser.fixtures)
            implementation(projects.browser.cdp)
            implementation(projects.browser.dom)
            implementation(projects.browser.htmlunit)
            implementation(projects.browser.lightpanda)
            implementation(projects.browser.moli)
            implementation(projects.browser.playwright)
        }
    }
}

tasks.named<Test>("jvmTest") { useJUnitPlatform() }

val runtimeClasspath = configurations.named("jvmRuntimeClasspath")

tasks.register<Sync>("bundle") {
    from(tasks.named("jvmJar"), runtimeClasspath)
    into(layout.buildDirectory.dir("bundle"))
}

tasks.register<JavaExec>("run") {
    classpath(tasks.named("jvmJar"), runtimeClasspath)
    mainClass.set("it.skrape.browserpoc.MainKt")
}

tasks.register<Sync>("bundleCdp") {
    from(tasks.named("jvmJar"), runtimeClasspath)
    exclude("playwright-*.jar", "driver-*.jar")
    into(layout.buildDirectory.dir("bundle-cdp"))
}
