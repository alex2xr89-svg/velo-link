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
    val hasBluetooth: Boolean get() = !btAddr.isNullOrBlank() || !btName.isNullOrBlank()

    companion object {
        val PIN_REGEX = Regex("^[0-9]{6}$")

        fun isValidPin(raw: String?): Boolean = !raw.isNullOrBlank() && PIN_REGEX.matches(raw.trim())

        fun parse(raw: String): VeloQrPayload? {
            val cleaned = raw.trim().trimStart('\uFEFF')
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val jsonSlice = cleaned.substring(start, end + 1)

            return try {
                val json = JSONObject(jsonSlice)
                val version = json.optInt("v", 1)
                val rawPin = json.optNonNullString("pin")
                val pin = rawPin?.takeIf { PIN_REGEX.matches(it) }
                val ip = json.optNonNullString("ip")
                val port = json.optInt("port", VeloConstants.TCP_PORT)
                    .takeIf { it in 1..65535 } ?: VeloConstants.TCP_PORT
                val btName = json.optNonNullString("bt")
                val btAddr = json.optNonNullString("btAddr")
                val uuid = json.optNonNullString("uuid") ?: VeloConstants.RFCOMM_UUID
                val project = json.optNonNullString("project")
                val db = json.optNonNullString("db")

                if (pin == null && ip == null && btAddr == null && btName == null) {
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

        private fun JSONObject.optNonNullString(key: String): String? {
            if (!has(key) || isNull(key)) return null
            val value = opt(key)?.toString()?.trim() ?: return null
            return value.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        }
    }
}
