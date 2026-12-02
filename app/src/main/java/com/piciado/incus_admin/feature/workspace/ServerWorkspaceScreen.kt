package com.piciado.incus_admin.feature.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.piciado.incus_admin.core.network.EventsConnectionState
import com.piciado.incus_admin.core.network.IncusEventMessage
import com.piciado.incus_admin.core.network.IncusInstance
import com.piciado.incus_admin.core.network.IncusOperation
import com.piciado.incus_admin.core.util.Formatters
import com.piciado.incus_admin.feature.console.ConsoleMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerWorkspaceScreen(
    uiState: ServerWorkspaceUiState,
    onBackToServers: () -> Unit,
    onSelectTab: (WorkspaceTab) -> Unit,
    onSelectProject: (String) -> Unit,
    onRefresh: () -> Unit,
    onReconnectEvents: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onFilterSelected: (InstanceFilter) -> Unit,
    onInstanceClick: (IncusInstance) -> Unit,
    onOpenConsole: (instance: IncusInstance, mode: ConsoleMode) -> Unit,
    onInstanceAction: (instanceName: String, action: String, force: Boolean) -> Unit,
    onDismissSnackbar: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var projectMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onDismissSnackbar()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBackToServers) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Servidores")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = uiState.server?.name ?: "Servidor Incus",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clickable(enabled = uiState.projects.isNotEmpty()) {
                                        projectMenuExpanded = true
                                    }
                                    .padding(vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Proyecto: ${uiState.selectedProject}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (uiState.projects.isNotEmpty()) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = "Cambiar proyecto",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = projectMenuExpanded,
                                onDismissRequest = { projectMenuExpanded = false }
                            ) {
                                uiState.projects.forEach { proj ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(proj.name, fontWeight = FontWeight.Medium)
                                                if (proj.description.isNotBlank()) {
                                                    Text(
                                                        proj.description,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        },
                                        trailingIcon = {
                                            if (proj.name == uiState.selectedProject) {
                                                Icon(Icons.Default.Check, contentDescription = null)
                                            }
                                        },
                                        onClick = {
                                            projectMenuExpanded = false
                                            onSelectProject(proj.name)
                                        }
                                    )
                                }
                            }
                        }
                    }
                },
                actions = {
                    LiveEventsBadge(
                        state = uiState.eventsState,
                        onClick = onReconnectEvents
                    )
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Actualizar")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = uiState.selectedTab == WorkspaceTab.INSTANCES,
                    onClick = { onSelectTab(WorkspaceTab.INSTANCES) },
                    icon = { Icon(Icons.Default.Dns, contentDescription = null) },
                    label = { Text("Instancias") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == WorkspaceTab.STORAGE,
                    onClick = { onSelectTab(WorkspaceTab.STORAGE) },
                    icon = { Icon(Icons.Default.Storage, contentDescription = null) },
                    label = { Text("Storage") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == WorkspaceTab.NETWORK,
                    onClick = { onSelectTab(WorkspaceTab.NETWORK) },
                    icon = { Icon(Icons.Default.Hub, contentDescription = null) },
                    label = { Text("Red") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == WorkspaceTab.ACTIVITY,
                    onClick = { onSelectTab(WorkspaceTab.ACTIVITY) },
                    icon = { Icon(Icons.Default.History, contentDescription = null) },
                    label = { Text("Actividad") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (uiState.selectedTab) {
                WorkspaceTab.INSTANCES -> {
                    InstancesTab(
                        uiState = uiState,
                        onSearchQueryChange = onSearchQueryChange,
                        onFilterSelected = onFilterSelected,
                        onRefresh = onRefresh,
                        onInstanceClick = onInstanceClick,
                        onOpenConsole = onOpenConsole,
                        onInstanceAction = onInstanceAction
                    )
                }
                WorkspaceTab.STORAGE -> {
                    val storageDriver = uiState.serverInfo?.environment?.storage.orEmpty()
                    PhasePreviewTab(
                        icon = Icons.Default.Storage,
                        title = "Almacenamiento (Fase 3)",
                        subtitle = if (storageDriver.isNotBlank()) {
                            "Backend detectado en el servidor: $storageDriver"
                        } else {
                            "Gestión de Storage Pools y Volúmenes"
                        },
                        description = "Aquí podrás consultar el espacio libre/usado de cada pool, explorar volúmenes personalizados, ISOs y gestionar snapshots de almacenamiento."
                    )
                }
                WorkspaceTab.NETWORK -> {
                    val addresses = uiState.serverInfo?.environment?.addresses.orEmpty()
                    PhasePreviewTab(
                        icon = Icons.Default.Hub,
                        title = "Redes y Puentes (Fase 3)",
                        subtitle = if (addresses.isNotEmpty()) {
                            "Direcciones del servidor: ${addresses.joinToString()}"
                        } else {
                            "Redes virtuales, bridges y concesiones DHCP"
                        },
                        description = "Aquí podrás ver las interfaces de red de Incus, subredes IPv4/IPv6, concesiones DHCP activas y ACLs."
                    )
                }
                WorkspaceTab.ACTIVITY -> {
                    ActivityTab(
                        operations = uiState.operations,
                        recentEvents = uiState.recentEvents,
                        agentPort = uiState.server?.agentPort
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveEventsBadge(
    state: EventsConnectionState,
    onClick: () -> Unit
) {
    val (dotColor, label) = when (state) {
        EventsConnectionState.CONNECTED -> Color(0xFF2E7D32) to "En vivo"
        EventsConnectionState.CONNECTING -> Color(0xFFEF6C00) to "Conectando"
        EventsConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.outline to "Offline"
    }

    Surface(
        onClick = onClick,
        color = dotColor.copy(alpha = 0.12f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.padding(end = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = dotColor
            )
        }
    }
}

@Composable
private fun PhasePreviewTab(
    icon: ImageVector,
    title: String,
    subtitle: String,
    description: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ActivityTab(
    operations: List<IncusOperation>,
    recentEvents: List<IncusEventMessage>,
    agentPort: Int?
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Default.Backup,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Column {
                        Text(
                            "Restauración de backups del servidor",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            if (agentPort != null) {
                                "Agente configurado en puerto :$agentPort. Se integrará en la fase final."
                            } else {
                                "El agente ligero para restaurar backups locales se integrará en la fase final."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "Operaciones del proyecto (${operations.size})",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (operations.isEmpty()) {
            item {
                Text(
                    text = "Sin operaciones activas ni recientes registradas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(operations, key = { it.id.ifBlank { it.createdAt + it.description } }) { op ->
                OperationCard(op)
            }
        }

        item {
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
            Text(
                text = "Eventos en tiempo real (/1.0/events · ${recentEvents.size})",
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (recentEvents.isEmpty()) {
            item {
                Text(
                    text = "Esperando eventos WebSocket del servidor Incus...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(recentEvents) { event ->
                EventCard(event)
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun OperationCard(op: IncusOperation) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = op.description.ifBlank { op.opClass.ifBlank { "Operación" } },
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                StatusBadge(status = op.status)
            }
            if (op.err.isNotBlank()) {
                Text(
                    text = op.err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                text = "Actualizado: ${Formatters.formatIsoDate(op.updatedAt.ifBlank { op.createdAt })}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EventCard(event: IncusEventMessage) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${event.type.uppercase()}${if (event.project.isNotBlank()) " · ${event.project}" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = Formatters.formatIsoDate(event.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val summary = event.metadata?.toString()?.take(180).orEmpty()
            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
