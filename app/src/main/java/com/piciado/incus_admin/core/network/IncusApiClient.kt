package com.piciado.incus_admin.core.network

import android.util.Log
import com.piciado.incus_admin.core.model.ServerCertInfo
import com.piciado.incus_admin.core.model.ServerProfile
import com.piciado.incus_admin.core.security.findServerTrustException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed interface ProbeResult {
    data class Success(val serverInfo: IncusServerInfo) : ProbeResult
    data class NeedsTrustApproval(val certInfo: ServerCertInfo) : ProbeResult
    data class FingerprintMismatch(val certInfo: ServerCertInfo) : ProbeResult
    data class Error(val message: String) : ProbeResult
}

sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class TrustError(val certInfo: ServerCertInfo, val isMismatch: Boolean) : ApiResult<Nothing>
    data class Error(val message: String) : ApiResult<Nothing>
}

class IncusApiClient(
    private val clientFactory: IncusHttpClientFactory
) {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun probeServer(
        baseUrl: String,
        pinnedFingerprintHex: String?,
        clientCertAlias: String?
    ): ProbeResult = withContext(Dispatchers.IO) {
        val cleanUrl = baseUrl.trimEnd('/')
        val client = clientFactory.createClient(pinnedFingerprintHex, clientCertAlias)
        val request = Request.Builder()
            .url("$cleanUrl/1.0")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    val err = parseIncusError(body) ?: "HTTP ${response.code}"
                    Log.e(TAG, "probeServer failed ($cleanUrl): $err")
                    return@withContext ProbeResult.Error(err)
                }
                val parsed = json.decodeFromString<IncusResponse<IncusServerInfo>>(body)
                val info = parsed.metadata
                    ?: return@withContext ProbeResult.Error("Respuesta vacía de /1.0")
                ProbeResult.Success(info)
            }
        } catch (t: Throwable) {
            val trustEx = t.findServerTrustException()
            if (trustEx != null) {
                if (trustEx.isMismatch) {
                    ProbeResult.FingerprintMismatch(trustEx.certInfo)
                } else {
                    ProbeResult.NeedsTrustApproval(trustEx.certInfo)
                }
            } else {
                Log.e(TAG, "probeServer exception ($cleanUrl)", t)
                ProbeResult.Error(t.localizedMessage ?: t::class.simpleName.orEmpty())
            }
        }
    }

    suspend fun enrollWithTrustToken(
        baseUrl: String,
        pinnedFingerprintHex: String,
        clientCertAlias: String,
        clientName: String,
        trustToken: String
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val cleanUrl = baseUrl.trimEnd('/')
        val client = clientFactory.createClient(pinnedFingerprintHex, clientCertAlias)
        val payload = json.encodeToString(
            IncusCertificatePost(
                type = "client",
                name = clientName,
                trustToken = trustToken.trim()
            )
        )

        val request = Request.Builder()
            .url("$cleanUrl/1.0/certificates")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    val err = parseIncusError(body) ?: "HTTP ${response.code}"
                    return@withContext ApiResult.Error("No se pudo registrar el certificado: $err")
                }
                ApiResult.Success(Unit)
            }
        } catch (t: Throwable) {
            val trustEx = t.findServerTrustException()
            if (trustEx != null) {
                ApiResult.TrustError(trustEx.certInfo, trustEx.isMismatch)
            } else {
                ApiResult.Error(t.localizedMessage ?: "Error al registrar el certificado")
            }
        }
    }

    suspend fun fetchServerInfo(server: ServerProfile): ApiResult<IncusServerInfo> =
        executeJsonGet(server, "/1.0", "Respuesta vacía de /1.0")

    suspend fun fetchProjects(server: ServerProfile): ApiResult<List<IncusProject>> =
        executeJsonGet<List<IncusProject>>(server, "/1.0/projects?recursion=1")
            .let { result ->
                when (result) {
                    is ApiResult.Success -> result
                    is ApiResult.TrustError -> result
                    is ApiResult.Error -> result
                }
            }

    suspend fun fetchInstances(
        server: ServerProfile,
        project: String
    ): ApiResult<List<IncusInstance>> {
        val encodedProject = encodeSegment(project)
        return executeJsonGet(server, "/1.0/instances?project=$encodedProject&recursion=2")
    }

    suspend fun fetchInstance(
        server: ServerProfile,
        project: String,
        name: String
    ): ApiResult<IncusInstance> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        return executeJsonGet(
            server,
            "/1.0/instances/$encodedName?project=$encodedProject&recursion=1",
            "Instancia no encontrada"
        )
    }

    suspend fun fetchInstanceState(
        server: ServerProfile,
        project: String,
        name: String
    ): ApiResult<IncusInstanceState> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        return executeJsonGet(
            server,
            "/1.0/instances/$encodedName/state?project=$encodedProject",
            "Estado de instancia no disponible"
        )
    }

    suspend fun fetchMetrics(
        server: ServerProfile,
        target: String? = null
    ): ApiResult<Map<InstanceMetricKey, InstanceMetrics>> = withContext(Dispatchers.IO) {
        val client = clientFactory.createClient(server.serverFingerprintSha256, server.certAlias)
        val cleanTarget = target?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals("none", ignoreCase = true)
        }
        val pathAndQuery = if (cleanTarget != null) {
            "/1.0/metrics?target=${encodeSegment(cleanTarget)}"
        } else {
            "/1.0/metrics"
        }
        val url = "${server.baseUrl.trimEnd('/')}$pathAndQuery"
        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    val err = parseIncusError(body) ?: "HTTP ${response.code}"
                    return@withContext ApiResult.Error(err)
                }
                ApiResult.Success(IncusMetricsParser.parse(body))
            }
        } catch (t: Throwable) {
            Log.e(TAG, "GET $pathAndQuery failed", t)
            mapThrowable(t, "Error al obtener métricas")
        }
    }

    suspend fun performInstanceAction(
        server: ServerProfile,
        project: String,
        name: String,
        action: String,
        force: Boolean = false,
        timeout: Int = 30
    ): ApiResult<Unit> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        val payload = json.encodeToString(
            IncusInstanceStateAction(
                action = action,
                timeout = timeout,
                force = force,
                stateful = false
            )
        )
        return executeAsyncMutation(
            server = server,
            method = "PUT",
            pathAndQuery = "/1.0/instances/$encodedName/state?project=$encodedProject",
            body = payload.toRequestBody(jsonMediaType)
        )
    }

    suspend fun fetchSnapshots(
        server: ServerProfile,
        project: String,
        name: String
    ): ApiResult<List<IncusSnapshot>> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        return executeJsonGet(
            server,
            "/1.0/instances/$encodedName/snapshots?project=$encodedProject&recursion=1"
        )
    }

    suspend fun createSnapshot(
        server: ServerProfile,
        project: String,
        name: String,
        snapshotName: String,
        stateful: Boolean
    ): ApiResult<Unit> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        val payload = json.encodeToString(
            IncusSnapshotCreateRequest(
                name = snapshotName.trim(),
                stateful = stateful
            )
        )
        return executeAsyncMutation(
            server = server,
            method = "POST",
            pathAndQuery = "/1.0/instances/$encodedName/snapshots?project=$encodedProject",
            body = payload.toRequestBody(jsonMediaType)
        )
    }

    suspend fun restoreSnapshot(
        server: ServerProfile,
        project: String,
        name: String,
        snapshotName: String
    ): ApiResult<Unit> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        val payload = json.encodeToString(
            IncusInstanceRestoreRequest(
                restore = snapshotName,
                stateful = false
            )
        )
        return executeAsyncMutation(
            server = server,
            method = "PUT",
            pathAndQuery = "/1.0/instances/$encodedName?project=$encodedProject",
            body = payload.toRequestBody(jsonMediaType)
        )
    }

    suspend fun deleteSnapshot(
        server: ServerProfile,
        project: String,
        name: String,
        snapshotName: String
    ): ApiResult<Unit> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        val encodedSnap = encodeSegment(snapshotName)
        return executeAsyncMutation(
            server = server,
            method = "DELETE",
            pathAndQuery = "/1.0/instances/$encodedName/snapshots/$encodedSnap?project=$encodedProject",
            body = null
        )
    }

    suspend fun fetchInstanceLogFiles(
        server: ServerProfile,
        project: String,
        name: String
    ): ApiResult<List<String>> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        return executeJsonGet(
            server,
            "/1.0/instances/$encodedName/logs?project=$encodedProject"
        )
    }

    suspend fun fetchInstanceLogContent(
        server: ServerProfile,
        project: String,
        logPath: String
    ): ApiResult<String> = withContext(Dispatchers.IO) {
        val client = clientFactory.createClient(server.serverFingerprintSha256, server.certAlias)
        val cleanBase = server.baseUrl.trimEnd('/')
        val normalizedPath = if (logPath.startsWith("/")) logPath else "/$logPath"
        val separator = if ('?' in normalizedPath) "&" else "?"
        val url = "$cleanBase$normalizedPath${separator}project=${encodeSegment(project)}"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    val err = parseIncusError(body) ?: "HTTP ${response.code}"
                    return@withContext ApiResult.Error(err)
                }
                ApiResult.Success(body)
            }
        } catch (t: Throwable) {
            mapThrowable(t, "Error al obtener log")
        }
    }

    suspend fun fetchOperations(
        server: ServerProfile,
        project: String
    ): ApiResult<List<IncusOperation>> {
        val encodedProject = encodeSegment(project)
        return when (
            val res = executeJsonGet<Map<String, List<IncusOperation>>>(
                server,
                "/1.0/operations?project=$encodedProject&recursion=1"
            )
        ) {
            is ApiResult.Success -> {
                val flattened = res.data.values
                    .flatten()
                    .sortedByDescending { it.updatedAt.ifBlank { it.createdAt } }
                ApiResult.Success(flattened)
            }
            is ApiResult.TrustError -> res
            is ApiResult.Error -> res
        }
    }

    fun openEventsWebSocket(
        server: ServerProfile,
        listener: WebSocketListener
    ): WebSocket {
        val baseClient = clientFactory.createClient(server.serverFingerprintSha256, server.certAlias)
        val wsClient = baseClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
        val url = "${server.baseUrl.trimEnd('/')}/1.0/events?type=operation,lifecycle&all-projects=true"
        val request = Request.Builder().url(url).build()
        return wsClient.newWebSocket(request, listener)
    }

    suspend fun startExecSession(
        server: ServerProfile,
        project: String,
        name: String,
        command: List<String>,
        width: Int = 80,
        height: Int = 24
    ): ApiResult<IncusWebsocketSessionInfo> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        val payload = json.encodeToString(
            IncusInstanceExecPost(
                command = command,
                waitForWebsocket = true,
                interactive = true,
                environment = mapOf("TERM" to "xterm-256color"),
                width = width,
                height = height
            )
        )
        return createWebsocketOperation(
            server = server,
            pathAndQuery = "/1.0/instances/$encodedName/exec?project=$encodedProject",
            payloadJson = payload
        )
    }

    suspend fun startConsoleSession(
        server: ServerProfile,
        project: String,
        name: String,
        type: String,
        width: Int = 80,
        height: Int = 24,
        force: Boolean = true
    ): ApiResult<IncusWebsocketSessionInfo> {
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        val payload = json.encodeToString(
            IncusInstanceConsolePost(
                type = type,
                width = if (type == "vga") 0 else width,
                height = if (type == "vga") 0 else height,
                force = force
            )
        )
        return createWebsocketOperation(
            server = server,
            pathAndQuery = "/1.0/instances/$encodedName/console?project=$encodedProject",
            payloadJson = payload
        )
    }

    fun openOperationWebSocket(
        server: ServerProfile,
        operationId: String,
        secret: String,
        listener: WebSocketListener
    ): WebSocket {
        val baseClient = clientFactory.createClient(server.serverFingerprintSha256, server.certAlias)
        val wsClient = baseClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        val url = "${server.baseUrl.trimEnd('/')}/1.0/operations/${encodeSegment(operationId)}/websocket?secret=${encodeSegment(secret)}"
        val request = Request.Builder().url(url).build()
        return wsClient.newWebSocket(request, listener)
    }

    suspend fun fetchVgaScreenshot(
        server: ServerProfile,
        project: String,
        name: String
    ): ApiResult<ByteArray> = withContext(Dispatchers.IO) {
        val client = clientFactory.createClient(server.serverFingerprintSha256, server.certAlias)
        val encodedProject = encodeSegment(project)
        val encodedName = encodeSegment(name)
        val url = "${server.baseUrl.trimEnd('/')}/1.0/instances/$encodedName/console?type=vga&project=$encodedProject"
        val request = Request.Builder().url(url).get().build()

        try {
            client.newCall(request).execute().use { response ->
                val bytes = response.body.bytes()
                if (!response.isSuccessful) {
                    val err = parseIncusError(bytes.decodeToString()) ?: "HTTP ${response.code}"
                    return@withContext ApiResult.Error(err)
                }
                ApiResult.Success(bytes)
            }
        } catch (t: Throwable) {
            mapThrowable(t, "Error al obtener captura VGA")
        }
    }

    private suspend fun createWebsocketOperation(
        server: ServerProfile,
        pathAndQuery: String,
        payloadJson: String
    ): ApiResult<IncusWebsocketSessionInfo> = withContext(Dispatchers.IO) {
        val client = clientFactory.createClient(server.serverFingerprintSha256, server.certAlias)
        val url = "${server.baseUrl.trimEnd('/')}$pathAndQuery"
        val request = Request.Builder()
            .url(url)
            .post(payloadJson.toRequestBody(jsonMediaType))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    val err = parseIncusError(body) ?: "HTTP ${response.code}"
                    return@withContext ApiResult.Error(err)
                }
                val parsed = json.decodeFromString<IncusResponse<IncusOperation>>(body)
                val op = parsed.metadata
                    ?: return@withContext ApiResult.Error("Respuesta vacía al abrir sesión interactiva")
                val opId = op.id.ifBlank {
                    parsed.operation.substringAfterLast('/').substringBefore('?')
                }
                val fdsObj = op.metadata?.get("fds")?.jsonObject
                val dataSecret = fdsObj?.get("0")?.jsonPrimitive?.contentOrNull
                val controlSecret = fdsObj?.get("control")?.jsonPrimitive?.contentOrNull

                if (opId.isBlank() || dataSecret.isNullOrBlank()) {
                    return@withContext ApiResult.Error("Incus no devolvió credenciales WebSocket válidas")
                }
                ApiResult.Success(
                    IncusWebsocketSessionInfo(
                        operationId = opId,
                        dataSecret = dataSecret,
                        controlSecret = controlSecret
                    )
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "POST $pathAndQuery failed", t)
            mapThrowable(t, "Error iniciando sesión WebSocket")
        }
    }

    private suspend inline fun <reified T> executeJsonGet(
        server: ServerProfile,
        pathAndQuery: String,
        emptyMessage: String = "Respuesta vacía de Incus"
    ): ApiResult<T> = withContext(Dispatchers.IO) {
        val client = clientFactory.createClient(server.serverFingerprintSha256, server.certAlias)
        val url = "${server.baseUrl.trimEnd('/')}$pathAndQuery"
        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    val err = parseIncusError(body) ?: "HTTP ${response.code}"
                    return@withContext ApiResult.Error(err)
                }
                val parsed = json.decodeFromString<IncusResponse<T>>(body)
                val metadata = parsed.metadata
                    ?: return@withContext ApiResult.Error(emptyMessage)
                ApiResult.Success(metadata)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "GET $pathAndQuery failed", t)
            mapThrowable(t, "Error de conexión")
        }
    }

    private suspend fun executeAsyncMutation(
        server: ServerProfile,
        method: String,
        pathAndQuery: String,
        body: RequestBody?
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val client = clientFactory.createClient(server.serverFingerprintSha256, server.certAlias)
        val url = "${server.baseUrl.trimEnd('/')}$pathAndQuery"
        val request = Request.Builder()
            .url(url)
            .method(method, body)
            .build()

        try {
            val operationPath: String? = client.newCall(request).execute().use { response ->
                val respBody = response.body.string()
                if (!response.isSuccessful) {
                    val err = parseIncusError(respBody) ?: "HTTP ${response.code}"
                    return@withContext ApiResult.Error(err)
                }
                val parsed = runCatching {
                    json.decodeFromString<IncusResponse<JsonElement>>(respBody)
                }.getOrNull()

                if (parsed != null && parsed.type == "async" && parsed.operation.isNotBlank()) {
                    parsed.operation
                } else {
                    null
                }
            }

            if (operationPath != null) {
                when (val waitResult = waitForOperation(server, operationPath)) {
                    is ApiResult.Success -> ApiResult.Success(Unit)
                    is ApiResult.TrustError -> waitResult
                    is ApiResult.Error -> waitResult
                }
            } else {
                ApiResult.Success(Unit)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "$method $pathAndQuery failed", t)
            mapThrowable(t, "Error al ejecutar operación")
        }
    }

    suspend fun waitForOperation(
        server: ServerProfile,
        operationPath: String,
        timeoutSeconds: Int = 60
    ): ApiResult<IncusOperation> = withContext(Dispatchers.IO) {
        val baseClient = clientFactory.createClient(server.serverFingerprintSha256, server.certAlias)
        val waitClient = baseClient.newBuilder()
            .readTimeout((timeoutSeconds + 15).toLong(), TimeUnit.SECONDS)
            .build()

        val waitUrl = buildOperationWaitUrl(server.baseUrl, operationPath, timeoutSeconds)
        val request = Request.Builder()
            .url(waitUrl)
            .get()
            .build()

        try {
            waitClient.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    val err = parseIncusError(body) ?: "HTTP ${response.code}"
                    return@withContext ApiResult.Error(err)
                }
                val parsed = json.decodeFromString<IncusResponse<IncusOperation>>(body)
                val op = parsed.metadata
                    ?: return@withContext ApiResult.Error("Respuesta vacía de operación")
                if (op.err.isNotBlank() || (op.statusCode != 0 && op.statusCode != 200)) {
                    val msg = op.err.ifBlank { "Operación fallida (${op.status}: ${op.statusCode})" }
                    return@withContext ApiResult.Error(msg)
                }
                ApiResult.Success(op)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "waitForOperation $operationPath failed", t)
            mapThrowable(t, "Error esperando operación")
        }
    }

    private fun buildOperationWaitUrl(
        baseUrl: String,
        operationPath: String,
        timeoutSeconds: Int
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val cleanOp = operationPath.trim()
        val rawPath = cleanOp.substringBefore('?')
        val query = cleanOp.substringAfter('?', missingDelimiterValue = "")
        val basePath = if (rawPath.startsWith("http://") || rawPath.startsWith("https://")) {
            rawPath.trimEnd('/')
        } else {
            val rel = if (rawPath.startsWith("/")) rawPath else "/$rawPath"
            "$cleanBase${rel.trimEnd('/')}"
        }
        val waitBase = if (basePath.endsWith("/wait")) basePath else "$basePath/wait"
        return if (query.isBlank()) {
            "$waitBase?timeout=$timeoutSeconds"
        } else {
            "$waitBase?$query&timeout=$timeoutSeconds"
        }
    }

    private fun mapThrowable(t: Throwable, fallback: String): ApiResult<Nothing> {
        val trustEx = t.findServerTrustException()
        return if (trustEx != null) {
            ApiResult.TrustError(trustEx.certInfo, trustEx.isMismatch)
        } else {
            ApiResult.Error(t.localizedMessage ?: fallback)
        }
    }

    private fun parseIncusError(body: String): String? {
        if (body.isBlank()) return null
        return runCatching {
            val generic = json.decodeFromString<IncusResponse<JsonElement>>(body)
            generic.error.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun encodeSegment(value: String): String {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }

    companion object {
        private const val TAG = "IncusApiClient"
    }
}
