package com.example.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.cloud.GoogleAuthHelper
import com.example.cloud.VeloQrPayload
import com.example.data.HotspotCredentialStore
import com.example.data.StereoPhotoRepository
import com.example.data.StoredStereoPhoto
import com.example.data.VeloPreferencesRepository
import com.example.model.ConnectionStatus
import com.example.model.DiscoveredStereo
import com.example.model.LinkConfig
import com.example.model.LiveTelemetry
import com.example.model.PairedDeviceInfo
import com.example.model.StereoSettings
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.example.protocol.IncomingMessage
import com.example.protocol.VeloProtocol
import com.example.routing.LatLon
import com.example.routing.PlaceSuggestion
import com.example.routing.PlannedRouteOption
import com.example.routing.RouteFormatting
import com.example.routing.RouteRepository
import com.example.BuildConfig
import com.example.service.PeerWifiState
import com.example.service.PeerWifiValidation
import com.example.service.PeerWifiValidationResult
import com.example.service.VeloLinkHub
import com.example.service.VeloLinkService
import com.example.service.VeloNotificationListenerService
import com.example.update.AppUpdateChecker
import com.example.update.AppUpdateInfo
import com.example.update.AppUpdateState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PermissionsSnapshot(
    val locationGranted: Boolean = false,
    val bluetoothGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val notificationListenerIncluded: Boolean = false
)

data class RoutePlannerUiState(
    val originQuery: String = "",
    val originSuggestions: List<PlaceSuggestion> = emptyList(),
    val customOrigin: PlaceSuggestion? = null,
    val editingOrigin: Boolean = false,
    val destinationQuery: String = "",
    val destinationSuggestions: List<PlaceSuggestion> = emptyList(),
    val selectedDestination: PlaceSuggestion? = null,
    val routeOptions: List<PlannedRouteOption> = emptyList(),
    val selectedRouteIndex: Int = 0,
    val isSearchingOrigin: Boolean = false,
    val isSearchingDestination: Boolean = false,
    val isCalculatingRoutes: Boolean = false,
    val errorMessage: String? = null,
    val routeSentConfirmation: Boolean = false
)

class VeloLinkViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = VeloPreferencesRepository(appContext)
    private val hotspotCredentialStore = HotspotCredentialStore(appContext)
    private val photoRepository = StereoPhotoRepository(appContext)
    private val routeRepository = RouteRepository()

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
    val activeStereoRoute: StateFlow<IncomingMessage.Route?> = VeloLinkHub.activeRoute
    val cloudSessionActive: StateFlow<Boolean> = VeloLinkHub.cloudSessionActive
    val peerWifiState: StateFlow<PeerWifiState> = VeloLinkHub.peerWifiState
    val peerWifiGatewayIp: StateFlow<String?> = VeloLinkHub.peerWifiGatewayIp

    private val _savedHotspotPassphrase = MutableStateFlow("")
    val savedHotspotPassphrase: StateFlow<String> = _savedHotspotPassphrase.asStateFlow()

    private val _currentUser = MutableStateFlow<FirebaseUser?>(GoogleAuthHelper.currentUser())
    val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

    private val authStateListener = FirebaseAuth.AuthStateListener { auth ->
        _currentUser.value = auth.currentUser
    }

    private val _permissions = MutableStateFlow(readPermissions())
    val permissions: StateFlow<PermissionsSnapshot> = _permissions.asStateFlow()

    private val _pairedDevices = MutableStateFlow<List<PairedDeviceInfo>>(emptyList())
    val pairedDevices: StateFlow<List<PairedDeviceInfo>> = _pairedDevices.asStateFlow()

    private val _stereoPhotos = MutableStateFlow<List<StoredStereoPhoto>>(emptyList())
    val stereoPhotos: StateFlow<List<StoredStereoPhoto>> = _stereoPhotos.asStateFlow()

    private val _photosBusy = MutableStateFlow(false)
    val photosBusy: StateFlow<Boolean> = _photosBusy.asStateFlow()

    private val _routeState = MutableStateFlow(RoutePlannerUiState())
    val routeState: StateFlow<RoutePlannerUiState> = _routeState.asStateFlow()

    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()

    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableUpdate: StateFlow<AppUpdateInfo?> = _availableUpdate.asStateFlow()

    private var dismissedUpdateVersionCode: Int? = null
    private var updateCheckJob: Job? = null

    private var destSearchJob: Job? = null
    private var originSearchJob: Job? = null
    private var routeSentResetJob: Job? = null

    init {
        try {
            Firebase.auth.addAuthStateListener(authStateListener)
        } catch (_: Exception) {
        }
        refreshSystemState()
        viewModelScope.launch {
            _stereoPhotos.value = photoRepository.loadPhotos()
        }
        viewModelScope.launch {
            _savedHotspotPassphrase.value = hotspotCredentialStore.loadPassphrase()
        }
    }

    override fun onCleared() {
        try {
            Firebase.auth.removeAuthStateListener(authStateListener)
        } catch (_: Exception) {
        }
        super.onCleared()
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
            VeloLinkHub.setFeedback("Buscando enlace con VeloAuto…")
        }
    }

    fun disconnectNow() {
        viewModelScope.launch {
            VeloLinkService.start(appContext, VeloLinkService.ACTION_DISCONNECT)
            VeloLinkHub.setFeedback("Desconectado del estéreo")
        }
    }

    fun scanNsdNow() {
        viewModelScope.launch {
            if (!linkConfig.value.nsdAutoDiscovery) {
                repository.setNsdAutoDiscovery(true)
            }
            if (!serviceRunning.value) {
                repository.setServiceEnabled(true)
            }
            VeloLinkService.start(appContext, VeloLinkService.ACTION_SCAN_NSD)
            VeloLinkHub.setFeedback("Buscando VeloAuto en la red local…")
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

    fun connectPeerWifi(ssid: String, passphrase: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val msg = "La conexión Wi-Fi sin cortar datos requiere Android 10 o superior."
            VeloLinkHub.setPeerWifiState(PeerWifiState.Unsupported(msg))
            VeloLinkHub.setFeedback(msg)
            return
        }
        when (val validation = PeerWifiValidation.validateCredentials(ssid, passphrase)) {
            is PeerWifiValidationResult.Invalid -> {
                VeloLinkHub.setPeerWifiState(PeerWifiState.Error(validation.message))
                VeloLinkHub.setFeedback(validation.message)
                return
            }
            is PeerWifiValidationResult.Valid -> {
                viewModelScope.launch {
                    repository.setHotspotSsid(validation.ssid)
                    hotspotCredentialStore.savePassphrase(validation.passphrase)
                    _savedHotspotPassphrase.value = validation.passphrase
                    if (!serviceRunning.value) {
                        repository.setServiceEnabled(true)
                    }
                    VeloLinkService.start(appContext, VeloLinkService.ACTION_CONNECT_PEER_WIFI)
                }
            }
        }
    }

    fun disconnectPeerWifi() {
        if (serviceRunning.value) {
            VeloLinkService.start(appContext, VeloLinkService.ACTION_DISCONNECT_PEER_WIFI)
        } else {
            VeloLinkHub.setPeerWifiGatewayIp(null)
            VeloLinkHub.setPeerWifiState(PeerWifiState.Idle)
        }
    }

    fun saveManualWifiIp(ip: String) {
        viewModelScope.launch {
            repository.setManualWifiIp(ip)
            VeloLinkHub.setFeedback(
                if (ip.isBlank()) "IP manual borrada"
                else "IP Wi-Fi guardada: ${ip.trim()}"
            )
            if (ip.isNotBlank() && serviceRunning.value) {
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
                if (serviceRunning.value) {
                    VeloLinkService.start(appContext, VeloLinkService.ACTION_RECONNECT)
                }
            }
        }
    }

    fun linkWithCloudPin(pinRaw: String) {
        val pin = pinRaw.filter { it.isDigit() }.take(6)
        if (!VeloQrPayload.isValidPin(pin)) {
            VeloLinkHub.setFeedback("Ingresa un PIN válido de 6 dígitos")
            return
        }
        viewModelScope.launch {
            repository.setCloudPin(pin)
            if (_currentUser.value == null) {
                VeloLinkHub.setFeedback("PIN $pin guardado. Inicia sesión con Google para enlazar en la nube.")
                return@launch
            }
            if (!serviceRunning.value) {
                repository.setServiceEnabled(true)
            }
            VeloLinkService.start(
                context = appContext,
                action = VeloLinkService.ACTION_JOIN_CLOUD,
                cloudPin = pin,
                cloudDbId = linkConfig.value.cloudDbId
            )
            VeloLinkHub.setFeedback("Enlazando en la nube con PIN $pin…")
        }
    }

    fun applyScannedQrPayload(payload: VeloQrPayload) {
        viewModelScope.launch {
            repository.applyQrPairingConfig(
                pin = payload.pin,
                ip = payload.ip,
                port = payload.port,
                btName = payload.btName,
                btAddr = payload.btAddr,
                btUuid = payload.uuid,
                dbId = payload.db
            )
            if (!serviceRunning.value) {
                repository.setServiceEnabled(true)
            }
            val summaryParts = buildList {
                if (payload.hasWifi) add("Wi-Fi ${payload.ip}")
                if (payload.hasBluetooth) add("BT ${payload.btName ?: payload.btAddr}")
                if (payload.hasValidPin) add("PIN ${payload.pin}")
            }
            val hasLocal = payload.hasWifi || payload.hasBluetooth
            if (hasLocal) {
                VeloLinkService.start(appContext, VeloLinkService.ACTION_RECONNECT)
            } else if (payload.hasValidPin && _currentUser.value != null) {
                VeloLinkService.start(
                    context = appContext,
                    action = VeloLinkService.ACTION_JOIN_CLOUD,
                    cloudPin = payload.pin,
                    cloudDbId = payload.db ?: linkConfig.value.cloudDbId
                )
            }
            VeloLinkHub.setFeedback("QR cargado: ${summaryParts.joinToString(" · ")}")
        }
    }

    fun onGoogleSignedIn(user: FirebaseUser) {
        _currentUser.value = user
        viewModelScope.launch {
            val cfg = repository.linkConfigFlow.first()
            if (VeloQrPayload.isValidPin(cfg.cloudPin)) {
                if (!serviceRunning.value) {
                    repository.setServiceEnabled(true)
                }
                VeloLinkService.start(
                    context = appContext,
                    action = VeloLinkService.ACTION_JOIN_CLOUD,
                    cloudPin = cfg.cloudPin,
                    cloudDbId = cfg.cloudDbId
                )
                VeloLinkHub.setFeedback("Sesión iniciada · uniendo al PIN ${cfg.cloudPin}")
            } else {
                VeloLinkHub.setFeedback("Sesión iniciada como ${user.email ?: "Google"}")
            }
        }
    }

    fun onBeforeGoogleSignOut() {
        if (serviceRunning.value || cloudSessionActive.value) {
            VeloLinkService.start(appContext, VeloLinkService.ACTION_LEAVE_CLOUD)
        }
    }

    fun onGoogleSignedOut() {
        _currentUser.value = null
        VeloLinkHub.setCloudSessionActive(false)
        VeloLinkHub.setFeedback("Sesión de Google cerrada")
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
            val isCloud = (connectionStatus.value as? ConnectionStatus.Connected)?.transport == com.example.model.TransportType.CLOUD
            var count = 0
            map.forEach { (k, v) ->
                if (VeloLinkHub.enqueueSend(VeloProtocol.encodeConfig(k, v))) count++
                if (isCloud) delay(120L)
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

    fun addStereoPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _photosBusy.value = true
            val (updated, added) = photoRepository.addPhotosFromUris(uris)
            _stereoPhotos.value = updated
            if (added.isEmpty()) {
                _photosBusy.value = false
                VeloLinkHub.setFeedback(
                    if (updated.size >= StereoPhotoRepository.MAX_PHOTOS)
                        "Límite alcanzado (${StereoPhotoRepository.MAX_PHOTOS}/15 fotos)"
                    else "No se pudieron cargar las imágenes seleccionadas"
                )
                return@launch
            }
            val connected = connectionStatus.value is ConnectionStatus.Connected
            if (connected) {
                val sent = sendPhotoBatch(added, clearFirst = false)
                VeloLinkHub.setFeedback("Agregadas y enviadas $sent foto(s) al estéreo")
            } else {
                VeloLinkHub.setFeedback("${added.size} foto(s) guardadas (${updated.size}/${StereoPhotoRepository.MAX_PHOTOS})")
            }
            _photosBusy.value = false
        }
    }

    fun sendAllPhotosToStereo() {
        val photos = _stereoPhotos.value
        if (photos.isEmpty()) return
        if (connectionStatus.value !is ConnectionStatus.Connected) {
            VeloLinkHub.setFeedback("Conecta el estéreo para enviar las fotos")
            return
        }
        viewModelScope.launch {
            _photosBusy.value = true
            val sent = sendPhotoBatch(photos, clearFirst = true)
            VeloLinkHub.setFeedback("Galería enviada: $sent/${photos.size} foto(s)")
            _photosBusy.value = false
        }
    }

    fun removeStereoPhoto(id: String) {
        viewModelScope.launch {
            _stereoPhotos.value = photoRepository.removePhoto(id)
        }
    }

    fun clearAllPhotos() {
        viewModelScope.launch {
            _photosBusy.value = true
            photoRepository.clearAll()
            _stereoPhotos.value = emptyList()
            val queued = VeloLinkHub.enqueueSend(VeloProtocol.encodeClearPhotos())
            val connected = connectionStatus.value is ConnectionStatus.Connected
            VeloLinkHub.setFeedback(
                if (connected && queued) "Fotos borradas en teléfono y estéreo (clear_photos)"
                else "Fotos borradas localmente"
            )
            _photosBusy.value = false
        }
    }

    private suspend fun sendPhotoBatch(
        photos: List<StoredStereoPhoto>,
        clearFirst: Boolean
    ): Int {
        var sentCount = 0
        photos.forEachIndexed { index, photo ->
            val b64 = photoRepository.readBase64NoWrap(photo) ?: return@forEachIndexed
            val isFirst = index == 0
            val isLast = index == photos.lastIndex
            val packet = VeloProtocol.encodePhoto(
                id = photo.id,
                b64 = b64,
                clr = clearFirst && isFirst,
                last = isLast
            )
            if (VeloLinkHub.enqueueSend(packet)) {
                sentCount++
            }
            if (!isLast) {
                delay(VeloProtocol.PHOTO_BATCH_DELAY_MS)
            }
        }
        return sentCount
    }

    fun onRouteDestinationQueryChange(query: String) {
        _routeState.update {
            it.copy(
                destinationQuery = query,
                errorMessage = null,
                routeSentConfirmation = false
            )
        }
        destSearchJob?.cancel()
        if (query.trim().length < 3) {
            _routeState.update { it.copy(destinationSuggestions = emptyList(), isSearchingDestination = false) }
            return
        }
        destSearchJob = viewModelScope.launch {
            delay(500L)
            executeDestinationSearch(query)
        }
    }

    fun searchRouteDestinationNow() {
        val query = _routeState.value.destinationQuery
        if (query.trim().length < 2) return
        destSearchJob?.cancel()
        destSearchJob = viewModelScope.launch {
            executeDestinationSearch(query)
        }
    }

    private suspend fun executeDestinationSearch(query: String) {
        _routeState.update { it.copy(isSearchingDestination = true, errorMessage = null) }
        val near = resolveCurrentPhoneGps()
        routeRepository.searchPlaces(query, near)
            .onSuccess { places ->
                _routeState.update {
                    it.copy(
                        destinationSuggestions = places,
                        isSearchingDestination = false,
                        errorMessage = if (places.isEmpty()) "Sin resultados para \"$query\"" else null
                    )
                }
            }
            .onFailure {
                _routeState.update {
                    it.copy(
                        isSearchingDestination = false,
                        errorMessage = "No se pudo consultar Nominatim. Revisa tu conexión."
                    )
                }
            }
    }

    fun selectRouteDestination(place: PlaceSuggestion) {
        destSearchJob?.cancel()
        _routeState.update {
            it.copy(
                destinationQuery = place.shortName,
                selectedDestination = place,
                destinationSuggestions = emptyList(),
                routeSentConfirmation = false,
                errorMessage = null
            )
        }
        calculateRoutesIfReady()
    }

    fun setEditingRouteOrigin(editing: Boolean) {
        _routeState.update {
            it.copy(
                editingOrigin = editing,
                originQuery = if (editing) it.customOrigin?.shortName.orEmpty() else "",
                originSuggestions = emptyList(),
                errorMessage = null
            )
        }
    }

    fun onRouteOriginQueryChange(query: String) {
        _routeState.update { it.copy(originQuery = query, errorMessage = null) }
        originSearchJob?.cancel()
        if (query.trim().length < 3) {
            _routeState.update { it.copy(originSuggestions = emptyList(), isSearchingOrigin = false) }
            return
        }
        originSearchJob = viewModelScope.launch {
            delay(500L)
            executeOriginSearch(query)
        }
    }

    fun searchRouteOriginNow() {
        val query = _routeState.value.originQuery
        if (query.trim().length < 2) return
        originSearchJob?.cancel()
        originSearchJob = viewModelScope.launch {
            executeOriginSearch(query)
        }
    }

    private suspend fun executeOriginSearch(query: String) {
        _routeState.update { it.copy(isSearchingOrigin = true, errorMessage = null) }
        val near = resolveCurrentPhoneGps()
        routeRepository.searchPlaces(query, near)
            .onSuccess { places ->
                _routeState.update {
                    it.copy(
                        originSuggestions = places,
                        isSearchingOrigin = false,
                        errorMessage = if (places.isEmpty()) "Sin resultados para el origen" else null
                    )
                }
            }
            .onFailure {
                _routeState.update {
                    it.copy(
                        isSearchingOrigin = false,
                        errorMessage = "No se pudo buscar el origen en Nominatim."
                    )
                }
            }
    }

    fun selectRouteOrigin(place: PlaceSuggestion) {
        originSearchJob?.cancel()
        _routeState.update {
            it.copy(
                customOrigin = place,
                originQuery = place.shortName,
                originSuggestions = emptyList(),
                editingOrigin = false,
                routeSentConfirmation = false,
                errorMessage = null
            )
        }
        calculateRoutesIfReady()
    }

    fun resetRouteOriginToGps() {
        _routeState.update {
            it.copy(
                customOrigin = null,
                originQuery = "",
                originSuggestions = emptyList(),
                editingOrigin = false,
                routeSentConfirmation = false,
                errorMessage = null
            )
        }
        calculateRoutesIfReady()
    }

    fun selectRouteOption(index: Int) {
        _routeState.update { it.copy(selectedRouteIndex = index, routeSentConfirmation = false) }
    }

    fun currentPhoneGps(): LatLon? = resolveCurrentPhoneGps()

    private fun calculateRoutesIfReady() {
        val current = _routeState.value
        val dest = current.selectedDestination ?: return
        val origin = current.customOrigin?.latLon ?: resolveCurrentPhoneGps()
        if (origin == null) {
            _routeState.update {
                it.copy(
                    routeOptions = emptyList(),
                    isCalculatingRoutes = false,
                    errorMessage = "Sin GPS del teléfono. Elige un origen personalizado o activa Ubicación."
                )
            }
            return
        }

        viewModelScope.launch {
            _routeState.update {
                it.copy(
                    isCalculatingRoutes = true,
                    errorMessage = null,
                    routeSentConfirmation = false
                )
            }
            routeRepository.fetchRoutes(origin, dest.latLon)
                .onSuccess { options ->
                    if (options.isEmpty()) {
                        _routeState.update {
                            it.copy(
                                routeOptions = emptyList(),
                                isCalculatingRoutes = false,
                                errorMessage = "OSRM no encontró rutas vehiculares para este trayecto."
                            )
                        }
                    } else {
                        _routeState.update {
                            it.copy(
                                routeOptions = options,
                                selectedRouteIndex = options.first().index,
                                isCalculatingRoutes = false,
                                errorMessage = null
                            )
                        }
                    }
                }
                .onFailure {
                    _routeState.update {
                        it.copy(
                            routeOptions = emptyList(),
                            isCalculatingRoutes = false,
                            errorMessage = "Error al calcular rutas con OSRM. Intenta de nuevo."
                        )
                    }
                }
        }
    }

    fun sendSelectedRouteToStereo() {
        val state = _routeState.value
        val dest = state.selectedDestination ?: return
        val route = state.routeOptions.firstOrNull { it.index == state.selectedRouteIndex }
            ?: state.routeOptions.firstOrNull()
            ?: return

        val originPlace = state.customOrigin
        val phoneGps = resolveCurrentPhoneGps()
        val olat = originPlace?.lat ?: phoneGps?.lat
        val olon = originPlace?.lon ?: phoneGps?.lon
        val oname = originPlace?.shortName ?: if (phoneGps != null) "Mi GPS" else null

        val packet = VeloProtocol.encodeRoute(
            name = dest.shortName,
            dlat = dest.lat,
            dlon = dest.lon,
            olat = olat,
            olon = olon,
            oname = oname,
            dist = route.distanceMeters,
            dur = route.durationSeconds,
            idx = route.index,
            lbl = route.label,
            poly = route.encodedPolyline,
            clr = false
        )

        val queued = VeloLinkHub.enqueueSend(packet)
        val connected = connectionStatus.value is ConnectionStatus.Connected
        if (connected && queued) {
            VeloLinkHub.setActiveRoute(
                IncomingMessage.Route(
                    name = dest.shortName,
                    dlat = dest.lat,
                    dlon = dest.lon,
                    olat = olat,
                    olon = olon,
                    oname = oname,
                    dist = route.distanceMeters,
                    dur = route.durationSeconds,
                    idx = route.index,
                    lbl = route.label,
                    poly = route.encodedPolyline,
                    clr = false
                )
            )
            _routeState.update { it.copy(routeSentConfirmation = true) }
            VeloLinkHub.setFeedback("Ruta enviada: ${dest.shortName} (${RouteFormatting.formatSummary(route.distanceMeters, route.durationSeconds)})")
            routeSentResetJob?.cancel()
            routeSentResetJob = viewModelScope.launch {
                delay(2800L)
                _routeState.update { it.copy(routeSentConfirmation = false) }
            }
        } else {
            VeloLinkHub.setFeedback("Conecta el estéreo para enviar la ruta")
        }
    }

    fun clearRoute() {
        destSearchJob?.cancel()
        originSearchJob?.cancel()
        routeSentResetJob?.cancel()
        _routeState.update {
            RoutePlannerUiState(customOrigin = it.customOrigin)
        }
        VeloLinkHub.setActiveRoute(null)
        val sentClearRoute = VeloLinkHub.enqueueSend(VeloProtocol.encodeClearRoutePacket())
        val sentClearCmd = VeloLinkHub.enqueueSend(VeloProtocol.encodeClearRouteCommand())
        val connected = connectionStatus.value is ConnectionStatus.Connected
        VeloLinkHub.setFeedback(
            if (connected && (sentClearRoute || sentClearCmd)) "Ruta quitada del teléfono y estéreo"
            else "Ruta limpiada localmente"
        )
    }

    @SuppressLint("MissingPermission")
    private fun resolveCurrentPhoneGps(): LatLon? {
        val t = telemetry.value
        if (t.lastLat != null && t.lastLon != null) {
            return LatLon(t.lastLat, t.lastLon)
        }
        val fine = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null

        return try {
            val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val candidates = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            ).mapNotNull { provider ->
                try {
                    lm.getLastKnownLocation(provider)
                } catch (_: Exception) {
                    null
                }
            }
            val best = candidates.maxByOrNull { it.time } ?: return null
            VeloLinkHub.updateTelemetry {
                if (it.lastLat == null || it.lastLon == null) {
                    it.copy(lastLat = best.latitude, lastLon = best.longitude)
                } else it
            }
            LatLon(best.latitude, best.longitude)
        } catch (_: Exception) {
            null
        }
    }

    fun checkForAppUpdate(manual: Boolean = false) {
        val url = BuildConfig.UPDATE_CHECK_URL
        if (url.isBlank()) {
            _updateState.value = AppUpdateState.NotConfigured
            if (manual) {
                VeloLinkHub.setFeedback("Actualizaciones automáticas activas en compilaciones de GitHub.")
            }
            return
        }
        if (updateCheckJob?.isActive == true) return
        updateCheckJob = viewModelScope.launch {
            _updateState.value = AppUpdateState.Checking
            AppUpdateChecker.checkForUpdate(url, BuildConfig.VERSION_CODE)
                .onSuccess { info ->
                    if (info != null) {
                        _updateState.value = AppUpdateState.UpdateAvailable(info)
                        if (manual || dismissedUpdateVersionCode != info.versionCode) {
                            _availableUpdate.value = info
                        }
                    } else {
                        _updateState.value = AppUpdateState.UpToDate
                        if (manual) {
                            VeloLinkHub.setFeedback("Ya tienes la última versión (v${BuildConfig.VERSION_NAME})")
                        }
                    }
                }
                .onFailure { err ->
                    val detail = err.localizedMessage ?: "sin conexión"
                    _updateState.value = AppUpdateState.Error(detail)
                    if (manual) {
                        VeloLinkHub.setFeedback("No se pudo revisar actualizaciones ($detail)")
                    }
                }
        }
    }

    fun dismissUpdateDialog() {
        dismissedUpdateVersionCode = _availableUpdate.value?.versionCode
        _availableUpdate.value = null
    }

    fun clearFeedback() {
        VeloLinkHub.setFeedback(null)
    }
}
