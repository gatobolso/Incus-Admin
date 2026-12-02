package com.piciado.incus_admin.core.network

import android.util.Log
import com.piciado.incus_admin.core.model.ServerProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

enum class EventsConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

class IncusEventsManager(
    private val apiClient: IncusApiClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionState = MutableStateFlow(EventsConnectionState.DISCONNECTED)
    val connectionState: StateFlow<EventsConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<IncusEventMessage>(extraBufferCapacity = 64)
    val events: SharedFlow<IncusEventMessage> = _events.asSharedFlow()

    private val _recentEvents = MutableStateFlow<List<IncusEventMessage>>(emptyList())
    val recentEvents: StateFlow<List<IncusEventMessage>> = _recentEvents.asStateFlow()

    private var activeServer: ServerProfile? = null
    private var activeSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempt = 0
    private var generation = 0L

    @Synchronized
    fun ensureConnected(server: ServerProfile) {
        val current = activeServer
        if (current?.id == server.id &&
            current.baseUrl == server.baseUrl &&
            current.serverFingerprintSha256 == server.serverFingerprintSha256 &&
            activeSocket != null &&
            _connectionState.value != EventsConnectionState.DISCONNECTED
        ) {
            return
        }

        val serverChanged = current?.id != server.id
        activeServer = server
        reconnectAttempt = 0
        if (serverChanged) {
            _recentEvents.value = emptyList()
        }
        connectInternal(server)
    }

    @Synchronized
    fun reconnectNow() {
        val server = activeServer ?: return
        reconnectAttempt = 0
        connectInternal(server)
    }

    @Synchronized
    fun disconnect() {
        generation++
        activeServer = null
        reconnectJob?.cancel()
        reconnectJob = null
        activeSocket?.close(1000, "Client closed")
        activeSocket = null
        _connectionState.value = EventsConnectionState.DISCONNECTED
    }

    @Synchronized
    private fun connectInternal(server: ServerProfile) {
        reconnectJob?.cancel()
        reconnectJob = null
        activeSocket?.cancel()
        activeSocket = null

        generation++
        val myGen = generation
        _connectionState.value = EventsConnectionState.CONNECTING

        activeSocket = apiClient.openEventsWebSocket(
            server = server,
            listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (!isCurrent(myGen)) return
                    reconnectAttempt = 0
                    _connectionState.value = EventsConnectionState.CONNECTED
                    Log.d(TAG, "WebSocket connected to ${server.baseUrl}")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (!isCurrent(myGen)) return
                    val event = runCatching {
                        apiClient.json.decodeFromString<IncusEventMessage>(text)
                    }.getOrNull() ?: return
                    _events.tryEmit(event)
                    _recentEvents.value = (listOf(event) + _recentEvents.value).take(MAX_RECENT_EVENTS)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!isCurrent(myGen)) return
                    handleDisconnect(myGen)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!isCurrent(myGen)) return
                    Log.w(TAG, "WebSocket failure: ${t.message}")
                    handleDisconnect(myGen)
                }
            }
        )
    }

    @Synchronized
    private fun isCurrent(gen: Long): Boolean = gen == generation

    @Synchronized
    private fun handleDisconnect(gen: Long) {
        if (gen != generation) return
        activeSocket = null
        _connectionState.value = EventsConnectionState.DISCONNECTED
        val server = activeServer ?: return

        reconnectAttempt++
        val delayMs = (2000L shl (reconnectAttempt - 1).coerceAtMost(3)).coerceAtMost(15_000L)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            synchronized(this@IncusEventsManager) {
                if (gen == generation && activeServer?.id == server.id) {
                    connectInternal(server)
                }
            }
        }
    }

    companion object {
        private const val TAG = "IncusEventsManager"
        private const val MAX_RECENT_EVENTS = 50
    }
}
