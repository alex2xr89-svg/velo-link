package com.example.protocol

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale

sealed interface IncomingMessage {
    data class Command(val act: String, val value: Long) : IncomingMessage
    data class Config(val key: String, val value: String) : IncomingMessage
    data class Photo(
        val id: String,
        val b64: String,
        val clr: Boolean,
        val last: Boolean
    ) : IncomingMessage
    data class Route(
        val name: String,
        val dlat: Double,
        val dlon: Double,
        val olat: Double? = null,
        val olon: Double? = null,
        val oname: String? = null,
        val dist: Double = 0.0,
        val dur: Double = 0.0,
        val idx: Int = 0,
        val lbl: String = "",
        val poly: String = "",
        val clr: Boolean = false
    ) : IncomingMessage
    data class Unknown(val raw: String) : IncomingMessage
}

object VeloProtocol {

    const val ACTION_CLEAR_PHOTOS = "clear_photos"
    const val ACTION_CLEAR_ROUTE = "clear_route"
    const val ALBUM_ART_MAX_DIM_PX = 220
    const val ALBUM_ART_JPEG_QUALITY = 72
    const val PHOTO_MAX_DIM_PX = 640
    const val PHOTO_JPEG_QUALITY = 72
    const val PHOTO_BATCH_DELAY_MS = 60L

    fun encodeMedia(
        title: String,
        artist: String,
        album: String,
        positionMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        speed: Float = 1.0f,
        source: String = "",
        artBase64: String? = null
    ): String {
        return JSONObject().apply {
            put("t", "media")
            put("title", title)
            put("artist", artist)
            put("album", album)
            put("pos", positionMs.coerceAtLeast(0L))
            put("dur", durationMs.coerceAtLeast(0L))
            put("play", isPlaying)
            put("spd", "%.2f".format(Locale.US, speed).toDouble())
            put("src", source)
            if (!artBase64.isNullOrEmpty()) {
                put("art", artBase64)
            }
        }.toString() + "\n"
    }

    fun encodeGps(
        lat: Double,
        lon: Double,
        speedKmh: Float,
        accuracyM: Int,
        timestampMs: Long
    ): String {
        return JSONObject().apply {
            put("t", "gps")
            put("lat", "%.6f".format(Locale.US, lat).toDouble())
            put("lon", "%.6f".format(Locale.US, lon).toDouble())
            put("spd", "%.1f".format(Locale.US, speedKmh.coerceAtLeast(0f)).toDouble())
            put("acc", accuracyM.coerceAtLeast(0))
            put("ts", timestampMs)
        }.toString() + "\n"
    }

    fun encodeChat(
        id: String,
        app: String,
        sender: String,
        message: String,
        timestampMs: Long
    ): String {
        return JSONObject().apply {
            put("t", "chat")
            put("id", id)
            put("app", app)
            put("sender", sender)
            put("msg", message)
            put("ts", timestampMs)
        }.toString() + "\n"
    }

    fun encodeBattery(
        pct: Int,
        isCharging: Boolean,
        source: String,
        tempC: Float,
        timestampMs: Long
    ): String {
        return JSONObject().apply {
            put("t", "bat")
            put("pct", pct.coerceIn(0, 100))
            put("chg", isCharging)
            put("src", source)
            put("tmp", "%.1f".format(Locale.US, tempC).toDouble())
            put("ts", timestampMs)
        }.toString() + "\n"
    }

    fun encodeCommand(action: String, value: Long = 0L): String {
        return JSONObject().apply {
            put("t", "cmd")
            put("act", action)
            put("val", value)
        }.toString() + "\n"
    }

    fun encodeClearPhotos(): String = encodeCommand(ACTION_CLEAR_PHOTOS, 0L)

    fun encodeClearRouteCommand(): String = encodeCommand(ACTION_CLEAR_ROUTE, 0L)

    fun encodeConfig(key: String, value: String): String {
        return JSONObject().apply {
            put("t", "cfg")
            put("k", key)
            put("v", value)
        }.toString() + "\n"
    }

    /**
     * Line-delimited JSON photo upload packet matching the Velo stereo protocol:
     * {"t":"photo","id":"<id_unico>","b64":"<jpeg_base64_NO_WRAP>","clr":<true|false>,"last":<true|false>}
     */
    fun encodePhoto(
        id: String,
        b64: String,
        clr: Boolean,
        last: Boolean
    ): String {
        return JSONObject().apply {
            put("t", "photo")
            put("id", id)
            put("b64", b64)
            put("clr", clr)
            put("last", last)
        }.toString() + "\n"
    }

    /**
     * Line-delimited JSON route packet matching the Velo stereo OpenStreetMap protocol:
     * {"t":"route","name":"<destino>","dlat":19.427025,"dlon":-99.167665,"olat":...,"olon":...,"oname":...,"dist":5240.5,"dur":910.0,"idx":0,"lbl":"Más rápida","poly":"...","clr":false}
     */
    fun encodeRoute(
        name: String,
        dlat: Double,
        dlon: Double,
        olat: Double? = null,
        olon: Double? = null,
        oname: String? = null,
        dist: Double = 0.0,
        dur: Double = 0.0,
        idx: Int = 0,
        lbl: String = "",
        poly: String = "",
        clr: Boolean = false
    ): String {
        return JSONObject().apply {
            put("t", "route")
            put("name", name)
            put("dlat", "%.6f".format(Locale.US, dlat).toDouble())
            put("dlon", "%.6f".format(Locale.US, dlon).toDouble())
            if (!clr) {
                if (olat != null && olon != null) {
                    put("olat", "%.6f".format(Locale.US, olat).toDouble())
                    put("olon", "%.6f".format(Locale.US, olon).toDouble())
                }
                if (!oname.isNullOrBlank()) {
                    put("oname", oname)
                }
                put("dist", "%.1f".format(Locale.US, dist.coerceAtLeast(0.0)).toDouble())
                put("dur", "%.1f".format(Locale.US, dur.coerceAtLeast(0.0)).toDouble())
                put("idx", idx.coerceAtLeast(0))
                put("lbl", lbl)
                put("poly", poly)
            }
            put("clr", clr)
        }.toString() + "\n"
    }

    fun encodeClearRoutePacket(): String = encodeRoute(
        name = "",
        dlat = 0.0,
        dlon = 0.0,
        clr = true
    )

    fun parseLine(line: String): IncomingMessage {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return IncomingMessage.Unknown(line)
        return try {
            val json = JSONObject(trimmed)
            when (json.optString("t")) {
                "cmd" -> IncomingMessage.Command(
                    act = json.optString("act", ""),
                    value = json.optLong("val", 0L)
                )
                "cfg" -> IncomingMessage.Config(
                    key = json.optString("k", ""),
                    value = json.optString("v", "")
                )
                "photo" -> IncomingMessage.Photo(
                    id = json.optString("id", ""),
                    b64 = json.optString("b64", ""),
                    clr = json.optBoolean("clr", false),
                    last = json.optBoolean("last", false)
                )
                "route" -> {
                    val hasOlat = json.has("olat") && !json.isNull("olat")
                    val hasOlon = json.has("olon") && !json.isNull("olon")
                    val olat = if (hasOlat) json.optDouble("olat", Double.NaN).takeIf { !it.isNaN() } else null
                    val olon = if (hasOlon) json.optDouble("olon", Double.NaN).takeIf { !it.isNaN() } else null
                    val oname = json.optString("oname", "").takeIf { it.isNotBlank() }
                    IncomingMessage.Route(
                        name = json.optString("name", ""),
                        dlat = json.optDouble("dlat", 0.0),
                        dlon = json.optDouble("dlon", 0.0),
                        olat = olat,
                        olon = olon,
                        oname = oname,
                        dist = json.optDouble("dist", 0.0),
                        dur = json.optDouble("dur", 0.0),
                        idx = json.optInt("idx", 0),
                        lbl = json.optString("lbl", ""),
                        poly = json.optString("poly", ""),
                        clr = json.optBoolean("clr", false)
                    )
                }
                else -> IncomingMessage.Unknown(trimmed)
            }
        } catch (_: Exception) {
            IncomingMessage.Unknown(trimmed)
        }
    }

    /**
     * Compresses album artwork to a compact JPEG Base64 (NO_WRAP) string (~220px, quality 72).
     */
    fun encodeCompactAlbumArt(
        bitmap: Bitmap,
        maxDimPx: Int = ALBUM_ART_MAX_DIM_PX,
        quality: Int = ALBUM_ART_JPEG_QUALITY
    ): String? {
        return encodeBitmapJpeg(bitmap, maxDimPx, quality, useRgb565 = false)?.base64
    }

    data class EncodedJpeg(
        val bytes: ByteArray,
        val base64: String,
        val width: Int,
        val height: Int
    )

    /**
     * Resizes and JPEG-compresses a bitmap (optionally converted to RGB_565 for gallery photos).
     */
    fun encodeBitmapJpeg(
        bitmap: Bitmap,
        maxDimPx: Int = PHOTO_MAX_DIM_PX,
        quality: Int = PHOTO_JPEG_QUALITY,
        useRgb565: Boolean = true
    ): EncodedJpeg? {
        return try {
            val maxSide = maxOf(bitmap.width, bitmap.height).coerceAtLeast(1)
            val scale = minOf(1f, maxDimPx.toFloat() / maxSide)
            val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
            val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)

            val scaled = if (targetW != bitmap.width || targetH != bitmap.height) {
                Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            } else {
                bitmap
            }

            val prepared = if (useRgb565 && scaled.config != Bitmap.Config.RGB_565) {
                val rgb565 = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
                val canvas = Canvas(rgb565)
                canvas.drawBitmap(scaled, 0f, 0f, null)
                if (scaled !== bitmap) scaled.recycle()
                rgb565
            } else {
                scaled
            }

            val output = ByteArrayOutputStream()
            prepared.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), output)
            val bytes = output.toByteArray()
            if (prepared !== bitmap) prepared.recycle()

            EncodedJpeg(
                bytes = bytes,
                base64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
                width = targetW,
                height = targetH
            )
        } catch (_: Exception) {
            null
        }
    }
}
