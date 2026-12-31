import java.io.File

// Build against a copy of the Maven repository, outside the source checkout.
fun main() = temporary("skrape-online") { scratch ->
    val repo = scratch.resolve("maven")
    repository.copyRecursively(repo)
    val app = scratch.resolve("app")
    val source = consumer.resolve("online")
    for (name in listOf("src", "build.gradle.kts", "settings.gradle.kts", "fixture.py", "quote.html")) app.copyFrom(source.resolve(name))
    app.resolve("gradle").copyFrom(File("gradle/libs.versions.toml"))
    File("cli/engine/src/commonMain").copyRecursively(app.resolve("engine"))
    gradle(app, HEAP, "installJvm", "linkDebugExecutableMacosArm64", "linkDebugExecutableLinuxX64",
        "linkDebugExecutableLinuxArm64", repo = repo)
    workerJar(repo).use { jar ->
        for (target in targets) {
            val dir = app.resolve(target).apply { mkdirs() }
            app.resolve("build/bin/$target/debugExecutable/online.kexe").copyExecutable(dir.resolve("online"))
            dir.copyFrom(app.resolve("fixture.py"), app.resolve("quote.html"))
            dir.resolve(target).writeBytes(jar.worker(target))
            for (name in notices + "SHA256SUMS") dir.resolve(name).writeBytes(jar.resource(name))
            if (target != "macosArm64") dir.copyRecursively(testDir(target, "online"), overwrite = true)
        }
        runTool("python3", "fixture.py", "java", "-cp", "build/jvm/*", "it.skrape.consumer.MainKt", directory = app)
        runTool("python3", "fixture.py", "./online", "macosArm64", jar.hashes().getValue("macosArm64"),
            directory = app.resolve("macosArm64"))
    }
}
