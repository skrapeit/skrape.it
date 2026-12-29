@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.cli

import io.ktor.http.Url
import kotlinx.cinterop.*
import platform.posix.*
import kotlin.native.OsFamily
import kotlin.native.Platform

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
internal fun caBundle(): String =
    if (Platform.osFamily == OsFamily.MACOSX) "/etc/ssl/cert.pem" else "/etc/ssl/certs/ca-certificates.crt"

internal fun permittedStart(url: Url) = url.port == url.protocol.defaultPort && publicName(url.host)

/** Only ordinary DNS names with public unicast A records. Never retry a rejected answer. */
internal fun resolveGrantedHost(url: Url): String? {
    if (!permittedStart(url)) return null
    return memScoped {
        val hints = cValue<addrinfo> {
            ai_family = AF_INET
            ai_socktype = SOCK_STREAM
        }
        val records = alloc<CPointerVar<addrinfo>>()
        if (getaddrinfo(url.host + ".", null, hints, records.ptr) != 0) throw HostResolutionFailure()
        defer { freeaddrinfo(records.value) }
        var record = records.value
        var pinned: String? = null
        while (record != null) {
            val info = record.pointed
            if (info.ai_family != AF_INET) return@memScoped null
            val address = info.ai_addr?.reinterpret<sockaddr_in>()?.pointed ?: return@memScoped null
            val octets = address.sin_addr.ptr.reinterpret<UByteVar>()
            val ip = (0..3).joinToString(".") { octets[it].toString() }
            if (!publicAddress(ip)) return@memScoped null
            if (pinned == null) pinned = ip
            record = info.ai_next
        }
        pinned ?: throw HostResolutionFailure()
    }
}
