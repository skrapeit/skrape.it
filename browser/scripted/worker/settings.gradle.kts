pluginManagement {
    repositories { mavenCentral() }
    resolutionStrategy.eachPlugin {
        if (requested.id.id == "org.jetbrains.kotlin.multiplatform") {
            useModule("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
        }
    }
}
rootProject.name = "scripted-worker"
