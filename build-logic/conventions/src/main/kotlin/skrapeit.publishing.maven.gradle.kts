import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

plugins {
    id("com.vanniktech.maven.publish")
    id("org.jetbrains.dokka")
}

val module = if (project == rootProject) name else rootProject.name + path.replace(':', '-')
val sourceRevision = providers.environmentVariable("GITHUB_SHA").orElse("master")

mavenPublishing {
    coordinates(artifactId = module)
    pom {
        name.set("skrape{it} ${project.name}")
    }
}

// Dokka already includes every platform in the module's documentation.
plugins.withId("org.jetbrains.kotlin.multiplatform") {
    mavenPublishing.configure(KotlinMultiplatform(javadocJar = JavadocJar.None()))
    // The aggregate already publishes the same tooling JSON for the five standard targets.
    // Keep individual metadata for standalone libraries and any other target set.
    val kotlin = extensions.getByType<KotlinMultiplatformExtension>()
    gradle.projectsEvaluated {
        val standard = setOf("metadata", "jvm", "android", "iosArm64", "iosSimulatorArm64", "js")
        if (project != rootProject && kotlin.targets.names == standard) {
            publishing.publications.named<MavenPublication>("kotlinMultiplatform") {
                artifacts.removeIf { it.classifier == "kotlin-tooling-metadata" && it.extension == "json" }
            }
        }
    }

    val templates = rootProject.layout.projectDirectory.dir("gradle/target-docs")
    val versionName = providers.gradleProperty("VERSION_NAME").get()
    val documentation = if (versionName.endsWith("-SNAPSHOT")) {
        "https://github.com/skrapeit/skrape.it/blob/${sourceRevision.get()}/docs/releases/snapshot.md"
    } else {
        "https://repo.maven.apache.org/maven2/it/skrape/$module/$versionName/$module-$versionName-javadoc.jar"
    }
    val links = mapOf(
        "module" to module,
        "version" to versionName,
        "revision" to sourceRevision.get(),
        "documentation" to documentation,
    )
    publishing.publications.withType<MavenPublication>().all {
        val target = name
        artifact(tasks.register<Jar>("${target}ApiDocsJar") {
            archiveBaseName.set("$module-$target")
            archiveClassifier.set("javadoc")
            if (target == "kotlinMultiplatform") {
                from(tasks.named("dokkaGeneratePublicationHtml"))
            } else {
                inputs.properties(links)
                from(templates) { expand(links) }
            }
        })
    }
}

dokka {
    dokkaSourceSets.configureEach {
        sourceLink {
            localDirectory.set(rootProject.layout.projectDirectory)
            remoteUrl(sourceRevision.map { "https://github.com/skrapeit/skrape.it/blob/$it" })
            remoteLineSuffix.set("#L")
        }
    }
}
