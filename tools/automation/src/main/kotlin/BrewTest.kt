import java.io.File
import java.nio.file.Files

private const val FORMULA = "skrape-it/tap/skrape"

// The only permitted Homebrew prefix is a disposable checkout under the build
// directory. Never unlink a machine's existing installation or touch its taps.
private class TestTap(val work: File) {
    private val prefix = File("cli/build/brew-test").canonicalFile
    private val brew = prefix.resolve("bin/brew")
    private val tap = prefix.resolve("Library/Taps/skrape-it/homebrew-tap")
    private val formula = tap.resolve("Formula/skrape.rb")
    val binary = prefix.resolve("bin/skrape")

    init {
        require(prefix.parentFile == File("cli/build").absoluteFile && brew.canExecute())
        require(!prefix.resolve("Cellar").exists() && !tap.exists() && !binary.exists())
        require(execute(brew.path, "--prefix") == prefix.path)
        require(execute(brew.path, "--cellar") == prefix.resolve("Cellar").path)
        check(formula.parentFile.mkdirs())
        runTool("git", "init", "--quiet", tap.path)
    }

    fun install(recipe: String, action: String, expected: String): File {
        formula.writeText(recipe)
        runTool(brew.path, action, FORMULA, directory = work)
        check(binary.canExecute() && binary.readBytes().digest() == expected)
        return binary
    }

    fun remove() {
        // An upgrade can leave the old keg in place. Only this test owns both kegs.
        runTool(brew.path, "uninstall", "--force", FORMULA, directory = work)
        check(!Files.exists(binary.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
    }

    fun exerciseDom() {
        val fixtures = prefix.resolve("opt/skrape/libexec")
        val response = execute(binary.path, "extract", fixtures.resolve("shop-b.html").path,
            "--engine", "dom", "--recipe", fixtures.resolve("shop-b-recipe.json").path,
            "--plan", fixtures.resolve("shop-b.json").path, "--param", "region=DE", directory = work)
        val row = json.readTree(response).at("/results/0/rows/0")
        check(row["sku"].asText() == "BLACK-256-X1" && row["cents"].asInt() == 48900)
    }
}

fun main() {
    val cli = hostCli()
    val release = File(env("CLI_DISTRIBUTION")).canonicalFile
    val sums = distributionChecksums(release)
    require(sums.toByteArray().digest() == env("CLI_DISTRIBUTION_DIGEST") && release.resolve("SHA256SUMS").readText() == sums)
    val root = File(env("CLI_ASSETS"))
    require(downloadDigest(root, cli.tag) == env("CLI_PAYLOAD_DIGEST"))
    val (manifest, _) = validatedPackage(root, cli)
    val current = release.resolve("skrape.rb").readText()
        .replace("$DOWNLOADS/${cli.tag}", release.toURI().toASCIIString().removeSuffix("/"))
    val previous = File(env("CLI_PROBES"), "previous").readBytes()
    temporary("brew") { temp ->
        val work = temp.canonicalFile
        val tap = TestTap(work)
        val old = BrewPackage("0.1.0", "0".repeat(40))
        val fixture = old.bottle(cli.target, work, mapOf("skrape" to previous))
        val recipe = old.formula(work.toURI().toASCIIString().removeSuffix("/"), mapOf(cli.target to fixture))
        val install = Install(work)
        install.lifecycle(manifest, previous = {
            if (tap.binary.exists()) tap.remove()
            tap.install(recipe, "install", previous.digest())
        }, candidate = {
            tap.install(current, "upgrade", manifest["executableSha256"].asText())
        })
        tap.exerciseDom()
        tap.remove()
        check(listOf("before", "after").all { work.resolve("user data/$it/manifest.json").isFile })
        summary("Homebrew ${cli.target} · installed 0.1.0, upgraded to ${cli.version}, rolled back, upgraded again and removed. Verified executable hashes, saved runs and DOM.")
    }
}
