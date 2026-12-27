import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { alias(libs.plugins.kotlinMultiplatform) }

kotlin {
    jvmToolchain(25)
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }
    macosArm64()
    linuxX64()

    sourceSets {
        commonMain.dependencies {
            val parserVersion = providers.gradleProperty("skrapeitVersion").getOrElse("checkout")
            implementation("it.skrape:skrapeit-html-parser:$parserVersion")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
