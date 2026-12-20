package com.example

import com.example.protocol.IncomingMessage
import com.example.protocol.VeloProtocol
import com.example.routing.GooglePolyline
import com.example.routing.LatLon
import com.example.routing.RouteFormatting
import com.example.routing.RouteRepository
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VeloRouteTest {

    @Test
    fun `route packet encodes and decodes with origin fields`() {
        val poly = GooglePolyline.encode(
            listOf(
                LatLon(19.432608, -99.133209),
                LatLon(19.430100, -99.150200),
                LatLon(19.427025, -99.167665)
            )
        )
        val line = VeloProtocol.encodeRoute(
            name = "Ángel de la Independencia",
            dlat = 19.427025,
            dlon = -99.167665,
            olat = 19.432608,
            olon = -99.133209,
            oname = "Zócalo",
            dist = 5240.5,
            dur = 910.0,
            idx = 0,
            lbl = "Más rápida",
            poly = poly,
            clr = false
        )
        assertTrue(line.endsWith("\n"))

        val json = JSONObject(line.trim())
        assertEquals("route", json.getString("t"))
        assertEquals("Ángel de la Independencia", json.getString("name"))
        assertEquals(19.427025, json.getDouble("dlat"), 1e-6)
        assertEquals(-99.167665, json.getDouble("dlon"), 1e-6)
        assertEquals(19.432608, json.getDouble("olat"), 1e-6)
        assertEquals(-99.133209, json.getDouble("olon"), 1e-6)
        assertEquals("Zócalo", json.getString("oname"))
        assertEquals(5240.5, json.getDouble("dist"), 0.1)
        assertEquals(910.0, json.getDouble("dur"), 0.1)
        assertEquals(0, json.getInt("idx"))
        assertEquals("Más rápida", json.getString("lbl"))
        assertEquals(poly, json.getString("poly"))
        assertFalse(json.getBoolean("clr"))

        val decoded = VeloProtocol.parseLine(line) as IncomingMessage.Route
        assertEquals("Ángel de la Independencia", decoded.name)
        assertEquals(19.427025, decoded.dlat, 1e-6)
        assertEquals(-99.167665, decoded.dlon, 1e-6)
        assertEquals(19.432608, decoded.olat!!, 1e-6)
        assertEquals(-99.133209, decoded.olon!!, 1e-6)
        assertEquals("Zócalo", decoded.oname)
        assertEquals(5240.5, decoded.dist, 0.1)
        assertEquals(910.0, decoded.dur, 0.1)
        assertEquals(0, decoded.idx)
        assertEquals("Más rápida", decoded.lbl)
        assertEquals(poly, decoded.poly)
        assertFalse(decoded.clr)
    }

    @Test
    fun `route packet omits optional origin fields when absent`() {
        val line = VeloProtocol.encodeRoute(
            name = "Reforma",
            dlat = 19.427025,
            dlon = -99.167665,
            olat = null,
            olon = null,
            oname = null,
            dist = 3100.0,
            dur = 600.0,
            idx = 1,
            lbl = "Más corta",
            poly = "abc",
            clr = false
        )
        val json = JSONObject(line.trim())
        assertFalse(json.has("olat"))
        assertFalse(json.has("olon"))
        assertFalse(json.has("oname"))

        val decoded = VeloProtocol.parseLine(line) as IncomingMessage.Route
        assertNull(decoded.olat)
        assertNull(decoded.olon)
        assertNull(decoded.oname)
        assertEquals(1, decoded.idx)
        assertEquals("Más corta", decoded.lbl)
    }

    @Test
    fun `clear route packet encodes clr true`() {
        val line = VeloProtocol.encodeClearRoutePacket()
        assertTrue(line.endsWith("\n"))
        val json = JSONObject(line.trim())
        assertEquals("route", json.getString("t"))
        assertEquals("", json.getString("name"))
        assertEquals(0.0, json.getDouble("dlat"), 0.0)
        assertEquals(0.0, json.getDouble("dlon"), 0.0)
        assertTrue(json.getBoolean("clr"))

        val decoded = VeloProtocol.parseLine(line) as IncomingMessage.Route
        assertTrue(decoded.clr)
    }

    @Test
    fun `clear_route command encodes and decodes correctly`() {
        val line = VeloProtocol.encodeClearRouteCommand()
        val json = JSONObject(line.trim())
        assertEquals("cmd", json.getString("t"))
        assertEquals("clear_route", json.getString("act"))
        assertEquals(0L, json.getLong("val"))

        val decoded = VeloProtocol.parseLine(line) as IncomingMessage.Command
        assertEquals("clear_route", decoded.act)
        assertEquals(0L, decoded.value)
    }

    @Test
    fun `google polyline round-trips coordinates and downsamples to max 140 points`() {
        val original = listOf(
            LatLon(38.5, -120.2),
            LatLon(40.7, -120.95),
            LatLon(43.252, -126.453)
        )
        val encoded = GooglePolyline.encode(original)
        assertEquals("_p~iF~ps|U_ulLnnqC_mqNvxq`@", encoded)

        val decoded = GooglePolyline.decode(encoded)
        assertEquals(original.size, decoded.size)
        for (i in original.indices) {
            assertEquals(original[i].lat, decoded[i].lat, 1e-5)
            assertEquals(original[i].lon, decoded[i].lon, 1e-5)
        }

        val dense = (0..500).map { i -> LatLon(19.4 + i * 0.0001, -99.1 - i * 0.0001) }
        val compact = GooglePolyline.downsample(dense, 140)
        assertEquals(140, compact.size)
        assertEquals(dense.first(), compact.first())
        assertEquals(dense.last(), compact.last())
    }

    @Test
    fun `osrm parser sorts by duration and assigns fastest shortest and alternative labels`() {
        val osrmJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 14000.0,
                  "duration": 1500.0,
                  "geometry": {"coordinates": [[-99.13, 19.43], [-99.15, 19.42], [-99.18, 19.41]]}
                },
                {
                  "distance": 12400.0,
                  "duration": 1080.0,
                  "geometry": {"coordinates": [[-99.13, 19.43], [-99.16, 19.43], [-99.18, 19.41]]}
                },
                {
                  "distance": 9800.0,
                  "duration": 1260.0,
                  "geometry": {"coordinates": [[-99.13, 19.43], [-99.14, 19.41], [-99.18, 19.41]]}
                }
              ]
            }
        """.trimIndent()

        val routes = RouteRepository.parseOsrmRoutes(osrmJson)
        assertEquals(3, routes.size)
        assertEquals("Más rápida", routes[0].label)
        assertEquals(0, routes[0].index)
        assertEquals(1080.0, routes[0].durationSeconds, 0.1)

        assertEquals("Más corta", routes[1].label)
        assertEquals(1, routes[1].index)
        assertEquals(9800.0, routes[1].distanceMeters, 0.1)

        assertEquals("Alternativa 2", routes[2].label)
        assertEquals(2, routes[2].index)
        assertTrue(routes[0].encodedPolyline.isNotEmpty())
        assertEquals(3, GooglePolyline.decode(routes[0].encodedPolyline).size)
    }

    @Test
    fun `osrm parser labels Mejor ruta when fastest is also shortest among multiple options`() {
        val osrmJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 10200.0,
                  "duration": 900.0,
                  "geometry": {"coordinates": [[-99.13, 19.43], [-99.18, 19.41]]}
                },
                {
                  "distance": 13500.0,
                  "duration": 1150.0,
                  "geometry": {"coordinates": [[-99.13, 19.43], [-99.17, 19.44], [-99.18, 19.41]]}
                },
                {
                  "distance": 15000.0,
                  "duration": 1320.0,
                  "geometry": {"coordinates": [[-99.13, 19.43], [-99.14, 19.45], [-99.18, 19.41]]}
                }
              ]
            }
        """.trimIndent()

        val routes = RouteRepository.parseOsrmRoutes(osrmJson)
        assertEquals(3, routes.size)
        assertEquals("Mejor ruta", routes[0].label)
        assertEquals("Alternativa 2", routes[1].label)
        assertEquals("Alternativa 3", routes[2].label)
    }

    @Test
    fun `nominatim url includes Spanish limit and viewbox bias when near GPS provided`() {
        val url = RouteRepository.buildNominatimUrl("Zócalo CDMX", LatLon(19.432608, -99.133209))
        assertTrue(url.contains("format=json"))
        assertTrue(url.contains("limit=5"))
        assertTrue(url.contains("accept-language=es"))
        assertTrue(url.contains("viewbox="))
        assertTrue(url.contains("bounded=0"))

        assertEquals("12.4 km · 18 min", RouteFormatting.formatSummary(12400.0, 1080.0))
    }
}
