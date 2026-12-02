package com.piciado.incus_admin.feature.servers

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddServerScreen(
    uiState: AddServerUiState,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onUpdateServerName: (String) -> Unit,
    onUpdateServerUrl: (String) -> Unit,
    onUpdateAgentPort: (String) -> Unit,
    onUpdateAuthMode: (AuthMode) -> Unit,
    onUpdateClientDeviceName: (String) -> Unit,
    onUpdateTrustToken: (String) -> Unit,
    onSelectTokenAddress: (String) -> Unit,
    onUpdateImportFormat: (ImportFormat) -> Unit,
    onPickP12: (android.net.Uri) -> Unit,
    onUpdateP12Password: (String) -> Unit,
    onPickPemCert: (android.net.Uri) -> Unit,
    onPickPemKey: (android.net.Uri) -> Unit,
    onUpdatePemKeyPassword: (String) -> Unit,
    onConnectClick: () -> Unit,
    onApproveTofu: () -> Unit,
    onDismissTofu: () -> Unit
) {
    LaunchedEffect(uiState.savedSuccessfully) {
        if (uiState.savedSuccessfully) {
            onSaved()
        }
    }

    val p12Picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onPickP12)
    }
    val pemCertPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onPickPemCert)
    }
    val pemKeyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onPickPemKey)
    }

    uiState.pendingTofuCert?.let { certInfo ->
        AlertDialog(
            onDismissRequest = onDismissTofu,
            icon = {
                Icon(
                    imageVector = if (uiState.pendingTofuMismatch) Icons.Default.Warning else Icons.Default.Security,
                    contentDescription = null,
                    tint = if (uiState.pendingTofuMismatch) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            },
            title = {
                Text(
                    if (uiState.pendingTofuMismatch) {
                        "¡Certificado distinto al esperado!"
                    } else {
                        "Verificar certificado del servidor"
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "El servidor presentó un certificado autofirmado. Comprueba que la huella SHA-256 coincide con tu servidor Incus ('incus info'):",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = certInfo.formattedFingerprint,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    if (uiState.tokenFingerprintMatches == true) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Coincide exactamente con el Trust Token",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else if (uiState.tokenFingerprintMatches == false) {
                        Text(
                            text = "Atención: la huella NO coincide con la incluida en el Trust Token.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        text = "Sujeto: ${certInfo.subject}\nVálido hasta: ${
                            DateFormat.getDateInstance().format(Date(certInfo.notAfterMillis))
                        }",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = onApproveTofu) {
                    Text("Confiar y conectar")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissTofu) {
                    Text("Cancelar")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Conectar servidor Incus") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedTextField(
                value = uiState.serverName,
                onValueChange = onUpdateServerName,
                label = { Text("Nombre del servidor (opcional)") },
                placeholder = { Text("Ej. Homelab Incus") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = uiState.serverUrl,
                onValueChange = onUpdateServerUrl,
                label = { Text("Dirección o URL de Incus") },
                placeholder = { Text("https://192.168.1.50:8443") },
                supportingText = { Text("Si omites el puerto, se usará :8443 por defecto.") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = uiState.agentPort,
                onValueChange = onUpdateAgentPort,
                label = { Text("Puerto del agente de backups (opcional)") },
                placeholder = { Text("8444") },
                supportingText = { Text("Se usará en la fase final para restaurar VMs desde el servidor.") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = "Método de certificado cliente",
                style = MaterialTheme.typography.titleSmall
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = uiState.authMode == AuthMode.TRUST_TOKEN,
                    onClick = { onUpdateAuthMode(AuthMode.TRUST_TOKEN) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Text("Trust Token")
                }
                SegmentedButton(
                    selected = uiState.authMode == AuthMode.IMPORT_CERT,
                    onClick = { onUpdateAuthMode(AuthMode.IMPORT_CERT) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Text("Importar cert.")
                }
            }

            if (uiState.authMode == AuthMode.TRUST_TOKEN) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Genera un token en tu servidor con:\nincus config trust add movil",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                        )
                        Text(
                            text = "La app creará una clave privada protegida en Android Keystore y la vinculará automáticamente.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedTextField(
                    value = uiState.clientDeviceName,
                    onValueChange = onUpdateClientDeviceName,
                    label = { Text("Nombre del certificado") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = uiState.trustTokenInput,
                    onValueChange = onUpdateTrustToken,
                    label = { Text("Trust Token (base64)") },
                    placeholder = { Text("eyJjbGllbnRfbmFtZSI6...") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )

                uiState.decodedToken?.let { token ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Token decodificado (${token.clientName.ifBlank { "cliente" }})",
                                style = MaterialTheme.typography.labelLarge
                            )
                            if (token.addresses.isNotEmpty()) {
                                Text(
                                    text = "Direcciones detectadas (toca para usar):",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    token.addresses.forEach { addr ->
                                        AssistChip(
                                            onClick = { onSelectTokenAddress(addr) },
                                            label = { Text(addr) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = uiState.importFormat == ImportFormat.PKCS12,
                        onClick = { onUpdateImportFormat(ImportFormat.PKCS12) },
                        label = { Text("PKCS#12 (.p12 / .pfx)") }
                    )
                    FilterChip(
                        selected = uiState.importFormat == ImportFormat.PEM,
                        onClick = { onUpdateImportFormat(ImportFormat.PEM) },
                        label = { Text("PEM (.crt + .key)") }
                    )
                }

                if (uiState.importFormat == ImportFormat.PKCS12) {
                    OutlinedButton(
                        onClick = { p12Picker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(uiState.p12FileName ?: "Seleccionar archivo .p12 / .pfx")
                    }

                    OutlinedTextField(
                        value = uiState.p12Password,
                        onValueChange = onUpdateP12Password,
                        label = { Text("Contraseña del .p12 (si tiene)") },
                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedButton(
                        onClick = { pemCertPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(uiState.pemCertFileName ?: "Seleccionar certificado (.crt / .pem)")
                    }

                    OutlinedButton(
                        onClick = { pemKeyPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(uiState.pemKeyFileName ?: "Seleccionar clave privada (.key / .pem)")
                    }

                    OutlinedTextField(
                        value = uiState.pemKeyPassword,
                        onValueChange = onUpdatePemKeyPassword,
                        label = { Text("Contraseña de la clave (opcional)") },
                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            uiState.statusMessage?.let { msg ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(msg, style = MaterialTheme.typography.bodySmall)
                }
            }

            uiState.errorMessage?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Button(
                onClick = onConnectClick,
                enabled = !uiState.isConnecting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (uiState.isConnecting) "Conectando..." else "Probar y guardar servidor")
            }
        }
    }
}
