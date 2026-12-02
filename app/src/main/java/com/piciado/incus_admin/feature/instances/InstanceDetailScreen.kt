package com.piciado.incus_admin.feature.instances

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.piciado.incus_admin.core.network.IncusInstance
import com.piciado.incus_admin.core.network.IncusInstanceState
import com.piciado.incus_admin.core.network.IncusSnapshot
import com.piciado.incus_admin.core.network.InstanceMetrics
import com.piciado.incus_admin.core.util.Formatters
import com.piciado.incus_admin.feature.console.ConsoleMode
import com.piciado.incus_admin.feature.workspace.StatusBadge
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DETAIL_TABS = listOf("Resumen", "Snapshots", "Config", "Logs")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstanceDetailScreen(
    uiState: InstanceDetailUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onAction: (action: String, force: Boolean) -> Unit,
    onOpenConsole: (ConsoleMode) -> Unit,
    onCreateSnapshot: (name: String, stateful: Boolean) -> Unit,
    onRestoreSnapshot: (name: String) -> Unit,
    onDeleteSnapshot: (name: String) -> Unit,
    onSelectLogFile: (String) -> Unit,
    onRefreshLog: () -> Unit,
    onDismissSnackbar: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val pagerState = rememberPagerState(pageCount = { DETAIL_TABS.size })
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var showCreateSnapshotDialog by remember { mutableStateOf(false) }
    var showForceStopDialog by remember { mutableStateOf(false) }
    var pendingRestoreSnap by remember { mutableStateOf<String?>(null) }
    var pendingDeleteSnap by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onDismissSnackbar()
    }

    fun copyToClipboard(label: String, value: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, value))
        scope.launch {
            snackbarHostState.showSnackbar("Copiado: $value")
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                title = {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = uiState.instanceName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            uiState.instance?.let {
                                StatusBadge(status = it.status)
                            }
                        }
                        val sub = buildString {
                            append("Proyecto: ${uiState.project}")
                            uiState.instance?.let {
                                append(if (it.isVm) " · VM" else " · Contenedor")
                            }
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Actualizar")
                    }
                }
            )
        },
        floatingActionButton = {
            if (pagerState.currentPage == 1) {
                ExtendedFloatingActionButton(
                    onClick = { showCreateSnapshotDialog = true },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("Crear snapshot") }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (uiState.isActionRunning || uiState.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
                DETAIL_TABS.forEachIndexed { index, title ->
                    val label = if (index == 1 && uiState.snapshots.isNotEmpty()) {
                        "$title (${uiState.snapshots.size})"
                    } else {
                        title
                    }
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }

            uiState.errorMessage?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    shape = MaterialTheme.shapes.small
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            val instance = uiState.instance
            if (instance == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (uiState.isLoading) {
                        CircularProgressIndicator()
                    } else {
                        Text(
                            "No se pudo cargar la instancia.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (page) {
                        0 -> SummaryTab(
                            instance = instance,
                            liveState = uiState.liveState ?: instance.state,
                            instanceMetrics = uiState.instanceMetrics,
                            isActionRunning = uiState.isActionRunning,
                            onAction = onAction,
                            onForceStopClick = { showForceStopDialog = true },
                            onOpenConsole = onOpenConsole,
                            onCopyIp = { ip -> copyToClipboard("IP", ip) }
                        )
                        1 -> SnapshotsTab(
                            snapshots = uiState.snapshots,
                            isActionRunning = uiState.isActionRunning,
                            onCreateClick = { showCreateSnapshotDialog = true },
                            onRestoreClick = { snap -> pendingRestoreSnap = snap.name },
                            onDeleteClick = { snap -> pendingDeleteSnap = snap.name }
                        )
                        2 -> ConfigTab(instance = instance)
                        3 -> LogsTab(
                            logFiles = uiState.logFiles,
                            selectedLogPath = uiState.selectedLogPath,
                            logContent = uiState.logContent,
                            isLoadingLogs = uiState.isLoadingLogs,
                            onSelectLogFile = onSelectLogFile,
                            onRefreshLog = onRefreshLog
                        )
                    }
                }
            }
        }
    }

    if (showForceStopDialog) {
        AlertDialog(
            onDismissRequest = { showForceStopDialog = false },
            title = { Text("¿Forzar apagado?") },
            text = {
                Text(
                    "Se apagará abruptamente '${uiState.instanceName}'. " +
                        "Úsalo solo si el apagado normal no responde."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showForceStopDialog = false
                        onAction("stop", true)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Forzar apagado")
                }
            },
            dismissButton = {
                TextButton(onClick = { showForceStopDialog = false }) { Text("Cancelar") }
            }
        )
    }

    if (showCreateSnapshotDialog) {
        CreateSnapshotDialog(
            isInstanceRunning = uiState.instance?.isRunning == true,
            onDismiss = { showCreateSnapshotDialog = false },
            onConfirm = { name, stateful ->
                showCreateSnapshotDialog = false
                onCreateSnapshot(name, stateful)
            }
        )
    }

    pendingRestoreSnap?.let { snapName ->
        AlertDialog(
            onDismissRequest = { pendingRestoreSnap = null },
            title = { Text("¿Restaurar snapshot?") },
            text = {
                Text(
                    "Se restaurará '${uiState.instanceName}' al estado del snapshot '$snapName'. " +
                        "Todos los cambios posteriores en el disco actual se perderán."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRestoreSnap = null
                        onRestoreSnapshot(snapName)
                    }
                ) {
                    Text("Restaurar")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreSnap = null }) { Text("Cancelar") }
            }
        )
    }

    pendingDeleteSnap?.let { snapName ->
        AlertDialog(
            onDismissRequest = { pendingDeleteSnap = null },
            title = { Text("¿Eliminar snapshot?") },
            text = {
                Text("Se eliminará permanentemente el snapshot '$snapName'.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteSnap = null
                        onDeleteSnapshot(snapName)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSnap = null }) { Text("Cancelar") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SummaryTab(
    instance: IncusInstance,
    liveState: IncusInstanceState?,
    instanceMetrics: InstanceMetrics?,
    isActionRunning: Boolean,
    onAction: (action: String, force: Boolean) -> Unit,
    onForceStopClick: () -> Unit,
    onOpenConsole: (ConsoleMode) -> Unit,
    onCopyIp: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Power controls card
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Control de energía", style = MaterialTheme.typography.titleMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!instance.isRunning && !instance.isFrozen) {
                            Button(
                                onClick = { onAction("start", false) },
                                enabled = !isActionRunning
                            ) {
                                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Iniciar")
                            }
                        }
                        if (instance.isFrozen) {
                            Button(
                                onClick = { onAction("unfreeze", false) },
                                enabled = !isActionRunning
                            ) {
                                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reanudar")
                            }
                        }
                        if (instance.isRunning) {
                            FilledTonalButton(
                                onClick = { onAction("restart", false) },
                                enabled = !isActionRunning
                            ) {
                                Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reiniciar")
                            }
                            FilledTonalButton(
                                onClick = { onAction("freeze", false) },
                                enabled = !isActionRunning
                            ) {
                                Icon(Icons.Default.Pause, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Congelar")
                            }
                            OutlinedButton(
                                onClick = { onAction("stop", false) },
                                enabled = !isActionRunning
                            ) {
                                Icon(Icons.Default.Stop, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Detener")
                            }
                        }
                        if (instance.isRunning || instance.isFrozen) {
                            OutlinedButton(
                                onClick = onForceStopClick,
                                enabled = !isActionRunning,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(Icons.Default.PowerSettingsNew, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Forzar")
                            }
                        }
                    }
                }
            }
        }

        // Console & Terminal card
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Terminal y consola", style = MaterialTheme.typography.titleMedium)
                    if (instance.isRunning) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(onClick = { onOpenConsole(ConsoleMode.TERMINAL) }) {
                                Icon(Icons.Default.Terminal, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Terminal")
                            }
                            FilledTonalButton(onClick = { onOpenConsole(ConsoleMode.TEXT_CONSOLE) }) {
                                Icon(Icons.Default.TextFields, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Consola texto")
                            }
                            if (instance.isVm) {
                                Button(onClick = { onOpenConsole(ConsoleMode.VGA_CONSOLE) }) {
                                    Icon(Icons.Default.DesktopWindows, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Consola gráfica (VGA)")
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "Inicia la instancia para conectar por terminal o consola.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // General info
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Información general", style = MaterialTheme.typography.titleMedium)
                    InfoRow("Tipo", if (instance.isVm) "Máquina virtual (VM)" else "Contenedor")
                    InfoRow("Arquitectura", instance.architecture.ifBlank { "-" })
                    if (instance.location.isNotBlank() && instance.location != "none") {
                        InfoRow("Nodo", instance.location)
                    }
                    InfoRow("Creada", Formatters.formatIsoDate(instance.createdAt))
                    InfoRow("Último uso", Formatters.formatIsoDate(instance.lastUsedAt))
                    if (liveState != null && liveState.pid > 0) {
                        InfoRow("PID / Procesos", "${liveState.pid} (${liveState.processes} procs)")
                    }
                    if (instance.description.isNotBlank()) {
                        InfoRow("Descripción", instance.description)
                    }
                }
            }
        }

        // Resources (Memory, CPU, Disk)
        val metricFilesystems = buildList {
            instanceMetrics?.rootFilesystem?.let { add(it) }
            instanceMetrics?.otherFilesystems?.let { addAll(it) }
        }
        if (liveState != null || instanceMetrics != null) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Uso de recursos", style = MaterialTheme.typography.titleMedium)

                        val memUsage = liveState?.memory?.usage?.takeIf { it > 0L }
                            ?: instanceMetrics?.memory?.usedBytes
                            ?: 0L
                        val memTotal = liveState?.memory?.total?.takeIf { it > 0L }
                            ?: instanceMetrics?.memory?.totalBytes
                            ?: 0L
                        val memPeak = liveState?.memory?.usagePeak ?: 0L
                        val memSwap = liveState?.memory?.swapUsage ?: 0L

                        if (memUsage > 0L || memTotal > 0L) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Memoria RAM", style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        text = if (memTotal > 0L) {
                                            "${Formatters.formatBytes(memUsage)} / ${Formatters.formatBytes(memTotal)}"
                                        } else {
                                            Formatters.formatBytes(memUsage)
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                if (memTotal > 0L) {
                                    val ratio = (memUsage.toFloat() / memTotal.toFloat()).coerceIn(0f, 1f)
                                    LinearProgressIndicator(
                                        progress = { ratio },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (memPeak > 0L) {
                                    Text(
                                        "Pico: ${Formatters.formatBytes(memPeak)}" +
                                            if (memSwap > 0L) " · Swap: ${Formatters.formatBytes(memSwap)}" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        val cpuNanos = liveState?.cpu?.usage
                        if (cpuNanos != null && cpuNanos > 0L) {
                            InfoRow("Tiempo de CPU acumulado", Formatters.formatCpuSeconds(cpuNanos))
                        }

                        if (metricFilesystems.isNotEmpty()) {
                            metricFilesystems.forEach { fs ->
                                val label = if (fs.mountpoint.isNotBlank()) {
                                    "Disco (${fs.mountpoint})"
                                } else {
                                    "Disco: ${fs.device}"
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(label, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            text = "${Formatters.formatBytes(fs.usedBytes)} / ${Formatters.formatBytes(fs.totalBytes)}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    val ratio = (fs.usedBytes.toFloat() / fs.totalBytes.toFloat()).coerceIn(0f, 1f)
                                    LinearProgressIndicator(
                                        progress = { ratio },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        } else {
                            liveState?.disk?.forEach { (diskName, diskState) ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Disco: $diskName", style = MaterialTheme.typography.labelLarge)
                                        val diskText = when {
                                            diskState.usage >= 0L && diskState.total > 0L ->
                                                "${Formatters.formatBytes(diskState.usage)} / ${Formatters.formatBytes(diskState.total)}"
                                            diskState.usage >= 0L -> Formatters.formatBytes(diskState.usage)
                                            diskState.total > 0L -> "${Formatters.formatBytes(diskState.total)} asignados"
                                            else -> "-"
                                        }
                                        Text(
                                            text = diskText,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    if (diskState.usage >= 0L && diskState.total > 0L) {
                                        val ratio = (diskState.usage.toFloat() / diskState.total.toFloat()).coerceIn(0f, 1f)
                                        LinearProgressIndicator(
                                            progress = { ratio },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Network interfaces
            val networks = liveState?.network?.entries
                .orEmpty()
                .sortedBy { it.key == "lo" }
            if (networks.isNotEmpty()) {
                item {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Interfaces de red", style = MaterialTheme.typography.titleMedium)
                            networks.forEachIndexed { idx, (ifName, net) ->
                                if (idx > 0) HorizontalDivider()
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = ifName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${net.state} · ${net.type}${if (net.mtu > 0) " · MTU ${net.mtu}" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (net.hwaddr.isNotBlank()) {
                                        Text(
                                            text = "MAC: ${net.hwaddr}",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace
                                            )
                                        )
                                    }
                                    net.addresses.forEach { addr ->
                                        val cidr = if (addr.netmask.isNotBlank()) {
                                            "${addr.address}/${addr.netmask}"
                                        } else {
                                            addr.address
                                        }
                                        Surface(
                                            onClick = { onCopyIp(addr.address) },
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                            shape = MaterialTheme.shapes.extraSmall
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "$cidr (${addr.family}/${addr.scope})",
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        fontFamily = FontFamily.Monospace
                                                    )
                                                )
                                                Icon(
                                                    Icons.Default.ContentCopy,
                                                    contentDescription = "Copiar IP",
                                                    modifier = Modifier.size(15.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    net.counters?.let { c ->
                                        Text(
                                            text = "RX: ${Formatters.formatBytes(c.bytesReceived)} · TX: ${Formatters.formatBytes(c.bytesSent)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(0.58f)
        )
    }
}

@Composable
private fun SnapshotsTab(
    snapshots: List<IncusSnapshot>,
    isActionRunning: Boolean,
    onCreateClick: () -> Unit,
    onRestoreClick: (IncusSnapshot) -> Unit,
    onDeleteClick: (IncusSnapshot) -> Unit
) {
    if (snapshots.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    Icons.Default.CameraAlt,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text("Sin snapshots", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Crea un snapshot para guardar un punto de restauración rápido de esta instancia.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(onClick = onCreateClick, enabled = !isActionRunning) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Crear snapshot")
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(snapshots, key = { it.name }) { snap ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = snap.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Creado: ${Formatters.formatIsoDate(snap.createdAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val exp = Formatters.formatIsoDate(snap.expiresAt)
                            if (exp != "-") {
                                Text(
                                    text = "Expira: $exp",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (snap.stateful) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = "Stateful",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    if (snap.size >= 0L) {
                        Text(
                            text = "Tamaño: ${Formatters.formatBytes(snap.size)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onRestoreClick(snap) },
                            enabled = !isActionRunning,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Restore, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restaurar")
                        }
                        OutlinedButton(
                            onClick = { onDeleteClick(snap) },
                            enabled = !isActionRunning,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.DeleteOutline, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Eliminar")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateSnapshotDialog(
    isInstanceRunning: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (name: String, stateful: Boolean) -> Unit
) {
    val defaultName = remember {
        "snap-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}"
    }
    var name by remember { mutableStateOf(defaultName) }
    var stateful by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Crear snapshot") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre del snapshot") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Stateful (incluir RAM)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (isInstanceRunning) {
                                "Guarda el estado en memoria además del disco."
                            } else {
                                "Solo disponible con la instancia encendida."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = stateful,
                        onCheckedChange = { stateful = it },
                        enabled = isInstanceRunning
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, stateful) },
                enabled = name.isNotBlank()
            ) {
                Text("Crear")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfigTab(instance: IncusInstance) {
    var search by remember { mutableStateOf("") }
    var showVolatile by remember { mutableStateOf(false) }

    val filteredConfig = remember(instance.config, search, showVolatile) {
        val q = search.trim().lowercase()
        instance.config.entries
            .filter { (k, _) -> showVolatile || !k.startsWith("volatile.") }
            .filter { (k, v) ->
                q.isEmpty() || k.lowercase().contains(q) || v.lowercase().contains(q)
            }
            .sortedBy { it.key }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Profiles
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Perfiles aplicados", style = MaterialTheme.typography.titleMedium)
                    if (instance.profiles.isEmpty()) {
                        Text("-", style = MaterialTheme.typography.bodySmall)
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            instance.profiles.forEach { profile ->
                                AssistChip(onClick = {}, label = { Text(profile) })
                            }
                        }
                    }
                }
            }
        }

        // Devices
        if (instance.devices.isNotEmpty()) {
            item {
                Text("Dispositivos (${instance.devices.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(instance.devices.entries.sortedBy { it.key }, key = { it.key }) { (devName, props) ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = devName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        props.entries.sortedBy { it.key }.forEach { (k, v) ->
                            InfoRow(k, v)
                        }
                    }
                }
            }
        }

        // Config keys
        item {
            Spacer(Modifier.height(4.dp))
            Text("Claves de configuración", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Filtrar claves (ej. limits, boot, security)...") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Default.Close, "Limpiar")
                        }
                    }
                }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Mostrar claves volatile.*",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Switch(checked = showVolatile, onCheckedChange = { showVolatile = it })
            }
        }

        if (filteredConfig.isEmpty()) {
            item {
                Text(
                    "No hay claves de configuración que coincidan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(filteredConfig, key = { it.key }) { (k, v) ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = k,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = v.ifBlank { "\"\"" },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun LogsTab(
    logFiles: List<String>,
    selectedLogPath: String?,
    logContent: String,
    isLoadingLogs: Boolean,
    onSelectLogFile: (String) -> Unit,
    onRefreshLog: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (logFiles.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No hay archivos de log disponibles para esta instancia.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                logFiles.forEach { path ->
                    val shortName = path.substringAfterLast('/')
                    FilterChip(
                        selected = path == selectedLogPath,
                        onClick = { onSelectLogFile(path) },
                        label = { Text(shortName) }
                    )
                }
            }
            IconButton(onClick = onRefreshLog, enabled = !isLoadingLogs) {
                Icon(Icons.Default.Refresh, contentDescription = "Recargar log")
            }
        }

        if (isLoadingLogs) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            tonalElevation = 1.dp
        ) {
            SelectionContainer {
                Text(
                    text = logContent.ifBlank { "Selecciona un archivo de log." },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                )
            }
        }
    }
}
