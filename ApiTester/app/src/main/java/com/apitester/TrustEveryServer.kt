package com.apitester

import android.annotation.SuppressLint
import okhttp3.OkHttpClient
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Turns off certificate and host name checks, for servers with self-signed or incomplete
 * certificates. Used only for requests where the user has asked for it.
 */
fun OkHttpClient.Builder.trustEveryServer(): OkHttpClient.Builder =
    sslSocketFactory(socketFactory, TrustEverything).hostnameVerifier { _, _ -> true }

/** Shared, because OkHttp reuses connections only between clients with the same factory. */
private val socketFactory by lazy {
    SSLContext.getInstance("TLS").apply { init(null, arrayOf(TrustEverything), null) }.socketFactory
}

@SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
private object TrustEverything : X509TrustManager {
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
}
