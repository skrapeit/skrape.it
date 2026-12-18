import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.net.URI

plugins {
    alias(libs.plugins.kotlinJvm)
    application
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    val version = providers.gradleProperty("skrapeitVersion").getOrElse("2.0.0-SNAPSHOT")
    implementation("it.skrape:skrapeit-browser-playwright:$version")
    implementation("it.skrape:skrapeit-browser-remote:$version")
    implementation(libs.kotlinx.coroutines.core)
}

application {
    mainClass.set("it.skrape.example.playwright.MainKt")
}

tasks.register("prepareSeccomp") {
    description = "Allow Chromium user namespaces in the pinned Docker seccomp profile."
    val revision = "9ee3204f0d0cfa19ca2c6a7b0fcf5a2b353954ae"
    val url = "https://raw.githubusercontent.com/moby/profiles/$revision/seccomp/default.json"
    val output = layout.buildDirectory.file("playwright-seccomp.json")
    inputs.property("profileUrl", url)
    outputs.file(output)
    doLast {
        val connection = URI(url).toURL().openConnection().apply {
            connectTimeout = 30_000
            readTimeout = 30_000
        }
        val profile = connection.getInputStream().use { JsonSlurper().parse(it) as Map<*, *> }
        val allowance = mapOf("names" to listOf("clone", "setns", "unshare"), "action" to "SCMP_ACT_ALLOW")
        val calls = (profile["syscalls"] as List<*>) + allowance
        val updated = profile.entries.associate { (key, value) -> key.toString() to value } + ("syscalls" to calls)
        output.get().asFile.writeText(JsonOutput.toJson(updated) + "\n")
    }
}
