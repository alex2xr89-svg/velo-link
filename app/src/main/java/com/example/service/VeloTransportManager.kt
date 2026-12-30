package com.example.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import com.example.model.ConnectionStatus
import com.example.model.DiscoveredStereo
import com.example.model.TransportType
import com.example.model.VeloConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

class VeloTransportManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onConnected: (TransportType, String) -> Unit,
    private val onLineReceived: (String) -> Unit,
    private val onDisconnected: (String?) -> Unit
) {
    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val connectivityManager: ConnectivityManager? =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var tcpSocket: Socket? = null
    private var tcpWriter: BufferedWriter? = null
    private var tcpReaderJob: Job? = null
    private var btSocket: BluetoothSocket? = null
    private var btWriter: BufferedWriter? = null
    private var btReaderJob: Job? = null
    private val writeLock = Any()

    // Direct peer Wi-Fi (WifiNetworkSpecifier) — NEVER bound to process network
    @Volatile
    private var peerWifiNetwork: Network? = null
    private var peerWifiCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var peerWifiSsid: String? = null
    @Volatile
    private var peerWifiGatewayIp: String? = null
    @Volatile
    private var peerWifiLocalIp: String? = null
    @Volatile
    private var peerManualWifiIp: String? = null
    private var peerTcpConnectJob: Job? = null
    private var reverseServerSocket: ServerSocket? = null
    private var reverseServerJob: Job? = null
    private var udpBeaconJob: Job? = null
    private val peerWifiLock = Any()

    @Volatile
    private var isResolvingNsd = false

    @Volatile
    private var intentionalClose = false

    val isTcpConnected: Boolean
        get() = tcpWriter != null && tcpSocket?.isConnected == true && tcpSocket?.isClosed == false

    val isBtConnected: Boolean
        get() = btWriter != null && btSocket?.isConnected == true

    val isConnected: Boolean
        get() = isTcpConnected || isBtConnected

    val isDiscoveringNsd: Boolean
        get() = discoveryListener != null

    val hasPeerWifiNetwork: Boolean
        get() = peerWifiNetwork != null

    val currentPeerWifiGateway: String?
        get() = peerWifiGatewayIp

    fun updatePeerManualWifiIp(manualWifiIp: String?) {
        peerManualWifiIp = manualWifiIp?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun connectPeerWifi(ssid: String, passphrase: String, manualWifiIp: String? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val msg = "La conexión Wi-Fi sin cortar datos requiere Android 10 o superior."
            VeloLinkHub.setPeerWifiState(PeerWifiState.Unsupported(msg))
            VeloLinkHub.setFeedback(msg)
            return
        }

        val validated = when (val result = PeerWifiValidation.validateCredentials(ssid, passphrase)) {
            is PeerWifiValidationResult.Invalid -> {
                VeloLinkHub.setPeerWifiState(PeerWifiState.Error(result.message))
                VeloLinkHub.setFeedback(result.message)
                return
            }
            is PeerWifiValidationResult.Valid -> result
        }

        val cm = connectivityManager
        if (cm == null) {
            val msg = "No se pudo acceder a ConnectivityManager."
            VeloLinkHub.setPeerWifiState(PeerWifiState.Error(msg))
            VeloLinkHub.setFeedback(msg)
            return
        }

        disconnectPeerWifi(updateStateToIdle = false, closeTcp = true)
        intentionalClose = false
        peerWifiSsid = validated.ssid
        peerWifiGatewayIp = null
        peerWifiLocalIp = null
        peerManualWifiIp = manualWifiIp?.trim()?.takeIf { it.isNotEmpty() }
        VeloLinkHub.setPeerWifiGatewayIp(null)
        VeloLinkHub.setPeerWifiState(PeerWifiState.Connecting(validated.ssid))
        VeloLinkHub.setFeedback("Conectando al hotspot \"${validated.ssid}\" sin cortar datos…")

        val specifierBuilder = WifiNetworkSpecifier.Builder()
            .setSsid(validated.ssid)
        if (validated.passphrase.isNotEmpty()) {
            specifierBuilder.setWpa2Passphrase(validated.passphrase)
        }

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifierBuilder.build())
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // CRITICAL: NEVER call connectivityManager.bindProcessToNetwork(network)
                // so 4G/5G cellular data remains active for other apps and Firebase.
                val lp = try { cm.getLinkProperties(network) } catch (_: Exception) { null }
                handlePeerWifiAvailableOrUpdated(network, lp, validated.ssid)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                handlePeerWifiAvailableOrUpdated(network, linkProperties, validated.ssid)
            }

            override fun onUnavailable() {
                synchronized(peerWifiLock) {
                    if (peerWifiCallback !== this) return
                    peerWifiCallback = null
                    peerWifiNetwork = null
                    peerWifiGatewayIp = null
                    peerWifiLocalIp = null
                }
                stopReverseServerAndBeacon()
                peerTcpConnectJob?.cancel()
                peerTcpConnectJob = null
                VeloLinkHub.setPeerWifiGatewayIp(null)
                val msg = "No se pudo conectar a \"${validated.ssid}\". Revisa que el hotspot esté en 2.4 GHz + WPA2 y que la contraseña sea correcta."
                VeloLinkHub.setPeerWifiState(PeerWifiState.Error(msg))
                VeloLinkHub.setFeedback(msg)
                if (!isConnected) {
                    onDisconnected(msg)
                }
            }

            override fun onLost(network: Network) {
                val matched = synchronized(peerWifiLock) {
                    if (peerWifiNetwork != network && peerWifiCallback !== this) {
                        false
                    } else {
                        peerWifiNetwork = null
                        peerWifiGatewayIp = null
                        peerWifiLocalIp = null
                        true
                    }
                }
                if (!matched) return
                stopReverseServerAndBeacon()
                peerTcpConnectJob?.cancel()
                peerTcpConnectJob = null
                VeloLinkHub.setPeerWifiGatewayIp(null)
                val msg = "Se perdió el enlace Wi-Fi con \"${validated.ssid}\". Revisa que el hotspot siga encendido en 2.4 GHz + WPA2."
                VeloLinkHub.setPeerWifiState(PeerWifiState.Error(msg))
                closeTcpSocket(intentional = false)
                if (!isBtConnected) {
                    onDisconnected(msg)
                } else {
                    VeloLinkHub.setFeedback(msg)
                }
            }
        }

        synchronized(peerWifiLock) {
            peerWifiCallback = callback
        }

        try {
            cm.requestNetwork(request, callback, PEER_WIFI_TIMEOUT_MS)
        } catch (e: SecurityException) {
            synchronized(peerWifiLock) {
                if (peerWifiCallback === callback) peerWifiCallback = null
            }
            val msg = "Permiso CHANGE_NETWORK_STATE requerido para conectar sin cortar datos."
            VeloLinkHub.setPeerWifiState(PeerWifiState.Error(msg))
            VeloLinkHub.setFeedback(msg)
        } catch (e: Exception) {
            synchronized(peerWifiLock) {
                if (peerWifiCallback === callback) peerWifiCallback = null
            }
            val msg = "No se pudo iniciar la conexión Wi-Fi: ${e.localizedMessage ?: "error"}"
            VeloLinkHub.setPeerWifiState(PeerWifiState.Error(msg))
            VeloLinkHub.setFeedback(msg)
        }
    }

    private fun handlePeerWifiAvailableOrUpdated(
        network: Network,
        linkProperties: LinkProperties?,
        ssid: String
    ) {
        val resolvedGateway = PeerWifiGatewayResolver.resolveGatewayFromLinkProperties(
            linkProperties = linkProperties,
            isPeerWifiNetwork = true
        )
        val resolvedLocalIp = PeerWifiGatewayResolver.extractLocalIpv4FromLinkProperties(linkProperties)
        val gatewayToUse: String?
        val localIpToUse: String?
        val gatewayChanged: Boolean
        synchronized(peerWifiLock) {
            peerWifiNetwork = network
            gatewayChanged = resolvedGateway != null && resolvedGateway != peerWifiGatewayIp
            if (resolvedGateway != null) {
                peerWifiGatewayIp = resolvedGateway
            }
            if (resolvedLocalIp != null) {
                peerWifiLocalIp = resolvedLocalIp
            }
            gatewayToUse = peerWifiGatewayIp
            localIpToUse = peerWifiLocalIp
        }
        VeloLinkHub.setPeerWifiGatewayIp(gatewayToUse)
        val currentlyConnected = isTcpConnected
        VeloLinkHub.setPeerWifiState(
            PeerWifiState.Connected(
                ssid = ssid,
                gatewayIp = gatewayToUse,
                socketConnected = currentlyConnected,
                socketError = null,
                localIp = localIpToUse,
                waitingReverseLink = !currentlyConnected
            )
        )

        // Start reverse TCP listener on 0.0.0.0:47471 and UDP hello beacon (port 47472)
        ensureReverseServerStarted(ssid)
        if (!currentlyConnected) {
            ensureUdpBeaconStarted()
        }

        // Keep outgoing attempt toward gateway:47471 as fallback
        val hasCandidate = !gatewayToUse.isNullOrBlank() || !peerManualWifiIp.isNullOrBlank()
        if (hasCandidate && (!currentlyConnected || gatewayChanged)) {
            triggerPeerTcpConnect(gatewayToUse, ssid, gatewayChanged)
        }
    }

    private fun ensureReverseServerStarted(ssid: String) {
        synchronized(peerWifiLock) {
            if (reverseServerJob?.isActive == true) return
            reverseServerJob = scope.launch(Dispatchers.IO) {
                val server = try {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress("0.0.0.0", VeloConstants.TCP_PORT))
                    }
                } catch (_: Exception) {
                    return@launch
                }
                synchronized(peerWifiLock) {
                    if (peerWifiNetwork == null) {
                        try { server.close() } catch (_: Exception) {}
                        return@launch
                    }
                    reverseServerSocket = server
                }

                try {
                    while (isActive && peerWifiNetwork != null && !server.isClosed) {
                        val clientSocket = try {
                            server.accept()
                        } catch (_: Exception) {
                            break
                        }
                        if (peerWifiNetwork == null) {
                            try { clientSocket.close() } catch (_: Exception) {}
                            break
                        }
                        handleAcceptedReverseSocket(clientSocket, ssid)
                    }
                } finally {
                    synchronized(peerWifiLock) {
                        if (reverseServerSocket === server) {
                            reverseServerSocket = null
                        }
                    }
                    try { server.close() } catch (_: Exception) {}
                }
            }
        }
    }

    private fun handleAcceptedReverseSocket(clientSocket: Socket, ssid: String) {
        try {
            clientSocket.tcpNoDelay = true
            clientSocket.keepAlive = true
            val writer = BufferedWriter(OutputStreamWriter(clientSocket.getOutputStream(), Charsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(clientSocket.getInputStream(), Charsets.UTF_8))

            // Stop outgoing retries and UDP beacons while this reverse TCP session is active
            peerTcpConnectJob?.cancel()
            peerTcpConnectJob = null
            stopUdpBeaconOnly()
            stopNsdDiscovery()

            closeTcpSocket(intentional = true)
            intentionalClose = false
            synchronized(writeLock) {
                tcpSocket = clientSocket
                tcpWriter = writer
            }

            val remoteIp = clientSocket.inetAddress?.hostAddress
            val displayTarget = "Wi-Fi directo"
            VeloLinkHub.setPeerWifiState(
                PeerWifiState.Connected(
                    ssid = ssid,
                    gatewayIp = remoteIp ?: peerWifiGatewayIp,
                    socketConnected = true,
                    socketError = null,
                    localIp = peerWifiLocalIp,
                    waitingReverseLink = false
                )
            )
            VeloLinkHub.setConnectionStatus(
                ConnectionStatus.Connected(
                    target = if (!remoteIp.isNullOrBlank()) "$remoteIp:${clientSocket.port}" else displayTarget,
                    transport = TransportType.TCP
                )
            )
            onConnected(TransportType.TCP, displayTarget)
            startTcpReaderLoop(reader, displayTarget)
        } catch (_: Exception) {
            try { clientSocket.close() } catch (_: Exception) {}
        }
    }

    private fun ensureUdpBeaconStarted() {
        synchronized(peerWifiLock) {
            if (udpBeaconJob?.isActive == true) return
            udpBeaconJob = scope.launch(Dispatchers.IO) {
                val payloadBytes = PeerWifiGatewayResolver
                    .buildHelloBeaconJson(VeloConstants.TCP_PORT)
                    .toByteArray(Charsets.UTF_8)
                var udpSocket: DatagramSocket? = null
                var boundNetwork: Network? = null
                try {
                    while (isActive && peerWifiNetwork != null && !isTcpConnected) {
                        val activeNetwork = peerWifiNetwork ?: break
                        if (udpSocket == null || udpSocket.isClosed || boundNetwork !== activeNetwork) {
                            try { udpSocket?.close() } catch (_: Exception) {}
                            udpSocket = try {
                                DatagramSocket().apply {
                                    broadcast = true
                                    runCatching { activeNetwork.bindSocket(this) }
                                }
                            } catch (_: Exception) {
                                null
                            }
                            boundNetwork = activeNetwork
                        }

                        val sock = udpSocket
                        if (sock != null && !sock.isClosed) {
                            val targets = PeerWifiGatewayResolver.buildBeaconTargets(
                                gatewayIp = peerWifiGatewayIp,
                                localIpv4 = peerWifiLocalIp
                            )
                            for (targetIp in targets) {
                                if (!isActive || isTcpConnected || peerWifiNetwork == null) break
                                try {
                                    val packet = DatagramPacket(
                                        payloadBytes,
                                        payloadBytes.size,
                                        InetAddress.getByName(targetIp),
                                        VeloConstants.UDP_BEACON_PORT
                                    )
                                    sock.send(packet)
                                } catch (_: Exception) {
                                }
                            }
                        }
                        kotlinx.coroutines.delay(UDP_BEACON_INTERVAL_MS)
                    }
                } finally {
                    try { udpSocket?.close() } catch (_: Exception) {}
                }
            }
        }
    }

    private fun stopUdpBeaconOnly() {
        synchronized(peerWifiLock) {
            udpBeaconJob?.cancel()
            udpBeaconJob = null
        }
    }

    private fun stopReverseServerAndBeacon() {
        val serverToClose: ServerSocket?
        synchronized(peerWifiLock) {
            udpBeaconJob?.cancel()
            udpBeaconJob = null
            reverseServerJob?.cancel()
            reverseServerJob = null
            serverToClose = reverseServerSocket
            reverseServerSocket = null
        }
        try {
            serverToClose?.close()
        } catch (_: Exception) {
        }
    }

    private fun triggerPeerTcpConnect(gatewayIp: String?, ssid: String, gatewayChanged: Boolean) {
        if (peerTcpConnectJob?.isActive == true && !gatewayChanged && !intentionalClose) {
            return
        }
        peerTcpConnectJob?.cancel()
        peerTcpConnectJob = scope.launch(Dispatchers.IO) {
            val activeNetwork = peerWifiNetwork ?: return@launch
            val candidates = PeerWifiGatewayResolver.buildCandidateHosts(gatewayIp, peerManualWifiIp)
            if (candidates.isEmpty()) return@launch

            var connectedHost: String? = null
            for (candidateHost in candidates) {
                if (peerWifiNetwork !== activeNetwork || isTcpConnected || intentionalClose) break
                val connected = connectTcp(
                    host = candidateHost,
                    port = VeloConstants.TCP_PORT,
                    specificNetwork = activeNetwork,
                    notifyDisconnectedOnFailure = false
                )
                if (connected) {
                    connectedHost = candidateHost
                    break
                }
            }

            if (connectedHost != null) {
                stopUdpBeaconOnly()
                VeloLinkHub.setPeerWifiState(
                    PeerWifiState.Connected(
                        ssid = ssid,
                        gatewayIp = connectedHost,
                        socketConnected = true,
                        socketError = null,
                        localIp = peerWifiLocalIp,
                        waitingReverseLink = false
                    )
                )
            } else if (peerWifiNetwork != null && !isTcpConnected && !intentionalClose) {
                // Keep waiting quietly for reverse connection via ServerSocket + UDP beacon
                VeloLinkHub.setPeerWifiState(
                    PeerWifiState.Connected(
                        ssid = ssid,
                        gatewayIp = gatewayIp ?: candidates.firstOrNull(),
                        socketConnected = false,
                        socketError = null,
                        localIp = peerWifiLocalIp,
                        waitingReverseLink = true
                    )
                )
                ensureUdpBeaconStarted()
            }
        }
    }

    fun disconnectPeerWifi(updateStateToIdle: Boolean = true, closeTcp: Boolean = true) {
        peerTcpConnectJob?.cancel()
        peerTcpConnectJob = null
        stopReverseServerAndBeacon()
        val callbackToRelease: ConnectivityManager.NetworkCallback?
        synchronized(peerWifiLock) {
            callbackToRelease = peerWifiCallback
            peerWifiCallback = null
            peerWifiNetwork = null
            peerWifiGatewayIp = null
            peerWifiLocalIp = null
            peerWifiSsid = null
        }
        if (callbackToRelease != null) {
            try {
                connectivityManager?.unregisterNetworkCallback(callbackToRelease)
            } catch (_: Exception) {
            }
        }
        VeloLinkHub.setPeerWifiGatewayIp(null)
        if (closeTcp) {
            closeTcpSocket(intentional = true)
        }
        if (updateStateToIdle) {
            VeloLinkHub.setPeerWifiState(PeerWifiState.Idle)
        }
    }

    fun startNsdDiscovery(onStereoFound: (DiscoveredStereo) -> Unit) {
        stopNsdDiscovery()
        val manager = nsdManager ?: return
        VeloLinkHub.clearDiscovered()
        if (!isConnected) {
            VeloLinkHub.setConnectionStatus(
                ConnectionStatus.Discovering("Buscando ${VeloConstants.NSD_SERVICE_NAME} (${VeloConstants.NSD_SERVICE_TYPE})...")
            )
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                discoveryListener = null
                if (!isConnected) {
                    VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
                }
            }

            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {
                discoveryListener = null
            }

            override fun onDiscoveryStarted(serviceType: String?) = Unit

            override fun onDiscoveryStopped(serviceType: String?) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                val info = serviceInfo ?: return
                val matchesName = info.serviceName.contains(VeloConstants.NSD_SERVICE_NAME, ignoreCase = true)
                val matchesType = info.serviceType?.contains("_velo._tcp") == true
                if (!matchesName && !matchesType) return
                if (isResolvingNsd) return
                isResolvingNsd = true
                resolveService(manager, info, onStereoFound)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo?) {
                serviceInfo?.serviceName?.let { VeloLinkHub.removeDiscovered(it) }
            }
        }
        discoveryListener = listener
        try {
            manager.discoverServices(
                VeloConstants.NSD_SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
        } catch (_: Exception) {
            discoveryListener = null
            if (!isConnected) {
                VeloLinkHub.setConnectionStatus(ConnectionStatus.Disconnected)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(
        manager: NsdManager,
        info: NsdServiceInfo,
        onStereoFound: (DiscoveredStereo) -> Unit
    ) {
        try {
            manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                    isResolvingNsd = false
                }

                override fun onServiceResolved(resolved: NsdServiceInfo?) {
                    isResolvingNsd = false
                    val host = resolved?.host?.hostAddress ?: return
                    val port = if (resolved.port > 0) resolved.port else VeloConstants.TCP_PORT
                    val stereo = DiscoveredStereo(
                        name = resolved.serviceName ?: VeloConstants.NSD_SERVICE_NAME,
                        host = host,
                        port = port
                    )
                    VeloLinkHub.upsertDiscovered(stereo)
                    onStereoFound(stereo)
                }
            })
        } catch (_: Exception) {
            isResolvingNsd = false
        }
    }

    fun stopNsdDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        isResolvingNsd = false
        try {
            nsdManager?.stopServiceDiscovery(listener)
        } catch (_: Exception) {
        }
    }

    suspend fun connectTcp(
        host: String,
        port: Int = VeloConstants.TCP_PORT,
        specificNetwork: Network? = peerWifiNetwork,
        notifyDisconnectedOnFailure: Boolean = true,
        onErrorDetail: ((String) -> Unit)? = null
    ): Boolean {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return false
        closeTcpSocket(intentional = true)
        intentionalClose = false
        VeloLinkHub.setConnectionStatus(ConnectionStatus.Connecting("$cleanHost:$port", TransportType.TCP))
        return withContext(Dispatchers.IO) {
            try {
                // Route only Velo Link's TCP socket over peerWifiNetwork when available
                // without binding the whole app process (keeps 4G/5G alive for all other apps).
                val socket = if (specificNetwork != null) {
                    specificNetwork.socketFactory.createSocket().also { created ->
                        runCatching { specificNetwork.bindSocket(created) }
                    }
                } else {
                    Socket()
                }
                socket.tcpNoDelay = true
                socket.keepAlive = true
                socket.connect(InetSocketAddress(cleanHost, port), TCP_CONNECT_TIMEOUT_MS)
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                synchronized(writeLock) {
                    tcpSocket = socket
                    tcpWriter = writer
                }
                stopNsdDiscovery()
                val target = "$cleanHost:$port"
                val ssid = peerWifiSsid
                if (specificNetwork != null && specificNetwork == peerWifiNetwork && !ssid.isNullOrBlank()) {
                    stopUdpBeaconOnly()
                    VeloLinkHub.setPeerWifiState(
                        PeerWifiState.Connected(
                            ssid = ssid,
                            gatewayIp = cleanHost,
                            socketConnected = true,
                            socketError = null,
                            localIp = peerWifiLocalIp,
                            waitingReverseLink = false
                        )
                    )
                }
                VeloLinkHub.setConnectionStatus(ConnectionStatus.Connected(target, TransportType.TCP))
                onConnected(TransportType.TCP, target)
                startTcpReaderLoop(reader, target)
                true
            } catch (e: Exception) {
                closeTcpSocket(intentional = true)
                val exactError = PeerWifiGatewayResolver.formatSocketError(cleanHost, port, e)
                onErrorDetail?.invoke(exactError)
                val ssid = peerWifiSsid
                if (peerWifiNetwork != null && !ssid.isNullOrBlank() && !isTcpConnected) {
                    // Stay calmly waiting for reverse connection from stereo (ServerSocket + UDP beacon)
                    VeloLinkHub.setPeerWifiState(
                        PeerWifiState.Connected(
                            ssid = ssid,
                            gatewayIp = peerWifiGatewayIp ?: cleanHost,
                            socketConnected = false,
                            socketError = null,
                            localIp = peerWifiLocalIp,
                            waitingReverseLink = true
                        )
                    )
                }
                if (notifyDisconnectedOnFailure && !isBtConnected) {
                    onDisconnected(exactError)
                }
                false
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun connectRfcomm(
        address: String,
        displayName: String,
        uuidString: String = VeloConstants.RFCOMM_UUID
    ): Boolean {
        if (address.isBlank()) return false
        closeBtSocket(intentional = true)
        intentionalClose = false
        val label = displayName.ifBlank { address }
        if (!isTcpConnected) {
            VeloLinkHub.setConnectionStatus(ConnectionStatus.Connecting(label, TransportType.RFCOMM))
        }
        return withContext(Dispatchers.IO) {
            try {
                val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter: BluetoothAdapter = manager?.adapter
                    ?: throw IllegalStateException("Bluetooth no disponible")
                if (!adapter.isEnabled) {
                    throw IllegalStateException("Bluetooth está apagado")
                }
                val device = adapter.getRemoteDevice(address)
                val uuid = try {
                    UUID.fromString(uuidString.ifBlank { VeloConstants.RFCOMM_UUID })
                } catch (_: Exception) {
                    UUID.fromString(VeloConstants.RFCOMM_UUID)
                }
                val socket = device.createRfcommSocketToServiceRecord(uuid)
                adapter.cancelDiscovery()
                socket.connect()
                val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
                val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
                synchronized(writeLock) {
                    btSocket = socket
                    btWriter = writer
                }
                stopNsdDiscovery()
                if (!isTcpConnected) {
                    VeloLinkHub.setConnectionStatus(ConnectionStatus.Connected(label, TransportType.RFCOMM))
                }
                onConnected(TransportType.RFCOMM, label)
                startBtReaderLoop(reader, label)
                true
            } catch (e: SecurityException) {
                closeBtSocket(intentional = true)
                if (!isTcpConnected) {
                    onDisconnected("Permiso de Bluetooth cercano requerido")
                }
                false
            } catch (e: Exception) {
                closeBtSocket(intentional = true)
                if (!isTcpConnected) {
                    onDisconnected(e.localizedMessage ?: "No se pudo conectar por Bluetooth RFCOMM")
                }
                false
            }
        }
    }

    private fun startTcpReaderLoop(reader: BufferedReader, target: String) {
        tcpReaderJob?.cancel()
        tcpReaderJob = scope.launch(Dispatchers.IO) {
            var unexpectedClose = false
            try {
                while (isActive) {
                    val line = reader.readLine() ?: break
                    if (line.isNotBlank()) onLineReceived(line)
                }
                unexpectedClose = !intentionalClose
            } catch (_: Exception) {
                unexpectedClose = !intentionalClose
            } finally {
                val wasIntentional = intentionalClose
                closeTcpSocket(intentional = false)
                val ssid = peerWifiSsid
                if (peerWifiNetwork != null && !ssid.isNullOrBlank() && !isTcpConnected) {
                    VeloLinkHub.setPeerWifiState(
                        PeerWifiState.Connected(
                            ssid = ssid,
                            gatewayIp = peerWifiGatewayIp,
                            socketConnected = false,
                            socketError = null,
                            localIp = peerWifiLocalIp,
                            waitingReverseLink = true
                        )
                    )
                    if (!wasIntentional) {
                        ensureUdpBeaconStarted()
                    }
                }
                if (!wasIntentional && unexpectedClose && !isBtConnected) {
                    onDisconnected("Desconectado de $target")
                }
            }
        }
    }

    private fun startBtReaderLoop(reader: BufferedReader, target: String) {
        btReaderJob?.cancel()
        btReaderJob = scope.launch(Dispatchers.IO) {
            var unexpectedClose = false
            try {
                while (isActive) {
                    val line = reader.readLine() ?: break
                    if (line.isNotBlank()) onLineReceived(line)
                }
                unexpectedClose = !intentionalClose
            } catch (_: Exception) {
                unexpectedClose = !intentionalClose
            } finally {
                val wasIntentional = intentionalClose
                closeBtSocket(intentional = false)
                if (!wasIntentional && unexpectedClose && !isTcpConnected) {
                    onDisconnected("Desconectado de $target")
                }
            }
        }
    }

    /**
     * Prefers Wi-Fi TCP writer when connected; falls back to Bluetooth RFCOMM writer.
     */
    suspend fun sendLine(line: String): Boolean {
        val normalized = if (line.endsWith("\n")) line else "$line\n"
        return withContext(Dispatchers.IO) {
            synchronized(writeLock) {
                val preferredWriter = when {
                    isTcpConnected -> tcpWriter
                    isBtConnected -> btWriter
                    else -> null
                } ?: return@withContext false

                try {
                    preferredWriter.write(normalized)
                    preferredWriter.flush()
                    VeloLinkHub.updateTelemetry {
                        it.copy(
                            packetsSent = it.packetsSent + 1,
                            lastSyncTimeMs = System.currentTimeMillis()
                        )
                    }
                    true
                } catch (_: Exception) {
                    // Fallback to Bluetooth writer if Wi-Fi TCP write fails mid-flight
                    if (preferredWriter === tcpWriter && isBtConnected) {
                        val fallback = btWriter ?: return@withContext false
                        try {
                            fallback.write(normalized)
                            fallback.flush()
                            VeloLinkHub.updateTelemetry {
                                it.copy(
                                    packetsSent = it.packetsSent + 1,
                                    lastSyncTimeMs = System.currentTimeMillis()
                                )
                            }
                            true
                        } catch (_: Exception) {
                            false
                        }
                    } else {
                        false
                    }
                }
            }
        }
    }

    private fun closeTcpSocket(intentional: Boolean) {
        if (intentional) intentionalClose = true
        tcpReaderJob?.cancel()
        tcpReaderJob = null
        synchronized(writeLock) {
            try { tcpWriter?.close() } catch (_: Exception) {}
            tcpWriter = null
            try { tcpSocket?.close() } catch (_: Exception) {}
            tcpSocket = null
        }
    }

    private fun closeBtSocket(intentional: Boolean) {
        if (intentional) intentionalClose = true
        btReaderJob?.cancel()
        btReaderJob = null
        synchronized(writeLock) {
            try { btWriter?.close() } catch (_: Exception) {}
            btWriter = null
            try { btSocket?.close() } catch (_: Exception) {}
            btSocket = null
        }
    }

    fun closeActiveSocket(intentional: Boolean = true) {
        intentionalClose = intentional
        closeTcpSocket(intentional)
        closeBtSocket(intentional)
    }

    fun release() {
        stopNsdDiscovery()
        disconnectPeerWifi(updateStateToIdle = true, closeTcp = false)
        closeActiveSocket(intentional = true)
    }

    companion object {
        private const val PEER_WIFI_TIMEOUT_MS = 30_000
        private const val TCP_CONNECT_TIMEOUT_MS = 4_000
        private const val UDP_BEACON_INTERVAL_MS = 2_000L
    }
}
