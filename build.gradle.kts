import dev.detekt.gradle.Detekt
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension

plugins {
    id("version-management-convention")
    id("skrapeit.kotlin-multiplatform")
}

plugins.withType<YarnPlugin> {
    extensions.configure<YarnRootExtension> {
        // Karma and rimraf still use the callback API from glob 7.
        resolution("**/mocha/glob", libs.versions.npmGlob.get())
        resolution("ws", libs.versions.npmWs.get())
    }
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.assertions)
            api(projects.fetcher.async)
            api(projects.fetcher.base)
            api(projects.dsl)
            api(projects.htmlParser)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

dependencies {
    dokka(projects.assertions)
    dokka(projects.assertions.kotlinxHtml)
    dokka(projects.dsl)
    dokka(projects.fetcher.async)
    dokka(projects.fetcher.base)
    dokka(projects.browser)
    dokka(projects.browser.htmlunit)
    dokka(projects.browser.dom)
    dokka(projects.browser.playwright)
    dokka(projects.browser.cdp)
    if (findProject(":browser:blood") != null) dokka(project(":browser:blood"))
    dokka(projects.browser.lightpanda)
    dokka(projects.browser.moli)
    dokka(projects.browser.remote)
    dokka(projects.browser.webview)
    dokka(projects.htmlParser)
    if (findProject(":markdown") != null) dokka(project(":markdown"))
    dokka(projects.extension.ktor)
    dokka(projects.extension.mockMvc)
}

val detektAll: TaskProvider<Task> = tasks.register("detektAll") {
    allprojects {
        dependsOn(tasks.withType<Detekt>())
    }
}

tasks {
    build {
        dependsOn(detektAll)
        finalizedBy(koverXmlReport, koverHtmlReport)
    }
}
