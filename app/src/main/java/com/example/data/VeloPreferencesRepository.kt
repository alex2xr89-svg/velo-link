package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.LinkConfig
import com.example.model.StereoSettings
import com.example.model.VeloConstants
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.veloDataStore: DataStore<Preferences> by preferencesDataStore(name = "velo_link_prefs")

class VeloPreferencesRepository(private val context: Context) {

    private object Keys {
        // Link config
        val SERVICE_ENABLED = booleanPreferencesKey("link_service_enabled")
        val LINK_START_ON_BOOT = booleanPreferencesKey("link_start_on_boot")
        val NSD_AUTO = booleanPreferencesKey("link_nsd_auto")
        val MANUAL_WIFI_IP = stringPreferencesKey("link_manual_wifi_ip")
        val BT_DEVICE_NAME = stringPreferencesKey("link_bt_device_name")
        val BT_DEVICE_ADDRESS = stringPreferencesKey("link_bt_device_address")
        val SEND_MEDIA = booleanPreferencesKey("link_send_media")
        val SEND_GPS = booleanPreferencesKey("link_send_gps")
        val SEND_BATTERY = booleanPreferencesKey("link_send_battery")
        val SEND_NOTIFICATIONS = booleanPreferencesKey("link_send_notifications")

        // Stereo settings (exact protocol keys)
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_STYLE = stringPreferencesKey("accent_style")
        val BACKGROUND_STYLE = stringPreferencesKey("background_style")
        val CARD_OPACITY = floatPreferencesKey("card_opacity")
        val UI_SCALE = floatPreferencesKey("ui_scale")
        val VISUALIZER_STYLE = stringPreferencesKey("visualizer_style")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val EQ_BASS_BOOST = intPreferencesKey("eq_bass_boost")
        val ODOMETER_MODE = stringPreferencesKey("odometer_mode")
        val ODOMETER_BG = stringPreferencesKey("odometer_bg")
        val SHOW_PLAYER = booleanPreferencesKey("show_player")
        val SHOW_MAPS = booleanPreferencesKey("show_maps")
        val SHOW_ANDROID_AUTO = booleanPreferencesKey("show_android_auto")
        val SHOW_ODOMETER = booleanPreferencesKey("show_odometer")
        val SHOW_NOTIFICATIONS = booleanPreferencesKey("show_notifications")
        val SHOW_EQUALIZER = booleanPreferencesKey("show_equalizer")
        val SHOW_CLOCK = booleanPreferencesKey("show_clock")
        val SHOW_PHOTOS = booleanPreferencesKey("show_photos")
        val GPS_SOURCE_MODE = stringPreferencesKey("gps_source_mode")
        val AA_LAUNCH_MODE = stringPreferencesKey("aa_launch_mode")
        val AA_PACKAGE = stringPreferencesKey("aa_package")
        val USE_24H_CLOCK = booleanPreferencesKey("use_24h_clock")
        val SHOW_ICONS = booleanPreferencesKey("show_icons")
        val AUTO_LAUNCH_SINGLE = booleanPreferencesKey("auto_launch_single")
        val START_ON_BOOT = booleanPreferencesKey("start_on_boot")
        val PHOTOS_PAUSED = booleanPreferencesKey("photos_paused")
        val PHOTO_INTERVAL = intPreferencesKey("photo_interval")
    }

    val linkConfigFlow: Flow<LinkConfig> = context.veloDataStore.data.map { p ->
        LinkConfig(
            serviceEnabled = p[Keys.SERVICE_ENABLED] ?: false,
            startOnBoot = p[Keys.LINK_START_ON_BOOT] ?: true,
            nsdAutoDiscovery = p[Keys.NSD_AUTO] ?: true,
            manualWifiIp = p[Keys.MANUAL_WIFI_IP] ?: "",
            btDeviceName = p[Keys.BT_DEVICE_NAME] ?: "",
            btDeviceAddress = p[Keys.BT_DEVICE_ADDRESS] ?: "",
            sendMedia = p[Keys.SEND_MEDIA] ?: true,
            sendGps = p[Keys.SEND_GPS] ?: true,
            sendBattery = p[Keys.SEND_BATTERY] ?: true,
            sendNotifications = p[Keys.SEND_NOTIFICATIONS] ?: false
        )
    }

    val stereoSettingsFlow: Flow<StereoSettings> = context.veloDataStore.data.map { p ->
        StereoSettings(
            themeMode = p[Keys.THEME_MODE] ?: "oled",
            accentStyle = p[Keys.ACCENT_STYLE] ?: "neon_green",
            backgroundStyle = p[Keys.BACKGROUND_STYLE] ?: "theme_glow",
            cardOpacity = p[Keys.CARD_OPACITY] ?: 0.85f,
            uiScale = p[Keys.UI_SCALE] ?: 1.00f,
            visualizerStyle = p[Keys.VISUALIZER_STYLE] ?: "bars",
            eqEnabled = p[Keys.EQ_ENABLED] ?: false,
            eqPreset = p[Keys.EQ_PRESET] ?: "flat",
            eqBassBoost = p[Keys.EQ_BASS_BOOST] ?: 0,
            odometerMode = p[Keys.ODOMETER_MODE] ?: "tech_glow",
            odometerBg = p[Keys.ODOMETER_BG] ?: "system",
            showPlayer = p[Keys.SHOW_PLAYER] ?: true,
            showMaps = p[Keys.SHOW_MAPS] ?: true,
            showAndroidAuto = p[Keys.SHOW_ANDROID_AUTO] ?: true,
            showOdometer = p[Keys.SHOW_ODOMETER] ?: true,
            showNotifications = p[Keys.SHOW_NOTIFICATIONS] ?: true,
            showEqualizer = p[Keys.SHOW_EQUALIZER] ?: true,
            showClock = p[Keys.SHOW_CLOCK] ?: true,
            showPhotos = p[Keys.SHOW_PHOTOS] ?: true,
            gpsSourceMode = p[Keys.GPS_SOURCE_MODE] ?: "phone_priority",
            aaLaunchMode = p[Keys.AA_LAUNCH_MODE] ?: "fullscreen",
            aaPackage = p[Keys.AA_PACKAGE] ?: VeloConstants.DEFAULT_AA_PACKAGE,
            use24hClock = p[Keys.USE_24H_CLOCK] ?: true,
            showIcons = p[Keys.SHOW_ICONS] ?: true,
            autoLaunchSingle = p[Keys.AUTO_LAUNCH_SINGLE] ?: false,
            startOnBoot = p[Keys.START_ON_BOOT] ?: true,
            photosPaused = p[Keys.PHOTOS_PAUSED] ?: false,
            photoInterval = p[Keys.PHOTO_INTERVAL] ?: 10
        )
    }

    suspend fun setServiceEnabled(enabled: Boolean) {
        context.veloDataStore.edit { it[Keys.SERVICE_ENABLED] = enabled }
    }

    suspend fun setLinkStartOnBoot(enabled: Boolean) {
        context.veloDataStore.edit { it[Keys.LINK_START_ON_BOOT] = enabled }
    }

    suspend fun setNsdAutoDiscovery(enabled: Boolean) {
        context.veloDataStore.edit { it[Keys.NSD_AUTO] = enabled }
    }

    suspend fun setManualWifiIp(ip: String) {
        context.veloDataStore.edit { it[Keys.MANUAL_WIFI_IP] = ip.trim() }
    }

    suspend fun setBtDevice(name: String, address: String) {
        context.veloDataStore.edit {
            it[Keys.BT_DEVICE_NAME] = name
            it[Keys.BT_DEVICE_ADDRESS] = address
        }
    }

    suspend fun setSendMedia(enabled: Boolean) {
        context.veloDataStore.edit { it[Keys.SEND_MEDIA] = enabled }
    }

    suspend fun setSendGps(enabled: Boolean) {
        context.veloDataStore.edit { it[Keys.SEND_GPS] = enabled }
    }

    suspend fun setSendBattery(enabled: Boolean) {
        context.veloDataStore.edit { it[Keys.SEND_BATTERY] = enabled }
    }

    suspend fun setSendNotifications(enabled: Boolean) {
        context.veloDataStore.edit { it[Keys.SEND_NOTIFICATIONS] = enabled }
    }

    suspend fun applyStereoConfig(key: String, value: String) {
        context.veloDataStore.edit { prefs ->
            when (key) {
                "theme_mode" -> prefs[Keys.THEME_MODE] = value
                "accent_style" -> prefs[Keys.ACCENT_STYLE] = value
                "background_style" -> prefs[Keys.BACKGROUND_STYLE] = value
                "card_opacity" -> value.toFloatOrNull()?.let { prefs[Keys.CARD_OPACITY] = it.coerceIn(0f, 1f) }
                "ui_scale" -> value.toFloatOrNull()?.let { prefs[Keys.UI_SCALE] = it.coerceIn(0.55f, 1.25f) }
                "visualizer_style" -> prefs[Keys.VISUALIZER_STYLE] = value
                "eq_enabled" -> prefs[Keys.EQ_ENABLED] = value.toBooleanStrictOrNull() ?: (value == "1")
                "eq_preset" -> prefs[Keys.EQ_PRESET] = value
                "eq_bass_boost" -> value.toIntOrNull()?.let { prefs[Keys.EQ_BASS_BOOST] = it.coerceIn(0, 100) }
                "odometer_mode" -> prefs[Keys.ODOMETER_MODE] = value
                "odometer_bg" -> prefs[Keys.ODOMETER_BG] = value
                "show_player" -> prefs[Keys.SHOW_PLAYER] = value.toBooleanStrictOrNull() ?: (value == "1")
                "show_maps" -> prefs[Keys.SHOW_MAPS] = value.toBooleanStrictOrNull() ?: (value == "1")
                "show_android_auto" -> prefs[Keys.SHOW_ANDROID_AUTO] = value.toBooleanStrictOrNull() ?: (value == "1")
                "show_odometer" -> prefs[Keys.SHOW_ODOMETER] = value.toBooleanStrictOrNull() ?: (value == "1")
                "show_notifications" -> prefs[Keys.SHOW_NOTIFICATIONS] = value.toBooleanStrictOrNull() ?: (value == "1")
                "show_equalizer" -> prefs[Keys.SHOW_EQUALIZER] = value.toBooleanStrictOrNull() ?: (value == "1")
                "show_clock" -> prefs[Keys.SHOW_CLOCK] = value.toBooleanStrictOrNull() ?: (value == "1")
                "show_photos" -> prefs[Keys.SHOW_PHOTOS] = value.toBooleanStrictOrNull() ?: (value == "1")
                "gps_source_mode" -> prefs[Keys.GPS_SOURCE_MODE] = value
                "aa_launch_mode" -> prefs[Keys.AA_LAUNCH_MODE] = value
                "aa_package" -> prefs[Keys.AA_PACKAGE] = value.trim()
                "use_24h_clock" -> prefs[Keys.USE_24H_CLOCK] = value.toBooleanStrictOrNull() ?: (value == "1")
                "show_icons" -> prefs[Keys.SHOW_ICONS] = value.toBooleanStrictOrNull() ?: (value == "1")
                "auto_launch_single" -> prefs[Keys.AUTO_LAUNCH_SINGLE] = value.toBooleanStrictOrNull() ?: (value == "1")
                "start_on_boot" -> prefs[Keys.START_ON_BOOT] = value.toBooleanStrictOrNull() ?: (value == "1")
                "photos_paused" -> prefs[Keys.PHOTOS_PAUSED] = value.toBooleanStrictOrNull() ?: (value == "1")
                "photo_interval" -> value.toIntOrNull()?.let { prefs[Keys.PHOTO_INTERVAL] = it.coerceIn(3, 60) }
            }
        }
    }
}
