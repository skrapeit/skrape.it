import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

// The parser and its shared DSL types only need the Kotlin standard library.
extensions.configure<KotlinMultiplatformExtension> {
    iosX64()
    macosArm64()
    linuxArm64()
    linuxX64()
    mingwX64()
    watchosArm64()
    watchosDeviceArm64()
    watchosSimulatorArm64()
    tvosArm64()
    tvosSimulatorArm64()
    wasmJs { nodejs() }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmWasi { wasmtime() }
}

// Xcode installs these simulators separately. Keep compiling and linking the test binaries
// on macOS even when the corresponding runtime is unavailable.
if (System.getProperty("os.name").startsWith("Mac")) {
    val simulators = providers.exec {
        commandLine("xcrun", "simctl", "list", "runtimes", "available")
    }.standardOutput.asText
    for (platform in listOf("tvos", "watchos")) {
        tasks.matching { it.name == "${platform}SimulatorArm64Test" }.configureEach {
            onlyIf("Xcode has a $platform simulator runtime") {
                simulators.get().lineSequence().any { it.startsWith(platform, ignoreCase = true) }
            }
        }
    }
}
