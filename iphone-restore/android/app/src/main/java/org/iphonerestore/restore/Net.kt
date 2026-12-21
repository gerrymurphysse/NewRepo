package org.iphonerestore.restore

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

object Net {
    const val USER_AGENT = "iPhoneRestore-Android/0.2"

    /**
     * gs.apple.com (Apple's signing server) uses Apple's private "Apple Root CA",
     * which isn't in Android's trust store. Trust exactly that root, only for
     * connections to Apple's signing server.
     * SHA-256: B0:B1:73:0E:CB:C7:FF:45:05:14:2C:49:F1:29:5E:6E:DA:6B:CA:ED:7E:2C:68:C5:BE:91:B5:A1:10:01:F0:24
     */
    val appleRootSocketFactory: SSLSocketFactory by lazy {
        val pem = Net::class.java.getResourceAsStream("/org/iphonerestore/restore/apple_root_ca.pem")
            ?: error("apple_root_ca.pem missing from the app")
        val cert = pem.use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("apple-root-ca", cert)
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(ks) }
        SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, null) }.socketFactory
    }

    fun open(url: String, appleRoot: Boolean = false): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        if (appleRoot) (c as HttpsURLConnection).sslSocketFactory = appleRootSocketFactory
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.setRequestProperty("User-Agent", USER_AGENT)
        return c
    }

    /** Fetches bytes [start, endInclusive]. Returns body and the total size from Content-Range. */
    fun range(url: String, start: Long, endInclusive: Long): Pair<ByteArray, Long> =
        rangeHeader(url, "bytes=$start-$endInclusive")

    /** Fetches the last [count] bytes of the file. */
    fun tail(url: String, count: Long): Pair<ByteArray, Long> = rangeHeader(url, "bytes=-$count")

    private fun rangeHeader(url: String, range: String): Pair<ByteArray, Long> {
        val c = open(url)
        try {
            c.setRequestProperty("Range", range)
            if (c.responseCode != 206) throw IOException("HTTP ${c.responseCode} for range $range")
            val total = c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1
            return c.inputStream.use(InputStream::readBytes) to total
        } finally {
            c.disconnect()
        }
    }
}
