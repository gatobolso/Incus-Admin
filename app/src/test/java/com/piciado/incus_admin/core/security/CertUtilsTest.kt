package com.piciado.incus_admin.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

class CertUtilsTest {

    @Test
    fun normalizeBaseUrl_addsHttpsAndDefaultPort() {
        assertEquals("https://192.168.1.50:8443", CertUtils.normalizeBaseUrl("192.168.1.50"))
        assertEquals("https://incus.lan:8443", CertUtils.normalizeBaseUrl("https://incus.lan/"))
        assertEquals("https://incus.lan:9443", CertUtils.normalizeBaseUrl("http://incus.lan:9443/"))
        assertEquals("https://[fd00::1]:8443", CertUtils.normalizeBaseUrl("[fd00::1]"))
        assertEquals("https://[fd00::1]:9443", CertUtils.normalizeBaseUrl("https://[fd00::1]:9443"))
    }

    @Test
    fun normalizeAndFormatFingerprint_roundTripsCleanly() {
        val raw = "AB:CD:ef:01:23"
        assertEquals("abcdef0123", CertUtils.normalizeFingerprint(raw))
        assertEquals("AB:CD:EF:01:23", CertUtils.formatFingerprint("abcdef0123"))
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun parseTrustToken_decodesIncusJsonPayload() {
        val jsonPayload = """
            {
              "client_name": "movil",
              "fingerprint": "AA:BB:CC:DD",
              "addresses": ["192.168.1.50:8443", "[fd00::1]:8443"],
              "secret": "super-secret-123",
              "expires_at": "2026-12-31T23:59:59Z"
            }
        """.trimIndent()
        val encoded = Base64.encode(jsonPayload.encodeToByteArray())

        val decoded = CertUtils.parseTrustToken(encoded)
        assertNotNull(decoded)
        assertEquals("movil", decoded?.clientName)
        assertEquals("aabbccdd", decoded?.fingerprint)
        assertEquals(listOf("192.168.1.50:8443", "[fd00::1]:8443"), decoded?.addresses)
        assertEquals("super-secret-123", decoded?.secret)
    }

    @Test
    fun parseTrustToken_returnsNullForInvalidInput() {
        assertNull(CertUtils.parseTrustToken(""))
        assertNull(CertUtils.parseTrustToken("not-valid-base64-or-json"))
    }
}
