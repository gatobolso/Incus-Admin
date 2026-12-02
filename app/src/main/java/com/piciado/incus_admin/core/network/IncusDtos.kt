package com.piciado.incus_admin.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class IncusResponse<T>(
    val type: String = "",
    val status: String = "",
    @SerialName("status_code") val statusCode: Int = 0,
    val operation: String = "",
    @SerialName("error_code") val errorCode: Int = 0,
    val error: String = "",
    val metadata: T? = null
)

@Serializable
data class IncusServerInfo(
    @SerialName("api_extensions") val apiExtensions: List<String> = emptyList(),
    @SerialName("api_status") val apiStatus: String = "",
    @SerialName("api_version") val apiVersion: String = "",
    val auth: String = "",
    @SerialName("auth_methods") val authMethods: List<String> = emptyList(),
    val public: Boolean = false,
    val environment: IncusEnvironment = IncusEnvironment()
)

@Serializable
data class IncusEnvironment(
    val addresses: List<String> = emptyList(),
    val architectures: List<String> = emptyList(),
    val certificate: String = "",
    @SerialName("certificate_fingerprint") val certificateFingerprint: String = "",
    val driver: String = "",
    @SerialName("driver_version") val driverVersion: String = "",
    val kernel: String = "",
    @SerialName("kernel_version") val kernelVersion: String = "",
    val os_name: String = "",
    val os_version: String = "",
    val project: String = "",
    val server: String = "",
    @SerialName("server_clustered") val serverClustered: Boolean = false,
    @SerialName("server_name") val serverName: String = "",
    @SerialName("server_version") val serverVersion: String = "",
    val storage: String = ""
)

@Serializable
data class IncusCertificatePost(
    val type: String = "client",
    val name: String = "",
    @SerialName("trust_token") val trustToken: String
)

@Serializable
data class IncusProject(
    val name: String = "",
    val description: String = "",
    val config: Map<String, String> = emptyMap(),
    @SerialName("used_by") val usedBy: List<String> = emptyList()
)

@Serializable
data class IncusInstance(
    val name: String = "",
    val type: String = "container",
    val status: String = "Stopped",
    @SerialName("status_code") val statusCode: Int = 0,
    val architecture: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("last_used_at") val lastUsedAt: String = "",
    val description: String = "",
    val location: String = "",
    val ephemeral: Boolean = false,
    val stateful: Boolean = false,
    val profiles: List<String> = emptyList(),
    val config: Map<String, String> = emptyMap(),
    val devices: Map<String, Map<String, String>> = emptyMap(),
    val state: IncusInstanceState? = null,
    val snapshots: List<IncusSnapshot> = emptyList()
) {
    val isVm: Boolean get() = type.equals("virtual-machine", ignoreCase = true)
    val isRunning: Boolean get() = status.equals("Running", ignoreCase = true)
    val isFrozen: Boolean get() = status.equals("Frozen", ignoreCase = true)

    fun primaryIps(): List<String> {
        val networks = state?.network ?: return emptyList()
        return networks.entries
            .filter { (ifName, _) -> ifName != "lo" }
            .flatMap { (_, net) ->
                net.addresses
                    .filter { it.scope.equals("global", ignoreCase = true) && it.address.isNotBlank() }
                    .map { "${it.address}/${it.netmask}" }
            }
    }
}

@Serializable
data class IncusInstanceState(
    val status: String = "",
    @SerialName("status_code") val statusCode: Int = 0,
    val cpu: IncusCpuState? = null,
    val memory: IncusMemoryState? = null,
    val disk: Map<String, IncusDiskState> = emptyMap(),
    val network: Map<String, IncusNetworkState> = emptyMap(),
    val pid: Long = 0L,
    val processes: Int = 0
)

@Serializable
data class IncusCpuState(
    val usage: Long = 0L
)

@Serializable
data class IncusMemoryState(
    val usage: Long = 0L,
    @SerialName("usage_peak") val usagePeak: Long = 0L,
    val total: Long = 0L,
    @SerialName("swap_usage") val swapUsage: Long = 0L,
    @SerialName("swap_usage_peak") val swapUsagePeak: Long = 0L
)

@Serializable
data class IncusDiskState(
    val usage: Long = 0L,
    val total: Long = 0L
)

@Serializable
data class IncusNetworkState(
    val addresses: List<IncusNetworkAddress> = emptyList(),
    val counters: IncusNetworkCounters? = null,
    val hwaddr: String = "",
    @SerialName("host_name") val hostName: String = "",
    val mtu: Int = 0,
    val state: String = "",
    val type: String = ""
)

@Serializable
data class IncusNetworkAddress(
    val family: String = "",
    val address: String = "",
    val netmask: String = "",
    val scope: String = ""
)

@Serializable
data class IncusNetworkCounters(
    @SerialName("bytes_received") val bytesReceived: Long = 0L,
    @SerialName("bytes_sent") val bytesSent: Long = 0L,
    @SerialName("packets_received") val packetsReceived: Long = 0L,
    @SerialName("packets_sent") val packetsSent: Long = 0L
)

@Serializable
data class IncusInstanceStateAction(
    val action: String,
    val timeout: Int = 30,
    val force: Boolean = false,
    val stateful: Boolean = false
)

@Serializable
data class IncusSnapshot(
    val name: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("expires_at") val expiresAt: String = "",
    val stateful: Boolean = false,
    val size: Long = -1L
)

@Serializable
data class IncusSnapshotCreateRequest(
    val name: String,
    val stateful: Boolean = false
)

@Serializable
data class IncusInstanceRestoreRequest(
    val restore: String,
    val stateful: Boolean = false
)

@Serializable
data class IncusOperation(
    val id: String = "",
    @SerialName("class") val opClass: String = "",
    val description: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val status: String = "",
    @SerialName("status_code") val statusCode: Int = 0,
    val resources: Map<String, List<String>> = emptyMap(),
    val metadata: JsonObject? = null,
    @SerialName("may_cancel") val mayCancel: Boolean = false,
    val err: String = "",
    val location: String = ""
)

@Serializable
data class IncusEventMessage(
    val type: String = "",
    val timestamp: String = "",
    val project: String = "",
    val location: String = "",
    val metadata: JsonElement? = null
)

@Serializable
data class IncusLifecycleEvent(
    val action: String = "",
    val source: String = "",
    val requestor: JsonElement? = null
)

@Serializable
data class IncusInstanceExecPost(
    val command: List<String>,
    @SerialName("wait-for-websocket") val waitForWebsocket: Boolean = true,
    val interactive: Boolean = true,
    val environment: Map<String, String> = mapOf("TERM" to "xterm-256color"),
    val width: Int = 80,
    val height: Int = 24
)

@Serializable
data class IncusInstanceConsolePost(
    val type: String = "console",
    val width: Int = 80,
    val height: Int = 24,
    val force: Boolean = true
)

@Serializable
data class IncusControlMessage(
    val command: String,
    val args: Map<String, String> = emptyMap(),
    val signal: Int? = null
)

data class IncusWebsocketSessionInfo(
    val operationId: String,
    val dataSecret: String,
    val controlSecret: String?
)

