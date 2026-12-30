package com.example.service

import com.example.model.ConnectionStatus
import com.example.model.DiscoveredStereo
import com.example.model.LiveTelemetry
import com.example.protocol.IncomingMessage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-process state bus synchronizing live connection status, telemetry, and outbound commands
 * between VeloLinkService and the Compose UI.
 */
object VeloLinkHub {
    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    private val _connectionStatus = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Disconnected)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _discoveredStereos = MutableStateFlow<List<DiscoveredStereo>>(emptyList())
    val discoveredStereos: StateFlow<List<DiscoveredStereo>> = _discoveredStereos.asStateFlow()

    private val _telemetry = MutableStateFlow(LiveTelemetry())
    val telemetry: StateFlow<LiveTelemetry> = _telemetry.asStateFlow()

    private val _lastSyncFeedback = MutableStateFlow<String?>(null)
    val lastSyncFeedback: StateFlow<String?> = _lastSyncFeedback.asStateFlow()

    private val _currentMediaSummary = MutableStateFlow<String?>(null)
    val currentMediaSummary: StateFlow<String?> = _currentMediaSummary.asStateFlow()

    private val _lastChatSummary = MutableStateFlow<String?>(null)
    val lastChatSummary: StateFlow<String?> = _lastChatSummary.asStateFlow()

    private val _activeRoute = MutableStateFlow<IncomingMessage.Route?>(null)
    val activeRoute: StateFlow<IncomingMessage.Route?> = _activeRoute.asStateFlow()

    private val _cloudSessionActive = MutableStateFlow(false)
    val cloudSessionActive: StateFlow<Boolean> = _cloudSessionActive.asStateFlow()

    private val _peerWifiState = MutableStateFlow<PeerWifiState>(PeerWifiState.Idle)
    val peerWifiState: StateFlow<PeerWifiState> = _peerWifiState.asStateFlow()

    private val _peerWifiGatewayIp = MutableStateFlow<String?>(null)
    val peerWifiGatewayIp: StateFlow<String?> = _peerWifiGatewayIp.asStateFlow()

    @Volatile
    var activeMediaCommandHandler: ((String, Long) -> Boolean)? = null

    @Volatile
    var onConnectedMediaTrigger: (() -> Unit)? = null

    @Volatile
    var onTrackSkipTrigger: (() -> Unit)? = null

    private val _outboundLines = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val outboundLines: SharedFlow<String> = _outboundLines.asSharedFlow()

    fun setServiceRunning(running: Boolean) {
        _serviceRunning.value = running
    }

    fun setConnectionStatus(status: ConnectionStatus) {
        _connectionStatus.value = status
    }

    fun upsertDiscovered(stereo: DiscoveredStereo) {
        _discoveredStereos.update { current ->
            val filtered = current.filterNot { it.host == stereo.host && it.port == stereo.port }
            filtered + stereo
        }
    }

    fun removeDiscovered(name: String) {
        _discoveredStereos.update { current ->
            current.filterNot { it.name == name }
        }
    }

    fun clearDiscovered() {
        _discoveredStereos.value = emptyList()
    }

    fun updateTelemetry(transform: (LiveTelemetry) -> LiveTelemetry) {
        _telemetry.update(transform)
    }

    fun setFeedback(message: String?) {
        _lastSyncFeedback.value = message
    }

    fun setCurrentMediaSummary(summary: String?) {
        _currentMediaSummary.value = summary
    }

    fun setLastChatSummary(summary: String?) {
        _lastChatSummary.value = summary
    }

    fun setActiveRoute(route: IncomingMessage.Route?) {
        _activeRoute.value = route
    }

    fun setCloudSessionActive(active: Boolean) {
        _cloudSessionActive.value = active
    }

    fun setPeerWifiState(state: PeerWifiState) {
        _peerWifiState.value = state
    }

    fun setPeerWifiGatewayIp(gatewayIp: String?) {
        _peerWifiGatewayIp.value = gatewayIp
    }

    fun enqueueSend(line: String): Boolean {
        return _outboundLines.tryEmit(line)
    }
}
