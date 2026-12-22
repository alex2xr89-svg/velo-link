package com.example.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.model.ConnectionStatus
import com.example.model.VeloConstants
import com.example.service.VeloNotificationListenerService
import com.example.update.AppUpdateState
import com.example.ui.components.VeloDivider
import com.example.ui.components.VeloSection
import com.example.ui.components.VeloStatusPill
import com.example.ui.components.VeloSwitchRow
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.OnNeonGreen
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusMuted
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.SurfaceHigh
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.VeloMonoStyle

@Composable
fun ConnectionPermissionsTab(
    viewModel: VeloLinkViewModel,
    contentPadding: PaddingValues = PaddingValues(16.dp)
) {
    val context = LocalContext.current
    val linkConfig by viewModel.linkConfig.collectAsStateWithLifecycle()
    val serviceRunning by viewModel.serviceRunning.collectAsStateWithLifecycle()
    val connectionStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val discoveredStereos by viewModel.discoveredStereos.collectAsStateWithLifecycle()
    val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val currentMediaSummary by viewModel.currentMediaSummary.collectAsStateWithLifecycle()
    val lastChatSummary by viewModel.lastChatSummary.collectAsStateWithLifecycle()
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val cloudSessionActive by viewModel.cloudSessionActive.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    var wifiIpInput by remember { mutableStateOf(linkConfig.manualWifiIp) }
    LaunchedEffect(linkConfig.manualWifiIp) {
        if (linkConfig.manualWifiIp.isNotEmpty()) {
            wifiIpInput = linkConfig.manualWifiIp
        }
    }

    var btMenuExpanded by remember { mutableStateOf(false) }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.refreshSystemState() }

    val bluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshSystemState() }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshSystemState() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Section 1: Background Service
        item {
            VeloSection(
                title = "Servicio en segundo plano",
                icon = Icons.Rounded.PowerSettingsNew,
                tag = "dataSync|location|bt"
            ) {
                VeloSwitchRow(
                    title = "Activar servicio Velo Link",
                    subtitle = if (serviceRunning) {
                        "Ejecutándose en segundo plano"
                    } else {
                        "Detenido · Activa para enlazar con VeloAuto"
                    },
                    checked = linkConfig.serviceEnabled || serviceRunning,
                    onCheckedChange = { viewModel.setServiceEnabled(it) },
                    testTag = "service_enabled_switch"
                )
                VeloDivider()
                VeloSwitchRow(
                    title = "Iniciar al encender el teléfono",
                    subtitle = "Ejecuta el enlace tras reiniciar (BOOT_COMPLETED)",
                    checked = linkConfig.startOnBoot,
                    onCheckedChange = { viewModel.setLinkStartOnBoot(it) },
                    testTag = "start_on_boot_link_switch"
                )
                VeloDivider()
                val (statusText, statusColor) = when (val st = connectionStatus) {
                    is ConnectionStatus.Connected -> "${st.transport.label} · ${st.target}" to NeonGreen
                    is ConnectionStatus.Connecting -> "Conectando a ${st.target}…" to StatusWarning
                    is ConnectionStatus.Discovering -> st.detail to StatusWarning
                    is ConnectionStatus.Error -> st.message to StatusError
                    ConnectionStatus.Disconnected -> "Sin conexión con el estéreo" to StatusMuted
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val metaParts = buildList {
                                telemetry.batteryPct?.let { add("Bat $it%") }
                                telemetry.lastSpeedKmh?.let { add("${"%.0f".format(it)} km/h") }
                                if (telemetry.packetsSent > 0) add("${telemetry.packetsSent} paq.")
                            }
                            if (metaParts.isNotEmpty()) {
                                Text(
                                    text = metaParts.joinToString(" · "),
                                    style = VeloMonoStyle,
                                    color = TextTertiary
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    val isLinkedOrBusy = connectionStatus is ConnectionStatus.Connected ||
                        connectionStatus is ConnectionStatus.Connecting ||
                        connectionStatus is ConnectionStatus.Discovering
                    if (isLinkedOrBusy) {
                        OutlinedButton(
                            onClick = { viewModel.disconnectNow() },
                            border = BorderStroke(1.dp, StatusError.copy(alpha = 0.65f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("disconnect_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LinkOff,
                                contentDescription = "Desconectar",
                                tint = StatusError,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Desconectar", color = StatusError)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { viewModel.reconnectNow() },
                            border = BorderStroke(1.dp, BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("reconnect_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Enlazar",
                                tint = NeonGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Enlazar", color = NeonGreen)
                        }
                    }
                }
            }
        }

        // Section 2: QR Scanner & Cloud PIN Backup (Google Sign-In optional, only for cloud)
        item {
            CloudAndQrLinkSection(
                savedPin = linkConfig.cloudPin,
                currentUser = currentUser,
                connectionStatus = connectionStatus,
                cloudSessionActive = cloudSessionActive,
                onLinkPin = { viewModel.linkWithCloudPin(it) },
                onQrScanned = { payload ->
                    payload.ip?.let { wifiIpInput = it }
                    viewModel.applyScannedQrPayload(payload)
                },
                onSignedIn = { viewModel.onGoogleSignedIn(it) },
                onBeforeSignOut = { viewModel.onBeforeGoogleSignOut() },
                onSignedOut = { viewModel.onGoogleSignedOut() },
                onAuthFeedback = { com.example.service.VeloLinkHub.setFeedback(it) }
            )
        }

        // Section 3: NSD / Wi-Fi TCP / Bluetooth RFCOMM
        item {
            VeloSection(
                title = "Conexión con VeloAuto",
                icon = Icons.Rounded.Link,
                tag = "TCP ${VeloConstants.TCP_PORT}"
            ) {
                VeloSwitchRow(
                    title = "Detección por NSD al enlazar",
                    subtitle = "${VeloConstants.NSD_SERVICE_TYPE} · ${VeloConstants.NSD_SERVICE_NAME} (no insiste al desconectar)",
                    checked = linkConfig.nsdAutoDiscovery,
                    onCheckedChange = { viewModel.setNsdAutoDiscovery(it) },
                    testTag = "nsd_auto_switch",
                    icon = Icons.Rounded.Wifi
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = { viewModel.scanNsdNow() },
                        border = BorderStroke(1.dp, BorderSubtle),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("scan_nsd_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Buscar en red local",
                            tint = NeonGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Buscar ahora", color = NeonGreen)
                    }
                }

                if (discoveredStereos.isNotEmpty()) {
                    VeloDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Estéreos detectados en red local",
                            style = MaterialTheme.typography.labelMedium,
                            color = NeonGreen
                        )
                        discoveredStereos.forEach { stereo ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        wifiIpInput = stereo.host
                                        viewModel.selectDiscoveredStereo(stereo)
                                    }
                                    .testTag("discovered_${stereo.host}"),
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceHigh,
                                border = BorderStroke(1.dp, BorderSubtle)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stereo.name,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "${stereo.host}:${stereo.port}",
                                        style = VeloMonoStyle,
                                        color = NeonGreen
                                    )
                                }
                            }
                        }
                    }
                }

                VeloDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "IP Wi-Fi manual (opcional)",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = wifiIpInput,
                            onValueChange = { wifiIpInput = it },
                            placeholder = {
                                Text(
                                    "192.168.43.1",
                                    style = VeloMonoStyle,
                                    color = TextTertiary
                                )
                            },
                            singleLine = true,
                            textStyle = VeloMonoStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = NeonGreen,
                                unfocusedBorderColor = BorderSubtle,
                                cursorColor = NeonGreen,
                                focusedContainerColor = SurfaceHigh,
                                unfocusedContainerColor = SurfaceHigh
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("wifi_ip_input")
                        )
                        Button(
                            onClick = { viewModel.saveManualWifiIp(wifiIpInput) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonGreen,
                                contentColor = OnNeonGreen
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                            modifier = Modifier.testTag("save_wifi_ip_button")
                        ) {
                            Text("Guardar")
                        }
                    }
                    Text(
                        text = "Puerto fijo TCP ${VeloConstants.TCP_PORT} · protocolo JSON UTF-8 por línea (\\n)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary
                    )
                }

                VeloDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            tint = NeonGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Bluetooth clásico (RFCOMM)",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    Text(
                        text = "UUID ${VeloConstants.RFCOMM_UUID}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary
                    )
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                viewModel.refreshSystemState()
                                btMenuExpanded = true
                            },
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bt_device_selector_button")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (linkConfig.btDeviceName.isNotBlank()) {
                                        "${linkConfig.btDeviceName} (${linkConfig.btDeviceAddress})"
                                    } else {
                                        "Seleccionar dispositivo emparejado"
                                    },
                                    color = if (linkConfig.btDeviceName.isNotBlank()) NeonGreen else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = btMenuExpanded,
                            onDismissRequest = { btMenuExpanded = false },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            DropdownMenuItem(
                                text = { Text("Ninguno (solo Wi-Fi)") },
                                onClick = {
                                    viewModel.selectBluetoothDevice(null)
                                    btMenuExpanded = false
                                }
                            )
                            if (pairedDevices.isEmpty()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (permissions.bluetoothGranted) {
                                                "No hay dispositivos Bluetooth emparejados"
                                            } else {
                                                "Otorga permiso de Bluetooth cercano primero"
                                            },
                                            color = TextSecondary
                                        )
                                    },
                                    enabled = false,
                                    onClick = {}
                                )
                            } else {
                                pairedDevices.forEach { device ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(device.name)
                                                Text(
                                                    device.address,
                                                    style = VeloMonoStyle,
                                                    color = TextTertiary
                                                )
                                            }
                                        },
                                        onClick = {
                                            viewModel.selectBluetoothDevice(device)
                                            btMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 3: Data Streams
        item {
            VeloSection(
                title = "Envío de datos al estéreo",
                icon = Icons.Rounded.Sensors,
                tag = "UTF-8 JSON"
            ) {
                VeloSwitchRow(
                    title = "Música y comandos remotos",
                    subtitle = currentMediaSummary?.let { "En curso: $it" }
                        ?: "Título, artista, álbum, progreso, carátula JPEG Base64 y comandos remotos",
                    checked = linkConfig.sendMedia,
                    onCheckedChange = { viewModel.setSendMedia(it) },
                    testTag = "send_media_switch",
                    icon = Icons.Rounded.GraphicEq
                )
                VeloDivider()
                VeloSwitchRow(
                    title = "GPS y velocidad",
                    subtitle = "Envía lat, lon, velocidad (km/h) y precisión",
                    checked = linkConfig.sendGps,
                    onCheckedChange = { viewModel.setSendGps(it) },
                    testTag = "send_gps_switch",
                    icon = Icons.Rounded.LocationOn
                )
                VeloDivider()
                VeloSwitchRow(
                    title = "Batería del teléfono",
                    subtitle = "Porcentaje, estado de carga, fuente y temperatura",
                    checked = linkConfig.sendBattery,
                    onCheckedChange = { viewModel.setSendBattery(it) },
                    testTag = "send_battery_switch",
                    icon = Icons.Rounded.BatteryChargingFull
                )
                VeloDivider()
                VeloSwitchRow(
                    title = "Notificaciones de chat",
                    subtitle = lastChatSummary?.let { "Última: $it" }
                        ?: "WhatsApp, Messenger, Facebook y Facebook Lite",
                    checked = linkConfig.sendNotifications,
                    onCheckedChange = { viewModel.setSendNotifications(it) },
                    testTag = "send_notifications_switch",
                    icon = Icons.Rounded.NotificationsActive
                )
            }
        }

        // Section 4: Permissions Checklist
        item {
            VeloSection(
                title = "Permisos del sistema",
                icon = Icons.Rounded.Security
            ) {
                PermissionActionRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Acceso a notificaciones",
                    subtitle = "NotificationListenerService + MediaSessionManager",
                    statusLabel = if (permissions.notificationListenerIncluded) "Activo" else "Pendiente",
                    isGranted = permissions.notificationListenerIncluded,
                    testTag = "perm_notification_listener_button",
                    onConfigure = { VeloNotificationListenerService.openSettings(context) }
                )
                VeloDivider()
                PermissionActionRow(
                    icon = Icons.Rounded.LocationOn,
                    title = "Ubicación",
                    subtitle = "Necesario para enviar GPS y velocidad",
                    statusLabel = if (permissions.locationGranted) "Activo" else "Pendiente",
                    isGranted = permissions.locationGranted,
                    testTag = "perm_location_button",
                    onConfigure = {
                        locationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                )
                VeloDivider()
                PermissionActionRow(
                    icon = Icons.Rounded.Bluetooth,
                    title = "Bluetooth cercano",
                    subtitle = "Necesario para listar y enlazar RFCOMM",
                    statusLabel = if (permissions.bluetoothGranted) "Activo" else "Pendiente",
                    isGranted = permissions.bluetoothGranted,
                    testTag = "perm_bluetooth_button",
                    onConfigure = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            bluetoothLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        } else {
                            viewModel.refreshSystemState()
                        }
                    }
                )
                VeloDivider()
                PermissionActionRow(
                    icon = Icons.Rounded.Notifications,
                    title = "Notificaciones",
                    subtitle = "Muestra el estado persistente del servicio",
                    statusLabel = if (permissions.notificationsGranted) "Activo" else "Pendiente",
                    isGranted = permissions.notificationsGranted,
                    testTag = "perm_notifications_button",
                    onConfigure = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            }
                            try {
                                context.startActivity(intent)
                            } catch (_: Exception) {
                            }
                        }
                    }
                )
                VeloDivider()
                PermissionActionRow(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "Sin restricción de batería",
                    subtitle = "Evita que Android suspenda el enlace",
                    statusLabel = if (permissions.batteryUnrestricted) "Activo" else "Optimizada",
                    isGranted = permissions.batteryUnrestricted,
                    testTag = "perm_battery_button",
                    onConfigure = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        } catch (_: Exception) {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                            try {
                                context.startActivity(intent)
                            } catch (_: Exception) {
                            }
                        }
                    }
                )
            }
        }

        // Section 5: Version & Updates
        item {
            VeloSection(
                title = "Versión y actualizaciones",
                icon = Icons.Rounded.SystemUpdate,
                tag = "v${BuildConfig.VERSION_NAME}"
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Velo Link v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val updateSubtitle = when (val st = updateState) {
                            AppUpdateState.Checking -> "Buscando nueva versión…"
                            AppUpdateState.UpToDate -> "Ya tienes la última versión"
                            AppUpdateState.NotConfigured -> "Compila en GitHub para activar avisos"
                            is AppUpdateState.UpdateAvailable -> "Nueva versión disponible: v${st.info.versionName}"
                            is AppUpdateState.Error -> "Sin conexión al revisar"
                            AppUpdateState.Idle -> "Revisa si hay una actualización en GitHub"
                        }
                        Text(
                            text = updateSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (updateState is AppUpdateState.UpdateAvailable) NeonGreen else TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    val checking = updateState is AppUpdateState.Checking
                    OutlinedButton(
                        onClick = { viewModel.checkForAppUpdate(manual = true) },
                        enabled = !checking,
                        border = BorderStroke(1.dp, BorderSubtle),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.testTag("check_update_button")
                    ) {
                        if (checking) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = NeonGreen,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Buscar actualización",
                                tint = NeonGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Buscar", color = NeonGreen)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    statusLabel: String,
    isGranted: Boolean,
    testTag: String,
    onConfigure: () -> Unit,
    isWarning: Boolean = false,
    buttonLabel: String = "Configurar"
) {
    val pillColor = when {
        isGranted -> NeonGreen
        isWarning -> StatusWarning
        else -> StatusError
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isGranted) Icons.Rounded.CheckCircle else icon,
            contentDescription = null,
            tint = pillColor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            VeloStatusPill(label = statusLabel, dotColor = pillColor)
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(
            onClick = onConfigure,
            border = BorderStroke(1.dp, if (isGranted) BorderSubtle else pillColor.copy(alpha = 0.6f)),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.testTag(testTag)
        ) {
            Text(
                text = buttonLabel,
                style = MaterialTheme.typography.labelLarge,
                color = if (isGranted) TextSecondary else pillColor
            )
        }
    }
}
