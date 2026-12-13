pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    url = uri(providers.gradleProperty("skrapeitRepository").getOrElse("../../build/maven-smoke-test"))
                }
            }
            filter { includeGroup("it.skrape") }
        }
        mavenCentral()
        google()
    }
    versionCatalogs {
        create("libs") { from(files("../../gradle/libs.versions.toml")) }
    }
}

rootProject.name = "playwright-jvm"
