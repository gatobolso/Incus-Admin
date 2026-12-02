package com.piciado.incus_admin.feature.servers

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.piciado.incus_admin.core.AppContainer
import com.piciado.incus_admin.core.model.CertSource
import com.piciado.incus_admin.core.model.DecodedTrustToken
import com.piciado.incus_admin.core.model.ServerCertInfo
import com.piciado.incus_admin.core.model.ServerProfile
import com.piciado.incus_admin.core.network.ApiResult
import com.piciado.incus_admin.core.network.IncusApiClient
import com.piciado.incus_admin.core.network.IncusHttpClientFactory
import com.piciado.incus_admin.core.network.IncusProject
import com.piciado.incus_admin.core.network.IncusServerInfo
import com.piciado.incus_admin.core.network.ProbeResult
import com.piciado.incus_admin.core.security.CertUtils
import com.piciado.incus_admin.core.security.CertificateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class AuthMode {
    TRUST_TOKEN,
    IMPORT_CERT
}

enum class ImportFormat {
    PKCS12,
    PEM
}

data class ConnectionTestState(
    val serverId: String,
    val isLoading: Boolean = false,
    val serverInfo: IncusServerInfo? = null,
    val projects: List<IncusProject> = emptyList(),
    val error: String? = null
)

data class ServerListUiState(
    val servers: List<ServerProfile> = emptyList(),
    val activeServerId: String? = null,
    val testState: ConnectionTestState? = null
)

data class AddServerUiState(
    val serverName: String = "",
    val serverUrl: String = "",
    val agentPort: String = "8444",
    val authMode: AuthMode = AuthMode.TRUST_TOKEN,
    val clientDeviceName: String = android.os.Build.MODEL ?: "incus-mobile",
    val trustTokenInput: String = "",
    val decodedToken: DecodedTrustToken? = null,
    val importFormat: ImportFormat = ImportFormat.PKCS12,
    val p12FileName: String? = null,
    val p12Bytes: ByteArray? = null,
    val p12Password: String = "",
    val pemCertFileName: String? = null,
    val pemCertBytes: ByteArray? = null,
    val pemKeyFileName: String? = null,
    val pemKeyBytes: ByteArray? = null,
    val pemKeyPassword: String = "",
    val isConnecting: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingTofuCert: ServerCertInfo? = null,
    val pendingTofuMismatch: Boolean = false,
    val tokenFingerprintMatches: Boolean? = null,
    val savedSuccessfully: Boolean = false
)

class ServerViewModel(application: Application) : AndroidViewModel(application) {

    private val container = AppContainer.get(application)
    private val certificateManager = container.certificateManager
    private val apiClient = container.apiClient
    private val repository = container.serverRepository

    private val _testState = MutableStateFlow<ConnectionTestState?>(null)
    val serverListState: StateFlow<ServerListUiState> = combine(
        repository.serversFlow,
        repository.activeServerIdFlow,
        _testState
    ) { servers, activeId, testState ->
        ServerListUiState(
            servers = servers,
            activeServerId = activeId,
            testState = testState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ServerListUiState()
    )

    private val _addState = MutableStateFlow(AddServerUiState())
    val addServerState: StateFlow<AddServerUiState> = _addState.asStateFlow()

    private var pendingAlias: String? = null
    private var pendingCertSource: CertSource? = null
    private var pendingClientFp: String? = null

    fun resetAddForm() {
        cleanupPendingAlias()
        _addState.value = AddServerUiState()
    }

    fun updateServerName(value: String) {
        _addState.update { it.copy(serverName = value, errorMessage = null) }
    }

    fun updateServerUrl(value: String) {
        _addState.update { it.copy(serverUrl = value, errorMessage = null) }
    }

    fun updateAgentPort(value: String) {
        if (value.all { it.isDigit() } && value.length <= 5) {
            _addState.update { it.copy(agentPort = value, errorMessage = null) }
        }
    }

    fun updateAuthMode(mode: AuthMode) {
        _addState.update { it.copy(authMode = mode, errorMessage = null) }
    }

    fun updateClientDeviceName(value: String) {
        _addState.update { it.copy(clientDeviceName = value, errorMessage = null) }
    }

    fun updateTrustToken(value: String) {
        val decoded = CertUtils.parseTrustToken(value)
        _addState.update { current ->
            val suggestedUrl = if (current.serverUrl.isBlank() && decoded != null && decoded.addresses.isNotEmpty()) {
                val preferred = decoded.addresses.firstOrNull { !it.startsWith("[::]") && !it.startsWith("127.") }
                    ?: decoded.addresses.first()
                "https://$preferred"
            } else {
                current.serverUrl
            }
            val suggestedName = if (current.serverName.isBlank() && decoded != null && decoded.clientName.isNotBlank()) {
                "Incus (${decoded.clientName})"
            } else {
                current.serverName
            }
            current.copy(
                trustTokenInput = value,
                decodedToken = decoded,
                serverUrl = suggestedUrl,
                serverName = suggestedName,
                errorMessage = null
            )
        }
    }

    fun applyAddressFromToken(address: String) {
        _addState.update { it.copy(serverUrl = "https://$address", errorMessage = null) }
    }

    fun updateImportFormat(format: ImportFormat) {
        _addState.update { it.copy(importFormat = format, errorMessage = null) }
    }

    fun updateP12Password(value: String) {
        _addState.update { it.copy(p12Password = value, errorMessage = null) }
    }

    fun updatePemKeyPassword(value: String) {
        _addState.update { it.copy(pemKeyPassword = value, errorMessage = null) }
    }

    fun loadP12File(uri: Uri) {
        viewModelScope.launch {
            val loaded = readUriBytes(uri)
            if (loaded == null) {
                _addState.update { it.copy(errorMessage = "No se pudo leer el archivo .p12/.pfx") }
            } else {
                _addState.update {
                    it.copy(p12FileName = loaded.first, p12Bytes = loaded.second, errorMessage = null)
                }
            }
        }
    }

    fun loadPemCertFile(uri: Uri) {
        viewModelScope.launch {
            val loaded = readUriBytes(uri)
            if (loaded == null) {
                _addState.update { it.copy(errorMessage = "No se pudo leer el certificado .crt/.pem") }
            } else {
                _addState.update {
                    it.copy(pemCertFileName = loaded.first, pemCertBytes = loaded.second, errorMessage = null)
                }
            }
        }
    }

    fun loadPemKeyFile(uri: Uri) {
        viewModelScope.launch {
            val loaded = readUriBytes(uri)
            if (loaded == null) {
                _addState.update { it.copy(errorMessage = "No se pudo leer la clave privada .key/.pem") }
            } else {
                _addState.update {
                    it.copy(pemKeyFileName = loaded.first, pemKeyBytes = loaded.second, errorMessage = null)
                }
            }
        }
    }

    fun startConnectionFlow() {
        val state = _addState.value
        val normalizedUrl = CertUtils.normalizeBaseUrl(state.serverUrl)
        if (normalizedUrl.isBlank()) {
            _addState.update { it.copy(errorMessage = "Introduce la URL o IP del servidor Incus.") }
            return
        }

        if (state.authMode == AuthMode.TRUST_TOKEN && state.trustTokenInput.isBlank()) {
            _addState.update { it.copy(errorMessage = "Pega el Trust Token generado con 'incus config trust add'.") }
            return
        }

        if (state.authMode == AuthMode.IMPORT_CERT) {
            if (state.importFormat == ImportFormat.PKCS12 && state.p12Bytes == null) {
                _addState.update { it.copy(errorMessage = "Selecciona un fichero .p12 o .pfx.") }
                return
            }
            if (state.importFormat == ImportFormat.PEM && (state.pemCertBytes == null || state.pemKeyBytes == null)) {
                _addState.update { it.copy(errorMessage = "Selecciona tanto el certificado (.crt/.pem) como la clave privada (.key/.pem).") }
                return
            }
        }

        viewModelScope.launch {
            _addState.update {
                it.copy(
                    isConnecting = true,
                    errorMessage = null,
                    statusMessage = "Preparando certificado de cliente en Android Keystore..."
                )
            }

            try {
                cleanupPendingAlias()
                val serverId = UUID.randomUUID().toString()
                val alias = "incus_client_$serverId"

                val (source, clientSummary) = withContext(Dispatchers.IO) {
                    when (state.authMode) {
                        AuthMode.TRUST_TOKEN -> {
                            val summary = certificateManager.generateClientCertificate(
                                alias = alias,
                                commonName = state.clientDeviceName.ifBlank { "incus-mobile" }
                            )
                            CertSource.GENERATED_TRUST_TOKEN to summary
                        }
                        AuthMode.IMPORT_CERT -> {
                            when (state.importFormat) {
                                ImportFormat.PKCS12 -> {
                                    val summary = certificateManager.importPkcs12(
                                        alias = alias,
                                        p12Bytes = state.p12Bytes!!,
                                        password = state.p12Password
                                    )
                                    CertSource.IMPORTED_PKCS12 to summary
                                }
                                ImportFormat.PEM -> {
                                    val summary = certificateManager.importPem(
                                        alias = alias,
                                        certPemBytes = state.pemCertBytes!!,
                                        keyPemBytes = state.pemKeyBytes!!,
                                        keyPassword = state.pemKeyPassword.takeIf { it.isNotEmpty() }
                                    )
                                    CertSource.IMPORTED_PEM to summary
                                }
                            }
                        }
                    }
                }

                pendingAlias = alias
                pendingCertSource = source
                pendingClientFp = clientSummary.sha256Hex

                _addState.update { it.copy(statusMessage = "Conectando por TLS con $normalizedUrl...") }

                when (val probe = apiClient.probeServer(normalizedUrl, pinnedFingerprintHex = null, clientCertAlias = alias)) {
                    is ProbeResult.NeedsTrustApproval -> {
                        val tokenFp = state.decodedToken?.fingerprint?.takeIf { it.isNotBlank() }
                        val matchesToken = tokenFp?.let { it == probe.certInfo.sha256Hex }
                        _addState.update {
                            it.copy(
                                isConnecting = false,
                                statusMessage = null,
                                pendingTofuCert = probe.certInfo,
                                pendingTofuMismatch = false,
                                tokenFingerprintMatches = matchesToken
                            )
                        }
                    }
                    is ProbeResult.FingerprintMismatch -> {
                        _addState.update {
                            it.copy(
                                isConnecting = false,
                                statusMessage = null,
                                pendingTofuCert = probe.certInfo,
                                pendingTofuMismatch = true
                            )
                        }
                    }
                    is ProbeResult.Success -> {
                        _addState.update {
                            it.copy(isConnecting = false, errorMessage = "Respuesta inesperada sin pin TOFU.")
                        }
                    }
                    is ProbeResult.Error -> {
                        cleanupPendingAlias()
                        _addState.update {
                            it.copy(
                                isConnecting = false,
                                statusMessage = null,
                                errorMessage = "Error de conexión: ${probe.message}"
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                cleanupPendingAlias()
                _addState.update {
                    it.copy(
                        isConnecting = false,
                        statusMessage = null,
                        errorMessage = e.localizedMessage ?: "Error al procesar el certificado."
                    )
                }
            }
        }
    }

    fun dismissTofuDialog() {
        cleanupPendingAlias()
        _addState.update {
            it.copy(
                pendingTofuCert = null,
                pendingTofuMismatch = false,
                tokenFingerprintMatches = null
            )
        }
    }

    fun approveTofuAndComplete() {
        val state = _addState.value
        val serverCert = state.pendingTofuCert ?: return
        val alias = pendingAlias ?: return
        val source = pendingCertSource ?: return
        val clientFp = pendingClientFp ?: return
        val normalizedUrl = CertUtils.normalizeBaseUrl(state.serverUrl)

        viewModelScope.launch {
            _addState.update {
                it.copy(
                    pendingTofuCert = null,
                    isConnecting = true,
                    errorMessage = null,
                    statusMessage = if (state.authMode == AuthMode.TRUST_TOKEN) {
                        "Registrando certificado en Incus mediante Trust Token..."
                    } else {
                        "Verificando autenticación mTLS con Incus..."
                    }
                )
            }

            if (state.authMode == AuthMode.TRUST_TOKEN) {
                val enrollResult = apiClient.enrollWithTrustToken(
                    baseUrl = normalizedUrl,
                    pinnedFingerprintHex = serverCert.sha256Hex,
                    clientCertAlias = alias,
                    clientName = state.clientDeviceName.ifBlank { "incus-mobile" },
                    trustToken = state.trustTokenInput.trim()
                )
                if (enrollResult is ApiResult.Error) {
                    cleanupPendingAlias()
                    _addState.update {
                        it.copy(isConnecting = false, statusMessage = null, errorMessage = enrollResult.message)
                    }
                    return@launch
                } else if (enrollResult is ApiResult.TrustError) {
                    cleanupPendingAlias()
                    _addState.update {
                        it.copy(
                            isConnecting = false,
                            statusMessage = null,
                            errorMessage = "El certificado del servidor cambió durante el registro."
                        )
                    }
                    return@launch
                }
            }

            _addState.update { it.copy(statusMessage = "Comprobando acceso autenticado (/1.0)...") }

            when (val verify = apiClient.probeServer(normalizedUrl, serverCert.sha256Hex, alias)) {
                is ProbeResult.Success -> {
                    if (!verify.serverInfo.auth.equals("trusted", ignoreCase = true)) {
                        cleanupPendingAlias()
                        _addState.update {
                            it.copy(
                                isConnecting = false,
                                statusMessage = null,
                                errorMessage = "Conectado al servidor, pero el certificado no fue aceptado como confiable (auth=${verify.serverInfo.auth}). Verifica que el certificado esté registrado en Incus."
                            )
                        }
                        return@launch
                    }

                    val finalName = state.serverName.ifBlank {
                        verify.serverInfo.environment.serverName.ifBlank { normalizedUrl }
                    }
                    val profile = ServerProfile(
                        id = alias.removePrefix("incus_client_"),
                        name = finalName,
                        baseUrl = normalizedUrl,
                        agentPort = state.agentPort.toIntOrNull(),
                        certAlias = alias,
                        certSource = source,
                        clientCertFingerprintSha256 = clientFp,
                        serverFingerprintSha256 = serverCert.sha256Hex,
                        defaultProject = verify.serverInfo.environment.project.ifBlank { "default" }
                    )

                    repository.saveServer(profile)
                    pendingAlias = null
                    pendingCertSource = null
                    pendingClientFp = null

                    _addState.update {
                        it.copy(
                            isConnecting = false,
                            statusMessage = null,
                            savedSuccessfully = true
                        )
                    }
                    testServerConnection(profile)
                }
                is ProbeResult.Error -> {
                    cleanupPendingAlias()
                    _addState.update {
                        it.copy(isConnecting = false, statusMessage = null, errorMessage = verify.message)
                    }
                }
                is ProbeResult.FingerprintMismatch, is ProbeResult.NeedsTrustApproval -> {
                    cleanupPendingAlias()
                    _addState.update {
                        it.copy(
                            isConnecting = false,
                            statusMessage = null,
                            errorMessage = "Error de verificación TLS tras aprobar el certificado."
                        )
                    }
                }
            }
        }
    }

    fun testServerConnection(server: ServerProfile) {
        viewModelScope.launch {
            repository.setActiveServer(server.id)
            _testState.value = ConnectionTestState(serverId = server.id, isLoading = true)

            when (val infoRes = apiClient.fetchServerInfo(server)) {
                is ApiResult.Success -> {
                    val projectsRes = apiClient.fetchProjects(server)
                    val projects = (projectsRes as? ApiResult.Success)?.data.orEmpty()
                    _testState.value = ConnectionTestState(
                        serverId = server.id,
                        isLoading = false,
                        serverInfo = infoRes.data,
                        projects = projects
                    )
                }
                is ApiResult.TrustError -> {
                    _testState.value = ConnectionTestState(
                        serverId = server.id,
                        isLoading = false,
                        error = "Huella del servidor cambiada (${infoRes.certInfo.formattedFingerprint})."
                    )
                }
                is ApiResult.Error -> {
                    _testState.value = ConnectionTestState(
                        serverId = server.id,
                        isLoading = false,
                        error = infoRes.message
                    )
                }
            }
        }
    }

    fun deleteServer(server: ServerProfile) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                certificateManager.deleteCertificate(server.certAlias)
            }
            repository.deleteServer(server.id)
            if (_testState.value?.serverId == server.id) {
                _testState.value = null
            }
        }
    }

    private fun cleanupPendingAlias() {
        val alias = pendingAlias ?: return
        runCatching { certificateManager.deleteCertificate(alias) }
        pendingAlias = null
        pendingCertSource = null
        pendingClientFp = null
    }

    private suspend fun readUriBytes(uri: Uri): Pair<String, ByteArray>? = withContext(Dispatchers.IO) {
        val resolver = getApplication<Application>().contentResolver
        val fileName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            } ?: uri.lastPathSegment ?: "archivo"

        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
        fileName to bytes
    }

    override fun onCleared() {
        super.onCleared()
        cleanupPendingAlias()
    }
}
