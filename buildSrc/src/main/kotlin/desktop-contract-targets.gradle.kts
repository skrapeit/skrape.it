import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

// Local qualification only. The regular release and ABI matrix stays unchanged.
if (providers.gradleProperty("nativeContracts").orNull == "true") {
    require(version.toString() == "0.0.0-native-contracts" &&
        providers.gradleProperty("mavenCentralPublishing").orNull == "false"
    ) { "Use -PVERSION_NAME=0.0.0-native-contracts -PmavenCentralPublishing=false for Native contracts" }

    extensions.configure<KotlinMultiplatformExtension> {
        macosArm64()
        linuxX64()
        linuxArm64()
    }
}
