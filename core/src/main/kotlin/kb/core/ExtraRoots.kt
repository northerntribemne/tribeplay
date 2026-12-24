package kb.core

import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Sistemski korijenski sertifikati + ISRG Root X1 (Let's Encrypt).
 * Android 6–7.0 ne poznaje ISRG X1, a image.tmdb.org ga koristi → bez ovoga stari tableti ne skidaju plakate.
 */
object ExtraRoots {
    fun trust(): Pair<SSLSocketFactory, X509TrustManager>? = runCatching {
        val sys = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
            .trustManagers.filterIsInstance<X509TrustManager>().first()
        val cf = CertificateFactory.getInstance("X.509")
        val extra = listOf("certs/isrg-root-x1.pem").mapNotNull { n ->
            ExtraRoots::class.java.classLoader.getResourceAsStream(n)?.use { cf.generateCertificate(it) as X509Certificate }
        }
        if (extra.isEmpty()) return null
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        (sys.acceptedIssuers.toList() + extra).forEachIndexed { i, c -> ks.setCertificateEntry("ca$i", c) }
        val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(ks) }
            .trustManagers.filterIsInstance<X509TrustManager>().first()
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
        ctx.socketFactory to tm
    }.onFailure { Log.e("extra roots", it) }.getOrNull()
}
