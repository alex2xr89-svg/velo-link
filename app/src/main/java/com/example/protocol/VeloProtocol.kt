package com.example.protocol

import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale

sealed interface IncomingMessage {
    data class Command(val act: String, val value: Long) : IncomingMessage
    data class Config(val key: String, val value: String) : IncomingMessage
    data class Unknown(val raw: String) : IncomingMessage
}

object VeloProtocol {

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

    fun encodeConfig(key: String, value: String): String {
        return JSONObject().apply {
            put("t", "cfg")
            put("k", key)
            put("v", value)
        }.toString() + "\n"
    }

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
                else -> IncomingMessage.Unknown(trimmed)
            }
        } catch (_: Exception) {
            IncomingMessage.Unknown(trimmed)
        }
    }

    /**
     * Compresses album artwork to a compact JPEG Base64 string suitable for line-delimited JSON.
     */
    fun encodeCompactAlbumArt(bitmap: Bitmap, maxDimPx: Int = 160, quality: Int = 68): String? {
        return try {
            val scale = minOf(1f, maxDimPx.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
            val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
            val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
            val resized = if (targetW != bitmap.width || targetH != bitmap.height) {
                Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            } else {
                bitmap
            }
            val output = ByteArrayOutputStream()
            resized.compress(Bitmap.CompressFormat.JPEG, quality, output)
            if (resized !== bitmap) resized.recycle()
            Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }
}
