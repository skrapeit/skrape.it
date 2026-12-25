import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import dev.detekt.gradle.Detekt
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("detekt-convention")
    id("test-logger-convention")
    id("maven-publish-convention")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
val testToolchains = extensions.getByType<JavaToolchainService>()

group = providers.gradleProperty("GROUP").get()
version = providers.gradleProperty("VERSION_NAME").get()

dependencies {
    // Lint resolves its own tools separately from AGP's buildSrc classpath.
    add("androidLintTool", platform(libs.findLibrary("bouncycastle-bom").get()))
}

extensions.configure<KotlinMultiplatformExtension> {
    explicitApi()
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
    jvmToolchain(25)

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.addAll("-Xjsr305=strict", "-Xjdk-release=17")
        }
        testRuns.named("test") {
            executionTask.configure {
                javaLauncher.set(testToolchains.launcherFor {
                    languageVersion.set(JavaLanguageVersion.of(providers.gradleProperty("testJavaVersion").getOrElse("25")))
                })
                systemProperties = mapOf(
                    "junit.jupiter.execution.parallel.enabled" to true,
                    "junit.jupiter.execution.parallel.mode.default" to "concurrent",
                    "junit.jupiter.execution.parallel.mode.classes.default" to "concurrent",
                )
            }
        }
    }

    targets.withType<KotlinMultiplatformAndroidLibraryTarget>().configureEach {
        namespace = "${project.group}.${project.name.replace('-', '_')}"
        compileSdk = 37
        minSdk = 26
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
        withHostTestBuilder {
            sourceSetTreeName = "test"
        }
    }

    iosArm64()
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
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        listOf("jvmTest", "androidHostTest").forEach { name ->
            named(name) {
                dependencies {
                    implementation(libs.findLibrary("junit-jupiter").get())
                    runtimeOnly(libs.findLibrary("junit-platform-launcher").get())
                }
            }
        }
        named("jvmTest") {
            dependencies {
                implementation(libs.findLibrary("strikt-core").get())
                implementation(libs.findLibrary("mockk").get())
            }
        }
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }

tasks.named("check") {
    dependsOn(tasks.withType<Detekt>())
}
