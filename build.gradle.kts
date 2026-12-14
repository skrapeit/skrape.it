import dev.detekt.gradle.Detekt

plugins {
    id("version-management-convention")
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.assertions)
            api(projects.fetcher.asyncFetcher)
            api(projects.fetcher.baseFetcher)
            api(projects.dsl)
            api(projects.htmlParser)
        }
    }
}

dependencies {
    dokka(projects.assertions)
    dokka(projects.kotlinxHtml)
    dokka(projects.dsl)
    dokka(projects.fetcher.asyncFetcher)
    dokka(projects.fetcher.baseFetcher)
    dokka(projects.browser)
    dokka(projects.browser.htmlunit)
    dokka(projects.browser.playwright)
    dokka(projects.browser.cdp)
    dokka(projects.browser.lightpanda)
    dokka(projects.browser.moli)
    dokka(projects.browser.remote)
    dokka(projects.browser.webview)
    dokka(projects.htmlParser)
    dokka(projects.ktorExtension)
    dokka(projects.mockMvcExtension)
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
