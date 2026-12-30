package com.example.model

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.*

object VeloConstants {
    const val NSD_SERVICE_TYPE = "_velo._tcp."
    const val NSD_SERVICE_NAME = "VeloAuto"
    const val TCP_PORT = 47471
    const val UDP_BEACON_PORT = 47472
    const val RFCOMM_UUID = "a9c6d2e0-7c4b-4b88-9b7a-5e2b8f64c101"
    const val CLOUD_PROJECT_ID = "gen-lang-client-0872075370"
    const val CLOUD_DATABASE_ID = "ai-studio-android-velo-44568c59-7a2f-4b2a-be21-b9c79f0f522d"
    const val DEFAULT_AA_PACKAGE = "com.google.android.projection.gearhead"
    const val NOTIFICATION_CHANNEL_ID = "velo_link_service_channel"
    const val NOTIFICATION_ID = 4747
}

data class ConfigOption(
    val key: String,
    val label: String,
    val swatch: Color? = null,
    val group: String? = null
)

object StereoOptions {
    val themeModes = listOf(
        ConfigOption("oled", "OLED"),
        ConfigOption("dark", "Oscuro"),
        ConfigOption("light", "Claro")
    )

    val accentStyles = listOf(
        ConfigOption("normal_teal", "Teal", SwatchNormalTeal, "Normal"),
        ConfigOption("normal_blue", "Azul", SwatchNormalBlue, "Normal"),
        ConfigOption("normal_amber", "Ámbar", SwatchNormalAmber, "Normal"),
        ConfigOption("normal_emerald", "Esmeralda", SwatchNormalEmerald, "Normal"),
        ConfigOption("normal_crimson", "Carmesí", SwatchNormalCrimson, "Normal"),
        ConfigOption("normal_violet", "Violeta", SwatchNormalViolet, "Normal"),
        ConfigOption("normal_gold", "Oro", SwatchNormalGold, "Normal"),
        ConfigOption("normal_ice", "Hielo", SwatchNormalIce, "Normal"),
        ConfigOption("normal_coral", "Coral", SwatchNormalCoral, "Normal"),
        ConfigOption("normal_copper", "Cobre", SwatchNormalCopper, "Normal"),
        ConfigOption("normal_slate", "Pizarra", SwatchNormalSlate, "Normal"),
        ConfigOption("normal_mint", "Menta", SwatchNormalMint, "Normal"),
        ConfigOption("normal_indigo", "Índigo", SwatchNormalIndigo, "Normal"),
        ConfigOption("normal_rose", "Rosa", SwatchNormalRose, "Normal"),
        ConfigOption("normal_sand", "Arena", SwatchNormalSand, "Normal"),
        ConfigOption("normal_burgundy", "Vino", SwatchNormalBurgundy, "Normal"),
        ConfigOption("neon_green", "Verde", SwatchNeonGreen, "Neón"),
        ConfigOption("neon_cyan", "Cian", SwatchNeonCyan, "Neón"),
        ConfigOption("neon_lime", "Lima", SwatchNeonLime, "Neón"),
        ConfigOption("neon_magenta", "Magenta", SwatchNeonMagenta, "Neón"),
        ConfigOption("neon_orange", "Naranja", SwatchNeonOrange, "Neón"),
        ConfigOption("neon_purple", "Púrpura", SwatchNeonPurple, "Neón"),
        ConfigOption("neon_red", "Rojo", SwatchNeonRed, "Neón"),
        ConfigOption("neon_blue", "Azul", SwatchNeonBlue, "Neón"),
        ConfigOption("neon_gold", "Oro", SwatchNeonGold, "Neón"),
        ConfigOption("neon_pink", "Rosa", SwatchNeonPink, "Neón"),
        ConfigOption("neon_aqua", "Aqua", SwatchNeonAqua, "Neón"),
        ConfigOption("neon_yellow", "Amarillo", SwatchNeonYellow, "Neón"),
        ConfigOption("neon_violet", "Violeta", SwatchNeonViolet, "Neón"),
        ConfigOption("neon_coral", "Coral", SwatchNeonCoral, "Neón"),
        ConfigOption("neon_ice", "Hielo", SwatchNeonIce, "Neón"),
        ConfigOption("neon_emerald", "Esmeralda", SwatchNeonEmerald, "Neón")
    )

    val backgroundStyles = listOf(
        ConfigOption("theme_glow", "Resplandor de tema"),
        ConfigOption("midnight_circuit", "Circuito nocturno"),
        ConfigOption("carbon_amber", "Carbono ámbar"),
        ConfigOption("aurora_drive", "Aurora drive"),
        ConfigOption("minimal_horizon", "Horizonte mínimo"),
        ConfigOption("cyber_grid", "Rejilla cyber"),
        ConfigOption("carbon_mesh", "Malla de carbono"),
        ConfigOption("custom_photo", "Foto personalizada")
    )

    val visualizerStyles = listOf(
        ConfigOption("bars", "Barras"),
        ConfigOption("wave", "Onda"),
        ConfigOption("mirror", "Espejo"),
        ConfigOption("led_dots", "Puntos LED"),
        ConfigOption("pulse_ring", "Anillo pulso")
    )

    val eqPresets = listOf(
        ConfigOption("flat", "Plano"),
        ConfigOption("bass", "Graves"),
        ConfigOption("vocal", "Vocal"),
        ConfigOption("rock", "Rock"),
        ConfigOption("pop", "Pop"),
        ConfigOption("jazz", "Jazz"),
        ConfigOption("electronic", "Electrónica")
    )

    val odometerModes = listOf(
        ConfigOption("tech_glow", "Tech Glow"),
        ConfigOption("analog", "Analógico"),
        ConfigOption("digital", "Digital"),
        ConfigOption("hud_arc", "HUD Arco"),
        ConfigOption("minimal_split", "Minimal Split"),
        ConfigOption("rally_twin", "Rally Twin")
    )

    val odometerBackgrounds = listOf(
        ConfigOption("system", "Sistema", NeonGreen),
        ConfigOption("black", "Negro", SwatchBgBlack),
        ConfigOption("white", "Blanco", SwatchBgWhite),
        ConfigOption("midnight_blue", "Azul noche", SwatchBgMidnightBlue),
        ConfigOption("graphite", "Grafito", SwatchBgGraphite),
        ConfigOption("crimson", "Carmesí", SwatchBgCrimson),
        ConfigOption("emerald", "Esmeralda", SwatchBgEmerald),
        ConfigOption("purple", "Púrpura", SwatchBgPurple)
    )

    val gpsSourceModes = listOf(
        ConfigOption("phone_priority", "Prioridad teléfono"),
        ConfigOption("phone_only", "Solo teléfono"),
        ConfigOption("car_local", "GPS del estéreo")
    )

    val aaLaunchModes = listOf(
        ConfigOption("fullscreen", "Pantalla completa"),
        ConfigOption("split_screen", "Pantalla dividida")
    )
}

data class LinkConfig(
    val serviceEnabled: Boolean = false,
    val startOnBoot: Boolean = true,
    val nsdAutoDiscovery: Boolean = true,
    val hotspotSsid: String = "",
    val manualWifiIp: String = "",
    val manualWifiPort: Int = VeloConstants.TCP_PORT,
    val btDeviceName: String = "",
    val btDeviceAddress: String = "",
    val btUuid: String = VeloConstants.RFCOMM_UUID,
    val cloudPin: String = "",
    val cloudDbId: String = VeloConstants.CLOUD_DATABASE_ID,
    val sendMedia: Boolean = true,
    val sendGps: Boolean = true,
    val sendBattery: Boolean = true,
    val sendNotifications: Boolean = false
)

data class StereoSettings(
    val themeMode: String = "oled",
    val accentStyle: String = "neon_green",
    val backgroundStyle: String = "theme_glow",
    val cardOpacity: Float = 0.85f,
    val uiScale: Float = 1.00f,
    val visualizerStyle: String = "bars",
    val eqEnabled: Boolean = false,
    val eqPreset: String = "flat",
    val eqBassBoost: Int = 0,
    val odometerMode: String = "tech_glow",
    val odometerBg: String = "system",
    val showPlayer: Boolean = true,
    val showMaps: Boolean = true,
    val showAndroidAuto: Boolean = true,
    val showOdometer: Boolean = true,
    val showNotifications: Boolean = true,
    val showEqualizer: Boolean = true,
    val showClock: Boolean = true,
    val showPhotos: Boolean = true,
    val gpsSourceMode: String = "phone_priority",
    val aaLaunchMode: String = "fullscreen",
    val aaPackage: String = VeloConstants.DEFAULT_AA_PACKAGE,
    val use24hClock: Boolean = true,
    val showIcons: Boolean = true,
    val autoLaunchSingle: Boolean = false,
    val startOnBoot: Boolean = true,
    val photosPaused: Boolean = false,
    val photoInterval: Int = 10
) {
    fun toConfigMap(): Map<String, String> = linkedMapOf(
        "theme_mode" to themeMode,
        "accent_style" to accentStyle,
        "background_style" to backgroundStyle,
        "card_opacity" to "%.2f".format(java.util.Locale.US, cardOpacity.coerceIn(0f, 1f)),
        "ui_scale" to "%.2f".format(java.util.Locale.US, uiScale.coerceIn(0.55f, 1.25f)),
        "visualizer_style" to visualizerStyle,
        "eq_enabled" to eqEnabled.toString(),
        "eq_preset" to eqPreset,
        "eq_bass_boost" to eqBassBoost.coerceIn(0, 100).toString(),
        "odometer_mode" to odometerMode,
        "odometer_bg" to odometerBg,
        "show_player" to showPlayer.toString(),
        "show_maps" to showMaps.toString(),
        "show_android_auto" to showAndroidAuto.toString(),
        "show_odometer" to showOdometer.toString(),
        "show_notifications" to showNotifications.toString(),
        "show_equalizer" to showEqualizer.toString(),
        "show_clock" to showClock.toString(),
        "show_photos" to showPhotos.toString(),
        "gps_source_mode" to gpsSourceMode,
        "aa_launch_mode" to aaLaunchMode,
        "aa_package" to aaPackage.trim(),
        "use_24h_clock" to use24hClock.toString(),
        "show_icons" to showIcons.toString(),
        "auto_launch_single" to autoLaunchSingle.toString(),
        "start_on_boot" to startOnBoot.toString(),
        "photos_paused" to photosPaused.toString(),
        "photo_interval" to photoInterval.coerceIn(3, 60).toString()
    )
}

enum class TransportType(val label: String) {
    NONE("Sin enlace"),
    TCP("Wi-Fi"),
    RFCOMM("Bluetooth"),
    CLOUD("Nube")
}

sealed interface ConnectionStatus {
    data object Disconnected : ConnectionStatus
    data class Discovering(val detail: String) : ConnectionStatus
    data class Connecting(val target: String, val transport: TransportType) : ConnectionStatus
    data class Connected(val target: String, val transport: TransportType) : ConnectionStatus
    data class Error(val message: String) : ConnectionStatus
}

data class DiscoveredStereo(
    val name: String,
    val host: String,
    val port: Int
)

data class PairedDeviceInfo(
    val name: String,
    val address: String
)

data class LiveTelemetry(
    val batteryPct: Int? = null,
    val isCharging: Boolean = false,
    val chargeSource: String = "none",
    val batteryTempC: Float = 0f,
    val lastLat: Double? = null,
    val lastLon: Double? = null,
    val lastSpeedKmh: Float? = null,
    val lastAccuracyM: Int? = null,
    val lastCommand: String? = null,
    val lastSyncTimeMs: Long = 0L,
    val packetsSent: Long = 0L
)
