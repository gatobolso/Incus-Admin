package com.piciado.incus_admin.feature.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piciado.incus_admin.core.network.IncusInstance
import com.piciado.incus_admin.core.network.InstanceMetrics
import com.piciado.incus_admin.core.util.Formatters
import com.piciado.incus_admin.feature.console.ConsoleMode

@Composable
fun InstancesTab(
    uiState: ServerWorkspaceUiState,
    onSearchQueryChange: (String) -> Unit,
    onFilterSelected: (InstanceFilter) -> Unit,
    onRefresh: () -> Unit,
    onInstanceClick: (IncusInstance) -> Unit,
    onOpenConsole: (instance: IncusInstance, mode: ConsoleMode) -> Unit,
    onInstanceAction: (instanceName: String, action: String, force: Boolean) -> Unit
) {
    var pendingForceStop by remember { mutableStateOf<IncusInstance?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search + Filters
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Buscar por nombre, IP o nodo...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Limpiar")
                        }
                    }
                }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InstanceFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        InstanceFilter.ALL -> uiState.instances.size
                        InstanceFilter.VMS -> uiState.instances.count { it.isVm }
                        InstanceFilter.CONTAINERS -> uiState.instances.count { !it.isVm }
                        InstanceFilter.RUNNING -> uiState.instances.count { it.isRunning }
                        InstanceFilter.STOPPED -> uiState.instances.count { !it.isRunning }
                    }
                    FilterChip(
                        selected = uiState.selectedFilter == filter,
                        onClick = { onFilterSelected(filter) },
                        label = { Text("${filter.label} ($count)") }
                    )
                }
            }
        }

        uiState.errorMessage?.let { error ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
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

        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize()
        ) {
            when {
                uiState.isLoading && uiState.instances.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                "Cargando instancias de '${uiState.selectedProject}'...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                uiState.filteredInstances.isEmpty() -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(24.dp)
                    ) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (uiState.instances.isEmpty()) {
                                        "No hay instancias en el proyecto '${uiState.selectedProject}'."
                                    } else {
                                        "Ninguna instancia coincide con el filtro actual."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(uiState.filteredInstances, key = { it.name }) { instance ->
                            InstanceCard(
                                instance = instance,
                                metrics = uiState.instanceMetrics[instance.name],
                                isBusy = instance.name in uiState.busyInstances,
                                onClick = { onInstanceClick(instance) },
                                onOpenConsole = { mode -> onOpenConsole(instance, mode) },
                                onStart = { onInstanceAction(instance.name, "start", false) },
                                onStop = { onInstanceAction(instance.name, "stop", false) },
                                onForceStop = { pendingForceStop = instance },
                                onRestart = { onInstanceAction(instance.name, "restart", false) },
                                onFreeze = { onInstanceAction(instance.name, "freeze", false) },
                                onUnfreeze = { onInstanceAction(instance.name, "unfreeze", false) }
                            )
                        }
                        item { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    pendingForceStop?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingForceStop = null },
            title = { Text("¿Forzar apagado?") },
            text = {
                Text(
                    "Se apagará abruptamente '${target.name}' (equivale a cortar la corriente). " +
                        "Podría provocar pérdida de datos no guardados en disco."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingForceStop = null
                        onInstanceAction(target.name, "stop", true)
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Forzar apagado")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingForceStop = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun InstanceCard(
    instance: IncusInstance,
    metrics: InstanceMetrics?,
    isBusy: Boolean,
    onClick: () -> Unit,
    onOpenConsole: (ConsoleMode) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onForceStop: () -> Unit,
    onRestart: () -> Unit,
    onFreeze: () -> Unit,
    onUnfreeze: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val displayIps = instance.primaryIps()
        .map { it.substringBefore('/') }
        .distinct()
        .sortedBy { it.contains(':') }
        .take(2)

    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = if (instance.isVm) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(
                            imageVector = if (instance.isVm) Icons.Default.Computer else Icons.Default.Layers,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(6.dp)
                                .size(18.dp),
                            tint = if (instance.isVm) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            }
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = instance.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            StatusBadge(status = instance.status)
                        }
                        val metaLine = buildString {
                            append(if (instance.isVm) "VM" else "Contenedor")
                            if (instance.architecture.isNotBlank()) {
                                append(" · ${instance.architecture}")
                            }
                            if (instance.location.isNotBlank() && instance.location != "none") {
                                append(" · ${instance.location}")
                            }
                        }
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (displayIps.isNotEmpty()) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier
                            .padding(start = 8.dp, end = 2.dp)
                            .widthIn(max = 128.dp)
                    ) {
                        displayIps.forEach { ip ->
                            Text(
                                text = ip,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        enabled = !isBusy,
                        modifier = Modifier.size(36.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Default.MoreVert, contentDescription = "Acciones")
                        }
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        if (!instance.isRunning && !instance.isFrozen) {
                            DropdownMenuItem(
                                text = { Text("Iniciar") },
                                leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                                onClick = {
                                    menuExpanded = false
                                    onStart()
                                }
                            )
                        }
                        if (instance.isFrozen) {
                            DropdownMenuItem(
                                text = { Text("Reanudar") },
                                leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                                onClick = {
                                    menuExpanded = false
                                    onUnfreeze()
                                }
                            )
                        }
                        if (instance.isRunning) {
                            DropdownMenuItem(
                                text = { Text("Terminal (Shell)") },
                                leadingIcon = { Icon(Icons.Default.Terminal, null) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenConsole(ConsoleMode.TERMINAL)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Consola de texto") },
                                leadingIcon = { Icon(Icons.Default.TextFields, null) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenConsole(ConsoleMode.TEXT_CONSOLE)
                                }
                            )
                            if (instance.isVm) {
                                DropdownMenuItem(
                                    text = { Text("Consola gráfica (VGA)") },
                                    leadingIcon = { Icon(Icons.Default.DesktopWindows, null) },
                                    onClick = {
                                        menuExpanded = false
                                        onOpenConsole(ConsoleMode.VGA_CONSOLE)
                                    }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Reiniciar") },
                                leadingIcon = { Icon(Icons.Default.RestartAlt, null) },
                                onClick = {
                                    menuExpanded = false
                                    onRestart()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Congelar") },
                                leadingIcon = { Icon(Icons.Default.Pause, null) },
                                onClick = {
                                    menuExpanded = false
                                    onFreeze()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Detener") },
                                leadingIcon = { Icon(Icons.Default.Stop, null) },
                                onClick = {
                                    menuExpanded = false
                                    onStop()
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Forzar apagado",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.PowerSettingsNew,
                                        null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onForceStop()
                                }
                            )
                        }
                    }
                }
            }

            if (instance.description.isNotBlank()) {
                Text(
                    text = instance.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val memUsage = instance.state?.memory?.usage?.takeIf { it > 0L }
                ?: metrics?.memory?.usedBytes
                ?: 0L
            val memTotal = instance.state?.memory?.total?.takeIf { it > 0L }
                ?: metrics?.memory?.totalBytes
                ?: 0L

            val rootMetricFs = metrics?.rootFilesystem
            val rootDiskState = instance.state?.disk?.get("root")
                ?: instance.state?.disk?.values?.firstOrNull()
            val diskUsage = rootMetricFs?.usedBytes ?: rootDiskState?.usage ?: -1L
            val diskTotal = rootMetricFs?.totalBytes ?: rootDiskState?.total ?: 0L

            val showMem = instance.isRunning && (memUsage > 0L || memTotal > 0L)
            val showDisk = diskUsage >= 0L || diskTotal > 0L

            if (showMem || showDisk) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (showMem) {
                        CompactResourceBar(
                            label = "RAM",
                            usage = memUsage,
                            total = memTotal
                        )
                    }
                    if (showDisk) {
                        CompactResourceBar(
                            label = "Disco",
                            usage = diskUsage,
                            total = diskTotal
                        )
                    }
                }
            }

            if (isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun CompactResourceBar(
    label: String,
    usage: Long,
    total: Long
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 14.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val valueText = when {
                usage >= 0L && total > 0L ->
                    "${Formatters.formatBytes(usage)} / ${Formatters.formatBytes(total)}"
                usage >= 0L -> Formatters.formatBytes(usage)
                total > 0L -> "${Formatters.formatBytes(total)} asignados"
                else -> "-"
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 14.sp
                ),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (usage >= 0L && total > 0L) {
            val ratio = (usage.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                trackColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        }
    }
}

@Composable
fun StatusBadge(status: String) {
    val (bg, fg) = when {
        status.equals("Running", ignoreCase = true) ->
            Color(0xFF1B5E20).copy(alpha = 0.14f) to Color(0xFF1B5E20)
        status.equals("Frozen", ignoreCase = true) ->
            Color(0xFF0277BD).copy(alpha = 0.14f) to Color(0xFF0277BD)
        status.equals("Error", ignoreCase = true) ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = bg,
        shape = MaterialTheme.shapes.extraSmall
    ) {
        Text(
            text = status.ifBlank { "Unknown" },
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
