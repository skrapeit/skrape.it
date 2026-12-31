import java.io.File

private val modules = listOf("fetcher:base", "browser", "browser:dom")

private fun verifyAbi(module: String) {
    val project = File(module.replace(':', '/'))
    val dump = "${project.name}.klib.api"
    val expected = project.resolve("api/$dump").readText() +
        if (module == "browser:dom") File("tools/verification/dom-desktop.klib.api").readText() else ""
    val actual = project.resolve("build/kotlin/abi/$dump").readText().split('\n').toMutableList()
    actual[1] = actual[1].replace(", linuxArm64, linuxX64, macosArm64", "")
    if (actual[2] == "// Alias: linux => [linuxArm64, linuxX64]") actual.removeAt(2)
    check(actual.joinToString("\n") == expected) { "Unexpected ABI changes in $project/build/kotlin/abi/$dump" }
}

private fun stage() {
    runTool("./gradlew", "-p", "browser/dom/worker", "bundleWorkers")
    val tasks = buildList {
        add("publishToMavenLocal")
        add(":fetcher:async:internalDumpKotlinAbi")
        for (set in listOf("Desktop", "MacosArm64", "Linux")) add(":fetcher:async:detekt${set}MainSourceSet")
        for (module in modules) {
            add(":$module:macosArm64Test")
            add(":$module:internalDumpKotlinAbi")
            add(":$module:linkDebugTestLinuxX64")
            add(":$module:linkDebugTestLinuxArm64")
        }
        add(":browser:dom:detektDesktopMainSourceSet")
    }
    runTool("./gradlew", "-PnativeContracts=true", "-PmavenCentralPublishing=false", "-PVERSION_NAME=$STAGED",
        "-Dmaven.repo.local=$repository", *tasks.toTypedArray())
    (modules + "fetcher:async").forEach(::verifyAbi)
    runTool("./gradlew", ":verification:verifyNativeContracts")
}

private fun collectLinuxTests() {
    for (target in targets.filter { it.startsWith("linux") }) {
        val dir = testDir(target)
        consumer.resolve("http/build/bin/$target/debugExecutable/http.kexe").copyExecutable(dir.resolve("http"))
        dir.copyFrom(File(FIXTURE))
        val projects = modules.map { File(it.replace(':', '/')) } + listOf(consumer.resolve("parser"), consumer.resolve("contracts"))
        for (project in projects) {
            project.resolve("build/bin/$target/debugTest/test.kexe").copyExecutable(dir.resolve(project.name))
        }
    }
}

fun main() {
    checkMac()
    stage()
    gradle(consumer, "-PnativeContracts=true", HEAP,
        ":contracts:macosArm64Test", ":contracts:linkDebugTestLinuxX64", ":contracts:linkDebugTestLinuxArm64",
        ":parser:macosArm64Test", ":parser:linkDebugTestLinuxX64", ":parser:linkDebugTestLinuxArm64",
        ":http:installJvm", ":http:linkDebugExecutableMacosArm64", ":http:linkDebugExecutableLinuxX64", ":http:linkDebugExecutableLinuxArm64")
    val mac = "$consumer/http/build/bin/macosArm64/debugExecutable/http.kexe"
    runTool("otool", "-L", mac, "$consumer/parser/build/bin/macosArm64/debugTest/test.kexe")
    runTool("python3", FIXTURE, "java", "-cp", "$consumer/http/build/jvm/*", "it.skrape.consumer.MainKt")
    runTool("python3", FIXTURE, mac)
    repository.resolve("support").copyFrom(
        File("browser/dom/worker/c/lockdown.c"),
        File("browser/dom/src/jvmMain/resources/$RESOURCES/native.sb"),
        File("html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt"),
    )
    collectLinuxTests()
}
