@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.consumer

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.*
import platform.CoreFoundation.*
import platform.Foundation.*
import platform.Security.*

internal actual val desktopNative = true

internal actual fun threadCount(): Int? = null

internal actual fun fixtureClient(certificates: String): HttpClient = HttpClient(Darwin) {
    followRedirects = false
    engine {
        handleChallenge { _, _, challenge, complete ->
            val trust = checkNotNull(challenge.protectionSpace.serverTrust)
            val root = checkNotNull(NSData.dataWithContentsOfFile("$certificates/root.der"))
            CFBridgingRetain(root).useCF { data ->
                SecCertificateCreateWithData(null, data.reinterpret()).useCF { certificate ->
                    memScoped {
                        val anchor = alloc<COpaquePointerVar>()
                        anchor.value = certificate
                        CFArrayCreate(null, anchor.ptr, 1, null)
                    }.useCF {
                        check(SecTrustSetAnchorCertificates(trust, it) == errSecSuccess)
                        check(SecTrustEvaluateWithError(trust, null))
                        complete(NSURLSessionAuthChallengeUseCredential, NSURLCredential.create(trust))
                    }
                }
            }
        }
    }
}

private inline fun <T : CPointed> CPointer<T>?.useCF(block: (CPointer<T>) -> Unit) {
    val reference = checkNotNull(this)
    try {
        block(reference)
    } finally {
        CFRelease(reference)
    }
}
