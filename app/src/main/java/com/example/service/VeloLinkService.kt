package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.cloud.CloudCommand
import com.example.cloud.CloudLinkRepository
import com.example.cloud.CloudPayloadBuilder
import com.example.cloud.GoogleAuthHelper
import com.example.cloud.VeloQrPayload
import com.example.data.HotspotCredentialStore
import com.example.data.VeloPreferencesRepository
import com.example.model.ConnectionStatus
import com.example.model.LinkConfig
import com.example.model.TransportType
import com.example.model.VeloConstants
import com.example.protocol.IncomingMessage
import com.example.protocol.VeloProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

class VeloLinkService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: VeloPreferencesRepository
    private lateinit var hotspotCredentialStore: HotspotCredentialStore
    private lateinit var cloudRepository: CloudLinkRepository
    private lateinit var transport: VeloTransportManager
    private var locationManager: LocationManager? = null
    private var audioManager: AudioManager? = null

    private var connectionLoopJob: Job? = null
    private var cloudCommandJob: Job? = null
    private var currentConfig = LinkConfig()

    private var lastBatterySentMs = 0L
    private var lastCloudBatterySentMs = 0L
    private var lastCloudBatteryPct: Int? = null
    private var lastCloudBatteryCharging: Boolean? = null
    private var lastCloudGpsSentMs = 0L
    private var lastCloudMediaSentMs = 0L
    private var lastCloudMediaTrackKey: String? = null
    private var lastCloudMediaPlaying: Boolean? = null
    private var lastCloudMediaHadArt: Boolean = false
    private var cloudSettingSeq: Long = 0L

    @Volatile
    private var activeCloudPin: String? = null

    @Volatile
    private var activeCloudDbId: String? = null

    @Volatile
    private var lastProcessedCommandSeq: Long = -1L

    @Volatile
    private var cloudInitialSnapshotSeen: Boolean = false

    @Volatile
    private var userManuallyDisconnected: Boolean = false

    private var batteryReceiverRegistered = false
    private var locationUpdatesActive = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 0
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val src = when (plugged) {
                BatteryManager.BATTERY_PLUGGED_AC -> "ac"
                BatteryManager.BATTERY_PLUGGED_USB -> "usb"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
                else -> "none"
            }
            val tempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
            val now = System.currentTimeMillis()
            VeloLinkHub.updateTelemetry {
                it.copy(
                    batteryPct = pct,
                    isCharging = isCharging,
                    chargeSource = src,
                    batteryTempC = tempC
                )
            }
            if (!currentConfig.sendBattery) return

            if (transport.isConnected) {
                if (now - lastBatterySentMs > 4000L) {
                    lastBatterySentMs = now
                    serviceScope.launch {
                        transport.sendLine(VeloProtocol.encodeBattery(pct, isCharging, src, tempC, now))
                    }
                }
            } else if (isCloudFallbackActive()) {
                val changed = pct != lastCloudBatteryPct || isCharging != lastCloudBatteryCharging
                if (changed || now - lastCloudBatterySentMs >= CLOUD_BATTERY_THROTTLE_MS) {
                    lastCloudBatterySentMs = now
                    lastCloudBatteryPct = pct
                    lastCloudBatteryCharging = isCharging
                    publishCloudField(
                        "battery",
                        CloudPayloadBuilder.buildBatteryMap(pct, isCharging, src, tempC, now)
                    )
                }
            }
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val speedKmh = if (location.hasSpeed()) location.speed * 3.6f else 0f
            val accM = if (location.hasAccuracy()) location.accuracy.toInt() else 15
            val ts = System.currentTimeMillis()
            VeloLinkHub.updateTelemetry {
                it.copy(
                    lastLat = location.latitude,
                    lastLon = location.longitude,
                    lastSpeedKmh = speedKmh,
                    lastAccuracyM = accM
                )
            }
            if (!currentConfig.sendGps) return

            if (transport.isConnected) {
                serviceScope.launch {
                    transport.sendLine(
                        VeloProtocol.encodeGps(
                            lat = location.latitude,
                            lon = location.longitude,
                            speedKmh = speedKmh,
                            accuracyM = accM,
                            timestampMs = ts
                        )
                    )
                }
            } else if (isCloudFallbackActive() && ts - lastCloudGpsSentMs >= CLOUD_GPS_THROTTLE_MS) {
                lastCloudGpsSentMs = ts
                publishCloudField(
                    "gps",
                    CloudPayloadBuilder.buildGpsMap(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        speedKmh = speedKmh,
                        accuracyMeters = accM,
                        timestampMs = ts
                    )
                )
            }
        }

        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    override fun onCreate() {
        super.onCreate()
        repository = VeloPreferencesRepository(applicationContext)
        hotspotCredentialStore = HotspotCredentialStore(applicationContext)
        cloudRepository = CloudLinkRepository(applicationContext)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        createNotificationChannel()

        transport = VeloTransportManager(
            context = applicationContext,
            scope = serviceScope,
            onConnected = { transportType, target ->
                handleLocalConnected(transportType, target)
            },
            onLineReceived = { line ->
                handleIncomingLine(line)
            },
            onDisconnected = { reason ->
                handleLocalDisconnected(reason, userInitiated = false)
            }
        )

        observeConfigAndOutbound()
        registerBatteryReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    repository.setServiceEnabled(false)
                }
                handleLocalDisconnected(null, userInitiated = true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISCONNECT -> {
                handleLocalDisconnected("Desconectado manualmente", userInitiated = true)
                return START_STICKY
            }
            ACTION_DISCONNECT_PEER_WIFI -> {
                transport.disconnectPeerWifi(updateStateToIdle = true, closeTcp = true)
                if (!transport.isBtConnected && !isCloudFallbackActive()) {
                    VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
                    updateNotification("Wi-Fi desconectado · datos móviles activos")
                }
                VeloLinkHub.setFeedback("Hotspot Wi-Fi desconectado")
                return START_STICKY
            }
            ACTION_LEAVE_CLOUD -> {
                serviceScope.launch {
                    leaveCloudSession()
                    if (!transport.isConnected) {
                        VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
                        updateNotification("Desconectado · toca Enlazar para conectar")
                    }
                }
                return START_STICKY
            }
        }

        if (!startForegroundSafe()) {
            VeloLinkHub.setServiceRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        VeloLinkHub.setServiceRunning(true)

        when (intent?.action) {
            ACTION_RECONNECT -> {
                userManuallyDisconnected = false
                transport.stopNsdDiscovery()
                transport.closeActiveSocket(intentional = true)
                startSingleConnectAttempt(allowNsdIfMissing = true)
            }
            ACTION_CONNECT_PEER_WIFI -> {
                userManuallyDisconnected = false
                serviceScope.launch {
                    startLocationUpdatesIfPermitted()
                    val cfg = repository.linkConfigFlow.first()
                    currentConfig = cfg
                    val passphrase = hotspotCredentialStore.loadPassphrase()
                    transport.connectPeerWifi(cfg.hotspotSsid, passphrase, cfg.manualWifiIp)
                }
            }
            ACTION_JOIN_CLOUD -> {
                userManuallyDisconnected = false
                val pinOverride = intent.getStringExtra(EXTRA_CLOUD_PIN)
                val dbOverride = intent.getStringExtra(EXTRA_CLOUD_DB_ID)
                serviceScope.launch {
                    startLocationUpdatesIfPermitted()
                    val cfg = repository.linkConfigFlow.first()
                    currentConfig = cfg
                    val pin = pinOverride?.takeIf { VeloQrPayload.isValidPin(it) } ?: cfg.cloudPin
                    val dbId = dbOverride?.takeIf { it.isNotBlank() } ?: cfg.cloudDbId
                    if (VeloQrPayload.isValidPin(pin)) {
                        joinCloudSession(pin, dbId, updateUiAsCloud = !transport.isConnected)
                    } else {
                        VeloLinkHub.setFeedback("Ingresa un PIN válido de 6 dígitos")
                    }
                }
            }
            ACTION_SCAN_NSD -> {
                userManuallyDisconnected = false
                startTimedNsdScan()
            }
            else -> {
                userManuallyDisconnected = false
                if (!transport.isConnected && connectionLoopJob?.isActive != true) {
                    startSingleConnectAttempt(allowNsdIfMissing = true)
                }
            }
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        connectionLoopJob?.cancel()
        cloudCommandJob?.cancel()
        stopLocationUpdates()
        unregisterBatteryReceiver()
        transport.release()
        VeloLinkHub.setCloudSessionActive(false)
        VeloLinkHub.setServiceRunning(false)
        VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun isCloudFallbackActive(): Boolean {
        return activeCloudPin != null &&
            VeloLinkHub.cloudSessionActive.value &&
            GoogleAuthHelper.currentUser() != null &&
            !transport.isConnected
    }

    private fun startForegroundSafe(): Boolean {
        val notification = buildNotification("Enlace listo · Velo Link")
        return try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val hasLocation = ContextCompat.checkSelfPermission(
                        this, Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(
                            this, Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                    if (hasLocation) {
                        type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                    }
                    val hasBt = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        ContextCompat.checkSelfPermission(
                            this, Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    if (hasBt) {
                        type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    }
                }
                type
            } else {
                0
            }
            ServiceCompat.startForeground(this, VeloConstants.NOTIFICATION_ID, notification, fgsType)
            true
        } catch (_: Exception) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceCompat.startForeground(
                        this,
                        VeloConstants.NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                    true
                } else {
                    startForeground(VeloConstants.NOTIFICATION_ID, notification)
                    true
                }
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun observeConfigAndOutbound() {
        serviceScope.launch {
            repository.linkConfigFlow.collectLatest { cfg ->
                val prevGps = currentConfig.sendGps
                currentConfig = cfg
                transport.updatePeerManualWifiIp(cfg.manualWifiIp)
                if (cfg.sendGps && !prevGps) {
                    startLocationUpdates()
                } else if (!cfg.sendGps && prevGps) {
                    stopLocationUpdates()
                }
                if (!cfg.nsdAutoDiscovery) {
                    transport.stopNsdDiscovery()
                }
            }
        }

        serviceScope.launch {
            VeloLinkHub.outboundLines.collect { line ->
                val sentLocally = transport.sendLine(line)
                if (!sentLocally && isCloudFallbackActive()) {
                    routeLineToCloud(line)
                }
            }
        }
    }

    private fun routeLineToCloud(line: String) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return
        try {
            val json = JSONObject(trimmed)
            val now = System.currentTimeMillis()
            when (json.optString("t")) {
                "media" -> {
                    val title = json.optString("title", "")
                    val artist = json.optString("artist", "")
                    val album = json.optString("album", "")
                    val posMs = json.optLong("pos", 0L)
                    val durMs = json.optLong("dur", 0L)
                    val playing = json.optBoolean("play", false)
                    val speed = json.optDouble("spd", 1.0).toFloat()
                    val source = json.optString("src", "")
                    val art = json.optString("art", "").takeIf { it.isNotEmpty() }

                    val trackKey = "$source|$title|$artist|$album"
                    val trackChanged = trackKey != lastCloudMediaTrackKey
                    val playChanged = playing != lastCloudMediaPlaying
                    val newArtArrived = art != null && !lastCloudMediaHadArt
                    val throttledOut = now - lastCloudMediaSentMs >= CLOUD_MEDIA_THROTTLE_MS

                    if (trackChanged || playChanged || newArtArrived || throttledOut) {
                        lastCloudMediaSentMs = now
                        lastCloudMediaTrackKey = trackKey
                        lastCloudMediaPlaying = playing
                        lastCloudMediaHadArt = art != null
                        publishCloudField(
                            "media",
                            CloudPayloadBuilder.buildMediaMap(
                                title = title,
                                artist = artist,
                                album = album,
                                positionMs = posMs,
                                durationMs = durMs,
                                playing = playing,
                                speed = speed,
                                sourceApp = source,
                                artBase64 = art,
                                timestampMs = now
                            )
                        )
                    }
                }
                "gps" -> {
                    if (now - lastCloudGpsSentMs >= CLOUD_GPS_THROTTLE_MS) {
                        lastCloudGpsSentMs = now
                        publishCloudField(
                            "gps",
                            CloudPayloadBuilder.buildGpsMap(
                                latitude = json.optDouble("lat", 0.0),
                                longitude = json.optDouble("lon", 0.0),
                                speedKmh = json.optDouble("spd", 0.0).toFloat(),
                                accuracyMeters = json.optInt("acc", 15),
                                timestampMs = json.optLong("ts", now)
                            )
                        )
                    }
                }
                "bat" -> {
                    val pct = json.optInt("pct", 0)
                    val charging = json.optBoolean("chg", false)
                    val changed = pct != lastCloudBatteryPct || charging != lastCloudBatteryCharging
                    if (changed || now - lastCloudBatterySentMs >= CLOUD_BATTERY_THROTTLE_MS) {
                        lastCloudBatterySentMs = now
                        lastCloudBatteryPct = pct
                        lastCloudBatteryCharging = charging
                        publishCloudField(
                            "battery",
                            CloudPayloadBuilder.buildBatteryMap(
                                percent = pct,
                                charging = charging,
                                pluggedSource = json.optString("src", "none"),
                                temperatureC = json.optDouble("tmp", 0.0).toFloat(),
                                timestampMs = json.optLong("ts", now)
                            )
                        )
                    }
                }
                "chat" -> {
                    publishCloudField(
                        "chat",
                        CloudPayloadBuilder.buildChatMap(
                            id = json.optString("id", "chat_$now"),
                            app = json.optString("app", ""),
                            sender = json.optString("sender", ""),
                            message = json.optString("msg", ""),
                            timestampMs = json.optLong("ts", now)
                        )
                    )
                }
                "route" -> {
                    val olat = if (json.has("olat") && !json.isNull("olat")) json.optDouble("olat") else null
                    val olon = if (json.has("olon") && !json.isNull("olon")) json.optDouble("olon") else null
                    val oname = json.optString("oname", "").takeIf { it.isNotBlank() }
                    publishCloudField(
                        "route",
                        CloudPayloadBuilder.buildRouteMap(
                            destinationName = json.optString("name", ""),
                            destLat = json.optDouble("dlat", 0.0),
                            destLon = json.optDouble("dlon", 0.0),
                            originLat = olat,
                            originLon = olon,
                            originName = oname,
                            distanceMeters = json.optDouble("dist", 0.0),
                            durationSeconds = json.optDouble("dur", 0.0),
                            routeIndex = json.optInt("idx", 0),
                            label = json.optString("lbl", ""),
                            polyline = json.optString("poly", ""),
                            clear = json.optBoolean("clr", false),
                            timestampMs = now
                        )
                    )
                }
                "cfg" -> {
                    val key = json.optString("k", "")
                    val value = json.optString("v", "")
                    if (key.isNotBlank()) {
                        cloudSettingSeq = maxOf(cloudSettingSeq + 1L, now)
                        publishCloudField(
                            "setting",
                            CloudPayloadBuilder.buildSettingMap(
                                seq = cloudSettingSeq,
                                key = key,
                                value = value,
                                timestampMs = now
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun publishCloudField(fieldName: String, fieldMap: Map<String, Any>) {
        val pin = activeCloudPin ?: return
        val dbId = activeCloudDbId
        if (!VeloQrPayload.isValidPin(pin) || GoogleAuthHelper.currentUser() == null) return
        serviceScope.launch {
            val result = cloudRepository.publishMapField(pin, dbId, fieldName, fieldMap)
            if (result.isSuccess) {
                VeloLinkHub.updateTelemetry {
                    it.copy(
                        packetsSent = it.packetsSent + 1,
                        lastSyncTimeMs = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    private suspend fun joinCloudSession(pin: String, dbId: String?, updateUiAsCloud: Boolean) {
        if (GoogleAuthHelper.currentUser() == null) {
            VeloLinkHub.setFeedback("Inicia sesión con Google para enlazar por PIN en la nube")
            return
        }
        if (!VeloQrPayload.isValidPin(pin)) {
            VeloLinkHub.setFeedback("El PIN debe tener exactamente 6 dígitos")
            return
        }
        val normalizedDb = dbId?.takeIf { it.isNotBlank() } ?: VeloConstants.CLOUD_DATABASE_ID
        val isNewPin = activeCloudPin != pin || activeCloudDbId != normalizedDb
        if (isNewPin) {
            lastProcessedCommandSeq = -1L
            cloudInitialSnapshotSeen = false
            lastCloudMediaTrackKey = null
            lastCloudMediaSentMs = 0L
            lastCloudGpsSentMs = 0L
            lastCloudBatterySentMs = 0L
        }

        val joinResult = cloudRepository.joinSession(pin, normalizedDb)
        if (joinResult.isSuccess) {
            activeCloudPin = pin
            activeCloudDbId = normalizedDb
            VeloLinkHub.setCloudSessionActive(true)
            startCloudCommandListener(pin, normalizedDb)

            if (updateUiAsCloud && !transport.isConnected) {
                VeloLinkHub.setConnectionStatus(ConnectionStatus.Connected("PIN $pin", TransportType.CLOUD))
                updateNotification("Conectado por Nube · PIN $pin")
                VeloLinkHub.setFeedback("Enlazado en la nube · PIN $pin")
                if (currentConfig.sendMedia) {
                    VeloLinkHub.onConnectedMediaTrigger?.invoke()
                }
                if (currentConfig.sendBattery) {
                    val t = VeloLinkHub.telemetry.value
                    t.batteryPct?.let { pct ->
                        lastCloudBatteryPct = pct
                        lastCloudBatteryCharging = t.isCharging
                        lastCloudBatterySentMs = System.currentTimeMillis()
                        publishCloudField(
                            "battery",
                            CloudPayloadBuilder.buildBatteryMap(
                                pct, t.isCharging, t.chargeSource, t.batteryTempC, lastCloudBatterySentMs
                            )
                        )
                    }
                }
            }
        } else {
            val errMsg = joinResult.exceptionOrNull()?.localizedMessage ?: "No se pudo unir al PIN $pin"
            VeloLinkHub.setFeedback("Error nube: $errMsg")
            if (updateUiAsCloud && !transport.isConnected) {
                VeloLinkHub.setConnectionStatus(ConnectionStatus.Error("Nube no disponible"))
                updateNotification("Desconectado · verifica el PIN y tu sesión Google")
            }
        }
    }

    private suspend fun leaveCloudSession() {
        cloudCommandJob?.cancel()
        cloudCommandJob = null
        val pin = activeCloudPin
        val dbId = activeCloudDbId
        activeCloudPin = null
        activeCloudDbId = null
        VeloLinkHub.setCloudSessionActive(false)
        if (!pin.isNullOrBlank()) {
            cloudRepository.leaveSession(pin, dbId)
        }
    }

    private fun startCloudCommandListener(pin: String, dbId: String?) {
        cloudCommandJob?.cancel()
        cloudCommandJob = serviceScope.launch {
            try {
                cloudRepository.observeCommands(pin, dbId).collect { cmd ->
                    handleCloudCommand(cmd)
                }
            } catch (_: Exception) {
                if (activeCloudPin == pin) {
                    VeloLinkHub.setCloudSessionActive(false)
                }
            }
        }
    }

    private fun handleCloudCommand(cmd: CloudCommand) {
        if (!cloudInitialSnapshotSeen) {
            cloudInitialSnapshotSeen = true
            lastProcessedCommandSeq = maxOf(lastProcessedCommandSeq, cmd.seq)
            return
        }
        if (cmd.seq <= lastProcessedCommandSeq) return
        lastProcessedCommandSeq = cmd.seq
        executeStereoCommand(cmd.action, cmd.valueMs)
    }

    private fun handleLocalDisconnected(reason: String?, userInitiated: Boolean) {
        connectionLoopJob?.cancel()
        connectionLoopJob = null
        transport.stopNsdDiscovery()

        if (userInitiated) {
            userManuallyDisconnected = true
            transport.closeActiveSocket(intentional = true)
            serviceScope.launch { leaveCloudSession() }
            VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
            updateNotification("Desconectado · toca Enlazar para conectar")
            VeloLinkHub.setFeedback("Desconectado del estéreo")
            return
        }

        // Local link dropped unexpectedly: automatically fall back to Cloud PIN if signed in
        val cfg = currentConfig
        if (!userManuallyDisconnected &&
            VeloQrPayload.isValidPin(cfg.cloudPin) &&
            GoogleAuthHelper.currentUser() != null
        ) {
            serviceScope.launch {
                joinCloudSession(cfg.cloudPin, cfg.cloudDbId, updateUiAsCloud = true)
            }
            if (!reason.isNullOrBlank()) {
                VeloLinkHub.setFeedback("$reason · usando respaldo en la Nube")
            }
        } else {
            VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
            updateNotification("Desconectado · toca Enlazar para reconectar")
            if (!reason.isNullOrBlank()) {
                VeloLinkHub.setFeedback("$reason · Reconexión automática pausada")
            }
        }
    }

    private fun startSingleConnectAttempt(allowNsdIfMissing: Boolean) {
        connectionLoopJob?.cancel()
        connectionLoopJob = serviceScope.launch {
            startLocationUpdatesIfPermitted()
            val cfg = repository.linkConfigFlow.first()
            currentConfig = cfg
            if (transport.isConnected) return@launch

            val peerGateway = transport.currentPeerWifiGateway
            val discovered = VeloLinkHub.discoveredStereos.value.firstOrNull()
            val connectedTcp = when {
                !peerGateway.isNullOrBlank() ->
                    transport.connectTcp(peerGateway, VeloConstants.TCP_PORT)
                cfg.manualWifiIp.isNotBlank() ->
                    transport.connectTcp(cfg.manualWifiIp, cfg.manualWifiPort)
                discovered != null ->
                    transport.connectTcp(discovered.host, discovered.port)
                else -> false
            }
            if (connectedTcp) {
                // Keep cloud command listener warm if PIN is configured and signed in
                if (VeloQrPayload.isValidPin(cfg.cloudPin) && GoogleAuthHelper.currentUser() != null) {
                    joinCloudSession(cfg.cloudPin, cfg.cloudDbId, updateUiAsCloud = false)
                }
                return@launch
            }

            if (cfg.btDeviceAddress.isNotBlank()) {
                val connectedBt = transport.connectRfcomm(
                    cfg.btDeviceAddress,
                    cfg.btDeviceName,
                    cfg.btUuid
                )
                if (connectedBt) {
                    if (VeloQrPayload.isValidPin(cfg.cloudPin) && GoogleAuthHelper.currentUser() != null) {
                        joinCloudSession(cfg.cloudPin, cfg.cloudDbId, updateUiAsCloud = false)
                    }
                    return@launch
                }
            }

            if (VeloQrPayload.isValidPin(cfg.cloudPin) && GoogleAuthHelper.currentUser() != null) {
                joinCloudSession(cfg.cloudPin, cfg.cloudDbId, updateUiAsCloud = true)
                return@launch
            }

            if (allowNsdIfMissing && cfg.nsdAutoDiscovery && !transport.isConnected) {
                startTimedNsdScan()
            } else if (!transport.isConnected) {
                VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
                updateNotification("Sin conexión · asigna IP, BT o PIN en la nube")
            }
        }
    }

    private fun startTimedNsdScan() {
        connectionLoopJob?.cancel()
        connectionLoopJob = serviceScope.launch {
            val cfg = repository.linkConfigFlow.first()
            currentConfig = cfg
            if (!cfg.nsdAutoDiscovery) {
                VeloLinkHub.setFeedback("Activa la detección NSD para buscar en red local")
                return@launch
            }
            updateNotification("Buscando VeloAuto en red local…")
            transport.startNsdDiscovery { stereo ->
                if (!transport.isConnected) {
                    serviceScope.launch {
                        transport.stopNsdDiscovery()
                        transport.connectTcp(stereo.host, stereo.port)
                    }
                }
            }
            delay(15_000L)
            if (transport.isDiscoveringNsd) {
                transport.stopNsdDiscovery()
                if (!transport.isConnected) {
                    if (VeloQrPayload.isValidPin(cfg.cloudPin) && GoogleAuthHelper.currentUser() != null) {
                        joinCloudSession(cfg.cloudPin, cfg.cloudDbId, updateUiAsCloud = true)
                    } else {
                        VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
                        updateNotification("Búsqueda finalizada · sin estéreo detectado")
                        VeloLinkHub.setFeedback("No se detectó VeloAuto en la red")
                    }
                }
            }
        }
    }

    private fun handleLocalConnected(transportType: TransportType, target: String) {
        userManuallyDisconnected = false
        updateNotification("Conectado por ${transportType.label} · $target")
        VeloLinkHub.setFeedback("Conectado por ${transportType.label} · $target")
        serviceScope.launch {
            transport.sendLine(VeloProtocol.encodeCommand("get_cfg", 0L))
            if (currentConfig.sendMedia) {
                VeloLinkHub.onConnectedMediaTrigger?.invoke()
            }
            if (currentConfig.sendBattery) {
                val t = VeloLinkHub.telemetry.value
                t.batteryPct?.let { pct ->
                    transport.sendLine(
                        VeloProtocol.encodeBattery(pct, t.isCharging, t.chargeSource, t.batteryTempC, System.currentTimeMillis())
                    )
                }
            }
            val cfg = currentConfig
            if (VeloQrPayload.isValidPin(cfg.cloudPin) && GoogleAuthHelper.currentUser() != null && activeCloudPin == null) {
                joinCloudSession(cfg.cloudPin, cfg.cloudDbId, updateUiAsCloud = false)
            }
        }
    }

    private fun handleIncomingLine(line: String) {
        when (val msg = VeloProtocol.parseLine(line)) {
            is IncomingMessage.Config -> {
                if (msg.key.isNotBlank()) {
                    serviceScope.launch {
                        repository.applyStereoConfig(msg.key, msg.value)
                        VeloLinkHub.setFeedback("Estéreo sincronizó: ${msg.key}")
                    }
                }
            }
            is IncomingMessage.Command -> {
                executeStereoCommand(msg.act, msg.value)
            }
            is IncomingMessage.Route -> {
                if (msg.clr) {
                    VeloLinkHub.setActiveRoute(null)
                    VeloLinkHub.setFeedback("Ruta eliminada desde el estéreo")
                } else {
                    VeloLinkHub.setActiveRoute(msg)
                    val label = msg.name.ifBlank { "destino" }
                    VeloLinkHub.setFeedback("Ruta recibida del estéreo: $label")
                }
            }
            is IncomingMessage.Photo -> Unit
            is IncomingMessage.Unknown -> Unit
        }
    }

    private fun executeStereoCommand(action: String, value: Long) {
        VeloLinkHub.updateTelemetry { it.copy(lastCommand = action) }
        when (action) {
            VeloProtocol.ACTION_CLEAR_ROUTE -> {
                VeloLinkHub.setActiveRoute(null)
                VeloLinkHub.setFeedback("Ruta eliminada desde el estéreo")
            }
            VeloProtocol.ACTION_CLEAR_PHOTOS -> {
                VeloLinkHub.setFeedback("Comando clear_photos recibido del estéreo")
            }
            "reset_cards" -> {
                VeloLinkHub.setFeedback("Comando reset_cards recibido del estéreo")
            }
            "get_cfg", "get_config" -> {
                if (currentConfig.sendMedia) VeloLinkHub.onConnectedMediaTrigger?.invoke()
                VeloLinkHub.setFeedback("Estéreo solicitó configuración actual")
            }
            else -> {
                if (currentConfig.sendMedia) {
                    val isSkip = action == "next" || action == "prev"
                    val handledBySession =
                        VeloLinkHub.activeMediaCommandHandler?.invoke(action, value) == true
                    if (!handledBySession) {
                        dispatchMediaCommand(action)
                        if (isSkip) {
                            VeloLinkHub.onTrackSkipTrigger?.invoke()
                        }
                    }
                }
            }
        }
    }

    private fun dispatchMediaCommand(action: String) {
        val keyCode = when (action) {
            "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "rw10", "rewind_10" -> KeyEvent.KEYCODE_MEDIA_REWIND
            "fw10", "forward_10" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
            else -> return
        }
        val am = audioManager ?: return
        val eventTime = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0))
        am.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun registerBatteryReceiver() {
        if (batteryReceiverRegistered) return
        try {
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            batteryReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterBatteryReceiver() {
        if (!batteryReceiverRegistered) return
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: Exception) {
        }
        batteryReceiverRegistered = false
    }

    private fun startLocationUpdatesIfPermitted() {
        if (currentConfig.sendGps) startLocationUpdates()
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        if (locationUpdatesActive) return
        val hasFine = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return

        val lm = locationManager ?: return
        try {
            val provider = when {
                hasFine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> return
            }
            lm.requestLocationUpdates(provider, 1500L, 1f, locationListener, Looper.getMainLooper())
            locationUpdatesActive = true
        } catch (_: Exception) {
        }
    }

    private fun stopLocationUpdates() {
        if (!locationUpdatesActive) return
        try {
            locationManager?.removeUpdates(locationListener)
        } catch (_: Exception) {
        }
        locationUpdatesActive = false
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                VeloConstants.NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(contentText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(VeloConstants.NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VeloLinkService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, VeloConstants.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, "Detener", stopIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "com.example.action.VELO_START"
        const val ACTION_STOP = "com.example.action.VELO_STOP"
        const val ACTION_RECONNECT = "com.example.action.VELO_RECONNECT"
        const val ACTION_DISCONNECT = "com.example.action.VELO_DISCONNECT"
        const val ACTION_SCAN_NSD = "com.example.action.VELO_SCAN_NSD"
        const val ACTION_JOIN_CLOUD = "com.example.action.VELO_JOIN_CLOUD"
        const val ACTION_LEAVE_CLOUD = "com.example.action.VELO_LEAVE_CLOUD"
        const val ACTION_CONNECT_PEER_WIFI = "com.example.action.VELO_CONNECT_PEER_WIFI"
        const val ACTION_DISCONNECT_PEER_WIFI = "com.example.action.VELO_DISCONNECT_PEER_WIFI"

        const val EXTRA_CLOUD_PIN = "extra_cloud_pin"
        const val EXTRA_CLOUD_DB_ID = "extra_cloud_db_id"

        private const val CLOUD_MEDIA_THROTTLE_MS = 5_000L
        private const val CLOUD_GPS_THROTTLE_MS = 2_500L
        private const val CLOUD_BATTERY_THROTTLE_MS = 30_000L

        fun start(
            context: Context,
            action: String = ACTION_START,
            cloudPin: String? = null,
            cloudDbId: String? = null
        ) {
            val intent = Intent(context, VeloLinkService::class.java).apply {
                this.action = action
                if (!cloudPin.isNullOrBlank()) putExtra(EXTRA_CLOUD_PIN, cloudPin)
                if (!cloudDbId.isNullOrBlank()) putExtra(EXTRA_CLOUD_DB_ID, cloudDbId)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, VeloLinkService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
