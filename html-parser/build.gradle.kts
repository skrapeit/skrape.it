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

val parserTests = tasks.named<Test>("jvmTest") {
    // The pinned corpus uses Node and has its own working directory and timeout.
    useJUnitPlatform { excludeTags("parser-conformance") }
}

tasks.register<JavaExec>("benchmarkPositions") {
    group = "verification"
    description = "Measure positional selectors on already parsed lists."
    dependsOn("jvmTestClasses")
    classpath = parserTests.get().classpath
    javaLauncher.set(parserTests.flatMap { it.javaLauncher })
    mainClass.set("it.skrape.selects.PositionBenchmarkKt")
}

tasks.register<Test>("parserConformance") {
    group = "verification"
    description = "Compare HTML tokens, trees and diagnostics with the pinned html5lib and WPT fixtures."
    dependsOn("jvmTestClasses")
    classpath = parserTests.get().classpath
    javaLauncher.set(parserTests.flatMap { it.javaLauncher })
    testClassesDirs = parserTests.get().testClassesDirs
    useJUnitPlatform { includeTags("parser-conformance") }
    val fixtures = rootProject.file("tools/parser-conformance")
    workingDir(fixtures)
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    timeout.set(Duration.ofMinutes(3))
}
