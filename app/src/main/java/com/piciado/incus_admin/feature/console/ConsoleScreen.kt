package com.piciado.incus_admin.feature.console

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject

private class ConsoleJsBridge(
    private val onResize: (Int, Int) -> Unit,
    private val onStatus: (String, String) -> Unit,
    private val onRightClickConsumed: () -> Unit
) {
    @JavascriptInterface
    fun onResize(cols: Int, rows: Int) {
        onResize.invoke(cols, rows)
    }

    @JavascriptInterface
    fun onStatus(state: String, message: String) {
        onStatus.invoke(state, message)
    }

    @JavascriptInterface
    fun onSpiceStatus(state: String, message: String) {
        onStatus.invoke(state, message)
    }

    @JavascriptInterface
    fun onRightClickConsumed() {
        onRightClickConsumed.invoke()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConsoleScreen(
    uiState: ConsoleUiState,
    onBack: () -> Unit,
    onSwitchMode: (ConsoleMode) -> Unit,
    onReconnect: () -> Unit,
    onUpdateShellCommand: (String) -> Unit,
    onResize: (Int, Int) -> Unit,
    onWebViewStatus: (String, String) -> Unit,
    onCaptureVgaScreenshot: () -> Unit,
    onDismissVgaScreenshot: () -> Unit
) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedUrl by remember { mutableStateOf<String?>(null) }

    var ctrlActive by remember { mutableStateOf(false) }
    var altActive by remember { mutableStateOf(false) }
    var terminalFontSize by remember { mutableIntStateOf(13) }
    var rightClickArmed by remember { mutableStateOf(false) }
    var vgaFitMode by remember { mutableStateOf(true) }

    var showShellDialog by remember { mutableStateOf(false) }
    var showVgaTextDialog by remember { mutableStateOf(false) }
    var showVgaKeysMenu by remember { mutableStateOf(false) }

    fun evalJs(script: String) {
        val wv = webViewRef ?: return
        wv.post { wv.evaluateJavascript(script, null) }
    }

    fun sendTerminalInput(raw: String) {
        val escaped = JSONObject.quote(raw)
        evalJs("window.termSendInput && window.termSendInput($escaped);")
    }

    fun focusTerminalKeyboard() {
        val wv = webViewRef ?: return
        wv.post {
            wv.requestFocus()
            evalJs("window.termFocus && window.termFocus();")
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(wv, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    val availableModes = remember(uiState.isVm) {
        if (uiState.isVm) {
            listOf(ConsoleMode.TERMINAL, ConsoleMode.TEXT_CONSOLE, ConsoleMode.VGA_CONSOLE)
        } else {
            listOf(ConsoleMode.TERMINAL, ConsoleMode.TEXT_CONSOLE)
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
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
                                text = uiState.instanceName.ifBlank { "Consola" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            ConnectionDot(uiState.status)
                        }
                        Text(
                            text = "${uiState.project} · ${uiState.mode.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (uiState.mode == ConsoleMode.TERMINAL) {
                        IconButton(onClick = { showShellDialog = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Configurar shell")
                        }
                    }
                    IconButton(onClick = onReconnect) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reconectar")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            // Mode Switcher Bar
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                availableModes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = uiState.mode == mode,
                        onClick = { onSwitchMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = availableModes.size
                        ),
                        icon = {
                            val icon = when (mode) {
                                ConsoleMode.TERMINAL -> Icons.Default.Terminal
                                ConsoleMode.TEXT_CONSOLE -> Icons.Default.TextFields
                                ConsoleMode.VGA_CONSOLE -> Icons.Default.DesktopWindows
                            }
                            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    ) {
                        Text(
                            text = when (mode) {
                                ConsoleMode.TERMINAL -> "Terminal"
                                ConsoleMode.TEXT_CONSOLE -> "Consola"
                                ConsoleMode.VGA_CONSOLE -> "Gráfica"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Main Console Content Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF0D1117))
            ) {
                val pageUrl = uiState.pageUrl
                if (pageUrl != null && uiState.status != ConsoleConnectionStatus.ERROR) {
                    val bridge = remember {
                        ConsoleJsBridge(
                            onResize = { c, r -> onResize(c, r) },
                            onStatus = { s, m -> onWebViewStatus(s, m) },
                            onRightClickConsumed = { rightClickArmed = false }
                        )
                    }

                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            createConfiguredWebView(ctx, bridge).also { wv ->
                                webViewRef = wv
                            }
                        },
                        update = { wv ->
                            webViewRef = wv
                            wv.settings.apply {
                                val zoomEnabled = uiState.mode == ConsoleMode.VGA_CONSOLE
                                setSupportZoom(zoomEnabled)
                                builtInZoomControls = zoomEnabled
                                displayZoomControls = false
                            }
                            if (lastLoadedUrl != pageUrl) {
                                lastLoadedUrl = pageUrl
                                wv.loadUrl(pageUrl)
                            }
                        }
                    )

                    DisposableEffect(Unit) {
                        onDispose {
                            webViewRef?.apply {
                                stopLoading()
                                removeJavascriptInterface("AndroidBridge")
                                destroy()
                            }
                            webViewRef = null
                            lastLoadedUrl = null
                        }
                    }
                }

                if (uiState.status == ConsoleConnectionStatus.CONNECTING) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xAA0D1117)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = Color(0xFF58A6FF))
                            Text(
                                text = when (uiState.mode) {
                                    ConsoleMode.TERMINAL -> "Abriendo terminal interactiva..."
                                    ConsoleMode.TEXT_CONSOLE -> "Conectando consola serie..."
                                    ConsoleMode.VGA_CONSOLE -> "Iniciando consola gráfica SPICE..."
                                },
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                if (uiState.status == ConsoleConnectionStatus.ERROR && uiState.errorMessage != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = uiState.errorMessage,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = onReconnect) {
                                        Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Reintentar")
                                    }
                                    if (uiState.mode == ConsoleMode.VGA_CONSOLE && uiState.isVm) {
                                        OutlinedButton(onClick = onCaptureVgaScreenshot) {
                                            Icon(Icons.Default.CameraAlt, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Captura PNG")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (uiState.status == ConsoleConnectionStatus.CLOSED) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = uiState.statusNote ?: "Sesión cerrada",
                                style = MaterialTheme.typography.labelMedium
                            )
                            TextButton(onClick = onReconnect) {
                                Text("Reconectar")
                            }
                        }
                    }
                }
            }

            // Bottom Toolbar
            if (uiState.mode == ConsoleMode.VGA_CONSOLE) {
                VgaControlBar(
                    rightClickArmed = rightClickArmed,
                    fitMode = vgaFitMode,
                    isLoadingScreenshot = uiState.isLoadingScreenshot,
                    keysMenuExpanded = showVgaKeysMenu,
                    onToggleRightClick = {
                        rightClickArmed = !rightClickArmed
                        evalJs("window.spiceSetRightClickArmed && window.spiceSetRightClickArmed($rightClickArmed);")
                    },
                    onOpenTextDialog = { showVgaTextDialog = true },
                    onToggleKeysMenu = { showVgaKeysMenu = !showVgaKeysMenu },
                    onSendCtrlAltDel = { evalJs("window.spiceSendCtrlAltDel && window.spiceSendCtrlAltDel();") },
                    onSendSpecialKey = { key ->
                        showVgaKeysMenu = false
                        evalJs("window.spiceSendSpecialKey && window.spiceSendSpecialKey('$key');")
                    },
                    onToggleFit = {
                        vgaFitMode = !vgaFitMode
                        evalJs("window.spiceSetFitMode && window.spiceSetFitMode($vgaFitMode);")
                    },
                    onCaptureScreenshot = onCaptureVgaScreenshot
                )
            } else {
                TerminalExtraKeysBar(
                    ctrlActive = ctrlActive,
                    altActive = altActive,
                    onToggleCtrl = { ctrlActive = !ctrlActive },
                    onToggleAlt = { altActive = !altActive },
                    onKeyPress = { raw ->
                        val out = applyModifiers(raw, ctrlActive, altActive)
                        ctrlActive = false
                        altActive = false
                        sendTerminalInput(out)
                    },
                    onDirectSequence = { seq ->
                        ctrlActive = false
                        altActive = false
                        sendTerminalInput(seq)
                    },
                    onPaste = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!text.isNullOrEmpty()) {
                            sendTerminalInput(text)
                        }
                    },
                    onFontSmaller = {
                        terminalFontSize = (terminalFontSize - 1).coerceAtLeast(9)
                        evalJs("window.termSetFontSize && window.termSetFontSize($terminalFontSize);")
                    },
                    onFontLarger = {
                        terminalFontSize = (terminalFontSize + 1).coerceAtMost(22)
                        evalJs("window.termSetFontSize && window.termSetFontSize($terminalFontSize);")
                    },
                    onShowKeyboard = { focusTerminalKeyboard() }
                )
            }
        }
    }

    if (showShellDialog) {
        ShellCommandDialog(
            currentCommand = uiState.shellCommand,
            onDismiss = { showShellDialog = false },
            onConfirm = { cmd ->
                showShellDialog = false
                onUpdateShellCommand(cmd)
            }
        )
    }

    if (showVgaTextDialog) {
        VgaSendTextDialog(
            onDismiss = { showVgaTextDialog = false },
            onSend = { text, sendEnter ->
                showVgaTextDialog = false
                val payload = if (sendEnter) "$text\n" else text
                evalJs("window.spiceSendText && window.spiceSendText(${JSONObject.quote(payload)});")
            }
        )
    }

    uiState.vgaScreenshotBytes?.let { pngBytes ->
        val bitmap = remember(pngBytes) {
            BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)?.asImageBitmap()
        }
        AlertDialog(
            onDismissRequest = onDismissVgaScreenshot,
            title = { Text("Captura VGA (${uiState.instanceName})") },
            text = {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "Captura VGA",
                        modifier = Modifier.fillMaxWidth(),
                        contentScale = ContentScale.FillWidth
                    )
                } else {
                    Text("No se pudo decodificar la imagen PNG.")
                }
            },
            confirmButton = {
                TextButton(onClick = onCaptureVgaScreenshot) { Text("Refrescar") }
            },
            dismissButton = {
                TextButton(onClick = onDismissVgaScreenshot) { Text("Cerrar") }
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(
    context: android.content.Context,
    bridge: ConsoleJsBridge
): WebView {
    return WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(AndroidColor.parseColor("#0D1117"))
        isFocusable = true
        isFocusableInTouchMode = true
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = false
            loadWithOverviewMode = false
        }
        addJavascriptInterface(bridge, "AndroidBridge")
        webViewClient = WebViewClient()
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true
        }
    }
}

@Composable
private fun ConnectionDot(status: ConsoleConnectionStatus) {
    val color = when (status) {
        ConsoleConnectionStatus.CONNECTED -> Color(0xFF2E7D32)
        ConsoleConnectionStatus.CONNECTING -> Color(0xFFEF6C00)
        ConsoleConnectionStatus.CLOSED -> Color(0xFF757575)
        ConsoleConnectionStatus.ERROR -> MaterialTheme.colorScheme.error
    }
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun TerminalExtraKeysBar(
    ctrlActive: Boolean,
    altActive: Boolean,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onKeyPress: (String) -> Unit,
    onDirectSequence: (String) -> Unit,
    onPaste: () -> Unit,
    onFontSmaller: () -> Unit,
    onFontLarger: () -> Unit,
    onShowKeyboard: () -> Unit
) {
    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExtraKeyChip("ESC") { onDirectSequence("\u001b") }
            ExtraKeyChip("TAB") { onDirectSequence("\t") }
            FilterChip(
                selected = ctrlActive,
                onClick = onToggleCtrl,
                label = { Text("CTRL", style = MaterialTheme.typography.labelMedium) }
            )
            FilterChip(
                selected = altActive,
                onClick = onToggleAlt,
                label = { Text("ALT", style = MaterialTheme.typography.labelMedium) }
            )
            ExtraKeyChip("^C") { onDirectSequence("\u0003") }
            ExtraKeyChip("^D") { onDirectSequence("\u0004") }
            ExtraKeyChip("^Z") { onDirectSequence("\u001a") }
            ExtraKeyChip("^L") { onDirectSequence("\u000c") }
            ExtraKeyChip("↑") { onDirectSequence("\u001b[A") }
            ExtraKeyChip("↓") { onDirectSequence("\u001b[B") }
            ExtraKeyChip("←") { onDirectSequence("\u001b[D") }
            ExtraKeyChip("→") { onDirectSequence("\u001b[C") }
            ExtraKeyChip("|") { onKeyPress("|") }
            ExtraKeyChip("/") { onKeyPress("/") }
            ExtraKeyChip("~") { onKeyPress("~") }
            ExtraKeyChip("-") { onKeyPress("-") }
            ExtraKeyChip("Pegar") { onPaste() }
            ExtraKeyChip("A-") { onFontSmaller() }
            ExtraKeyChip("A+") { onFontLarger() }
            IconButton(onClick = onShowKeyboard, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Keyboard, contentDescription = "Mostrar teclado")
            }
        }
    }
}

@Composable
private fun ExtraKeyChip(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun VgaControlBar(
    rightClickArmed: Boolean,
    fitMode: Boolean,
    isLoadingScreenshot: Boolean,
    keysMenuExpanded: Boolean,
    onToggleRightClick: () -> Unit,
    onOpenTextDialog: () -> Unit,
    onToggleKeysMenu: () -> Unit,
    onSendCtrlAltDel: () -> Unit,
    onSendSpecialKey: (String) -> Unit,
    onToggleFit: () -> Unit,
    onCaptureScreenshot: () -> Unit
) {
    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = rightClickArmed,
                onClick = onToggleRightClick,
                leadingIcon = { Icon(Icons.Default.Mouse, null, Modifier.size(16.dp)) },
                label = { Text("Clic der.") }
            )
            OutlinedButton(onClick = onOpenTextDialog) {
                Icon(Icons.Default.Keyboard, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Escribir texto")
            }
            Box {
                OutlinedButton(onClick = onToggleKeysMenu) {
                    Text("Teclas")
                }
                DropdownMenu(
                    expanded = keysMenuExpanded,
                    onDismissRequest = onToggleKeysMenu
                ) {
                    DropdownMenuItem(
                        text = { Text("Ctrl + Alt + Supr") },
                        onClick = {
                            onToggleKeysMenu()
                            onSendCtrlAltDel()
                        }
                    )
                    listOf("ESC", "ENTER", "TAB", "BACKSPACE", "DEL", "UP", "DOWN", "LEFT", "RIGHT", "F1", "F2", "F10", "F12")
                        .forEach { key ->
                            DropdownMenuItem(
                                text = { Text(key) },
                                onClick = { onSendSpecialKey(key) }
                            )
                        }
                }
            }
            FilterChip(
                selected = fitMode,
                onClick = onToggleFit,
                leadingIcon = { Icon(Icons.Default.FitScreen, null, Modifier.size(16.dp)) },
                label = { Text(if (fitMode) "Ajustada" else "1:1") }
            )
            OutlinedButton(
                onClick = onCaptureScreenshot,
                enabled = !isLoadingScreenshot
            ) {
                if (isLoadingScreenshot) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("PNG")
            }
        }
    }
}

@Composable
private fun ShellCommandDialog(
    currentCommand: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var command by remember { mutableStateOf(currentCommand) }
    val presets = listOf(
        "Auto (bash / sh)" to ConsoleUiState.DEFAULT_SHELL_COMMAND,
        "/bin/bash" to "/bin/bash",
        "/bin/sh" to "/bin/sh",
        "/bin/ash" to "/bin/ash"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Comando de terminal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { (label, cmd) ->
                        FilterChip(
                            selected = command == cmd,
                            onClick = { command = cmd },
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text("Comando") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(command) }) { Text("Aplicar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun VgaSendTextDialog(
    onDismiss: () -> Unit,
    onSend: (text: String, sendEnter: Boolean) -> Unit
) {
    var text by remember { mutableStateOf("") }
    var sendEnter by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enviar texto a la VM") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Texto o comando") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Pulsar Enter al finalizar", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = sendEnter, onCheckedChange = { sendEnter = it })
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "Útil para introducir usuarios, contraseñas o comandos en la pantalla gráfica.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSend(text, sendEnter) },
                enabled = text.isNotEmpty() || sendEnter
            ) {
                Icon(Icons.Default.Send, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Enviar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

private fun applyModifiers(raw: String, ctrl: Boolean, alt: Boolean): String {
    if (raw.length != 1) return raw
    var out = raw
    if (ctrl) {
        val ch = out[0].uppercaseChar()
        if (ch in 'A'..'Z') {
            out = (ch.code - 'A'.code + 1).toChar().toString()
        }
    }
    if (alt) {
        out = "\u001b$out"
    }
    return out
}
