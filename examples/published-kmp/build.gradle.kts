import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension

buildscript {
    dependencies {
        classpath(platform(libs.bouncycastle.bom))
    }
}

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
}

dependencies {
    add("androidLintTool", platform(libs.bouncycastle.bom))
}

plugins.withType<YarnPlugin> {
    extensions.configure<YarnRootExtension> {
        lockFileDirectoryProperty.set(layout.projectDirectory.dir("../../kotlin-js-store"))
        resolution("**/mocha/glob", libs.versions.npmGlob.get())
        resolution("ws", libs.versions.npmWs.get())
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
        val version = providers.gradleProperty("skrapeitVersion").getOrElse("2.0.0-SNAPSHOT")
        commonMain.dependencies {
            implementation("it.skrape:skrapeit:$version")
        }
        listOf("jvmTest", "androidHostTest").forEach { name ->
            named(name) {
                dependencies {
                    implementation(libs.strikt.core)
                    implementation(libs.junit.jupiter)
                    runtimeOnly(libs.junit.platform.launcher)
                }
            }
        }
        jvmTest { kotlin.srcDir("contracts/fixtures") }
        jvmTest.dependencies {
            implementation("it.skrape:skrapeit-browser-cdp:$version")
            implementation("it.skrape:skrapeit-browser-htmlunit:$version")
        }
        if (version.endsWith("-SNAPSHOT")) {
            jvmTest {
                kotlin.srcDir("src/bloodTest/kotlin")
                dependencies { implementation("it.skrape:skrapeit-browser-blood:$version") }
            }
            commonTest {
                kotlin.srcDir("src/markdownTest/kotlin")
                dependencies { implementation("it.skrape:skrapeit-markdown:$version") }
            }
        }
        commonTest.dependencies {
            implementation("it.skrape:skrapeit-browser-dom:$version")
            implementation("it.skrape:skrapeit-assertions-kotlinx-html:$version")
            implementation("it.skrape:skrapeit-browser-remote:$version")
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.kotlinx.serialization.json)
        }
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
