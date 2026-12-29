package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.ProxyCapabilities
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Request
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest

/**
 * Use the bundled, single-document worker on macOS ARM64 or glibc Linux x64/ARM64.
 * A fresh process is used for each document. No browser download or external server is required.
 * Only permit trusted URLs. [allowUrl] is checked on each hop. Grant additional script origins
 * explicitly with [allowExternalResource], which also permits reads of their response bodies.
 */
public fun domBrowser(
    parallelism: Int = 8,
    allowUrl: (String) -> Boolean = { true },
    allowExternalResource: (String) -> Boolean = { false },
    configureNavigation: Request.() -> Unit = {},
): DomBackend = domBrowser(
    DomResourceProfile.STANDARD, parallelism, allowUrl, allowExternalResource, configureNavigation,
)

/**
 * Choose the QuickJS limits for every document rendered by this backend.
 * [profile] leaves the request timeout, network permissions and document quotas unchanged.
 * The renderer never retries a request under a different profile.
 */
public fun domBrowser(
    profile: DomResourceProfile,
    parallelism: Int = 8,
    allowUrl: (String) -> Boolean = { true },
    allowExternalResource: (String) -> Boolean = { false },
    configureNavigation: Request.() -> Unit = {},
): DomBackend = DomBackend(
    renderer = BundledRenderer(profile, parallelism),
    fetch = HttpFetcher::fetch,
    allowUrl = allowUrl,
    allowExternalResource = allowExternalResource,
    proxy = ProxyCapabilities(http = true, authentication = true),
    configureNavigation = configureNavigation,
)

/**
 * Enable browser resource checks with [ResourcePolicy.BROWSER]. The caller must still constrain
 * destinations using [allowUrl] and the network environment. Use [ResourcePolicy.BROWSER_WITH_REQUESTS]
 * only for trusted pages that need to initiate writes or send credentials.
 */
public fun domBrowser(
    resourcePolicy: ResourcePolicy,
    parallelism: Int = 8,
    allowUrl: (String) -> Boolean = { true },
    configureNavigation: Request.() -> Unit = {},
): DomBackend = domBrowser(
    parallelism, allowUrl, configureNavigation = configureNavigation,
).withResourcePolicy(resourcePolicy)

/** Extract once per class loader into a new private directory. No executable cache is shared across runs. */
internal object BundledWorker {
    private const val PREFIX = "/it/skrape/dom/"
    private val target by lazy { platform(System.getProperty("os.name"), System.getProperty("os.arch")) }
    private val binary by lazy { extract(target) }
    private val sandboxProfile by lazy { resource("native.sb").decodeToString() }

    fun platform(os: String, arch: String): String {
        val arm = arch == "aarch64" || arch == "arm64"
        val x64 = arch == "amd64" || arch == "x86_64"
        return when (os) {
            "Linux" if arm -> "linuxArm64"
            "Linux" if x64 -> "linuxX64"
            "Mac OS X" if arm -> "macosArm64"
            else -> throw BrowserFailure("No bundled script renderer for $os ($arch)")
        }
    }

    private fun resource(name: String): ByteArray = javaClass.getResourceAsStream(PREFIX + name)
        ?.use { it.readBytes() } ?: throw BrowserFailure("Missing bundled script renderer resource $name")

    private fun extract(name: String): Path {
        val expected = resource("SHA256SUMS").decodeToString().lineSequence()
            .single { it.endsWith("  $name") }.substringBefore(' ')
        val bytes = resource(name)
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
        requireBrowser(actual == expected, "Script renderer checksum mismatch")
        val ownerOnly = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
        val dir = Files.createTempDirectory("skrape-script-", ownerOnly).toRealPath()
        dir.toFile().deleteOnExit()
        val file = Files.write(dir.resolve(name), bytes)
        file.toFile().deleteOnExit()
        return Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("r-x------"))
    }

    fun start(profile: DomResourceProfile = DomResourceProfile.STANDARD, measure: Boolean = false): Process {
        val mac = target == "macosArm64"
        val args = buildList {
            if (mac) {
                addAll(listOf("/usr/bin/sandbox-exec", "-D", "BINARY=$binary", "-p"))
                add(sandboxProfile)
            }
            add(binary.toString())
            if (profile == DomResourceProfile.EXTENDED) add("--extended")
            if (measure) add("--profile")
        }
        val builder = ProcessBuilder(args).directory(binary.parent.toFile())
        builder.environment().apply {
            clear()
            put("LANG", "C")
            put("TZ", "UTC")
            // glibc thread registration after the process-wide syscall filter would fail.
            if (!mac) put("GLIBC_TUNABLES", "glibc.pthread.rseq=0")
        }
        return builder.redirectError(ProcessBuilder.Redirect.DISCARD).start()
    }
}
