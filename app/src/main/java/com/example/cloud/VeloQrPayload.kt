package com.example.cloud

import com.example.model.VeloConstants
import org.json.JSONObject

data class VeloQrPayload(
    val version: Int = 1,
    val pin: String? = null,
    val ip: String? = null,
    val port: Int = VeloConstants.TCP_PORT,
    val btName: String? = null,
    val btAddr: String? = null,
    val uuid: String = VeloConstants.RFCOMM_UUID,
    val project: String? = null,
    val db: String? = null
) {
    val hasValidPin: Boolean get() = pin != null && PIN_REGEX.matches(pin)
    val hasWifi: Boolean get() = !ip.isNullOrBlank()
    val hasBluetooth: Boolean get() = !btAddr.isNullOrBlank()

    companion object {
        val PIN_REGEX = Regex("^[0-9]{6}$")

        fun isValidPin(raw: String?): Boolean = !raw.isNullOrBlank() && PIN_REGEX.matches(raw.trim())

        fun parse(raw: String): VeloQrPayload? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
            return try {
                val json = JSONObject(trimmed)
                val version = json.optInt("v", 1)
                val rawPin = json.optString("pin", "").trim()
                val pin = rawPin.takeIf { PIN_REGEX.matches(it) }
                val ip = json.optString("ip", "").trim().takeIf { it.isNotEmpty() }
                val port = json.optInt("port", VeloConstants.TCP_PORT)
                    .takeIf { it in 1..65535 } ?: VeloConstants.TCP_PORT
                val btName = json.optString("bt", "").trim().takeIf { it.isNotEmpty() }
                val btAddr = json.optString("btAddr", "").trim().takeIf { it.isNotEmpty() }
                val uuid = json.optString("uuid", "").trim()
                    .takeIf { it.isNotEmpty() } ?: VeloConstants.RFCOMM_UUID
                val project = json.optString("project", "").trim().takeIf { it.isNotEmpty() }
                val db = json.optString("db", "").trim().takeIf { it.isNotEmpty() }

                if (pin == null && ip == null && btAddr == null) {
                    return null
                }

                VeloQrPayload(
                    version = version,
                    pin = pin,
                    ip = ip,
                    port = port,
                    btName = btName,
                    btAddr = btAddr,
                    uuid = uuid,
                    project = project,
                    db = db
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
