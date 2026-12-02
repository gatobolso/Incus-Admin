package com.piciado.incus_admin.feature.workspace

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.piciado.incus_admin.core.AppContainer
import com.piciado.incus_admin.core.model.ServerProfile
import com.piciado.incus_admin.core.network.ApiResult
import com.piciado.incus_admin.core.network.EventsConnectionState
import com.piciado.incus_admin.core.network.IncusEventMessage
import com.piciado.incus_admin.core.network.IncusInstance
import com.piciado.incus_admin.core.network.IncusOperation
import com.piciado.incus_admin.core.network.IncusProject
import com.piciado.incus_admin.core.network.IncusServerInfo
import com.piciado.incus_admin.core.network.InstanceMetrics
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class WorkspaceTab(val label: String) {
    INSTANCES("Instancias"),
    STORAGE("Almacenamiento"),
    NETWORK("Red"),
    ACTIVITY("Actividad")
}

enum class InstanceFilter(val label: String) {
    ALL("Todas"),
    VMS("VMs"),
    CONTAINERS("Contenedores"),
    RUNNING("Activas"),
    STOPPED("Detenidas")
}

data class ServerWorkspaceUiState(
    val server: ServerProfile? = null,
    val serverInfo: IncusServerInfo? = null,
    val projects: List<IncusProject> = emptyList(),
    val selectedProject: String = "default",
    val instances: List<IncusInstance> = emptyList(),
    val instanceMetrics: Map<String, InstanceMetrics> = emptyMap(),
    val operations: List<IncusOperation> = emptyList(),
    val recentEvents: List<IncusEventMessage> = emptyList(),
    val eventsState: EventsConnectionState = EventsConnectionState.DISCONNECTED,
    val selectedTab: WorkspaceTab = WorkspaceTab.INSTANCES,
    val searchQuery: String = "",
    val selectedFilter: InstanceFilter = InstanceFilter.ALL,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val busyInstances: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val snackbarMessage: String? = null
) {
    val filteredInstances: List<IncusInstance>
        get() {
            val q = searchQuery.trim().lowercase()
            return instances
                .filter { inst ->
                    val matchesFilter = when (selectedFilter) {
                        InstanceFilter.ALL -> true
                        InstanceFilter.VMS -> inst.isVm
                        InstanceFilter.CONTAINERS -> !inst.isVm
                        InstanceFilter.RUNNING -> inst.isRunning
                        InstanceFilter.STOPPED -> !inst.isRunning
                    }
                    val matchesSearch = q.isEmpty() ||
                        inst.name.lowercase().contains(q) ||
                        inst.description.lowercase().contains(q) ||
                        inst.location.lowercase().contains(q) ||
                        inst.primaryIps().any { it.lowercase().contains(q) }
                    matchesFilter && matchesSearch
                }
                .sortedWith(
                    compareByDescending<IncusInstance> { it.isRunning }
                        .thenBy { it.name.lowercase() }
                )
        }
}

class ServerWorkspaceViewModel(application: Application) : AndroidViewModel(application) {

    private val container = AppContainer.get(application)
    private val repository = container.serverRepository
    private val apiClient = container.apiClient
    private val eventsManager = container.eventsManager

    private val _uiState = MutableStateFlow(ServerWorkspaceUiState())
    val uiState: StateFlow<ServerWorkspaceUiState> = _uiState.asStateFlow()

    private var boundServerId: String? = null
    private var debouncedRefreshJob: Job? = null

    init {
        viewModelScope.launch {
            eventsManager.connectionState.collect { connState ->
                _uiState.update { it.copy(eventsState = connState) }
            }
        }
        viewModelScope.launch {
            eventsManager.recentEvents.collect { events ->
                _uiState.update { it.copy(recentEvents = events) }
            }
        }
        viewModelScope.launch {
            eventsManager.events.collect { event ->
                val state = _uiState.value
                if (state.server == null) return@collect
                if (event.project.isBlank() || event.project == state.selectedProject) {
                    scheduleLiveRefresh()
                }
            }
        }
    }

    fun bindServer(serverId: String) {
        if (boundServerId == serverId && _uiState.value.server != null) {
            return
        }
        boundServerId = serverId
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val profile = repository.getServer(serverId)
            if (profile == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "No se encontró el servidor guardado."
                    )
                }
                return@launch
            }
            repository.setActiveServer(serverId)
            _uiState.update {
                it.copy(
                    server = profile,
                    selectedProject = profile.defaultProject.ifBlank { "default" }
                )
            }
            eventsManager.ensureConnected(profile)
            loadInitialData(profile)
        }
    }

    fun selectTab(tab: WorkspaceTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectFilter(filter: InstanceFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun selectProject(projectName: String) {
        val server = _uiState.value.server ?: return
        if (projectName == _uiState.value.selectedProject) return
        _uiState.update {
            it.copy(
                selectedProject = projectName,
                isRefreshing = true,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            refreshProjectData(server, projectName, showRefreshing = true)
        }
    }

    fun refresh(silent: Boolean = false) {
        val state = _uiState.value
        val server = state.server ?: return
        viewModelScope.launch {
            if (!silent) {
                _uiState.update { it.copy(isRefreshing = true, errorMessage = null) }
            }
            refreshProjectData(server, state.selectedProject, showRefreshing = !silent)
        }
    }

    fun reconnectEvents() {
        eventsManager.reconnectNow()
    }

    fun performInstanceAction(
        instanceName: String,
        action: String,
        force: Boolean = false
    ) {
        val state = _uiState.value
        val server = state.server ?: return
        val project = state.selectedProject

        viewModelScope.launch {
            _uiState.update {
                it.copy(busyInstances = it.busyInstances + instanceName)
            }
            val result = apiClient.performInstanceAction(
                server = server,
                project = project,
                name = instanceName,
                action = action,
                force = force
            )
            _uiState.update {
                it.copy(busyInstances = it.busyInstances - instanceName)
            }
            when (result) {
                is ApiResult.Success -> {
                    val label = when {
                        action == "start" -> "Instancia $instanceName iniciada"
                        action == "stop" && force -> "Instancia $instanceName detenida (forzado)"
                        action == "stop" -> "Instancia $instanceName detenida"
                        action == "restart" -> "Instancia $instanceName reiniciada"
                        action == "freeze" -> "Instancia $instanceName congelada"
                        action == "unfreeze" -> "Instancia $instanceName reanudada"
                        else -> "Acción '$action' completada en $instanceName"
                    }
                    _uiState.update { it.copy(snackbarMessage = label) }
                    refreshProjectData(server, project, showRefreshing = false)
                }
                is ApiResult.TrustError -> {
                    _uiState.update {
                        it.copy(errorMessage = "Huella TLS del servidor cambiada (${result.certInfo.formattedFingerprint}).")
                    }
                }
                is ApiResult.Error -> {
                    _uiState.update {
                        it.copy(snackbarMessage = "Error en $instanceName: ${result.message}")
                    }
                }
            }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun scheduleLiveRefresh() {
        debouncedRefreshJob?.cancel()
        debouncedRefreshJob = viewModelScope.launch {
            delay(450)
            val state = _uiState.value
            val server = state.server ?: return@launch
            refreshProjectData(server, state.selectedProject, showRefreshing = false)
        }
    }

    private suspend fun loadInitialData(server: ServerProfile) = coroutineScope {
        val infoDeferred = async { apiClient.fetchServerInfo(server) }
        val projectsDeferred = async { apiClient.fetchProjects(server) }

        val infoRes = infoDeferred.await()
        val projectsRes = projectsDeferred.await()

        val projects = (projectsRes as? ApiResult.Success)?.data.orEmpty()
        val currentSelected = _uiState.value.selectedProject
        val effectiveProject = when {
            projects.any { it.name == currentSelected } -> currentSelected
            projects.isNotEmpty() -> projects.first().name
            else -> currentSelected
        }

        val initialError = when {
            infoRes is ApiResult.TrustError -> "Huella del servidor cambiada (${infoRes.certInfo.formattedFingerprint})."
            infoRes is ApiResult.Error -> infoRes.message
            projectsRes is ApiResult.Error -> projectsRes.message
            else -> null
        }

        _uiState.update {
            it.copy(
                serverInfo = (infoRes as? ApiResult.Success)?.data ?: it.serverInfo,
                projects = projects,
                selectedProject = effectiveProject,
                errorMessage = initialError
            )
        }

        refreshProjectData(server, effectiveProject, showRefreshing = false)
        _uiState.update { it.copy(isLoading = false) }
    }

    private suspend fun refreshProjectData(
        server: ServerProfile,
        project: String,
        showRefreshing: Boolean
    ) = coroutineScope {
        val isClustered = _uiState.value.serverInfo?.environment?.serverClustered == true
        val instancesDeferred = async { apiClient.fetchInstances(server, project) }
        val opsDeferred = async { apiClient.fetchOperations(server, project) }
        val singleMetricsDeferred = if (!isClustered) {
            async { apiClient.fetchMetrics(server, target = null) }
        } else {
            null
        }

        val instancesRes = instancesDeferred.await()
        val opsRes = opsDeferred.await()
        val rawSingleMetrics = (singleMetricsDeferred?.await() as? ApiResult.Success)?.data

        val instances = (instancesRes as? ApiResult.Success)?.data
        val nextMetrics: Map<String, InstanceMetrics>? = if (instances != null) {
            val clusterTargets = instances
                .map { it.location.trim() }
                .filter { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
                .distinct()
            if (clusterTargets.isNotEmpty()) {
                val perNodeMaps = clusterTargets.map { target ->
                    async {
                        (apiClient.fetchMetrics(server, target) as? ApiResult.Success)?.data.orEmpty()
                    }
                }.awaitAll()
                buildMap {
                    perNodeMaps.forEach { map ->
                        map.forEach { (key, value) ->
                            if (key.project == project) put(key.name, value)
                        }
                    }
                }
            } else {
                rawSingleMetrics
                    ?.filterKeys { it.project == project }
                    ?.mapKeys { it.key.name }
            }
        } else {
            null
        }

        _uiState.update { current ->
            val nextError = when (instancesRes) {
                is ApiResult.TrustError -> "Huella TLS cambiada (${instancesRes.certInfo.formattedFingerprint})."
                is ApiResult.Error -> instancesRes.message
                is ApiResult.Success -> null
            }
            current.copy(
                instances = instances ?: current.instances,
                instanceMetrics = nextMetrics ?: current.instanceMetrics,
                operations = (opsRes as? ApiResult.Success)?.data ?: current.operations,
                isRefreshing = if (showRefreshing) false else current.isRefreshing,
                errorMessage = nextError
            )
        }
    }
}
