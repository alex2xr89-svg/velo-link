package com.example.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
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
import java.net.InetSocketAddress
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

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var tcpSocket: Socket? = null
    private var tcpWriter: BufferedWriter? = null
    private var tcpReaderJob: Job? = null
    private var btSocket: BluetoothSocket? = null
    private var btWriter: BufferedWriter? = null
    private var btReaderJob: Job? = null
    private val writeLock = Any()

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

    suspend fun connectTcp(host: String, port: Int = VeloConstants.TCP_PORT): Boolean {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return false
        closeTcpSocket(intentional = true)
        intentionalClose = false
        VeloLinkHub.setConnectionStatus(ConnectionStatus.Connecting("$cleanHost:$port", TransportType.TCP))
        return withContext(Dispatchers.IO) {
            try {
                val socket = Socket()
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(cleanHost, port), 4500)
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                synchronized(writeLock) {
                    tcpSocket = socket
                    tcpWriter = writer
                }
                stopNsdDiscovery()
                val target = "$cleanHost:$port"
                VeloLinkHub.setConnectionStatus(ConnectionStatus.Connected(target, TransportType.TCP))
                onConnected(TransportType.TCP, target)
                startTcpReaderLoop(reader, target)
                true
            } catch (e: Exception) {
                closeTcpSocket(intentional = true)
                if (!isBtConnected) {
                    onDisconnected(e.localizedMessage ?: "No se pudo conectar por Wi-Fi TCP")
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
        closeActiveSocket(intentional = true)
    }
}
