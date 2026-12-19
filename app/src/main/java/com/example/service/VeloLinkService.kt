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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class VeloLinkService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: VeloPreferencesRepository
    private lateinit var transport: VeloTransportManager
    private var locationManager: LocationManager? = null
    private var audioManager: AudioManager? = null

    private var connectionLoopJob: Job? = null
    private var currentConfig = LinkConfig()
    private var lastBatterySentMs = 0L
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
            if (currentConfig.sendBattery && transport.isConnected && now - lastBatterySentMs > 4000L) {
                lastBatterySentMs = now
                serviceScope.launch {
                    transport.sendLine(VeloProtocol.encodeBattery(pct, isCharging, src, tempC, now))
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
                it.copy(lastSpeedKmh = speedKmh, lastAccuracyM = accM)
            }
            if (currentConfig.sendGps && transport.isConnected) {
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
            }
        }

        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    override fun onCreate() {
        super.onCreate()
        repository = VeloPreferencesRepository(applicationContext)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        createNotificationChannel()

        transport = VeloTransportManager(
            context = applicationContext,
            scope = serviceScope,
            onConnected = { transportType, target ->
                handleConnected(transportType, target)
            },
            onLineReceived = { line ->
                handleIncomingLine(line)
            },
            onDisconnected = { reason ->
                VeloLinkHub.setConnectionStatus(
                    if (reason.isNullOrBlank()) ConnectionStatus.Disconnected
                    else ConnectionStatus.Error(reason)
                )
                updateNotification("Reconectando con VeloAuto…")
            }
        )

        observeConfigAndOutbound()
        registerBatteryReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            serviceScope.launch {
                repository.setServiceEnabled(false)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        if (!startForegroundSafe()) {
            VeloLinkHub.setServiceRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        VeloLinkHub.setServiceRunning(true)

        if (intent?.action == ACTION_RECONNECT) {
            transport.closeActiveSocket()
            restartConnectionLoop()
        } else if (connectionLoopJob?.isActive != true) {
            restartConnectionLoop()
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        connectionLoopJob?.cancel()
        stopLocationUpdates()
        unregisterBatteryReceiver()
        transport.release()
        VeloLinkHub.setServiceRunning(false)
        VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafe(): Boolean {
        val notification = buildNotification("Buscando estéreo VeloAuto…")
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
                if (cfg.sendGps && !prevGps) {
                    startLocationUpdates()
                } else if (!cfg.sendGps && prevGps) {
                    stopLocationUpdates()
                }
                if (cfg.nsdAutoDiscovery) {
                    transport.startNsdDiscovery { stereo ->
                        if (!transport.isConnected && currentConfig.serviceEnabled) {
                            serviceScope.launch {
                                transport.connectTcp(stereo.host, stereo.port)
                            }
                        }
                    }
                } else {
                    transport.stopNsdDiscovery()
                }
            }
        }

        serviceScope.launch {
            VeloLinkHub.outboundLines.collect { line ->
                val sent = transport.sendLine(line)
                if (!sent) {
                    VeloLinkHub.setFeedback("Sin enlace activo: cambio guardado en teléfono")
                }
            }
        }
    }

    private fun restartConnectionLoop() {
        connectionLoopJob?.cancel()
        connectionLoopJob = serviceScope.launch {
            startLocationUpdatesIfPermitted()
            while (isActive) {
                val cfg = repository.linkConfigFlow.first()
                currentConfig = cfg
                if (!transport.isConnected) {
                    val discovered = VeloLinkHub.discoveredStereos.value.firstOrNull()
                    val connectedTcp = when {
                        cfg.manualWifiIp.isNotBlank() ->
                            transport.connectTcp(cfg.manualWifiIp, VeloConstants.TCP_PORT)
                        discovered != null ->
                            transport.connectTcp(discovered.host, discovered.port)
                        else -> false
                    }
                    if (!connectedTcp && cfg.btDeviceAddress.isNotBlank()) {
                        transport.connectRfcomm(cfg.btDeviceAddress, cfg.btDeviceName)
                    }
                    if (!transport.isConnected && cfg.nsdAutoDiscovery) {
                        transport.startNsdDiscovery { stereo ->
                            if (!transport.isConnected) {
                                serviceScope.launch {
                                    transport.connectTcp(stereo.host, stereo.port)
                                }
                            }
                        }
                    }
                }
                delay(6500L)
            }
        }
    }

    private fun handleConnected(transportType: TransportType, target: String) {
        updateNotification("Conectado por ${transportType.label} · $target")
        VeloLinkHub.setFeedback("Conectado a $target")
        serviceScope.launch {
            // Request current stereo config immediately upon connecting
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
                VeloLinkHub.updateTelemetry { it.copy(lastCommand = msg.act) }
                if (currentConfig.sendMedia) {
                    val handledBySession =
                        VeloLinkHub.activeMediaCommandHandler?.invoke(msg.act, msg.value) == true
                    if (!handledBySession) {
                        dispatchMediaCommand(msg.act)
                    }
                }
            }
            is IncomingMessage.Unknown -> Unit
        }
    }

    private fun dispatchMediaCommand(action: String) {
        val keyCode = when (action) {
            "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "rw10" -> KeyEvent.KEYCODE_MEDIA_REWIND
            "fw10" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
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

        fun start(context: Context, action: String = ACTION_START) {
            val intent = Intent(context, VeloLinkService::class.java).apply {
                this.action = action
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
