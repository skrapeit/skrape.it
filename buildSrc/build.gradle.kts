plugins {
    `kotlin-dsl`
}

repositories {
    mavenCentral()
    gradlePluginPortal()
    google()
}

dependencies {
    implementation(libs.kotlin.gradle.plugin)
    // AGP 9.5.3 still requests Bouncy Castle 1.80.2 (GHSA-cggx-vw4r-j93f).
    implementation(platform(libs.bouncycastle.bom))
    implementation("com.android.tools.build:gradle:${libs.versions.agp.get()}")
    implementation("com.vanniktech:gradle-maven-publish-plugin:${libs.versions.mavenPublishPlugin.get()}")
    implementation("dev.detekt:detekt-gradle-plugin:${libs.versions.detekt.get()}")
    implementation("org.jetbrains.dokka:dokka-gradle-plugin:${libs.versions.dokka.get()}")
    implementation("com.adarshr:gradle-test-logger-plugin:${libs.versions.testLogger.get()}")
    implementation("io.github.ben-manes:gradle-versions-plugin:${libs.versions.versionsPlugin.get()}")
    implementation("se.ascp.gradle:gradle-versions-filter:${libs.versions.versionsFilterPlugin.get()}") {
        // The filter requests a dynamic range under the old group. Use the pinned plugin above.
        exclude(group = "com.github.ben-manes", module = "gradle-versions-plugin")
    }
    implementation("nl.littlerobots.vcu:plugin:${libs.versions.versionCatalogUpdate.get()}")
}

kotlin {
    jvmToolchain(25)
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}
