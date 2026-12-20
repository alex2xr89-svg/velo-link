package com.example.routing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

data class PlaceSuggestion(
    val displayName: String,
    val shortName: String,
    val lat: Double,
    val lon: Double
) {
    val latLon: LatLon get() = LatLon(lat, lon)
}

data class PlannedRouteOption(
    val index: Int,
    val label: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val points: List<LatLon>,
    val encodedPolyline: String
)

object RouteFormatting {
    fun formatDistance(meters: Double): String {
        return if (meters < 1000.0) {
            "${meters.roundToInt()} m"
        } else {
            val km = meters / 1000.0
            if (km >= 100.0) {
                "${km.roundToInt()} km"
            } else {
                String.format(Locale.US, "%.1f km", km)
            }
        }
    }

    fun formatDuration(seconds: Double): String {
        val totalMinutes = (seconds / 60.0).roundToInt().coerceAtLeast(1)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours == 0 -> "$totalMinutes min"
            minutes == 0 -> "$hours h"
            else -> "$hours h $minutes min"
        }
    }

    fun formatSummary(distanceMeters: Double, durationSeconds: Double): String {
        return "${formatDistance(distanceMeters)} · ${formatDuration(durationSeconds)}"
    }
}

class RouteRepository {

    companion object {
        private const val USER_AGENT = "VeloLinkAndroid/1.0"
        private const val CONNECT_TIMEOUT_MS = 6000
        private const val READ_TIMEOUT_MS = 8000
        private const val NOMINATIM_LIMIT = 5
        private const val VIEWBOX_DELTA_DEG = 0.45

        fun buildNominatimUrl(query: String, near: LatLon?): String {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val base = "https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=$NOMINATIM_LIMIT&accept-language=es"
            return if (near != null) {
                val left = formatCoord(near.lon - VIEWBOX_DELTA_DEG)
                val right = formatCoord(near.lon + VIEWBOX_DELTA_DEG)
                val top = formatCoord(near.lat + VIEWBOX_DELTA_DEG)
                val bottom = formatCoord(near.lat - VIEWBOX_DELTA_DEG)
                "$base&viewbox=$left,$top,$right,$bottom&bounded=0"
            } else {
                base
            }
        }

        fun buildOsrmUrl(origin: LatLon, destination: LatLon, overview: String = "full"): String {
            return "https://router.project-osrm.org/route/v1/driving/" +
                "${formatCoord(origin.lon)},${formatCoord(origin.lat)};" +
                "${formatCoord(destination.lon)},${formatCoord(destination.lat)}" +
                "?overview=$overview&geometries=geojson&alternatives=true"
        }

        fun parseNominatimResults(json: String): List<PlaceSuggestion> {
            val arr = JSONArray(json)
            val results = ArrayList<PlaceSuggestion>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                val displayName = obj.optString("display_name").trim()
                if (displayName.isEmpty()) continue
                val explicitName = obj.optString("name").trim()
                val shortName = explicitName.ifEmpty {
                    displayName.substringBefore(",").trim()
                }.ifEmpty { displayName }
                results.add(
                    PlaceSuggestion(
                        displayName = displayName,
                        shortName = shortName,
                        lat = lat,
                        lon = lon
                    )
                )
            }
            return results
        }

        /**
         * Parses OSRM driving response JSON, sorts routes by duration ascending, assigns
         * Spanish labels ("Mejor ruta", "Más rápida", "Más corta", "Alternativa 2", ...),
         * and downsamples each geometry to <= 140 points before Google Polyline encoding.
         */
        fun parseOsrmRoutes(json: String, maxPolylinePoints: Int = GooglePolyline.DEFAULT_MAX_POINTS): List<PlannedRouteOption> {
            val root = JSONObject(json)
            val code = root.optString("code", "Ok")
            if (!code.equals("Ok", ignoreCase = true)) return emptyList()
            val routesArray = root.optJSONArray("routes") ?: return emptyList()
            if (routesArray.length() == 0) return emptyList()

            data class RawRoute(
                val distance: Double,
                val duration: Double,
                val points: List<LatLon>
            )

            val rawRoutes = ArrayList<RawRoute>(routesArray.length())
            for (i in 0 until routesArray.length()) {
                val obj = routesArray.optJSONObject(i) ?: continue
                val distance = obj.optDouble("distance", Double.NaN)
                val duration = obj.optDouble("duration", Double.NaN)
                if (distance.isNaN() || duration.isNaN()) continue
                val geometry = obj.optJSONObject("geometry") ?: continue
                val coords = geometry.optJSONArray("coordinates") ?: continue
                val points = ArrayList<LatLon>(coords.length())
                for (c in 0 until coords.length()) {
                    val pair = coords.optJSONArray(c) ?: continue
                    if (pair.length() < 2) continue
                    val lon = pair.optDouble(0, Double.NaN)
                    val lat = pair.optDouble(1, Double.NaN)
                    if (!lat.isNaN() && !lon.isNaN()) {
                        points.add(LatLon(lat, lon))
                    }
                }
                if (points.size >= 2) {
                    rawRoutes.add(RawRoute(distance = distance, duration = duration, points = points))
                }
            }

            if (rawRoutes.isEmpty()) return emptyList()

            val sorted = rawRoutes.sortedWith(compareBy<RawRoute> { it.duration }.thenBy { it.distance })
            val shortestIndex = sorted.indices.minByOrNull { sorted[it].distance } ?: 0
            val hasMultiple = sorted.size > 1
            var nextAltNumber = 2

            return sorted.mapIndexed { idx, raw ->
                val label = when {
                    idx == 0 && hasMultiple && shortestIndex == 0 -> "Mejor ruta"
                    idx == 0 -> "Más rápida"
                    idx == shortestIndex -> "Más corta"
                    else -> "Alternativa ${nextAltNumber++}"
                }
                val compactPoints = GooglePolyline.downsample(raw.points, maxPolylinePoints)
                PlannedRouteOption(
                    index = idx,
                    label = label,
                    distanceMeters = raw.distance,
                    durationSeconds = raw.duration,
                    points = raw.points,
                    encodedPolyline = GooglePolyline.encode(compactPoints)
                )
            }
        }

        private fun formatCoord(value: Double): String =
            String.format(Locale.US, "%.6f", value)
    }

    suspend fun searchPlaces(query: String, near: LatLon?): Result<List<PlaceSuggestion>> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.length < 2) return@withContext Result.success(emptyList())
            try {
                val body = httpGet(buildNominatimUrl(trimmed, near))
                Result.success(parseNominatimResults(body))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchRoutes(origin: LatLon, destination: LatLon): Result<List<PlannedRouteOption>> =
        withContext(Dispatchers.IO) {
            try {
                val fullBody = httpGet(buildOsrmUrl(origin, destination, overview = "full"))
                val fullRoutes = parseOsrmRoutes(fullBody)
                if (fullRoutes.isNotEmpty()) {
                    return@withContext Result.success(fullRoutes)
                }
            } catch (_: Exception) {
                // Retry with simplified overview below
            }

            try {
                val simplifiedBody = httpGet(buildOsrmUrl(origin, destination, overview = "simplified"))
                val simplifiedRoutes = parseOsrmRoutes(simplifiedBody)
                Result.success(simplifiedRoutes)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            body
        } finally {
            conn.disconnect()
        }
    }
}
