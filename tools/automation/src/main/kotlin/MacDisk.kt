import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

private const val MAC = "macosArm64"

internal fun reviewedSource(approved: String, current: String, dirty: Boolean) {
    require(approved.matches(Regex("[a-f0-9]{40}")) && approved == current && !dirty) {
        "Expected the approved commit in a clean checkout"
    }
}

internal fun reviewedCheckout(): String {
    val source = env("CLI_APPROVED_SHA")
    reviewedSource(source, execute("git", "rev-parse", "HEAD"), execute("git", "status", "--porcelain").isNotEmpty())
    return source
}

private fun signedMac(cli: CliPackage, signer: DeveloperId, work: File) {
    images(signer)
    linkCli("embedded-public", "-PcliDom=embedded", "-PcliHttp=public", "-PcliRelease=${cli.version}")
    val program = File("cli/build/linked/$MAC/skrape-embedded-public.kexe")
    signer.sign(program)
    // The embedded worker is opaque to Apple's scan of the host. Include both
    // executables for notarization, but ship only the embedded one.
    val submission = work.resolve("submission").apply { mkdir() }
    program.copyExecutable(submission.resolve("skrape"))
    File("cli/build/dom/payload/$MAC/skrape-worker").copyExecutable(submission.resolve("skrape-worker"))
    val archive = work.resolve("submission.zip")
    runTool("ditto", "-c", "-k", submission.path, archive.path)
    signer.notarize(archive)
}

private fun disk(payload: File, file: File, signer: DeveloperId?) {
    runTool("hdiutil", "create", "-format", "UDZO", "-fs", "HFS+", "-volname", "skrape",
        "-srcfolder", payload.path, file.path)
    if (signer != null) {
        signer.signDisk(file)
        signer.notarize(file)
        runTool("xcrun", "stapler", "staple", file.path)
        runTool("xcrun", "stapler", "validate", file.path)
        runTool("codesign", "--verify", "--strict", file.path)
        runTool("spctl", "--assess", "--type", "open", "--context", "context:primary-signature", file.path)
    }
}

// At staging time the signed disk is the independent reference for every macOS archive member.
// Walk the mount without following links and never use an archive member as a filesystem path.
internal fun verifyDiskPayload(mount: File, archive: File) {
    val root = mount.toPath()
    val files = mutableMapOf<String, ByteArray>()
    var remaining = 64L * 1024 * 1024
    Files.walk(root).use { paths ->
        for (path in paths) {
            if (Files.isDirectory(path, NOFOLLOW_LINKS)) continue
            require(Files.isRegularFile(path, NOFOLLOW_LINKS) && files.size < 512)
            val size = Files.size(path)
            require(size in 0..remaining)
            remaining -= size
            files[root.relativize(path).toFile().invariantSeparatorsPath] = Files.readAllBytes(path)
        }
    }
    verifyTarContents(archive, files)
}

internal fun readDisk(file: File, work: File, archive: File) {
    runTool("hdiutil", "verify", file.path)
    val mount = work.resolve("volume").apply { mkdir() }
    runTool("hdiutil", "attach", "-readonly", "-nobrowse", "-mountpoint", mount.path, file.path)
    try {
        verifyDiskPayload(mount, archive)
        check(mount.resolve("skrape").canExecute())
        mount.resolve("skrape").copyExecutable(work.resolve("copied tool"))
    } finally {
        runTool("hdiutil", "detach", mount.path)
    }
}

fun main(args: Array<String>) {
    checkMac()
    val signing = args.contentEquals(arrayOf("sign"))
    require(signing || args.isEmpty())
    val signer = if (signing) DeveloperId(env("APPLE_TEAM_ID")) else null
    val cli = if (signer == null) {
        CliPackage(MAC, "cli-v0.2.0-dev", "local", true)
    } else {
        CliPackage(MAC, "cli-v0.2.0", reviewedCheckout(), true)
    }
    val out = File("cli/build/disks/${cli.tag}").absoluteFile
    require(!out.exists()) { "Use a fresh output directory for ${cli.tag}" }
    out.parentFile.mkdirs()
    temporary("cli disk ") { work ->
        val assets = work.resolve("assets")
        val payload = work.resolve("payload")
        if (signer != null) signedMac(cli, signer, work)
        cli.assemble(assets)
        cli.assemble(assets, payload)
        checkMacArchive(cli, assets, work.resolve("package tests"))
        val manifest = json.readTree(assets.resolve("${cli.base}.json"))
        val image = assets.resolve("${cli.base}.dmg")
        disk(payload, image, signer)
        readDisk(image, work, assets.resolve("${cli.base}.tar.gz"))
        val copied = work.resolve("copied tool")
        qualifyInstall(copied, manifest, probeDirectory(MAC), online = signing)
        if (signing) runTool("python3", "-B", "cli/dom/qualify.py", copied.path, "--cycles", "1000")
        assets.resolve("${image.name}.sha256").writeText("${image.readBytes().digest()}  ${image.name}\n")
        Files.move(assets.toPath(), out.toPath(), ATOMIC_MOVE)
        summary("Verified ${if (signing) "notarized" else "development-only"} disk image in $out")
    }
}
