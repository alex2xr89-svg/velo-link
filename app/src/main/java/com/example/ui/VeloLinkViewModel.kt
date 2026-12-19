package com.example.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.VeloPreferencesRepository
import com.example.model.ConnectionStatus
import com.example.model.DiscoveredStereo
import com.example.model.LinkConfig
import com.example.model.LiveTelemetry
import com.example.model.PairedDeviceInfo
import com.example.model.StereoSettings
import com.example.protocol.VeloProtocol
import com.example.service.VeloLinkHub
import com.example.service.VeloLinkService
import com.example.service.VeloNotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionsSnapshot(
    val locationGranted: Boolean = false,
    val bluetoothGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val notificationListenerIncluded: Boolean = false
)

class VeloLinkViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = VeloPreferencesRepository(appContext)

    val linkConfig: StateFlow<LinkConfig> = repository.linkConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LinkConfig())

    val stereoSettings: StateFlow<StereoSettings> = repository.stereoSettingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StereoSettings())

    val serviceRunning: StateFlow<Boolean> = VeloLinkHub.serviceRunning
    val connectionStatus: StateFlow<ConnectionStatus> = VeloLinkHub.connectionStatus
    val discoveredStereos: StateFlow<List<DiscoveredStereo>> = VeloLinkHub.discoveredStereos
    val telemetry: StateFlow<LiveTelemetry> = VeloLinkHub.telemetry
    val syncFeedback: StateFlow<String?> = VeloLinkHub.lastSyncFeedback
    val currentMediaSummary: StateFlow<String?> = VeloLinkHub.currentMediaSummary
    val lastChatSummary: StateFlow<String?> = VeloLinkHub.lastChatSummary

    private val _permissions = MutableStateFlow(readPermissions())
    val permissions: StateFlow<PermissionsSnapshot> = _permissions.asStateFlow()

    private val _pairedDevices = MutableStateFlow<List<PairedDeviceInfo>>(emptyList())
    val pairedDevices: StateFlow<List<PairedDeviceInfo>> = _pairedDevices.asStateFlow()

    init {
        refreshSystemState()
    }

    fun refreshSystemState() {
        val perms = readPermissions()
        _permissions.value = perms
        _pairedDevices.value = if (perms.bluetoothGranted) loadPairedDevices() else emptyList()
    }

    private fun readPermissions(): PermissionsSnapshot {
        val fine = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val bt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryFree = pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true

        val notifListener = VeloNotificationListenerService.isPermissionGranted(appContext)

        return PermissionsSnapshot(
            locationGranted = fine || coarse,
            bluetoothGranted = bt,
            notificationsGranted = notif,
            batteryUnrestricted = batteryFree,
            notificationListenerIncluded = notifListener
        )
    }

    @SuppressLint("MissingPermission")
    private fun loadPairedDevices(): List<PairedDeviceInfo> {
        return try {
            val manager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = manager?.adapter ?: return emptyList()
            if (!adapter.isEnabled) return emptyList()
            adapter.bondedDevices
                .orEmpty()
                .map { device ->
                    PairedDeviceInfo(
                        name = device.name ?: "Dispositivo Bluetooth",
                        address = device.address
                    )
                }
                .sortedBy { it.name.lowercase() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun setServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setServiceEnabled(enabled)
            if (enabled) {
                VeloLinkService.start(appContext)
                VeloLinkHub.setFeedback("Servicio Velo Link iniciado")
            } else {
                VeloLinkService.stop(appContext)
                VeloLinkHub.setFeedback("Servicio Velo Link detenido")
            }
        }
    }

    fun reconnectNow() {
        viewModelScope.launch {
            if (!serviceRunning.value) {
                repository.setServiceEnabled(true)
            }
            VeloLinkService.start(appContext, VeloLinkService.ACTION_RECONNECT)
            VeloLinkHub.setFeedback("Reconectando con VeloAuto…")
        }
    }

    fun setLinkStartOnBoot(enabled: Boolean) {
        viewModelScope.launch {
            repository.setLinkStartOnBoot(enabled)
            repository.applyStereoConfig("start_on_boot", enabled.toString())
        }
    }

    fun setNsdAutoDiscovery(enabled: Boolean) {
        viewModelScope.launch { repository.setNsdAutoDiscovery(enabled) }
    }

    fun saveManualWifiIp(ip: String) {
        viewModelScope.launch {
            repository.setManualWifiIp(ip)
            VeloLinkHub.setFeedback(
                if (ip.isBlank()) "IP manual borrada (solo NSD/BT)"
                else "IP Wi-Fi guardada: ${ip.trim()}"
            )
            if (serviceRunning.value) {
                VeloLinkService.start(appContext, VeloLinkService.ACTION_RECONNECT)
            }
        }
    }

    fun selectDiscoveredStereo(stereo: DiscoveredStereo) {
        saveManualWifiIp(stereo.host)
    }

    fun selectBluetoothDevice(device: PairedDeviceInfo?) {
        viewModelScope.launch {
            if (device == null) {
                repository.setBtDevice("", "")
                VeloLinkHub.setFeedback("Dispositivo Bluetooth desvinculado")
            } else {
                repository.setBtDevice(device.name, device.address)
                VeloLinkHub.setFeedback("Bluetooth seleccionado: ${device.name}")
            }
        }
    }

    fun setSendMedia(enabled: Boolean) {
        viewModelScope.launch { repository.setSendMedia(enabled) }
    }

    fun setSendGps(enabled: Boolean) {
        viewModelScope.launch { repository.setSendGps(enabled) }
    }

    fun setSendBattery(enabled: Boolean) {
        viewModelScope.launch { repository.setSendBattery(enabled) }
    }

    fun setSendNotifications(enabled: Boolean) {
        viewModelScope.launch { repository.setSendNotifications(enabled) }
    }

    fun updateStereoSetting(key: String, value: String) {
        viewModelScope.launch {
            repository.applyStereoConfig(key, value)
            if (key == "start_on_boot") {
                repository.setLinkStartOnBoot(value == "true")
            }
            val queued = VeloLinkHub.enqueueSend(VeloProtocol.encodeConfig(key, value))
            val connected = connectionStatus.value is ConnectionStatus.Connected
            VeloLinkHub.setFeedback(
                if (queued && connected) "Enviado: $key = $value"
                else "Guardado: $key = $value"
            )
        }
    }

    fun sendAllSettings() {
        viewModelScope.launch {
            val map = repository.stereoSettingsFlow.first().toConfigMap()
            var count = 0
            map.forEach { (k, v) ->
                if (VeloLinkHub.enqueueSend(VeloProtocol.encodeConfig(k, v))) count++
            }
            val connected = connectionStatus.value is ConnectionStatus.Connected
            VeloLinkHub.setFeedback(
                if (connected) "Enviados $count ajustes al estéreo"
                else "Sin enlace activo ($count ajustes guardados)"
            )
        }
    }

    fun requestStereoConfig() {
        val line = VeloProtocol.encodeCommand("get_cfg", 0L)
        VeloLinkHub.enqueueSend(line)
        val connected = connectionStatus.value is ConnectionStatus.Connected
        VeloLinkHub.setFeedback(
            if (connected) "Solicitando configuración actual (get_cfg)…"
            else "Conecta el estéreo para leer su configuración"
        )
    }

    fun resetCards() {
        val line = VeloProtocol.encodeCommand("reset_cards", 0L)
        VeloLinkHub.enqueueSend(line)
        val connected = connectionStatus.value is ConnectionStatus.Connected
        VeloLinkHub.setFeedback(
            if (connected) "Comando reset_cards enviado al estéreo"
            else "Conecta el estéreo para restablecer tarjetas"
        )
    }

    fun clearFeedback() {
        VeloLinkHub.setFeedback(null)
    }
}
