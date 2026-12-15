plugins {
    id("kotlin-jvm-convention")
    id("maven-publish-convention")
}

kotlin {
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
}
