package it.skrape.browser.blood

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.validate
import java.nio.file.Files
import java.nio.file.Path

/**
 * Opt-in Blood Browser preview over a private CDP pipe. Use trusted pages on isolated hosts.
 *
 * Without [executable], the first render or [prepare] installs the pinned Linux ARM64 release.
 * [cacheDirectory] defaults to SKRAPE_BLOOD_CACHE or ~/.cache/skrape.it/blood.
 * [offline] forbids downloads, including on an empty cache. It does not restrict page traffic.
 * A caller-supplied [executable] bypasses installation and digest checks. Verify it before use.
 */
public class BloodBrowserBackend @JvmOverloads constructor(
    private val executable: Path? = null,
    private val cacheDirectory: Path? = null,
    private val offline: Boolean = false,
) : BrowserBackend {
    private val install by lazy {
        BloodInstall(cacheDirectory ?: defaultCache(), offline)
    }

    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities =
        CdpBackend.blood(executable ?: install.target).capabilities(steps)

    /**
     * Resolve the supplied path or install and verify the managed executable without launching it.
     * Installation has a separate five-minute deadline. A missing supplied path is an argument error.
     * Unsupported hosts, corrupt cache entries and unavailable downloads fail with [BrowserFailure].
     */
    public suspend fun prepare(): Path {
        executable?.let { supplied ->
            require(Files.isRegularFile(supplied) && Files.isExecutable(supplied)) {
                "Expected a runnable Blood Browser executable at $supplied"
            }
            return supplied
        }
        requireBloodPlatform()
        return install.prepare()
    }

    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        capabilities(input.steps).validate(input)
        if (executable != null) return CdpBackend.blood(prepare()).render(input)
        requireBloodPlatform()
        return install.withExecutable { verified -> CdpBackend.blood(verified).render(input) }
    }
}

private fun defaultCache(): Path = System.getenv("SKRAPE_BLOOD_CACHE")?.takeIf(String::isNotBlank)?.let(Path::of)
    ?: Path.of(System.getProperty("user.home"), ".cache", "skrape.it", "blood")

internal fun requireBloodPlatform(
    os: String = System.getProperty("os.name"),
    arch: String = System.getProperty("os.arch"),
) {
    if (!os.equals("Linux", ignoreCase = true) || arch.lowercase() !in setOf("arm64", "aarch64")) {
        throw BrowserFailure("Managed Blood Browser requires Linux ARM64, found $os/$arch. Supply an executable.")
    }
}
