plugins {
    alias(libs.plugins.kotlinJvm)
    application
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    val version = providers.gradleProperty("skrapeitVersion").getOrElse("2.0.0-SNAPSHOT")
    implementation("it.skrape:skrapeit-playwright:$version")
    implementation("it.skrape:skrapeit-remote:$version")
    implementation(libs.kotlinx.coroutines.core)
}

application {
    mainClass.set("it.skrape.example.playwright.MainKt")
}
