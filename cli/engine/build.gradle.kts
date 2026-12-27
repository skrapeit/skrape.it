plugins { alias(libs.plugins.kotlinMultiplatform) }

kotlin {
    jvmToolchain(25)
    jvm()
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
