package com.piciado.incus_admin.feature.console

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.piciado.incus_admin.core.AppContainer
import com.piciado.incus_admin.core.model.ServerProfile
import com.piciado.incus_admin.core.network.ApiResult
import com.piciado.incus_admin.core.network.IncusControlMessage
import com.piciado.incus_admin.core.network.LocalAssetWsProxy
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

enum class ConsoleMode(val label: String, val routeArg: String) {
    TERMINAL("Terminal", "terminal"),
    TEXT_CONSOLE("Consola texto", "console"),
    VGA_CONSOLE("Consola gráfica", "vga");

    companion object {
        fun fromRouteArg(arg: String?): ConsoleMode {
            return entries.firstOrNull { it.routeArg.equals(arg, ignoreCase = true) } ?: TERMINAL
        }
    }
}

enum class ConsoleConnectionStatus {
    CONNECTING,
    CONNECTED,
    CLOSED,
    ERROR
}

data class ConsoleUiState(
    val server: ServerProfile? = null,
    val project: String = "default",
    val instanceName: String = "",
    val isVm: Boolean = false,
    val mode: ConsoleMode = ConsoleMode.TERMINAL,
    val status: ConsoleConnectionStatus = ConsoleConnectionStatus.CONNECTING,
    val pageUrl: String? = null,
    val shellCommand: String = DEFAULT_SHELL_COMMAND,
    val errorMessage: String? = null,
    val statusNote: String? = null,
    val vgaScreenshotBytes: ByteArray? = null,
    val isLoadingScreenshot: Boolean = false
) {
    companion object {
        const val DEFAULT_SHELL_COMMAND =
            "/bin/sh -c 'if command -v bash >/dev/null 2>&1; then exec bash -l; else exec sh -l; fi'"
    }
}

class ConsoleViewModel(application: Application) : AndroidViewModel(application) {

    private val container = AppContainer.get(application)
    private val repository = container.serverRepository
    private val apiClient = container.apiClient

    private val _uiState = MutableStateFlow(ConsoleUiState())
    val uiState: StateFlow<ConsoleUiState> = _uiState.asStateFlow()

    private var boundKey: String? = null
    private var sessionJob: Job? = null
    private var proxy: LocalAssetWsProxy? = null
    private var controlWs: WebSocket? = null
    private var lastCols: Int = 80
    private var lastRows: Int = 24

    fun bind(
        serverId: String,
        project: String,
        instanceName: String,
        isVm: Boolean,
        initialMode: ConsoleMode
    ) {
        val key = "$serverId|$project|$instanceName"
        if (boundKey == key && _uiState.value.server != null) return
        boundKey = key

        val effectiveMode = if (!isVm && initialMode == ConsoleMode.VGA_CONSOLE) {
            ConsoleMode.TERMINAL
        } else {
            initialMode
        }

        viewModelScope.launch {
            val server = repository.getServer(serverId)
            if (server == null) {
                _uiState.update {
                    it.copy(
                        project = project,
                        instanceName = instanceName,
                        isVm = isVm,
                        mode = effectiveMode,
                        status = ConsoleConnectionStatus.ERROR,
                        errorMessage = "No se encontró el servidor guardado."
                    )
                }
                return@launch
            }
            _uiState.update {
                it.copy(
                    server = server,
                    project = project,
                    instanceName = instanceName,
                    isVm = isVm,
                    mode = effectiveMode
                )
            }
            startSession()
        }
    }

    fun switchMode(mode: ConsoleMode) {
        val current = _uiState.value
        if (!current.isVm && mode == ConsoleMode.VGA_CONSOLE) return
        if (current.mode == mode && current.pageUrl != null &&
            current.status == ConsoleConnectionStatus.CONNECTED
        ) {
            return
        }
        _uiState.update { it.copy(mode = mode, errorMessage = null, statusNote = null) }
        startSession()
    }

    fun updateShellCommand(command: String) {
        val trimmed = command.trim().ifBlank { ConsoleUiState.DEFAULT_SHELL_COMMAND }
        _uiState.update { it.copy(shellCommand = trimmed, mode = ConsoleMode.TERMINAL) }
        startSession()
    }

    fun reconnect() {
        startSession()
    }

    fun sendResize(cols: Int, rows: Int) {
        if (cols <= 0 || rows <= 0) return
        lastCols = cols
        lastRows = rows
        if (_uiState.value.mode == ConsoleMode.VGA_CONSOLE) return
        val ws = controlWs ?: return
        val payload = apiClient.json.encodeToString(
            IncusControlMessage(
                command = "window-resize",
                args = mapOf("width" to cols.toString(), "height" to rows.toString())
            )
        )
        ws.send(payload)
    }

    fun onWebViewStatus(state: String, message: String) {
        when (state.lowercase()) {
            "connected" -> _uiState.update {
                it.copy(
                    status = ConsoleConnectionStatus.CONNECTED,
                    errorMessage = null,
                    statusNote = null
                )
            }
            "connecting" -> _uiState.update {
                it.copy(status = ConsoleConnectionStatus.CONNECTING)
            }
            "closed" -> _uiState.update {
                it.copy(
                    status = ConsoleConnectionStatus.CLOSED,
                    statusNote = message.takeIf { m -> m.isNotBlank() } ?: "Sesión cerrada"
                )
            }
            "error" -> _uiState.update {
                it.copy(
                    status = ConsoleConnectionStatus.ERROR,
                    errorMessage = message.ifBlank { "Error de conexión en consola" }
                )
            }
        }
    }

    fun captureVgaScreenshot() {
        val state = _uiState.value
        val server = state.server ?: return
        if (!state.isVm) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingScreenshot = true) }
            when (val res = apiClient.fetchVgaScreenshot(server, state.project, state.instanceName)) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(isLoadingScreenshot = false, vgaScreenshotBytes = res.data)
                    }
                }
                is ApiResult.TrustError -> {
                    _uiState.update {
                        it.copy(
                            isLoadingScreenshot = false,
                            errorMessage = "Huella TLS cambiada (${res.certInfo.formattedFingerprint})."
                        )
                    }
                }
                is ApiResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingScreenshot = false,
                            errorMessage = "No se pudo obtener captura VGA: ${res.message}"
                        )
                    }
                }
            }
        }
    }

    fun dismissVgaScreenshot() {
        _uiState.update { it.copy(vgaScreenshotBytes = null) }
    }

    private fun startSession() {
        val state = _uiState.value
        val server = state.server ?: return

        sessionJob?.cancel()
        teardownSession()

        _uiState.update {
            it.copy(
                status = ConsoleConnectionStatus.CONNECTING,
                pageUrl = null,
                errorMessage = null,
                statusNote = null
            )
        }

        sessionJob = viewModelScope.launch {
            val sessionResult = when (state.mode) {
                ConsoleMode.TERMINAL -> apiClient.startExecSession(
                    server = server,
                    project = state.project,
                    name = state.instanceName,
                    command = parseCommandLine(state.shellCommand),
                    width = lastCols,
                    height = lastRows
                )
                ConsoleMode.TEXT_CONSOLE -> apiClient.startConsoleSession(
                    server = server,
                    project = state.project,
                    name = state.instanceName,
                    type = "console",
                    width = lastCols,
                    height = lastRows,
                    force = true
                )
                ConsoleMode.VGA_CONSOLE -> apiClient.startConsoleSession(
                    server = server,
                    project = state.project,
                    name = state.instanceName,
                    type = "vga",
                    width = 0,
                    height = 0,
                    force = true
                )
            }

            when (sessionResult) {
                is ApiResult.TrustError -> {
                    _uiState.update {
                        it.copy(
                            status = ConsoleConnectionStatus.ERROR,
                            errorMessage = "Huella TLS cambiada (${sessionResult.certInfo.formattedFingerprint})."
                        )
                    }
                }
                is ApiResult.Error -> {
                    val hint = if (state.mode == ConsoleMode.TERMINAL && state.isVm) {
                        "\n\nNota: Para Terminal (exec) en una VM debe estar ejecutándose el agente de Incus dentro de la VM. Prueba 'Consola texto' o 'Consola gráfica' si no tiene agente."
                    } else {
                        ""
                    }
                    _uiState.update {
                        it.copy(
                            status = ConsoleConnectionStatus.ERROR,
                            errorMessage = "${sessionResult.message}$hint"
                        )
                    }
                }
                is ApiResult.Success -> {
                    val info = sessionResult.data
                    openControlSocket(server, info.operationId, info.controlSecret)

                    val localProxy = LocalAssetWsProxy(
                        context = getApplication(),
                        apiClient = apiClient,
                        server = server,
                        operationId = info.operationId,
                        dataSecret = info.dataSecret,
                        onUpstreamOpened = {
                            if (state.mode != ConsoleMode.VGA_CONSOLE) {
                                _uiState.update { it.copy(status = ConsoleConnectionStatus.CONNECTED) }
                            }
                        },
                        onUpstreamClosed = { reason ->
                            _uiState.update {
                                if (it.status == ConsoleConnectionStatus.ERROR) it
                                else it.copy(
                                    status = ConsoleConnectionStatus.CLOSED,
                                    statusNote = reason ?: "Sesión finalizada"
                                )
                            }
                        },
                        onUpstreamError = { msg ->
                            _uiState.update {
                                it.copy(
                                    status = ConsoleConnectionStatus.ERROR,
                                    errorMessage = msg
                                )
                            }
                        }
                    )
                    localProxy.start()
                    proxy = localProxy

                    val assetPath = if (state.mode == ConsoleMode.VGA_CONSOLE) {
                        "spice/spice.html"
                    } else {
                        "xterm/terminal.html"
                    }
                    _uiState.update {
                        it.copy(pageUrl = localProxy.buildPageUrl(assetPath))
                    }
                }
            }
        }
    }

    private fun openControlSocket(server: ServerProfile, operationId: String, controlSecret: String?) {
        if (controlSecret.isNullOrBlank()) return
        controlWs = apiClient.openOperationWebSocket(
            server = server,
            operationId = operationId,
            secret = controlSecret,
            listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    Log.d(TAG, "Control WS connected for op $operationId")
                    if (_uiState.value.mode != ConsoleMode.VGA_CONSOLE) {
                        sendResize(lastCols, lastRows)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.d(TAG, "Control WS closed/failed: ${t.message}")
                }
            }
        )
    }

    private fun parseCommandLine(cmd: String): List<String> {
        val trimmed = cmd.trim()
        return if (trimmed == ConsoleUiState.DEFAULT_SHELL_COMMAND) {
            listOf(
                "/bin/sh",
                "-c",
                "if command -v bash >/dev/null 2>&1; then exec bash -l; else exec sh -l; fi"
            )
        } else if (trimmed.contains(' ') && !trimmed.startsWith("/")) {
            listOf("/bin/sh", "-c", trimmed)
        } else if (trimmed.contains(' ')) {
            trimmed.split(Regex("\\s+"))
        } else {
            listOf(trimmed)
        }
    }

    private fun teardownSession() {
        runCatching { controlWs?.close(1000, "Session closed") }
        controlWs = null
        runCatching { proxy?.stop() }
        proxy = null
    }

    override fun onCleared() {
        super.onCleared()
        sessionJob?.cancel()
        teardownSession()
    }

    companion object {
        private const val TAG = "ConsoleViewModel"
    }
}
