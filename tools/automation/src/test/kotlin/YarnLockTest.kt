import java.io.File
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.*

class YarnLockTest {
    private val library = File("kotlin-js-store/yarn.lock")
    private val portable = File("browser/dom/portable/kotlin-js-store/yarn.lock")

    // Yarn groups requested ranges in the heading, including the older version requested by Ktor.
    private fun File.resolvedVersions(pkg: String, requested: String = ""): Set<String> =
        Regex("^\"?$pkg@.*:\\s+version \"([^\"]+)\"", RegexOption.MULTILINE)
            .findAll(readText())
            .filter { "$pkg@$requested" in it.value }
            .map { it.groupValues[1] }
            .toSet()

    @Test
    fun allWebSocketConsumersResolveThePatchedVersion() {
        expectThat(library.resolvedVersions("ws")).isEqualTo(setOf("8.23.4"))
    }

    @Test
    fun `Mocha gets patched glob while Karma keeps the callback API`() {
        expectThat(library.resolvedVersions("glob")).isEqualTo(setOf("7.2.3", "15.0.14"))
        expectThat(library.resolvedVersions("glob", "^7.")).isEqualTo(setOf("7.2.3"))
        expectThat(library.resolvedVersions("glob", "^10.")).isEqualTo(setOf("15.0.14"))
        expectThat(portable.resolvedVersions("glob")).isEqualTo(setOf("15.0.14"))
    }

    @Test
    fun portableYarnLockKeepsPatchedMinimatch() {
        val versions = portable.resolvedVersions("minimatch")
        expectThat(versions).isNotEmpty()
        for (version in versions) {
            val (major, minor, patch) = version.split('.').map(String::toInt)
            expectThat(major > 11 || major == 11 && (minor > 0 || patch >= 26)).isTrue()
        }
    }
}
