plugins { alias(libs.plugins.kotlinMultiplatform) }

kotlin {
    jvmToolchain(25)
    for (platform in listOf(macosArm64(), linuxX64())) {
        platform.binaries.executable {
            baseName = "skrape"
            entryPoint = "it.skrape.cli.main"
        }
    }
    sourceSets {
        commonMain.dependencies { implementation(project(":engine")) }
    }
}
