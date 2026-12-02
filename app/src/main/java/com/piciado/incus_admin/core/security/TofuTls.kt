package com.piciado.incus_admin.core.security

import android.annotation.SuppressLint
import com.piciado.incus_admin.core.model.ServerCertInfo
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLSession
import javax.net.ssl.X509TrustManager

class ServerTrustException(
    val certInfo: ServerCertInfo,
    val isMismatch: Boolean,
    message: String
) : CertificateException(message)

@SuppressLint("CustomX509TrustManager")
class TofuTrustManager(
    expectedFingerprintHex: String?
) : X509TrustManager {

    private val normalizedExpected: String? =
        expectedFingerprintHex?.takeIf { it.isNotBlank() }?.let(CertUtils::normalizeFingerprint)

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        // Not used on client side
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) {
            throw CertificateException("El servidor no presentó ningún certificado TLS.")
        }
        val leaf = chain[0]
        val certInfo = CertUtils.toServerCertInfo(leaf)

        val expected = normalizedExpected
            ?: throw ServerTrustException(
                certInfo = certInfo,
                isMismatch = false,
                message = "Certificado autofirmado pendiente de aprobación TOFU."
            )

        if (certInfo.sha256Hex != expected) {
            throw ServerTrustException(
                certInfo = certInfo,
                isMismatch = true,
                message = "La huella SHA-256 del servidor no coincide con la guardada."
            )
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

class PinnedHostnameVerifier(
    private val hasPinnedFingerprint: Boolean
) : HostnameVerifier {
    override fun verify(hostname: String?, session: SSLSession?): Boolean {
        return hasPinnedFingerprint
    }
}

fun Throwable.findServerTrustException(): ServerTrustException? {
    var current: Throwable? = this
    val visited = mutableSetOf<Throwable>()
    while (current != null && visited.add(current)) {
        if (current is ServerTrustException) return current
        current = current.cause
    }
    return null
}
