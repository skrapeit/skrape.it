import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform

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
