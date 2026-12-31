import java.io.File
import java.util.zip.ZipFile

internal const val STAGED = "0.0.0-native-contracts"
internal val repository = File("build/native-contracts").absoluteFile
internal val targets = listOf("macosArm64", "linuxX64", "linuxArm64")
internal val cliTargets = targets.take(2)
internal val consumer = File("examples/published-kmp")
internal const val RESOURCES = "it/skrape/dom"
internal const val FIXTURE = "tools/verification/http-fixture.py"
internal const val HEAP = "-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8"

internal fun runTool(vararg args: String, directory: File = File(".")) {
    val process = ProcessBuilder(*args).directory(directory).inheritIO().start()
    check(process.waitFor() == 0) { "Failed in $directory running ${args.joinToString(" ")}" }
}

internal fun checkMac() {
    check(System.getProperty("os.name").startsWith("Mac") && System.getProperty("os.arch") == "aarch64") {
        "The combined build requires Apple Silicon and Xcode. For Linux see cli/README.md."
    }
}

internal fun gradle(project: File, vararg args: String, repo: File = repository) {
    runTool("./gradlew", "-p", project.path, "-PskrapeitVersion=$STAGED", "-PskrapeitRepository=$repo", *args)
}

internal fun testDir(target: String, kind: String = "") = File("build/tests/$target", kind).apply { mkdirs() }

internal fun File.copyExecutable(destination: File) {
    copyTo(destination, overwrite = true)
    check(destination.setExecutable(true, false)) { "Cannot mark $destination executable" }
}

internal fun File.copyFrom(vararg files: File) {
    for (source in files) {
        val dest = resolve(source.name)
        if (source.isDirectory) source.copyRecursively(dest, overwrite = true)
        else source.copyTo(dest, overwrite = true)
    }
}

internal fun workerJar(repo: File): ZipFile {
    val artifact = "skrapeit-browser-dom-jvm"
    return ZipFile(repo.resolve("it/skrape/$artifact/$STAGED/$artifact-$STAGED.jar"))
}

internal fun ZipFile.resource(path: String): ByteArray {
    val entry = requireNotNull(getEntry("$RESOURCES/$path"))
    require(entry.size in 1..32L * 1024 * 1024)
    return getInputStream(entry).use { it.readBytes() }
}

internal fun ZipFile.hashes() = resource("SHA256SUMS").decodeToString().lines().filter(String::isNotBlank).associate {
    val (digest, name) = it.split(Regex("""\s+"""))
    name to digest
}

internal fun ZipFile.worker(target: String): ByteArray = resource(target).also {
    require(it.digest() == hashes()[target]) { "Unverified worker for $target" }
}
