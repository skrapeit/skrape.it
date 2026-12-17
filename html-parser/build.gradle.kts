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
        }
    }
}

detekt {
    baseline.set(file("detekt-baseline.xml"))
}

// The JVM, Android and JS plugins already package common resources with their binaries.
tasks.withType<Zip>().configureEach {
    when {
        name.endsWith("Klib") -> from("src/commonMain/resources") { into("default/resources") }
        this is org.gradle.jvm.tasks.Jar && name !in setOf("jvmJar", "jsJar") ->
            from("src/commonMain/resources") { duplicatesStrategy = DuplicatesStrategy.EXCLUDE }
    }
}
