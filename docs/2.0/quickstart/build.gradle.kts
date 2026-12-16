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
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    val version = providers.gradleProperty("skrapeitVersion").getOrElse("2.0.0-rc.2")
    implementation("it.skrape:skrapeit:$version")
}

application {
    mainClass.set("MainKt")
}
