package com.piciado.incus_admin.core.network

import com.piciado.incus_admin.core.security.CertificateManager
import com.piciado.incus_admin.core.security.PinnedHostnameVerifier
import com.piciado.incus_admin.core.security.TofuTrustManager
import okhttp3.OkHttpClient
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

class IncusHttpClientFactory(
    private val certificateManager: CertificateManager
) {
    fun createClient(
        pinnedFingerprintHex: String?,
        clientCertAlias: String?
    ): OkHttpClient {
        val trustManager: X509TrustManager = TofuTrustManager(pinnedFingerprintHex)
        val keyManagers: Array<KeyManager>? = clientCertAlias
            ?.takeIf { it.isNotBlank() }
            ?.let { arrayOf(certificateManager.getKeyManager(it)) }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(keyManagers, arrayOf(trustManager), SecureRandom())
        }

        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(PinnedHostnameVerifier(!pinnedFingerprintHex.isNullOrBlank()))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
