package com.piciado.incus_admin.feature.instances

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.piciado.incus_admin.core.AppContainer
import com.piciado.incus_admin.core.model.ServerProfile
import com.piciado.incus_admin.core.network.ApiResult
import com.piciado.incus_admin.core.network.IncusInstance
import com.piciado.incus_admin.core.network.IncusInstanceState
import com.piciado.incus_admin.core.network.IncusSnapshot
import com.piciado.incus_admin.core.network.InstanceMetricKey
import com.piciado.incus_admin.core.network.InstanceMetrics
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InstanceDetailUiState(
    val server: ServerProfile? = null,
    val project: String = "default",
    val instanceName: String = "",
    val instance: IncusInstance? = null,
    val liveState: IncusInstanceState? = null,
    val instanceMetrics: InstanceMetrics? = null,
    val snapshots: List<IncusSnapshot> = emptyList(),
    val logFiles: List<String> = emptyList(),
    val selectedLogPath: String? = null,
    val logContent: String = "",
    val isLoading: Boolean = false,
    val isLoadingLogs: Boolean = false,
    val isActionRunning: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null
)

class InstanceDetailViewModel(application: Application) : AndroidViewModel(application) {

    private val container = AppContainer.get(application)
    private val repository = container.serverRepository
    private val apiClient = container.apiClient
    private val eventsManager = container.eventsManager

    private val _uiState = MutableStateFlow(InstanceDetailUiState())
    val uiState: StateFlow<InstanceDetailUiState> = _uiState.asStateFlow()

    private var boundKey: String? = null
    private var debouncedRefreshJob: Job? = null

    init {
        viewModelScope.launch {
            eventsManager.events.collect { event ->
                val state = _uiState.value
                if (state.server == null) return@collect
                if (event.project.isBlank() || event.project == state.project) {
                    val rawMeta = event.metadata?.toString().orEmpty()
                    if (rawMeta.contains(state.instanceName)) {
                        scheduleLiveRefresh()
                    }
                }
            }
        }
    }

    fun bind(serverId: String, project: String, instanceName: String) {
        val key = "$serverId|$project|$instanceName"
        if (boundKey == key && _uiState.value.server != null) return
        boundKey = key

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    project = project,
                    instanceName = instanceName,
                    isLoading = true,
                    errorMessage = null
                )
            }
            val server = repository.getServer(serverId)
            if (server == null) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = "No se encontró el servidor.")
                }
                return@launch
            }
            _uiState.update { it.copy(server = server) }
            eventsManager.ensureConnected(server)
            loadAll(server, project, instanceName, loadInitialLog = true)
        }
    }

    fun refresh() {
        val state = _uiState.value
        val server = state.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            loadAll(server, state.project, state.instanceName, loadInitialLog = false)
        }
    }

    fun performAction(action: String, force: Boolean = false) {
        val state = _uiState.value
        val server = state.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isActionRunning = true) }
            val result = apiClient.performInstanceAction(
                server = server,
                project = state.project,
                name = state.instanceName,
                action = action,
                force = force
            )
            _uiState.update { it.copy(isActionRunning = false) }
            when (result) {
                is ApiResult.Success -> {
                    val msg = when {
                        action == "start" -> "Instancia iniciada"
                        action == "stop" && force -> "Instancia detenida (forzado)"
                        action == "stop" -> "Instancia detenida"
                        action == "restart" -> "Instancia reiniciada"
                        action == "freeze" -> "Instancia congelada"
                        action == "unfreeze" -> "Instancia reanudada"
                        else -> "Operación '$action' completada"
                    }
                    _uiState.update { it.copy(snackbarMessage = msg) }
                    loadAll(server, state.project, state.instanceName, loadInitialLog = false)
                }
                is ApiResult.TrustError -> {
                    _uiState.update {
                        it.copy(errorMessage = "Huella TLS del servidor cambiada (${result.certInfo.formattedFingerprint}).")
                    }
                }
                is ApiResult.Error -> {
                    _uiState.update { it.copy(snackbarMessage = "Error: ${result.message}") }
                }
            }
        }
    }

    fun createSnapshot(snapshotName: String, stateful: Boolean) {
        val cleanName = snapshotName.trim()
        if (cleanName.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Indica un nombre para el snapshot") }
            return
        }
        val state = _uiState.value
        val server = state.server ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isActionRunning = true) }
            val res = apiClient.createSnapshot(
                server = server,
                project = state.project,
                name = state.instanceName,
                snapshotName = cleanName,
                stateful = stateful
            )
            _uiState.update { it.copy(isActionRunning = false) }
            when (res) {
                is ApiResult.Success -> {
                    _uiState.update { it.copy(snackbarMessage = "Snapshot '$cleanName' creado") }
                    loadAll(server, state.project, state.instanceName, loadInitialLog = false)
                }
                is ApiResult.TrustError -> {
                    _uiState.update {
                        it.copy(errorMessage = "Huella TLS cambiada (${res.certInfo.formattedFingerprint}).")
                    }
                }
                is ApiResult.Error -> {
                    _uiState.update { it.copy(snackbarMessage = "Error creando snapshot: ${res.message}") }
                }
            }
        }
    }

    fun restoreSnapshot(snapshotName: String) {
        val state = _uiState.value
        val server = state.server ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isActionRunning = true) }
            val res = apiClient.restoreSnapshot(
                server = server,
                project = state.project,
                name = state.instanceName,
                snapshotName = snapshotName
            )
            _uiState.update { it.copy(isActionRunning = false) }
            when (res) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(snackbarMessage = "Instancia restaurada al snapshot '$snapshotName'")
                    }
                    loadAll(server, state.project, state.instanceName, loadInitialLog = false)
                }
                is ApiResult.TrustError -> {
                    _uiState.update {
                        it.copy(errorMessage = "Huella TLS cambiada (${res.certInfo.formattedFingerprint}).")
                    }
                }
                is ApiResult.Error -> {
                    _uiState.update { it.copy(snackbarMessage = "Error al restaurar: ${res.message}") }
                }
            }
        }
    }

    fun deleteSnapshot(snapshotName: String) {
        val state = _uiState.value
        val server = state.server ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isActionRunning = true) }
            val res = apiClient.deleteSnapshot(
                server = server,
                project = state.project,
                name = state.instanceName,
                snapshotName = snapshotName
            )
            _uiState.update { it.copy(isActionRunning = false) }
            when (res) {
                is ApiResult.Success -> {
                    _uiState.update { it.copy(snackbarMessage = "Snapshot '$snapshotName' eliminado") }
                    loadAll(server, state.project, state.instanceName, loadInitialLog = false)
                }
                is ApiResult.TrustError -> {
                    _uiState.update {
                        it.copy(errorMessage = "Huella TLS cambiada (${res.certInfo.formattedFingerprint}).")
                    }
                }
                is ApiResult.Error -> {
                    _uiState.update { it.copy(snackbarMessage = "Error eliminando snapshot: ${res.message}") }
                }
            }
        }
    }

    fun selectLogFile(logPath: String) {
        val state = _uiState.value
        val server = state.server ?: return
        viewModelScope.launch {
            loadLogContent(server, state.project, logPath)
        }
    }

    fun refreshSelectedLog() {
        val state = _uiState.value
        val server = state.server ?: return
        val path = state.selectedLogPath ?: state.logFiles.firstOrNull() ?: return
        viewModelScope.launch {
            loadLogContent(server, state.project, path)
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun scheduleLiveRefresh() {
        debouncedRefreshJob?.cancel()
        debouncedRefreshJob = viewModelScope.launch {
            delay(500)
            val state = _uiState.value
            val server = state.server ?: return@launch
            loadAll(server, state.project, state.instanceName, loadInitialLog = false)
        }
    }

    private suspend fun loadAll(
        server: ServerProfile,
        project: String,
        instanceName: String,
        loadInitialLog: Boolean
    ) = coroutineScope {
        val knownLocation = _uiState.value.instance?.location
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
        val instDeferred = async { apiClient.fetchInstance(server, project, instanceName) }
        val stateDeferred = async { apiClient.fetchInstanceState(server, project, instanceName) }
        val snapsDeferred = async { apiClient.fetchSnapshots(server, project, instanceName) }
        val logsDeferred = async { apiClient.fetchInstanceLogFiles(server, project, instanceName) }
        val metricsDeferred = async { apiClient.fetchMetrics(server, target = knownLocation) }

        val instRes = instDeferred.await()
        val stateRes = stateDeferred.await()
        val snapsRes = snapsDeferred.await()
        val logsRes = logsDeferred.await()
        var metricsRes = metricsDeferred.await()

        val loadedInstance = (instRes as? ApiResult.Success)?.data
        val actualLocation = loadedInstance?.location
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
        if (actualLocation != null && actualLocation != knownLocation) {
            metricsRes = apiClient.fetchMetrics(server, target = actualLocation)
        }
        val parsedMetrics = (metricsRes as? ApiResult.Success)
            ?.data
            ?.get(InstanceMetricKey(project = project, name = instanceName))

        val logFiles = (logsRes as? ApiResult.Success)?.data ?: _uiState.value.logFiles
        val snapshots = ((snapsRes as? ApiResult.Success)?.data
            ?: loadedInstance?.snapshots
            ?: _uiState.value.snapshots)
            .sortedByDescending { it.createdAt }

        val nextError = when (instRes) {
            is ApiResult.TrustError -> "Huella TLS cambiada (${instRes.certInfo.formattedFingerprint})."
            is ApiResult.Error -> instRes.message
            is ApiResult.Success -> null
        }

        _uiState.update { current ->
            current.copy(
                instance = loadedInstance ?: current.instance,
                liveState = (stateRes as? ApiResult.Success)?.data
                    ?: loadedInstance?.state
                    ?: current.liveState,
                instanceMetrics = parsedMetrics ?: current.instanceMetrics,
                snapshots = snapshots,
                logFiles = logFiles,
                isLoading = false,
                errorMessage = nextError
            )
        }

        if (loadInitialLog && logFiles.isNotEmpty() && _uiState.value.selectedLogPath == null) {
            loadLogContent(server, project, logFiles.first())
        }
    }

    private suspend fun loadLogContent(
        server: ServerProfile,
        project: String,
        logPath: String
    ) {
        _uiState.update {
            it.copy(selectedLogPath = logPath, isLoadingLogs = true)
        }
        when (val res = apiClient.fetchInstanceLogContent(server, project, logPath)) {
            is ApiResult.Success -> {
                _uiState.update {
                    it.copy(
                        isLoadingLogs = false,
                        logContent = res.data.ifBlank { "(Archivo de log vacío)" }
                    )
                }
            }
            is ApiResult.TrustError -> {
                _uiState.update {
                    it.copy(
                        isLoadingLogs = false,
                        logContent = "Error TLS: huella cambiada (${res.certInfo.formattedFingerprint})"
                    )
                }
            }
            is ApiResult.Error -> {
                _uiState.update {
                    it.copy(
                        isLoadingLogs = false,
                        logContent = "No se pudo leer el log: ${res.message}"
                    )
                }
            }
        }
    }
}
