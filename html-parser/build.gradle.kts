import java.time.Duration

plugins {
    id("kotlin-multiplatform-library-convention")
    id("standalone-parser-targets")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.dsl)
        }
        jvmTest.dependencies {
            implementation(projects.testUtils)
            implementation(libs.kotlinx.serialization.json)
        }
    }
}

// The JVM, Android and JS plugins already package common resources with their binaries.
tasks.withType<Zip>().configureEach {
    when {
        name.endsWith("Klib") -> from("src/commonMain/resources") { into("default/resources") }
        this is org.gradle.jvm.tasks.Jar && name !in setOf("jvmJar", "jsJar") ->
            from("src/commonMain/resources") { duplicatesStrategy = DuplicatesStrategy.EXCLUDE }
    }
}

val parserTests = tasks.named<Test>("jvmTest")

tasks.register<JavaExec>("parserConformance") {
    group = "verification"
    description = "Compare HTML tokens, trees and diagnostics with the pinned html5lib and WPT fixtures."
    dependsOn("jvmTestClasses")
    classpath = parserTests.get().classpath
    javaLauncher.set(parserTests.flatMap { it.javaLauncher })
    mainClass.set("it.skrape.conformance.ConformanceKt")
    workingDir(rootProject.file("tools/parser-conformance"))
    timeout.set(Duration.ofMinutes(3))
}
