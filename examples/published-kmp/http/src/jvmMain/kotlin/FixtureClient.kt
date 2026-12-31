package it.skrape.consumer

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal actual val desktopNative = false

internal actual fun threadCount(): Int? = null

internal actual fun fixtureClient(certificates: String): HttpClient {
    val anchors = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        load(null)
        File(certificates, "root.pem").inputStream().use {
            setCertificateEntry("loopback", CertificateFactory.getInstance("X.509").generateCertificate(it))
        }
    }
    val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    factory.init(anchors)
    val context = SSLContext.getInstance("TLS")
    context.init(null, factory.trustManagers, null)
    return HttpClient(OkHttp) {
        followRedirects = false
        engine {
            config { sslSocketFactory(context.socketFactory, factory.trustManagers.single() as X509TrustManager) }
        }
    }
}
