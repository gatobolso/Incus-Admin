package com.piciado.incus_admin.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class CertSource {
    GENERATED_TRUST_TOKEN,
    IMPORTED_PKCS12,
    IMPORTED_PEM
}

@Serializable
data class ServerProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val agentPort: Int? = null,
    val certAlias: String,
    val certSource: CertSource,
    val clientCertFingerprintSha256: String,
    val serverFingerprintSha256: String,
    val defaultProject: String = "default"
)

data class ServerCertInfo(
    val sha256Hex: String,
    val formattedFingerprint: String,
    val subject: String,
    val issuer: String,
    val notBeforeMillis: Long,
    val notAfterMillis: Long
)

@Serializable
data class DecodedTrustToken(
    val clientName: String = "",
    val fingerprint: String = "",
    val addresses: List<String> = emptyList(),
    val secret: String = "",
    val expiresAt: String = "",
    val rawToken: String = ""
)
