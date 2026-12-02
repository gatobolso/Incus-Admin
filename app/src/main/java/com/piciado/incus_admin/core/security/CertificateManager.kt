package com.piciado.incus_admin.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMDecryptorProvider
import org.bouncycastle.openssl.PEMEncryptedKeyPair
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8DecryptorProviderBuilder
import org.bouncycastle.openssl.jcajce.JcePEMDecryptorProviderBuilder
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Calendar
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal

data class ClientCertSummary(
    val alias: String,
    val sha256Hex: String,
    val formattedFingerprint: String,
    val subject: String
)

class CertificateManager(context: Context) {

    private val appContext = context.applicationContext
    private val bcProvider = BouncyCastleProvider()
    private val vaultDir: File = File(appContext.filesDir, "cert_vault").apply { mkdirs() }

    private fun loadAndroidKeyStore(): KeyStore {
        return KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }

    fun generateClientCertificate(alias: String, commonName: String): ClientCertSummary {
        deleteCertificate(alias)
        val keyStore = loadAndroidKeyStore()

        val now = Date()
        val expiry = Calendar.getInstance().apply {
            time = now
            add(Calendar.YEAR, 10)
        }.time

        val serial = BigInteger(64, SecureRandom()).abs().max(BigInteger.ONE)
        val subject = X500Principal("CN=${commonName.ifBlank { "incus-mobile" }}")

        try {
            val spec = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(
                    KeyProperties.DIGEST_NONE,
                    KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384,
                    KeyProperties.DIGEST_SHA512
                )
                .setCertificateSubject(subject)
                .setCertificateSerialNumber(serial)
                .setCertificateNotBefore(now)
                .setCertificateNotAfter(expiry)
                .build()

            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
            kpg.initialize(spec)
            kpg.generateKeyPair()
        } catch (ecError: Exception) {
            Log.w(TAG, "EC KeyStore generation failed, falling back to RSA 2048", ecError)
            val rsaSpec = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setKeySize(2048)
                .setDigests(
                    KeyProperties.DIGEST_NONE,
                    KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384,
                    KeyProperties.DIGEST_SHA512
                )
                .setSignaturePaddings(
                    KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                    KeyProperties.SIGNATURE_PADDING_RSA_PSS
                )
                .setCertificateSubject(subject)
                .setCertificateSerialNumber(serial)
                .setCertificateNotBefore(now)
                .setCertificateNotAfter(expiry)
                .build()

            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, ANDROID_KEYSTORE)
            kpg.initialize(rsaSpec)
            kpg.generateKeyPair()
        }

        val cert = keyStore.getCertificate(alias) as X509Certificate
        val hex = CertUtils.sha256Hex(cert)
        return ClientCertSummary(
            alias = alias,
            sha256Hex = hex,
            formattedFingerprint = CertUtils.formatFingerprint(hex),
            subject = cert.subjectX500Principal.name
        )
    }

    fun importPkcs12(alias: String, p12Bytes: ByteArray, password: String): ClientCertSummary {
        val pkcs12 = KeyStore.getInstance("PKCS12")
        val passChars = password.toCharArray()
        ByteArrayInputStream(p12Bytes).use { input ->
            pkcs12.load(input, passChars)
        }

        val entryAlias = pkcs12.aliases().toList().firstOrNull { pkcs12.isKeyEntry(it) }
            ?: throw IllegalArgumentException("El fichero PKCS#12 no contiene ninguna clave privada.")

        val privateKey = pkcs12.getKey(entryAlias, passChars) as? PrivateKey
            ?: throw IllegalArgumentException("No se pudo extraer la clave privada del fichero PKCS#12.")

        val rawChain = pkcs12.getCertificateChain(entryAlias)
            ?: arrayOf(pkcs12.getCertificate(entryAlias))

        val x509Chain = rawChain.mapNotNull { it as? X509Certificate }.toTypedArray()
        if (x509Chain.isEmpty()) {
            throw IllegalArgumentException("El fichero PKCS#12 no contiene ningún certificado X.509.")
        }

        return storeInEncryptedVault(alias, privateKey, x509Chain)
    }

    fun importPem(
        alias: String,
        certPemBytes: ByteArray,
        keyPemBytes: ByteArray,
        keyPassword: String?
    ): ClientCertSummary {
        val certs = parsePemCertificates(certPemBytes)
        if (certs.isEmpty()) {
            throw IllegalArgumentException("No se encontraron certificados válidos en el archivo .crt/.pem.")
        }
        val privateKey = parsePemPrivateKey(keyPemBytes, keyPassword)
        return storeInEncryptedVault(alias, privateKey, certs.toTypedArray())
    }

    private fun parsePemCertificates(certBytes: ByteArray): List<X509Certificate> {
        val result = mutableListOf<X509Certificate>()
        val converter = JcaX509CertificateConverter().setProvider(bcProvider)

        PEMParser(InputStreamReader(ByteArrayInputStream(certBytes))).use { parser ->
            while (true) {
                val obj = parser.readObject() ?: break
                if (obj is X509CertificateHolder) {
                    result.add(converter.getCertificate(obj))
                }
            }
        }

        if (result.isEmpty()) {
            val cf = CertificateFactory.getInstance("X.509")
            ByteArrayInputStream(certBytes).use { input ->
                cf.generateCertificates(input).forEach { cert ->
                    if (cert is X509Certificate) result.add(cert)
                }
            }
        }
        return result
    }

    private fun parsePemPrivateKey(keyBytes: ByteArray, password: String?): PrivateKey {
        val keyConverter = JcaPEMKeyConverter().setProvider(bcProvider)
        val passChars = password?.toCharArray()

        PEMParser(InputStreamReader(ByteArrayInputStream(keyBytes))).use { parser ->
            while (true) {
                val obj = parser.readObject() ?: break
                when (obj) {
                    is PrivateKeyInfo -> return keyConverter.getPrivateKey(obj)
                    is PEMKeyPair -> return keyConverter.getKeyPair(obj).private
                    is PKCS8EncryptedPrivateKeyInfo -> {
                        if (passChars == null) {
                            throw IllegalArgumentException("La clave privada está cifrada; introduce la contraseña.")
                        }
                        val decryptor = JceOpenSSLPKCS8DecryptorProviderBuilder()
                            .setProvider(bcProvider)
                            .build(passChars)
                        return keyConverter.getPrivateKey(obj.decryptPrivateKeyInfo(decryptor))
                    }
                    is PEMEncryptedKeyPair -> {
                        if (passChars == null) {
                            throw IllegalArgumentException("La clave privada está cifrada; introduce la contraseña.")
                        }
                        val decryptor: PEMDecryptorProvider = JcePEMDecryptorProviderBuilder()
                            .setProvider(bcProvider)
                            .build(passChars)
                        return keyConverter.getKeyPair(obj.decryptKeyPair(decryptor)).private
                    }
                }
            }
        }

        throw IllegalArgumentException("No se encontró una clave privada válida en formato PEM.")
    }

    /**
     * Stores imported client keys (which are frequently RSA 4096 from Incus UI) in a PKCS#12 container
     * encrypted via an AES-256-GCM master key in AndroidKeyStore.
     * This avoids hardware Keymaster restrictions during Conscrypt TLS 1.2/1.3 ClientVerify signing.
     */
    private fun storeInEncryptedVault(
        alias: String,
        privateKey: PrivateKey,
        chain: Array<X509Certificate>
    ): ClientCertSummary {
        deleteCertificate(alias)

        val p12Out = ByteArrayOutputStream()
        val p12Store = KeyStore.getInstance("PKCS12")
        p12Store.load(null, VAULT_P12_PASSWORD)
        p12Store.setKeyEntry(VAULT_ENTRY_ALIAS, privateKey, VAULT_P12_PASSWORD, chain)
        p12Store.store(p12Out, VAULT_P12_PASSWORD)

        val masterKey = getOrCreateVaultMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(p12Out.toByteArray())

        val outFile = vaultFile(alias)
        outFile.writeBytes(byteArrayOf(iv.size.toByte()) + iv + ciphertext)

        val leaf = chain[0]
        val hex = CertUtils.sha256Hex(leaf)
        return ClientCertSummary(
            alias = alias,
            sha256Hex = hex,
            formattedFingerprint = CertUtils.formatFingerprint(hex),
            subject = leaf.subjectX500Principal.name
        )
    }

    private fun loadFromEncryptedVault(alias: String): KeyStore? {
        val file = vaultFile(alias)
        if (!file.exists()) return null

        val allBytes = file.readBytes()
        if (allBytes.size < 2) return null
        val ivLen = allBytes[0].toInt() and 0xFF
        if (allBytes.size <= 1 + ivLen) return null

        val iv = allBytes.copyOfRange(1, 1 + ivLen)
        val ciphertext = allBytes.copyOfRange(1 + ivLen, allBytes.size)

        val masterKey = getOrCreateVaultMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(128, iv))
        val plainP12 = cipher.doFinal(ciphertext)

        return KeyStore.getInstance("PKCS12").apply {
            ByteArrayInputStream(plainP12).use { input ->
                load(input, VAULT_P12_PASSWORD)
            }
        }
    }

    private fun getOrCreateVaultMasterKey(): SecretKey {
        val keyStore = loadAndroidKeyStore()
        (keyStore.getKey(VAULT_MASTER_KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val spec = KeyGenParameterSpec.Builder(
            VAULT_MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    fun getKeyManager(alias: String): X509ExtendedKeyManager {
        val vaultStore = runCatching { loadFromEncryptedVault(alias) }
            .onFailure { Log.e(TAG, "Error loading cert from vault for $alias", it) }
            .getOrNull()

        if (vaultStore != null) {
            return object : X509ExtendedKeyManager() {
                override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> =
                    arrayOf(alias)

                override fun chooseClientAlias(
                    keyType: Array<out String>?,
                    issuers: Array<out Principal>?,
                    socket: Socket?
                ): String = alias

                override fun chooseEngineClientAlias(
                    keyType: Array<out String>?,
                    issuers: Array<out Principal>?,
                    engine: SSLEngine?
                ): String = alias

                override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null

                override fun chooseServerAlias(
                    keyType: String?,
                    issuers: Array<out Principal>?,
                    socket: Socket?
                ): String? = null

                override fun getCertificateChain(requestedAlias: String?): Array<X509Certificate>? {
                    if (requestedAlias != alias) return null
                    return vaultStore.getCertificateChain(VAULT_ENTRY_ALIAS)
                        ?.mapNotNull { it as? X509Certificate }
                        ?.toTypedArray()
                }

                override fun getPrivateKey(requestedAlias: String?): PrivateKey? {
                    if (requestedAlias != alias) return null
                    return vaultStore.getKey(VAULT_ENTRY_ALIAS, VAULT_P12_PASSWORD) as? PrivateKey
                }
            }
        }

        val keyStore = loadAndroidKeyStore()
        return object : X509ExtendedKeyManager() {
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> {
                return if (keyStore.containsAlias(alias)) arrayOf(alias) else emptyArray()
            }

            override fun chooseClientAlias(
                keyType: Array<out String>?,
                issuers: Array<out Principal>?,
                socket: Socket?
            ): String? = if (keyStore.containsAlias(alias)) alias else null

            override fun chooseEngineClientAlias(
                keyType: Array<out String>?,
                issuers: Array<out Principal>?,
                engine: SSLEngine?
            ): String? = if (keyStore.containsAlias(alias)) alias else null

            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null

            override fun chooseServerAlias(
                keyType: String?,
                issuers: Array<out Principal>?,
                socket: Socket?
            ): String? = null

            override fun getCertificateChain(requestedAlias: String?): Array<X509Certificate>? {
                if (requestedAlias != alias) return null
                return keyStore.getCertificateChain(alias)
                    ?.mapNotNull { it as? X509Certificate }
                    ?.toTypedArray()
            }

            override fun getPrivateKey(requestedAlias: String?): PrivateKey? {
                if (requestedAlias != alias) return null
                return keyStore.getKey(alias, null) as? PrivateKey
            }
        }
    }

    fun deleteCertificate(alias: String) {
        vaultFile(alias).delete()
        val keyStore = loadAndroidKeyStore()
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
    }

    fun hasCertificate(alias: String): Boolean {
        if (vaultFile(alias).exists()) return true
        val keyStore = loadAndroidKeyStore()
        return keyStore.containsAlias(alias)
    }

    private fun vaultFile(alias: String): File {
        val safeName = alias.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(vaultDir, "$safeName.enc")
    }

    companion object {
        private const val TAG = "CertificateManager"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val VAULT_MASTER_KEY_ALIAS = "incus_cert_vault_aes_key"
        private const val VAULT_ENTRY_ALIAS = "client"
        private val VAULT_P12_PASSWORD = "incus-vault-internal".toCharArray()
    }
}
