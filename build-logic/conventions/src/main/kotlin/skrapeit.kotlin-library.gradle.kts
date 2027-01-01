plugins {
    id("kotlin-jvm-convention")
    id("skrapeit.publishing.maven")
}

kotlin {
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
}
