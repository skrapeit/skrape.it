plugins {
    kotlin("jvm") version "2.5.0"
    application
}

repositories {
    providers.gradleProperty("skrapeitRepository").orNull?.let { staged ->
        exclusiveContent {
            forRepository { maven { url = uri(staged) } }
            filter { includeGroup("it.skrape") }
        }
    }
    mavenCentral()
    maven("https://central.sonatype.com/repository/maven-snapshots/") {
        mavenContent { snapshotsOnly() }
        content { includeGroup("it.skrape") }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    val version = providers.gradleProperty("skrapeitVersion").getOrElse("2.0.0-SNAPSHOT")
    implementation("it.skrape:skrapeit:$version")
}

application {
    mainClass.set("MainKt")
}
