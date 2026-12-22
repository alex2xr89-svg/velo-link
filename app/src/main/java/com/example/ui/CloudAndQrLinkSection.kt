package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import com.example.cloud.GoogleAuthHelper
import com.example.cloud.VeloQrPayload
import com.example.model.ConnectionStatus
import com.example.model.TransportType
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.VeloDivider
import com.example.ui.components.VeloSection
import com.example.ui.components.VeloStatusPill
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.NeonGreenContainer
import com.example.ui.theme.OnNeonGreen
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusMuted
import com.example.ui.theme.SurfaceHigh
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.VeloMonoStyle
import com.google.firebase.auth.FirebaseUser

@Composable
fun CloudAndQrLinkSection(
    savedPin: String,
    currentUser: FirebaseUser?,
    connectionStatus: ConnectionStatus,
    cloudSessionActive: Boolean,
    onLinkPin: (String) -> Unit,
    onQrScanned: (VeloQrPayload) -> Unit,
    onSignedIn: (FirebaseUser) -> Unit,
    onBeforeSignOut: () -> Unit,
    onSignedOut: () -> Unit,
    onAuthFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var pinDraft by remember { mutableStateOf(savedPin) }
    var isAuthLoading by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(savedPin) {
        if (savedPin.isNotEmpty()) {
            pinDraft = savedPin
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            onAuthFeedback("Permiso de cámara requerido para escanear el código QR.")
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onPayloadScanned = { payload ->
                showQrScanner = false
                payload.pin?.let { pinDraft = it }
                onQrScanned(payload)
            },
            onDismiss = { showQrScanner = false }
        )
    }

    val activeTransport = (connectionStatus as? ConnectionStatus.Connected)?.transport ?: TransportType.NONE
    val badgeTag = when {
        activeTransport == TransportType.TCP -> "Wi-Fi"
        activeTransport == TransportType.RFCOMM -> "Bluetooth"
        activeTransport == TransportType.CLOUD -> "Nube"
        cloudSessionActive -> "Nube en espera"
        else -> "PIN / QR"
    }

    VeloSection(
        title = "Enlace rápido QR y Nube (PIN)",
        icon = if (cloudSessionActive) Icons.Rounded.CloudDone else Icons.Rounded.CloudQueue,
        tag = badgeTag
    ) {
        // Active transport indicators strip: Wi-Fi / Bluetooth / Nube
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VeloStatusPill(
                label = "Wi-Fi",
                dotColor = if (activeTransport == TransportType.TCP) NeonGreen else StatusMuted,
                modifier = Modifier.testTag("transport_pill_wifi")
            )
            VeloStatusPill(
                label = "Bluetooth",
                dotColor = if (activeTransport == TransportType.RFCOMM) NeonGreen else StatusMuted,
                modifier = Modifier.testTag("transport_pill_bt")
            )
            VeloStatusPill(
                label = "Nube",
                dotColor = when {
                    activeTransport == TransportType.CLOUD -> StatusInfo
                    cloudSessionActive -> NeonGreen.copy(alpha = 0.7f)
                    else -> StatusMuted
                },
                modifier = Modifier.testTag("transport_pill_cloud")
            )
        }

        VeloDivider()

        // Scan QR button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    val hasCam = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasCam) {
                        showQrScanner = true
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonGreen,
                    contentColor = OnNeonGreen
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("scan_qr_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Escanear QR del estéreo")
            }

            Text(
                text = "Lee al instante IP Wi-Fi, dirección Bluetooth y PIN de 6 dígitos desde la pantalla de Velo.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
        }

        VeloDivider()

        // 6-digit PIN field + Enlazar button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "PIN de 6 dígitos (respaldo en la nube)",
                style = MaterialTheme.typography.bodyLarge,
                color = TextPrimary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = pinDraft,
                    onValueChange = { input ->
                        pinDraft = input.filter { it.isDigit() }.take(6)
                    },
                    placeholder = {
                        Text(
                            "482913",
                            style = VeloMonoStyle,
                            color = TextTertiary
                        )
                    },
                    singleLine = true,
                    textStyle = VeloMonoStyle.copy(color = TextPrimary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (pinDraft.length == 6) onLinkPin(pinDraft)
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonGreen,
                        unfocusedBorderColor = BorderSubtle,
                        cursorColor = NeonGreen,
                        focusedContainerColor = SurfaceHigh,
                        unfocusedContainerColor = SurfaceHigh
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("cloud_pin_input")
                )

                Button(
                    onClick = { onLinkPin(pinDraft) },
                    enabled = pinDraft.length == 6,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonGreenContainer,
                        contentColor = NeonGreen,
                        disabledContainerColor = SurfaceHigh,
                        disabledContentColor = TextTertiary
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (pinDraft.length == 6) NeonGreen else BorderSubtle
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cloud_pin_link_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Enlazar")
                }
            }
        }

        VeloDivider()

        // Google Sign-In / Sign-Out (only needed for Cloud PIN fallback)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = null,
                    tint = if (currentUser != null) NeonGreen else TextTertiary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (currentUser != null) "Cuenta Google vinculada" else "Enlace en la nube (opcional)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = currentUser?.email ?: "Inicia sesión para usar el respaldo por PIN",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (currentUser == null) {
                OutlinedButton(
                    onClick = {
                        isAuthLoading = true
                        authErrorMessage = null
                        GoogleAuthHelper.signInWithGoogle(
                            context = context,
                            credentialManager = credentialManager,
                            scope = scope,
                            onAuthSuccess = { user ->
                                isAuthLoading = false
                                authErrorMessage = null
                                onSignedIn(user)
                            },
                            onAuthError = { msg ->
                                isAuthLoading = false
                                authErrorMessage = msg
                                onAuthFeedback(msg)
                            },
                            onAuthCancelled = {
                                isAuthLoading = false
                                authErrorMessage = "Inicio de sesión cancelado o cerrado. Si no apareció el selector de cuentas, verifica que el APK use el mismo SHA-1 registrado en Firebase."
                            }
                        )
                    },
                    enabled = !isAuthLoading,
                    border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("google_sign_in_button")
                ) {
                    if (isAuthLoading) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = NeonGreen,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Login,
                            contentDescription = null,
                            tint = NeonGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Iniciar sesión", color = NeonGreen, maxLines = 1)
                    }
                }
            } else {
                OutlinedButton(
                    onClick = {
                        isAuthLoading = true
                        authErrorMessage = null
                        onBeforeSignOut()
                        GoogleAuthHelper.signOut(
                            credentialManager = credentialManager,
                            scope = scope,
                            onComplete = {
                                isAuthLoading = false
                                onSignedOut()
                            }
                        )
                    },
                    enabled = !isAuthLoading,
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("google_sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = "Cerrar sesión",
                        tint = StatusError,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cerrar sesión", color = StatusError, maxLines = 1)
                }
            }
        }

        authErrorMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = StatusError,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    .testTag("google_auth_error_text")
            )
        }
    }
}
