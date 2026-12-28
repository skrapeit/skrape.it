pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

// This project is copied outside the checkout. Never use a composite or a remote skrape{it} fallback.
rootProject.name = "online"
dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri(providers.gradleProperty("skrapeitRepository").get()) } }
            filter { includeGroup("it.skrape") }
        }
        mavenCentral()
    }
}
