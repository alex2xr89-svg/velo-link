package com.example

import com.example.cloud.CloudPayloadBuilder
import com.example.cloud.VeloQrPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VeloCloudAndQrTest {

    @Test
    fun `qr payload parses exact Velo compact JSON`() {
        val raw = """
            {
              "v": 1,
              "pin": "482913",
              "ip": "10.234.31.31",
              "port": 47471,
              "bt": "jeep android bt",
              "btAddr": "AA:BB:CC:DD:EE:FF",
              "uuid": "a9c6d2e0-7c4b-4b88-9b7a-5e2b8f64c101",
              "project": "gen-lang-client-0872075370",
              "db": "ai-studio-android-velo-44568c59-7a2f-4b2a-be21-b9c79f0f522d"
            }
        """.trimIndent()

        val payload = VeloQrPayload.parse(raw)
        assertNotNull(payload)
        payload!!
        assertEquals(1, payload.version)
        assertEquals("482913", payload.pin)
        assertTrue(payload.hasValidPin)
        assertEquals("10.234.31.31", payload.ip)
        assertEquals(47471, payload.port)
        assertEquals("jeep android bt", payload.btName)
        assertEquals("AA:BB:CC:DD:EE:FF", payload.btAddr)
        assertEquals("a9c6d2e0-7c4b-4b88-9b7a-5e2b8f64c101", payload.uuid)
        assertEquals("gen-lang-client-0872075370", payload.project)
        assertEquals("ai-studio-android-velo-44568c59-7a2f-4b2a-be21-b9c79f0f522d", payload.db)
    }

    @Test
    fun `qr payload rejects invalid PIN and junk strings`() {
        assertFalse(VeloQrPayload.isValidPin("48291"))
        assertFalse(VeloQrPayload.isValidPin("4829134"))
        assertFalse(VeloQrPayload.isValidPin("48291a"))
        assertTrue(VeloQrPayload.isValidPin("004219"))

        assertNull(VeloQrPayload.parse("not-json"))
        assertNull(VeloQrPayload.parse("{}"))
        assertNull(VeloQrPayload.parse("""{"pin":"123"}"""))
    }

    @Test
    fun `qr payload ignores JSON null strings and handles BOM and bt-only payloads`() {
        val raw = "\uFEFF" + """{"v":1,"pin":"004219","ip":null,"bt":"jeep android bt","btAddr":null}"""
        val payload = VeloQrPayload.parse(raw)
        assertNotNull(payload)
        payload!!
        assertEquals("004219", payload.pin)
        assertNull(payload.ip)
        assertFalse(payload.hasWifi)
        assertEquals("jeep android bt", payload.btName)
        assertNull(payload.btAddr)
        assertTrue(payload.hasBluetooth)

        val btOnly = VeloQrPayload.parse("""{"bt":"VeloAuto"}""")
        assertNotNull(btOnly)
        assertEquals("VeloAuto", btOnly!!.btName)
    }

    @Test
    fun `cloud media map matches exact keys and enforces bounds`() {
        val oversizedArt = "A".repeat(CloudPayloadBuilder.MAX_ART_BASE64 + 10)
        val withoutArt = CloudPayloadBuilder.buildMediaMap(
            title = "Song",
            artist = "Artist",
            album = "Album",
            positionMs = -50L,
            durationMs = 120000L,
            playing = true,
            speed = 1.0f,
            sourceApp = "com.google.android.youtube",
            artBase64 = oversizedArt,
            timestampMs = 1000L
        )
        assertFalse(withoutArt.containsKey("id"))
        assertFalse(withoutArt.containsKey("artBase64"))
        assertEquals(0L, withoutArt["positionMs"])
        assertEquals(true, withoutArt["playing"])

        val withArt = CloudPayloadBuilder.buildMediaMap(
            title = "Song",
            artist = "Artist",
            album = "Album",
            positionMs = 5000L,
            durationMs = 120000L,
            playing = false,
            speed = 1.25f,
            sourceApp = "com.google.android.youtube",
            artBase64 = "Q292ZXI=",
            timestampMs = 2000L
        )
        assertEquals("Q292ZXI=", withArt["artBase64"])
        assertEquals(
            setOf("title", "artist", "album", "positionMs", "durationMs", "playing", "speed", "sourceApp", "artBase64", "timestampMs"),
            withArt.keys
        )
    }

    @Test
    fun `cloud gps battery route chat and setting maps enforce exact keys and bounds`() {
        val gps = CloudPayloadBuilder.buildGpsMap(120.0, -250.0, -5f, -3, 100L)
        assertEquals(90.0, gps["latitude"] as Double, 0.0)
        assertEquals(-180.0, gps["longitude"] as Double, 0.0)
        assertEquals(0.0, gps["speedKmh"] as Double, 0.0)
        assertEquals(0, gps["accuracyMeters"])
        assertEquals(setOf("latitude", "longitude", "speedKmh", "accuracyMeters", "timestampMs"), gps.keys)

        val bat = CloudPayloadBuilder.buildBatteryMap(150, true, "usb", 34.5f, 200L)
        assertEquals(100, bat["percent"])
        assertEquals(true, bat["charging"])
        assertEquals(setOf("percent", "charging", "pluggedSource", "temperatureC", "timestampMs"), bat.keys)

        val route = CloudPayloadBuilder.buildRouteMap(
            destinationName = "Destino",
            destLat = 19.42,
            destLon = -99.16,
            originLat = null,
            originLon = null,
            originName = null,
            distanceMeters = 5240.5,
            durationSeconds = 910.0,
            routeIndex = 0,
            label = "Más rápida",
            polyline = "p".repeat(CloudPayloadBuilder.MAX_POLYLINE + 50),
            clear = false,
            timestampMs = 300L
        )
        assertFalse(route.containsKey("originLat"))
        assertFalse(route.containsKey("originLon"))
        assertFalse(route.containsKey("originName"))
        assertEquals(CloudPayloadBuilder.MAX_POLYLINE, (route["polyline"] as String).length)

        val chat = CloudPayloadBuilder.buildChatMap("id1", "whatsapp", "Alex", "x".repeat(1500), 400L)
        assertEquals(CloudPayloadBuilder.MAX_CHAT_MESSAGE, (chat["message"] as String).length)
        assertEquals(setOf("id", "app", "sender", "message", "timestampMs"), chat.keys)

        val setting = CloudPayloadBuilder.buildSettingMap(7L, "theme_mode", "v".repeat(300), 500L)
        assertEquals(CloudPayloadBuilder.MAX_SETTING_VALUE, (setting["value"] as String).length)
        assertEquals(setOf("seq", "key", "value", "timestampMs"), setting.keys)
    }

    @Test
    fun `cloud command parser safely coerces numeric types`() {
        val cmd = CloudPayloadBuilder.parseCommand(
            mapOf(
                "seq" to 12.0,
                "action" to "rewind_10",
                "valueMs" to 5000,
                "timestampMs" to 123456L
            )
        )
        assertNotNull(cmd)
        assertEquals(12L, cmd!!.seq)
        assertEquals("rewind_10", cmd.action)
        assertEquals(5000L, cmd.valueMs)
        assertEquals(123456L, cmd.timestampMs)
    }
}
