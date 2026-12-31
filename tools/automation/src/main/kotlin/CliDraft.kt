import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

private const val TAG = "cli-v0.2.0"
private const val REPO = "skrapeit/skrape.it"

private fun verifyRelease(root: File, source: String, team: DeveloperId, expected: String? = null): String {
    val digest = downloadDigest(root, TAG, withDisk = true)
    require(expected == null || digest == expected) { "Draft differs from the approved release" }
    val files = root.resolve(TAG)
    val linux = CliPackage("linuxX64", TAG, source, true)
    val mac = CliPackage("macosArm64", TAG, source, true)
    for (asset in files.listFiles()!!.filter { it.name.startsWith(linux.base) }) {
        runTool("gh", "attestation", "verify", asset.path, "--repo", REPO, "--source-digest", source,
            "--source-ref", "refs/heads/master", "--signer-workflow", "$REPO/.github/workflows/native-contracts.yml")
    }
    temporary("cli verify ") { work ->
        val linuxInfo = checkDownload(root, linux, work.resolve("linux"))
        val executable = work.resolve("skrape")
        val macInfo = checkDownload(root, mac, executable)
        check(macInfo["parserSha256"] == linuxInfo["parserSha256"])
        val image = files.resolve("${mac.base}.dmg")
        val checksum = files.resolve("${image.name}.sha256")
        require(checksum.readText() == "${image.readBytes().digest()}  ${image.name}\n")
        team.verify(executable)
        team.verify(image)
        runTool("xcrun", "stapler", "validate", image.path)
        runTool("spctl", "--assess", "--type", "open", "--context", "context:primary-signature", image.path)
        readDisk(image, work)
        check(Files.mismatch(executable.toPath(), work.resolve("copied tool").toPath()) == -1L)
    }
    return digest
}

// Local staging and remote draft verification deliberately have no tag, release
// creation or publish calls. A rehearsal output is never a release input on macOS.
fun main(args: Array<String>) {
    checkMac()
    val source = env("CLI_APPROVED_SHA")
    val team = DeveloperId(env("APPLE_TEAM_ID"))
    reviewedSource(source, execute("git", "rev-parse", "HEAD"), execute("git", "status", "--porcelain").isNotEmpty())
    if (args.contentEquals(arrayOf("verify"))) {
        val root = File(env("CLI_ASSETS"))
        val digest = verifyRelease(root, source, team, env("CLI_PAYLOAD_DIGEST"))
        for (asset in root.resolve(TAG).listFiles()!!) {
            runTool("gh", "attestation", "verify", asset.path, "--repo", REPO, "--source-digest", source,
                "--source-ref", "refs/heads/master", "--predicate-type", "https://skrape.it/attestations/cli-draft/v1",
                "--signer-workflow", "$REPO/.github/workflows/cli-draft.yml")
        }
        summary("Verified draft $TAG at $source · $digest")
        return
    }
    require(args.isEmpty())
    val destination = File("cli/build/draft")
    require(!destination.exists()) { "Use a fresh draft directory" }
    val run = env("CLI_RUN_ID")
    require(run.matches(Regex("[1-9][0-9]{0,18}")))
    val metadata = json.readTree(execute("gh", "api", "repos/$REPO/actions/runs/$run"))
    check(metadata.path("head_sha").asText() == source && metadata.path("head_branch").asText() == "master" &&
        metadata.path("event").asText() == "workflow_dispatch" && metadata.path("conclusion").asText() == "success" &&
        metadata.path("path").asText() == ".github/workflows/native-contracts.yml")
    temporary("cli draft ") { work ->
        val downloaded = work.resolve("ci")
        runTool("gh", "run", "download", run, "--repo", REPO, "--name", "combined-cli", "--dir", downloaded.path)
        val root = work.resolve("draft")
        val files = root.resolve(TAG).apply { mkdirs() }
        val mac = File("cli/build/disks/$TAG")
        for (file in mac.listFiles()!!.filter { it.name.startsWith("skrape-$TAG-macos-arm64.") }) {
            file.copyTo(files.resolve(file.name))
        }
        for (file in downloaded.resolve(TAG).listFiles()!!.filter { it.name.startsWith("skrape-$TAG-linux-x64.") }) {
            file.copyTo(files.resolve(file.name))
        }
        val digest = verifyRelease(root, source, team)
        Files.move(root.toPath(), destination.toPath(), ATOMIC_MOVE)
        summary("Staged $TAG for manual review at $source · CLI_PAYLOAD_DIGEST=$digest")
    }
}
