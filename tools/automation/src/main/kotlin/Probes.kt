import java.io.File

internal fun probeDirectory(target: String) = File("cli/build/probes", target)

// Build separately, never in the release tree. No switch, alternate hash or
// environment hook in the shipped CLI can select a test worker.
fun main() {
    checkMac()
    runTool("./gradlew", "-p", "cli", "-PcliRelease=0.1.0", "--max-workers=3",
        ":app:linkReleaseExecutableMacosArm64", ":app:linkReleaseExecutableLinuxX64")
    val compiler = File(File(APP, "konan.txt").readText().trim(), "bin/konanc")
    for (target in cliTargets) {
        val dir = probeDirectory(target)
        File(APP, "bin/$target/releaseExecutable/skrape.kexe").copyExecutable(dir.resolve("previous"))
        val platform = if (target == "macosArm64") "macos_arm64" else "linux_x64"
        temporary("worker") { work ->
            val output = work.resolve("broken.kexe")
            runTool(compiler.path, "cli/dom/MalformedWorker.kt", "-target", platform, "-o", output.path)
            imageHeader(File("cli/build/dom/malformed/$target"), output.readBytes(), embedded = true)
        }
    }
    linkCli("malformed", "-PcliDom=malformed")
    for (target in cliTargets) {
        File("cli/build/linked/$target/skrape-malformed.kexe").copyExecutable(probeDirectory(target).resolve("malformed"))
    }
}
