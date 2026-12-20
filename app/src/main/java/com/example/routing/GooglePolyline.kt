package com.example.routing

import kotlin.math.roundToInt

data class LatLon(
    val lat: Double,
    val lon: Double
)

/**
 * Pure Kotlin implementation of Google's standard Encoded Polyline Algorithm Format (1e5 precision)
 * with uniform downsampling so routes stay compact over TCP Wi-Fi and Bluetooth RFCOMM.
 */
object GooglePolyline {

    const val DEFAULT_MAX_POINTS = 140

    fun downsample(points: List<LatLon>, maxPoints: Int = DEFAULT_MAX_POINTS): List<LatLon> {
        val safeMax = maxPoints.coerceAtLeast(2)
        if (points.size <= safeMax) return points
        val result = ArrayList<LatLon>(safeMax)
        val lastIndex = points.lastIndex
        val step = lastIndex.toDouble() / (safeMax - 1).toDouble()
        for (i in 0 until safeMax - 1) {
            val idx = (i * step).roundToInt().coerceIn(0, lastIndex)
            result.add(points[idx])
        }
        result.add(points[lastIndex])
        return result
    }

    fun encode(points: List<LatLon>): String {
        if (points.isEmpty()) return ""
        val result = StringBuilder()
        var lastLat = 0
        var lastLon = 0
        for (point in points) {
            val lat = (point.lat * 1e5).roundToInt()
            val lon = (point.lon * 1e5).roundToInt()
            encodeSignedValue(lat - lastLat, result)
            encodeSignedValue(lon - lastLon, result)
            lastLat = lat
            lastLon = lon
        }
        return result.toString()
    }

    fun decode(encoded: String): List<LatLon> {
        if (encoded.isEmpty()) return emptyList()
        val points = ArrayList<LatLon>()
        var index = 0
        val len = encoded.length
        var lat = 0
        var lon = 0

        while (index < len) {
            val dLat = decodeNextValue(encoded, index) ?: break
            index = dLat.second
            lat += dLat.first

            val dLon = decodeNextValue(encoded, index) ?: break
            index = dLon.second
            lon += dLon.first

            points.add(LatLon(lat / 1e5, lon / 1e5))
        }
        return points
    }

    private fun encodeSignedValue(value: Int, out: StringBuilder) {
        var v = if (value < 0) (value shl 1).inv() else (value shl 1)
        while (v >= 0x20) {
            out.append(((0x20 or (v and 0x1f)) + 63).toChar())
            v = v ushr 5
        }
        out.append((v + 63).toChar())
    }

    private fun decodeNextValue(encoded: String, startIndex: Int): Pair<Int, Int>? {
        var index = startIndex
        var result = 0
        var shift = 0
        while (index < encoded.length) {
            val b = encoded[index++].code - 63
            result = result or ((b and 0x1f) shl shift)
            shift += 5
            if (b < 0x20) {
                val decoded = if ((result and 1) != 0) (result ushr 1).inv() else (result ushr 1)
                return decoded to index
            }
        }
        return null
    }
}
