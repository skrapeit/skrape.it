import dev.detekt.gradle.Detekt
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("detekt-convention")
    id("test-logger-convention")
    id("maven-publish-convention")
}

// Local publication only until Moli ships versioned mobile releases.
group = providers.gradleProperty("GROUP").get()
version = providers.gradleProperty("VERSION_NAME").get()
val nativeDir = layout.buildDirectory.dir("runtime").get().asFile
val runtime = nativeDir.resolve("ios/MoliHeadless.xcframework")
val prepared = listOf("arm64-v8a", "x86_64").all { abi ->
    listOf("moli_headless", "skrapeit_moli", "c++_shared").all { library ->
        nativeDir.resolve("jniLibs/$abi/lib$library.so").isFile
    }
}
check(runtime.isDirectory && prepared) {
    "Run bash browser/moli/prepare-mobile.sh before enabling -PmoliMobile=true"
}

kotlin {
    explicitApi()
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
    jvmToolchain(25)
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.addAll("-Xjsr305=strict", "-Xjdk-release=17")
        }
    }
    android {
        namespace = "it.skrape.browser.moli"
        compileSdk = 37
        minSdk = 28
        withHostTestBuilder { sourceSetTreeName = "test" }
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        val slice = if (target.name == "iosArm64") "ios-arm64" else "ios-arm64-simulator"
        target.compilations.getByName("main").cinterops.create("moli") {
            definitionFile.set(nativeDir.resolve("$slice.def"))
            includeDirs(runtime.resolve("$slice/Headers"))
        }
    }
    applyDefaultHierarchyTemplate()
    sourceSets {
        commonMain {
            kotlin.srcDir("src/shared/kotlin")
            dependencies {
                api(projects.browser)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        named("androidHostTest") {
            dependencies {
                implementation(libs.junit.jupiter)
                runtimeOnly(libs.junit.platform.launcher)
            }
        }
        // The JVM already gets the protocol via :browser:cdp.
        val embeddedMain by creating {
            dependsOn(commonMain.get())
            kotlin.srcDir("../cdp/protocol")
        }
        androidMain.get().dependsOn(embeddedMain)
        iosMain.get().dependsOn(embeddedMain)
        jvmMain {
            kotlin.srcDir("src/main/kotlin")
            dependencies {
                implementation(projects.browser.cdp)
                implementation(libs.commons.compress)
            }
        }
        jvmTest {
            kotlin.srcDirs("src/test/kotlin", "src/embeddedMain/kotlin", "../cdp/protocol")
            dependencies {
                implementation(libs.junit.jupiter)
                implementation(libs.strikt.core)
                runtimeOnly(libs.junit.platform.launcher)
            }
        }
    }
}

androidComponents.onVariants { variant ->
    variant.sources.jniLibs?.addStaticSourceDirectory(nativeDir.resolve("jniLibs").path)
    variant.sources.resources?.addStaticSourceDirectory(nativeDir.resolve("android-resources").path)
}

// Include the native distributions' own notices with the matching target documentation.
tasks.withType<Jar>().matching { it.name.endsWith("ApiDocsJar") }.configureEach {
    when {
        name.startsWith("ios") -> from(nativeDir.resolve("ios-resources"))
        name.startsWith("android") -> from(nativeDir.resolve("android-resources"))
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(providers.gradleProperty("testJavaVersion").getOrElse("25")))
    })
}
tasks.named("check") { dependsOn(tasks.withType<Detekt>()) }

// Keep temporary Actions artifacts out of remote repositories.
tasks.withType<PublishToMavenRepository>().configureEach { enabled = false }
