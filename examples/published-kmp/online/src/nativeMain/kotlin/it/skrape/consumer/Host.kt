@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.consumer

import it.skrape.browser.dom.DomBackend
import it.skrape.browser.dom.DomWorker
import it.skrape.browser.dom.domBrowser
import it.skrape.fetcher.HttpFetcher
import okio.FileSystem
import okio.Path.Companion.toPath
import platform.posix.ECHILD
import platform.posix.WNOHANG
import platform.posix.errno
import platform.posix.waitpid

internal actual fun browser(args: Array<String>, allow: (String) -> Boolean): DomBackend {
    val image = FileSystem.SYSTEM.read(args[0].toPath()) { readByteArray() }
    val worker = DomWorker(image = image, sha256 = args[1])
    return domBrowser(worker = worker, fetch = HttpFetcher::fetch, allowUrl = allow)
}

internal actual fun noChildren() {
    check(waitpid(-1, null, WNOHANG) == -1 && errno == ECHILD) { "Unreaped worker" }
}
