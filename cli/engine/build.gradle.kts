import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { alias(libs.plugins.kotlinMultiplatform) }

// Native tests have no classpath. Embed the very same v1 fixtures on all three targets.
val embedExamples = tasks.register("embedExamples") {
    val examples = layout.projectDirectory.dir("../contracts/v1/examples")
    val names = listOf("job.json", "offer.json", "integer-count.json", "a.html", "d.html", "missing.html", "results.jsonl")
    inputs.files(names.map { examples.file(it) }).withPathSensitivity(PathSensitivity.NAME_ONLY)
    val generated = layout.buildDirectory.dir("generated/contractExamples")
    outputs.dir(generated)
    doLast {
        val source = generated.get().file("Examples.kt").asFile
        source.parentFile.mkdirs()
        source.writeText(buildString {
            appendLine("package it.skrape.cli")
            appendLine("internal val examples = mapOf(")
            for (name in names) {
                val bytes = examples.file(name).asFile.readBytes().joinToString()
                appendLine("    \"$name\" to byteArrayOf($bytes).decodeToString(),")
            }
            appendLine(")")
        })
    }
}

kotlin {
    jvmToolchain(25)
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }
    macosArm64()
    linuxX64()

    sourceSets {
        commonMain.dependencies {
            val parserVersion = providers.gradleProperty("skrapeitVersion").getOrElse("checkout")
            implementation("it.skrape:skrapeit-html-parser:$parserVersion")
            api(libs.kotlinx.serialization.json)
        }
        commonTest {
            kotlin.srcDir(embedExamples)
            dependencies { implementation(kotlin("test")) }
        }
    }
}
