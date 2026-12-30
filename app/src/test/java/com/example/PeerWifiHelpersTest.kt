package com.example

import com.example.service.PeerWifiGatewayResolver
import com.example.service.PeerWifiValidation
import com.example.service.PeerWifiValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerWifiHelpersTest {

    @Test
    fun `validateCredentials rejects blank ssid`() {
        val empty = PeerWifiValidation.validateCredentials("", "12345678")
        val spaces = PeerWifiValidation.validateCredentials("   ", "12345678")
        assertTrue(empty is PeerWifiValidationResult.Invalid)
        assertTrue(spaces is PeerWifiValidationResult.Invalid)
    }

    @Test
    fun `validateCredentials allows empty passphrase for open network`() {
        val result = PeerWifiValidation.validateCredentials("  VeloAuto  ", "")
        assertTrue(result is PeerWifiValidationResult.Valid)
        val valid = result as PeerWifiValidationResult.Valid
        assertEquals("VeloAuto", valid.ssid)
        assertEquals("", valid.passphrase)
    }

    @Test
    fun `validateCredentials enforces wpa2 length bounds`() {
        assertTrue(PeerWifiValidation.validateCredentials("VeloAuto", "1234567") is PeerWifiValidationResult.Invalid)
        assertTrue(PeerWifiValidation.validateCredentials("VeloAuto", "12345678") is PeerWifiValidationResult.Valid)
        assertTrue(PeerWifiValidation.validateCredentials("VeloAuto", "a".repeat(63)) is PeerWifiValidationResult.Valid)
        assertTrue(PeerWifiValidation.validateCredentials("VeloAuto", "a".repeat(64)) is PeerWifiValidationResult.Invalid)
    }

    @Test
    fun `isPrivateIpv4 matches only RFC 1918 ranges`() {
        assertTrue(PeerWifiGatewayResolver.isPrivateIpv4("10.0.0.1"))
        assertTrue(PeerWifiGatewayResolver.isPrivateIpv4("10.234.31.31"))
        assertTrue(PeerWifiGatewayResolver.isPrivateIpv4("172.16.0.1"))
        assertTrue(PeerWifiGatewayResolver.isPrivateIpv4("172.31.255.254"))
        assertTrue(PeerWifiGatewayResolver.isPrivateIpv4("192.168.43.1"))
        assertTrue(PeerWifiGatewayResolver.isPrivateIpv4("192.168.0.100"))

        assertFalse(PeerWifiGatewayResolver.isPrivateIpv4("172.15.255.254"))
        assertFalse(PeerWifiGatewayResolver.isPrivateIpv4("172.32.0.1"))
        assertFalse(PeerWifiGatewayResolver.isPrivateIpv4("8.8.8.8"))
        assertFalse(PeerWifiGatewayResolver.isPrivateIpv4("127.0.0.1"))
        assertFalse(PeerWifiGatewayResolver.isPrivateIpv4("192.168.43.256"))
        assertFalse(PeerWifiGatewayResolver.isPrivateIpv4("not-an-ip"))
        assertFalse(PeerWifiGatewayResolver.isPrivateIpv4(""))
    }

    @Test
    fun `deduceGatewayFromLocalIpv4 returns dot 1 for private host ip`() {
        assertEquals("192.168.43.1", PeerWifiGatewayResolver.deduceGatewayFromLocalIpv4("192.168.43.55"))
        assertEquals("10.42.0.1", PeerWifiGatewayResolver.deduceGatewayFromLocalIpv4("10.42.0.19"))
        assertEquals("172.20.10.1", PeerWifiGatewayResolver.deduceGatewayFromLocalIpv4("172.20.10.4"))
        assertNull(PeerWifiGatewayResolver.deduceGatewayFromLocalIpv4("192.168.43.1"))
        assertNull(PeerWifiGatewayResolver.deduceGatewayFromLocalIpv4("8.8.4.4"))
        assertNull(PeerWifiGatewayResolver.deduceGatewayFromLocalIpv4(null))
    }

    @Test
    fun `selectGatewayIp respects exact priority order`() {
        // 1) DHCP server wins when private and distinct from local IP
        assertEquals(
            "192.168.43.1",
            PeerWifiGatewayResolver.selectGatewayIp(
                dhcpServerIpv4 = "192.168.43.1",
                defaultRouteGateways = listOf("192.168.43.2"),
                anyRouteGateways = listOf("10.0.0.1"),
                localIpv4Addresses = listOf("192.168.43.10"),
                allowDeduceFromLocal = true
            )
        )

        // 2) Public or self DHCP falls back to default route gateway
        assertEquals(
            "192.168.43.2",
            PeerWifiGatewayResolver.selectGatewayIp(
                dhcpServerIpv4 = "192.168.43.10",
                defaultRouteGateways = listOf("8.8.8.8", "192.168.43.2"),
                anyRouteGateways = listOf("10.0.0.1"),
                localIpv4Addresses = listOf("192.168.43.10"),
                allowDeduceFromLocal = true
            )
        )

        // 3) No valid default route falls back to any private route gateway
        assertEquals(
            "10.0.0.1",
            PeerWifiGatewayResolver.selectGatewayIp(
                dhcpServerIpv4 = "8.8.8.8",
                defaultRouteGateways = listOf("8.8.8.8"),
                anyRouteGateways = listOf("10.0.0.10", "10.0.0.1"),
                localIpv4Addresses = listOf("10.0.0.10"),
                allowDeduceFromLocal = true
            )
        )

        // 4) Android 10 fallback deduces <a.b.c>.1 only when allowDeduceFromLocal = true
        assertEquals(
            "192.168.50.1",
            PeerWifiGatewayResolver.selectGatewayIp(
                dhcpServerIpv4 = null,
                defaultRouteGateways = emptyList(),
                anyRouteGateways = emptyList(),
                localIpv4Addresses = listOf("192.168.50.23"),
                allowDeduceFromLocal = true
            )
        )

        assertNull(
            PeerWifiGatewayResolver.selectGatewayIp(
                dhcpServerIpv4 = null,
                defaultRouteGateways = emptyList(),
                anyRouteGateways = emptyList(),
                localIpv4Addresses = listOf("192.168.50.23"),
                allowDeduceFromLocal = false
            )
        )
    }

    @Test
    fun `buildCandidateHosts tries gateway before distinct manual ip`() {
        assertEquals(
            listOf("192.168.43.1", "192.168.43.25"),
            PeerWifiGatewayResolver.buildCandidateHosts("192.168.43.1", "192.168.43.25")
        )
        assertEquals(
            listOf("192.168.43.1"),
            PeerWifiGatewayResolver.buildCandidateHosts("192.168.43.1", "192.168.43.1")
        )
        assertEquals(
            listOf("192.168.43.1"),
            PeerWifiGatewayResolver.buildCandidateHosts("192.168.43.1", "  ")
        )
        assertEquals(
            listOf("192.168.43.25"),
            PeerWifiGatewayResolver.buildCandidateHosts(null, "192.168.43.25")
        )
    }

    @Test
    fun `formatSocketError includes host port class name and message`() {
        val err = java.net.ConnectException("failed to connect (ECONNREFUSED)")
        assertEquals(
            "192.168.43.1:47471 → ConnectException: failed to connect (ECONNREFUSED)",
            PeerWifiGatewayResolver.formatSocketError("192.168.43.1", 47471, err)
        )
    }

    @Test
    fun `deduceBroadcastFromLocalIpv4 and buildBeaconTargets produce gateway and subnet broadcast`() {
        assertEquals(
            "192.168.43.255",
            PeerWifiGatewayResolver.deduceBroadcastFromLocalIpv4("192.168.43.179")
        )
        assertNull(PeerWifiGatewayResolver.deduceBroadcastFromLocalIpv4("8.8.8.8"))

        assertEquals(
            listOf("192.168.43.1", "192.168.43.255"),
            PeerWifiGatewayResolver.buildBeaconTargets("192.168.43.1", "192.168.43.179")
        )
        assertEquals(
            listOf("192.168.43.255"),
            PeerWifiGatewayResolver.buildBeaconTargets(null, "192.168.43.179")
        )
        assertEquals(
            """{"t":"velo_hello","port":47471}""",
            PeerWifiGatewayResolver.buildHelloBeaconJson(47471)
        )
    }
}
