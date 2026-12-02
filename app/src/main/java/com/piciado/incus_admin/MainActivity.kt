package com.piciado.incus_admin

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.piciado.incus_admin.feature.console.ConsoleMode
import com.piciado.incus_admin.feature.console.ConsoleScreen
import com.piciado.incus_admin.feature.console.ConsoleViewModel
import com.piciado.incus_admin.feature.instances.InstanceDetailScreen
import com.piciado.incus_admin.feature.instances.InstanceDetailViewModel
import com.piciado.incus_admin.feature.servers.AddServerScreen
import com.piciado.incus_admin.feature.servers.ServerListScreen
import com.piciado.incus_admin.feature.servers.ServerViewModel
import com.piciado.incus_admin.feature.workspace.ServerWorkspaceScreen
import com.piciado.incus_admin.feature.workspace.ServerWorkspaceViewModel
import com.piciado.incus_admin.ui.theme.IncusMobileTheme

private object Routes {
    const val SERVERS = "servers"
    const val ADD_SERVER = "add_server"
    const val WORKSPACE = "workspace/{serverId}"
    const val INSTANCE_DETAIL = "instance/{serverId}/{project}/{instanceName}"
    const val CONSOLE = "console/{serverId}/{project}/{instanceName}/{isVm}/{mode}"

    fun workspace(serverId: String): String = "workspace/${Uri.encode(serverId)}"

    fun instanceDetail(serverId: String, project: String, instanceName: String): String =
        "instance/${Uri.encode(serverId)}/${Uri.encode(project)}/${Uri.encode(instanceName)}"

    fun console(
        serverId: String,
        project: String,
        instanceName: String,
        isVm: Boolean,
        mode: ConsoleMode
    ): String =
        "console/${Uri.encode(serverId)}/${Uri.encode(project)}/${Uri.encode(instanceName)}/$isVm/${mode.routeArg}"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            IncusMobileTheme {
                val navController = rememberNavController()
                val serverViewModel: ServerViewModel = viewModel()

                NavHost(
                    navController = navController,
                    startDestination = Routes.SERVERS
                ) {
                    composable(Routes.SERVERS) {
                        val listState by serverViewModel.serverListState.collectAsStateWithLifecycle()
                        ServerListScreen(
                            uiState = listState,
                            onAddServerClick = {
                                serverViewModel.resetAddForm()
                                navController.navigate(Routes.ADD_SERVER)
                            },
                            onOpenServerClick = { server ->
                                navController.navigate(Routes.workspace(server.id))
                            },
                            onTestServerClick = serverViewModel::testServerConnection,
                            onDeleteServerClick = serverViewModel::deleteServer
                        )
                    }

                    composable(Routes.ADD_SERVER) {
                        val addState by serverViewModel.addServerState.collectAsStateWithLifecycle()
                        AddServerScreen(
                            uiState = addState,
                            onBack = {
                                serverViewModel.resetAddForm()
                                navController.popBackStack()
                            },
                            onSaved = {
                                navController.popBackStack()
                            },
                            onUpdateServerName = serverViewModel::updateServerName,
                            onUpdateServerUrl = serverViewModel::updateServerUrl,
                            onUpdateAgentPort = serverViewModel::updateAgentPort,
                            onUpdateAuthMode = serverViewModel::updateAuthMode,
                            onUpdateClientDeviceName = serverViewModel::updateClientDeviceName,
                            onUpdateTrustToken = serverViewModel::updateTrustToken,
                            onSelectTokenAddress = serverViewModel::applyAddressFromToken,
                            onUpdateImportFormat = serverViewModel::updateImportFormat,
                            onPickP12 = serverViewModel::loadP12File,
                            onUpdateP12Password = serverViewModel::updateP12Password,
                            onPickPemCert = serverViewModel::loadPemCertFile,
                            onPickPemKey = serverViewModel::loadPemKeyFile,
                            onUpdatePemKeyPassword = serverViewModel::updatePemKeyPassword,
                            onConnectClick = serverViewModel::startConnectionFlow,
                            onApproveTofu = serverViewModel::approveTofuAndComplete,
                            onDismissTofu = serverViewModel::dismissTofuDialog
                        )
                    }

                    composable(
                        route = Routes.WORKSPACE,
                        arguments = listOf(navArgument("serverId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val serverId = Uri.decode(backStackEntry.arguments?.getString("serverId").orEmpty())
                        val workspaceViewModel: ServerWorkspaceViewModel = viewModel(
                            key = "workspace_$serverId"
                        )
                        LaunchedEffect(serverId) {
                            workspaceViewModel.bindServer(serverId)
                        }
                        val uiState by workspaceViewModel.uiState.collectAsStateWithLifecycle()

                        ServerWorkspaceScreen(
                            uiState = uiState,
                            onBackToServers = { navController.popBackStack() },
                            onSelectTab = workspaceViewModel::selectTab,
                            onSelectProject = workspaceViewModel::selectProject,
                            onRefresh = { workspaceViewModel.refresh(silent = false) },
                            onReconnectEvents = workspaceViewModel::reconnectEvents,
                            onSearchQueryChange = workspaceViewModel::updateSearchQuery,
                            onFilterSelected = workspaceViewModel::selectFilter,
                            onInstanceClick = { instance ->
                                navController.navigate(
                                    Routes.instanceDetail(
                                        serverId = serverId,
                                        project = uiState.selectedProject,
                                        instanceName = instance.name
                                    )
                                )
                            },
                            onOpenConsole = { instance, mode ->
                                navController.navigate(
                                    Routes.console(
                                        serverId = serverId,
                                        project = uiState.selectedProject,
                                        instanceName = instance.name,
                                        isVm = instance.isVm,
                                        mode = mode
                                    )
                                )
                            },
                            onInstanceAction = workspaceViewModel::performInstanceAction,
                            onDismissSnackbar = workspaceViewModel::clearSnackbar
                        )
                    }

                    composable(
                        route = Routes.INSTANCE_DETAIL,
                        arguments = listOf(
                            navArgument("serverId") { type = NavType.StringType },
                            navArgument("project") { type = NavType.StringType },
                            navArgument("instanceName") { type = NavType.StringType }
                        )
                    ) { backStackEntry ->
                        val serverId = Uri.decode(backStackEntry.arguments?.getString("serverId").orEmpty())
                        val project = Uri.decode(backStackEntry.arguments?.getString("project").orEmpty())
                        val instanceName = Uri.decode(backStackEntry.arguments?.getString("instanceName").orEmpty())
                        val detailViewModel: InstanceDetailViewModel = viewModel(
                            key = "instance_${serverId}_${project}_${instanceName}"
                        )
                        LaunchedEffect(serverId, project, instanceName) {
                            detailViewModel.bind(serverId, project, instanceName)
                        }
                        val uiState by detailViewModel.uiState.collectAsStateWithLifecycle()

                        InstanceDetailScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onRefresh = detailViewModel::refresh,
                            onAction = detailViewModel::performAction,
                            onOpenConsole = { mode ->
                                navController.navigate(
                                    Routes.console(
                                        serverId = serverId,
                                        project = project,
                                        instanceName = instanceName,
                                        isVm = uiState.instance?.isVm == true,
                                        mode = mode
                                    )
                                )
                            },
                            onCreateSnapshot = detailViewModel::createSnapshot,
                            onRestoreSnapshot = detailViewModel::restoreSnapshot,
                            onDeleteSnapshot = detailViewModel::deleteSnapshot,
                            onSelectLogFile = detailViewModel::selectLogFile,
                            onRefreshLog = detailViewModel::refreshSelectedLog,
                            onDismissSnackbar = detailViewModel::clearSnackbar
                        )
                    }

                    composable(
                        route = Routes.CONSOLE,
                        arguments = listOf(
                            navArgument("serverId") { type = NavType.StringType },
                            navArgument("project") { type = NavType.StringType },
                            navArgument("instanceName") { type = NavType.StringType },
                            navArgument("isVm") { type = NavType.BoolType },
                            navArgument("mode") { type = NavType.StringType }
                        )
                    ) { backStackEntry ->
                        val serverId = Uri.decode(backStackEntry.arguments?.getString("serverId").orEmpty())
                        val project = Uri.decode(backStackEntry.arguments?.getString("project").orEmpty())
                        val instanceName = Uri.decode(backStackEntry.arguments?.getString("instanceName").orEmpty())
                        val isVm = backStackEntry.arguments?.getBoolean("isVm") ?: false
                        val initialMode = ConsoleMode.fromRouteArg(backStackEntry.arguments?.getString("mode"))

                        val consoleViewModel: ConsoleViewModel = viewModel(
                            key = "console_${serverId}_${project}_${instanceName}_${initialMode.routeArg}"
                        )
                        LaunchedEffect(serverId, project, instanceName, isVm, initialMode) {
                            consoleViewModel.bind(
                                serverId = serverId,
                                project = project,
                                instanceName = instanceName,
                                isVm = isVm,
                                initialMode = initialMode
                            )
                        }
                        val consoleState by consoleViewModel.uiState.collectAsStateWithLifecycle()

                        ConsoleScreen(
                            uiState = consoleState,
                            onBack = { navController.popBackStack() },
                            onSwitchMode = consoleViewModel::switchMode,
                            onReconnect = consoleViewModel::reconnect,
                            onUpdateShellCommand = consoleViewModel::updateShellCommand,
                            onResize = consoleViewModel::sendResize,
                            onWebViewStatus = consoleViewModel::onWebViewStatus,
                            onCaptureVgaScreenshot = consoleViewModel::captureVgaScreenshot,
                            onDismissVgaScreenshot = consoleViewModel::dismissVgaScreenshot
                        )
                    }
                }
            }
        }
    }
}
