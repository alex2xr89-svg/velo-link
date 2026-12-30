package com.example.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiProtectedSetup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.model.VeloConstants
import com.example.service.PeerWifiState
import com.example.service.PeerWifiValidation
import com.example.service.PeerWifiValidationResult
import com.example.service.VeloLinkHub
import com.example.ui.components.VeloDivider
import com.example.ui.components.VeloSection
import com.example.ui.components.VeloStatusPill
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusMuted
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.SurfaceHigh
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.VeloMonoStyle

@Composable
fun DirectHotspotWifiCard(
    savedSsid: String,
    savedPassphrase: String,
    peerWifiState: PeerWifiState,
    onConnect: (ssid: String, passphrase: String) -> Unit,
    onDisconnect: () -> Unit
) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary

    var ssidInput by rememberSaveable { mutableStateOf(savedSsid) }
    var passphraseInput by rememberSaveable { mutableStateOf(savedPassphrase) }
    var passphraseVisible by rememberSaveable { mutableStateOf(false) }
    var inlineError by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(savedSsid) {
        if (ssidInput.isEmpty() && savedSsid.isNotEmpty()) {
            ssidInput = savedSsid
        }
    }

    LaunchedEffect(savedPassphrase) {
        if (passphraseInput.isEmpty() && savedPassphrase.isNotEmpty()) {
            passphraseInput = savedPassphrase
        }
    }

    val (pillLabel, pillColor, statusDetail) = when (peerWifiState) {
        PeerWifiState.Idle -> Triple(
            "Listo",
            StatusMuted,
            "Conecta al hotspot local de Velo manteniendo activos tus datos 4G/5G."
        )
        is PeerWifiState.Connecting -> Triple(
            "Conectando…",
            StatusWarning,
            "Solicitando enlace directo a \"${peerWifiState.ssid}\" (máx. 30 s)…"
        )
        is PeerWifiState.Connected -> {
            if (peerWifiState.socketConnected) {
                Triple(
                    "Conectado",
                    accent,
                    "Conectado (Wi-Fi directo) · ${peerWifiState.gatewayIp ?: "estéreo"}:${VeloConstants.TCP_PORT}"
                )
            } else if (peerWifiState.waitingReverseLink) {
                val ipLabel = peerWifiState.localIp ?: peerWifiState.gatewayIp ?: "IP local"
                Triple(
                    "Sin cortar datos",
                    StatusWarning,
                    "Wi-Fi enlazado ($ipLabel) · esperando enlace con el estéreo…"
                )
            } else if (!peerWifiState.socketError.isNullOrBlank()) {
                Triple(
                    "Error TCP",
                    StatusError,
                    "Wi-Fi enlazado a \"${peerWifiState.ssid}\", pero falló TCP:\n${peerWifiState.socketError}"
                )
            } else {
                Triple(
                    "Sin cortar datos",
                    StatusWarning,
                    if (peerWifiState.localIp != null) {
                        "Wi-Fi enlazado (${peerWifiState.localIp}) · esperando enlace con el estéreo…"
                    } else {
                        "Wi-Fi enlazado a \"${peerWifiState.ssid}\" · obteniendo IP del estéreo…"
                    }
                )
            }
        }
        is PeerWifiState.Error -> Triple(
            "Error",
            StatusError,
            peerWifiState.message
        )
        is PeerWifiState.Unsupported -> Triple(
            "Android 10+",
            StatusError,
            peerWifiState.message
        )
    }

    val isConnecting = peerWifiState is PeerWifiState.Connecting
    val isConnected = peerWifiState is PeerWifiState.Connected

    fun attemptConnect() {
        when (val validation = PeerWifiValidation.validateCredentials(ssidInput, passphraseInput)) {
            is PeerWifiValidationResult.Invalid -> {
                inlineError = validation.message
            }
            is PeerWifiValidationResult.Valid -> {
                inlineError = null
                onConnect(validation.ssid, validation.passphrase)
            }
        }
    }

    VeloSection(
        title = "Wi-Fi directo al estéreo",
        icon = Icons.Rounded.WifiProtectedSetup,
        tag = "Sin cortar datos"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = if (isConnected) accent else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Hotspot local (Android 10+)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                VeloStatusPill(
                    label = pillLabel,
                    dotColor = pillColor,
                    modifier = Modifier.testTag("peer_wifi_status_pill")
                )
            }

            val hasSocketError = peerWifiState is PeerWifiState.Connected &&
                !peerWifiState.socketConnected &&
                !peerWifiState.socketError.isNullOrBlank()
            Text(
                text = statusDetail,
                style = MaterialTheme.typography.bodySmall,
                color = if (
                    peerWifiState is PeerWifiState.Error ||
                    peerWifiState is PeerWifiState.Unsupported ||
                    hasSocketError
                ) {
                    StatusError
                } else {
                    TextSecondary
                },
                modifier = Modifier.testTag("peer_wifi_status_text")
            )

            OutlinedTextField(
                value = ssidInput,
                onValueChange = {
                    ssidInput = it
                    inlineError = null
                },
                label = { Text("Nombre del hotspot (SSID)") },
                placeholder = { Text("Ej. VeloAuto_Hotspot", color = TextTertiary) },
                singleLine = true,
                enabled = !isConnecting && !isConnected,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = BorderSubtle,
                    cursorColor = accent,
                    focusedLabelColor = accent,
                    focusedContainerColor = SurfaceHigh,
                    unfocusedContainerColor = SurfaceHigh,
                    disabledContainerColor = SurfaceHigh.copy(alpha = 0.6f),
                    disabledBorderColor = BorderSubtle.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("peer_wifi_ssid_input")
            )

            OutlinedTextField(
                value = passphraseInput,
                onValueChange = {
                    passphraseInput = it
                    inlineError = null
                },
                label = { Text("Contraseña WPA2 (vacía si es abierta)") },
                placeholder = { Text("Mínimo 8 caracteres", color = TextTertiary) },
                singleLine = true,
                enabled = !isConnecting && !isConnected,
                visualTransformation = if (passphraseVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { attemptConnect() }
                ),
                trailingIcon = {
                    IconButton(
                        onClick = { passphraseVisible = !passphraseVisible },
                        modifier = Modifier.testTag("peer_wifi_toggle_password")
                    ) {
                        Icon(
                            imageVector = if (passphraseVisible) {
                                Icons.Rounded.VisibilityOff
                            } else {
                                Icons.Rounded.Visibility
                            },
                            contentDescription = if (passphraseVisible) {
                                "Ocultar contraseña"
                            } else {
                                "Mostrar contraseña"
                            },
                            tint = TextSecondary
                        )
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = BorderSubtle,
                    cursorColor = accent,
                    focusedLabelColor = accent,
                    focusedContainerColor = SurfaceHigh,
                    unfocusedContainerColor = SurfaceHigh,
                    disabledContainerColor = SurfaceHigh.copy(alpha = 0.6f),
                    disabledBorderColor = BorderSubtle.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("peer_wifi_password_input")
            )

            inlineError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusError,
                    modifier = Modifier.testTag("peer_wifi_inline_error")
                )
            }

            if (isConnected) {
                Button(
                    onClick = onDisconnect,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StatusError.copy(alpha = 0.16f),
                        contentColor = StatusError
                    ),
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.5f)),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("peer_wifi_action_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LinkOff,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Desconectar Wi-Fi")
                }
            } else if (isConnecting) {
                OutlinedButton(
                    onClick = onDisconnect,
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("peer_wifi_action_button")
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = StatusWarning,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Cancelar conexión", color = StatusWarning)
                }
            } else {
                Button(
                    onClick = { attemptConnect() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = onAccent
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("peer_wifi_action_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Conectar sin cortar datos")
                }
            }

            VeloDivider()

            OutlinedButton(
                onClick = {
                    val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        VeloLinkHub.setFeedback("No se pudieron abrir los ajustes de Wi-Fi")
                    }
                },
                border = BorderStroke(1.dp, BorderSubtle),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("peer_wifi_open_system_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Ajustes Wi-Fi del sistema", color = TextSecondary)
            }

            Text(
                text = "Como Android Auto inalámbrico: solo el tráfico TCP :${VeloConstants.TCP_PORT} de Velo Link usa el hotspot. Spotify, WhatsApp, Maps, Chrome y la Nube siguen con tus datos 4G/5G. La contraseña se cifra con AndroidKeyStore.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
            if (isConnected && peerWifiState is PeerWifiState.Connected && peerWifiState.gatewayIp != null) {
                Text(
                    text = "Gateway detectado: ${peerWifiState.gatewayIp}",
                    style = VeloMonoStyle,
                    color = accent
                )
            }
        }
    }
}
