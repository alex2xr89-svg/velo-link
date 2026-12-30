package com.example.service

import android.net.LinkProperties
import android.os.Build
import java.net.Inet4Address

sealed interface PeerWifiState {
    data object Idle : PeerWifiState
    data class Connecting(val ssid: String) : PeerWifiState
    data class Connected(
        val ssid: String,
        val gatewayIp: String? = null,
        val socketConnected: Boolean = false,
        val socketError: String? = null,
        val localIp: String? = null,
        val waitingReverseLink: Boolean = false
    ) : PeerWifiState
    data class Error(val message: String) : PeerWifiState
    data class Unsupported(val message: String) : PeerWifiState
}

sealed interface PeerWifiValidationResult {
    data class Valid(val ssid: String, val passphrase: String) : PeerWifiValidationResult
    data class Invalid(val message: String) : PeerWifiValidationResult
}

object PeerWifiValidation {
    const val MIN_WPA2_LENGTH = 8
    const val MAX_WPA2_LENGTH = 63

    fun validateCredentials(ssid: String, passphrase: String): PeerWifiValidationResult {
        val cleanSsid = ssid.trim()
        if (cleanSsid.isEmpty()) {
            return PeerWifiValidationResult.Invalid("Ingresa el nombre del hotspot (SSID).")
        }
        if (passphrase.isNotEmpty()) {
            if (passphrase.length < MIN_WPA2_LENGTH) {
                return PeerWifiValidationResult.Invalid(
                    "La contraseña WPA2 debe tener al menos $MIN_WPA2_LENGTH caracteres (o déjala vacía si la red es abierta)."
                )
            }
            if (passphrase.length > MAX_WPA2_LENGTH) {
                return PeerWifiValidationResult.Invalid(
                    "La contraseña WPA2 no puede superar $MAX_WPA2_LENGTH caracteres."
                )
            }
        }
        return PeerWifiValidationResult.Valid(ssid = cleanSsid, passphrase = passphrase)
    }
}

object PeerWifiGatewayResolver {

    /**
     * Parses a strict IPv4 address string and returns true only for RFC 1918 private ranges:
     * 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16.
     */
    fun isPrivateIpv4(address: String?): Boolean {
        val octets = parseIpv4Octets(address) ?: return false
        val a = octets[0]
        val b = octets[1]
        return when {
            a == 10 -> true
            a == 172 && b in 16..31 -> true
            a == 192 && b == 168 -> true
            else -> false
        }
    }

    /**
     * Deduces `<a.b.c>.1` from a private local IPv4 address (useful on Android 10 when
     * dhcpServerAddress is unavailable). Returns null if the address is not private IPv4
     * or already equals `<a.b.c>.1`.
     */
    fun deduceGatewayFromLocalIpv4(localIpv4: String?): String? {
        val octets = parseIpv4Octets(localIpv4) ?: return null
        if (!isPrivateIpv4(localIpv4)) return null
        if (octets[3] == 1) return null
        return "${octets[0]}.${octets[1]}.${octets[2]}.1"
    }

    /**
     * Selects the stereo gateway IPv4 in priority order:
     * 1) dhcpServerAddress (API 30+) if private IPv4 and distinct from local IPs
     * 2) default route gateway if private IPv4 and distinct from local IPs
     * 3) any route gateway if private IPv4 and distinct from local IPs
     * 4) deduced `<a.b.c>.1` from local IPv4 on peerWifiNetwork (e.g. Android 10)
     */
    fun selectGatewayIp(
        dhcpServerIpv4: String?,
        defaultRouteGateways: List<String>,
        anyRouteGateways: List<String>,
        localIpv4Addresses: List<String>,
        allowDeduceFromLocal: Boolean
    ): String? {
        val localSet = localIpv4Addresses.mapNotNull { normalizeIpv4(it) }.toSet()

        fun isValidCandidate(candidate: String?): String? {
            val normalized = normalizeIpv4(candidate) ?: return null
            if (!isPrivateIpv4(normalized)) return null
            if (normalized in localSet) return null
            return normalized
        }

        isValidCandidate(dhcpServerIpv4)?.let { return it }

        defaultRouteGateways.firstNotNullOfOrNull { isValidCandidate(it) }?.let { return it }

        anyRouteGateways.firstNotNullOfOrNull { isValidCandidate(it) }?.let { return it }

        if (allowDeduceFromLocal) {
            for (localIp in localIpv4Addresses) {
                val deduced = deduceGatewayFromLocalIpv4(localIp)
                if (deduced != null && deduced !in localSet) {
                    return deduced
                }
            }
        }

        return null
    }

    /**
     * Builds the ordered list of target hosts to try over peerWifiNetwork:
     * 1) hotspot gateway first (dhcpServerAddress / route / `<a.b.c>.1`)
     * 2) user-configured manual stereo IP second, only if non-blank and distinct
     */
    fun buildCandidateHosts(gatewayIp: String?, manualWifiIp: String?): List<String> {
        val result = mutableListOf<String>()
        val gw = gatewayIp?.trim().orEmpty()
        val manual = manualWifiIp?.trim().orEmpty()
        if (gw.isNotEmpty()) result.add(gw)
        if (manual.isNotEmpty() && manual != gw) result.add(manual)
        return result
    }

    /**
     * Formats a socket connection error with exact IP:port, exception simpleName, and message.
     */
    fun formatSocketError(host: String, port: Int, error: Throwable): String {
        val detail = error.message?.trim().takeUnless { it.isNullOrEmpty() } ?: "sin detalle"
        return "$host:$port → ${error.javaClass.simpleName}: $detail"
    }

    /**
     * Deduces the directed subnet broadcast `<a.b.c>.255` from a private IPv4 address.
     */
    fun deduceBroadcastFromLocalIpv4(ipv4: String?): String? {
        val octets = parseIpv4Octets(ipv4) ?: return null
        if (!isPrivateIpv4(ipv4)) return null
        return "${octets[0]}.${octets[1]}.${octets[2]}.255"
    }

    /**
     * Builds the exact UDP discovery beacon targets: `gateway` and `<a.b.c>.255`.
     */
    fun buildBeaconTargets(gatewayIp: String?, localIpv4: String?): List<String> {
        val targets = linkedSetOf<String>()
        val gw = normalizeIpv4(gatewayIp)
        if (gw != null && isPrivateIpv4(gw)) {
            targets.add(gw)
        }
        val bcast = deduceBroadcastFromLocalIpv4(localIpv4)
            ?: deduceBroadcastFromLocalIpv4(gw)
        if (bcast != null) {
            targets.add(bcast)
        }
        return targets.toList()
    }

    /**
     * Builds the compact JSON hello datagram sent to UDP port 47472.
     */
    fun buildHelloBeaconJson(port: Int = 47471): String = """{"t":"velo_hello","port":$port}"""

    fun extractLocalIpv4FromLinkProperties(linkProperties: LinkProperties?): String? {
        if (linkProperties == null) return null
        val ipv4s = linkProperties.linkAddresses
            .mapNotNull { (it.address as? Inet4Address)?.hostAddress }
        return ipv4s.firstOrNull { isPrivateIpv4(it) } ?: ipv4s.firstOrNull()
    }

    fun resolveGatewayFromLinkProperties(
        linkProperties: LinkProperties?,
        isPeerWifiNetwork: Boolean
    ): String? {
        if (linkProperties == null) return null

        val localIpv4s = linkProperties.linkAddresses
            .mapNotNull { (it.address as? Inet4Address)?.hostAddress }

        val dhcpServerIpv4 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            (linkProperties.dhcpServerAddress as? Inet4Address)?.hostAddress
        } else {
            null
        }

        val defaultGateways = mutableListOf<String>()
        val anyGateways = mutableListOf<String>()
        for (route in linkProperties.routes) {
            val gw = (route.gateway as? Inet4Address)?.hostAddress ?: continue
            if (gw == "0.0.0.0") continue
            if (route.isDefaultRoute) {
                defaultGateways.add(gw)
            }
            anyGateways.add(gw)
        }

        return selectGatewayIp(
            dhcpServerIpv4 = dhcpServerIpv4,
            defaultRouteGateways = defaultGateways,
            anyRouteGateways = anyGateways,
            localIpv4Addresses = localIpv4s,
            allowDeduceFromLocal = isPeerWifiNetwork
        )
    }

    private fun normalizeIpv4(raw: String?): String? {
        val octets = parseIpv4Octets(raw) ?: return null
        return "${octets[0]}.${octets[1]}.${octets[2]}.${octets[3]}"
    }

    private fun parseIpv4Octets(raw: String?): IntArray? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('.')
        if (parts.size != 4) return null
        val result = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            val num = part.toIntOrNull() ?: return null
            if (num !in 0..255) return null
            result[i] = num
        }
        return result
    }
}
