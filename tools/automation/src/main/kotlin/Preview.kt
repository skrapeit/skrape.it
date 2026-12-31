import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

private const val UBUNTU = "ubuntu:24.04@sha256:2cdbdced2e493da98397988c0b9d4da21e8d4e4294a9bda51ee17d2df95e246a"

private fun compareDownloads(original: File, downloaded: File) {
    val names = requireNotNull(original.list()).toSet()
    require(names.size == 4 && names == downloaded.list()?.toSet())
    for (name in names) {
        require(Files.mismatch(original.resolve(name).toPath(), downloaded.resolve(name).toPath()) == -1L) {
            "Changed download $name"
        }
    }
}

private fun smokeTest(cli: CliPackage, directory: File) {
    directory.copyFrom(File("cli/release/check-package.sh"), File("cli/smoke/offline.sb"))
    when (cli.target) {
        "macosArm64" -> {
            checkMac()
            runTool("codesign", "--verify", "--strict", "skrape", directory = directory)
            val binary = directory.resolve("skrape").canonicalPath
            val isolation = arrayOf("/usr/bin/sandbox-exec", "-D", "BINARY=$binary", "-D", "METER=$binary",
                "-D", "RUNS=${directory.canonicalPath}/empty", "-f", "offline.sb")
            val probe = ProcessBuilder("bash", "check-package.sh", "wrong-version", *isolation)
                .directory(directory).redirectErrorStream(true).start()
            val message = probe.inputStream.bufferedReader().use { it.readText() }
            check(probe.waitFor() != 0 && "Unexpected CLI version" in message.lines()) { "Invalid version probe failed" }
            runTool("bash", "check-package.sh", cli.version, *isolation, directory = directory)
        }
        "linuxX64" -> {
            require(System.getProperty("os.name") == "Linux" && System.getProperty("os.arch") == "amd64")
            directory.resolve("empty").mkdir()
            Files.setPosixFilePermissions(directory.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
            runTool("docker", "run", "--rm", "--network=none", "--read-only",
                "--tmpfs", "/candidate/empty:rw,noexec,nosuid,nodev,size=2m,mode=1777",
                "--cap-drop=ALL", "--user=65534:65534", "--security-opt=no-new-privileges",
                "-v", "${directory.canonicalPath}:/candidate:ro", "-w", "/candidate",
                UBUNTU, "bash", "check-package.sh", cli.version)
        }
        else -> error("Unsupported qualification host")
    }
}

fun main(args: Array<String>) = temporary("preview") { temp ->
    val cli = CliPackage(env("TARGET"), env("TAG"), execute("git", "rev-parse", "HEAD"), combined = false)
    val assets = File(env("RUNNER_TEMP"), "package")
    val output = temp.resolve("verified")
    if (args.contentEquals(arrayOf("verify"))) {
        val download = File(env("RUNNER_TEMP"), "download")
        compareDownloads(assets, download)
        cli.assemble(download, output)
    } else {
        require(args.isEmpty())
        cli.assemble(assets)
        RehearsalKey().sign(assets.resolve("${cli.base}.json").readBytes())
        cli.assemble(assets, output)
    }
    smokeTest(cli, output)
}
