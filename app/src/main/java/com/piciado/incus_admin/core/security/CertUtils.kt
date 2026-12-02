package com.piciado.incus_admin.core.security

import com.piciado.incus_admin.core.model.DecodedTrustToken
import com.piciado.incus_admin.core.model.ServerCertInfo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.cert.X509Certificate
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

object CertUtils {

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class IncusTokenJson(
        @SerialName("client_name") val clientName: String = "",
        val fingerprint: String = "",
        val addresses: List<String> = emptyList(),
        val secret: String = "",
        @SerialName("expires_at") val expiresAt: String = ""
    )

    fun sha256Hex(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString(separator = "") { "%02x".format(it) }
    }

    fun normalizeFingerprint(input: String): String {
        return input.trim()
            .replace(":", "")
            .replace(" ", "")
            .lowercase()
    }

    fun formatFingerprint(hex: String): String {
        val clean = normalizeFingerprint(hex).uppercase()
        return clean.chunked(2).joinToString(":")
    }

    fun toServerCertInfo(cert: X509Certificate): ServerCertInfo {
        val hex = sha256Hex(cert)
        return ServerCertInfo(
            sha256Hex = hex,
            formattedFingerprint = formatFingerprint(hex),
            subject = cert.subjectX500Principal.name,
            issuer = cert.issuerX500Principal.name,
            notBeforeMillis = cert.notBefore.time,
            notAfterMillis = cert.notAfter.time
        )
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun parseTrustToken(rawInput: String): DecodedTrustToken? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        val decodedBytes = runCatching {
            Base64.decode(trimmed)
        }.recoverCatching {
            Base64.UrlSafe.decode(trimmed)
        }.getOrNull() ?: return null

        val jsonText = decodedBytes.decodeToString()
        val parsed = runCatching {
            json.decodeFromString<IncusTokenJson>(jsonText)
        }.getOrNull() ?: return null

        if (parsed.secret.isBlank() && parsed.fingerprint.isBlank()) return null

        return DecodedTrustToken(
            clientName = parsed.clientName,
            fingerprint = normalizeFingerprint(parsed.fingerprint),
            addresses = parsed.addresses,
            secret = parsed.secret,
            expiresAt = parsed.expiresAt,
            rawToken = trimmed
        )
    }

    fun normalizeBaseUrl(rawInput: String): String {
        var url = rawInput.trim()
        if (url.isEmpty()) return ""
        if (!url.startsWith("https://", ignoreCase = true) &&
            !url.startsWith("http://", ignoreCase = true)
        ) {
            url = "https://$url"
        }
        if (url.startsWith("http://", ignoreCase = true)) {
            url = "https://" + url.removePrefix("http://")
        }
        url = url.trimEnd('/')

        val afterScheme = url.removePrefix("https://")
        val hostPart = afterScheme.substringBefore('/')
        val hasPort = if (hostPart.startsWith("[")) {
            hostPart.contains("]:")
        } else {
            hostPart.contains(":")
        }

        return if (hasPort) {
            url
        } else {
            "$url:8443"
        }
    }
}
