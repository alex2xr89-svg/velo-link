package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.StereoOptions
import com.example.ui.components.VeloChipSelectorRow
import com.example.ui.components.VeloDivider
import com.example.ui.components.VeloSection
import com.example.ui.components.VeloSliderRow
import com.example.ui.components.VeloSwitchRow
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.OnNeonGreen
import com.example.ui.theme.SurfaceHigh
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.VeloMonoStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun StereoSettingsTab(
    viewModel: VeloLinkViewModel,
    contentPadding: PaddingValues = PaddingValues(16.dp)
) {
    val settings by viewModel.stereoSettings.collectAsStateWithLifecycle()

    // Local slider buffers for smooth dragging, committing to DataStore + TCP/RFCOMM on release
    var opacityDraft by remember { mutableFloatStateOf(settings.cardOpacity) }
    var scaleDraft by remember { mutableFloatStateOf(settings.uiScale) }
    var bassBoostDraft by remember { mutableIntStateOf(settings.eqBassBoost) }
    var photoIntervalDraft by remember { mutableIntStateOf(settings.photoInterval) }
    var aaPackageDraft by remember { mutableStateOf(settings.aaPackage) }

    LaunchedEffect(settings.cardOpacity) { opacityDraft = settings.cardOpacity }
    LaunchedEffect(settings.uiScale) { scaleDraft = settings.uiScale }
    LaunchedEffect(settings.eqBassBoost) { bassBoostDraft = settings.eqBassBoost }
    LaunchedEffect(settings.photoInterval) { photoIntervalDraft = settings.photoInterval }
    LaunchedEffect(settings.aaPackage) { aaPackageDraft = settings.aaPackage }

    val normalAccents = remember { StereoOptions.accentStyles.filter { it.group == "Normal" } }
    val neonAccents = remember { StereoOptions.accentStyles.filter { it.group == "Neón" } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Real-time Sync Action Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { viewModel.sendAllSettings() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonGreen,
                        contentColor = OnNeonGreen
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("send_all_cfg_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Upload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Enviar todo")
                }

                OutlinedButton(
                    onClick = { viewModel.requestStereoConfig() },
                    border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("read_stereo_cfg_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = NeonGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Leer estéreo", color = NeonGreen)
                }
            }
        }

        // Theme, Accent, Background, Opacity & Scale
        item {
            VeloSection(
                title = "Apariencia del estéreo",
                icon = Icons.Rounded.Palette,
                tag = "en vivo"
            ) {
                VeloChipSelectorRow(
                    title = "Tema",
                    monoKey = "theme_mode",
                    options = StereoOptions.themeModes,
                    selectedKey = settings.themeMode,
                    onSelect = { viewModel.updateStereoSetting("theme_mode", it) },
                    testTagPrefix = "theme_mode"
                )
                VeloDivider()
                VeloChipSelectorRow(
                    title = "Color del sistema · Neón",
                    monoKey = "accent_style",
                    options = neonAccents,
                    selectedKey = settings.accentStyle,
                    onSelect = { viewModel.updateStereoSetting("accent_style", it) },
                    testTagPrefix = "accent_style"
                )
                VeloChipSelectorRow(
                    title = "Color del sistema · Normal",
                    options = normalAccents,
                    selectedKey = settings.accentStyle,
                    onSelect = { viewModel.updateStereoSetting("accent_style", it) },
                    testTagPrefix = "accent_style"
                )
                VeloDivider()
                VeloChipSelectorRow(
                    title = "Fondo",
                    monoKey = "background_style",
                    options = StereoOptions.backgroundStyles,
                    selectedKey = settings.backgroundStyle,
                    onSelect = { viewModel.updateStereoSetting("background_style", it) },
                    testTagPrefix = "background_style"
                )
                VeloDivider()
                VeloSliderRow(
                    title = "Transparencia / opacidad",
                    monoKey = "card_opacity",
                    valueText = "%.2f".format(Locale.US, opacityDraft),
                    value = opacityDraft,
                    valueRange = 0f..1f,
                    onValueChange = { opacityDraft = it },
                    onValueChangeFinished = {
                        viewModel.updateStereoSetting(
                            "card_opacity",
                            "%.2f".format(Locale.US, opacityDraft)
                        )
                    },
                    testTag = "card_opacity_slider"
                )
                VeloDivider()
                VeloSliderRow(
                    title = "Escala de interfaz",
                    monoKey = "ui_scale",
                    valueText = "%.2f".format(Locale.US, scaleDraft),
                    value = scaleDraft,
                    valueRange = 0.55f..1.25f,
                    onValueChange = { scaleDraft = it },
                    onValueChangeFinished = {
                        viewModel.updateStereoSetting(
                            "ui_scale",
                            "%.2f".format(Locale.US, scaleDraft)
                        )
                    },
                    testTag = "ui_scale_slider"
                )
            }
        }

        // Audio Visualizer & Equalizer
        item {
            VeloSection(
                title = "Visualizador y ecualizador",
                icon = Icons.Rounded.GraphicEq
            ) {
                VeloChipSelectorRow(
                    title = "Visualizador",
                    monoKey = "visualizer_style",
                    options = StereoOptions.visualizerStyles,
                    selectedKey = settings.visualizerStyle,
                    onSelect = { viewModel.updateStereoSetting("visualizer_style", it) },
                    testTagPrefix = "visualizer_style"
                )
                VeloDivider()
                VeloSwitchRow(
                    title = "Ecualizador activo",
                    monoKey = "eq_enabled",
                    checked = settings.eqEnabled,
                    onCheckedChange = { viewModel.updateStereoSetting("eq_enabled", it.toString()) },
                    testTag = "eq_enabled_switch"
                )
                VeloDivider()
                VeloChipSelectorRow(
                    title = "Preset de ecualizador",
                    monoKey = "eq_preset",
                    options = StereoOptions.eqPresets,
                    selectedKey = settings.eqPreset,
                    onSelect = { viewModel.updateStereoSetting("eq_preset", it) },
                    testTagPrefix = "eq_preset"
                )
                VeloDivider()
                VeloSliderRow(
                    title = "Refuerzo de graves",
                    monoKey = "eq_bass_boost",
                    valueText = "$bassBoostDraft",
                    value = bassBoostDraft.toFloat(),
                    valueRange = 0f..100f,
                    onValueChange = { bassBoostDraft = it.roundToInt() },
                    onValueChangeFinished = {
                        viewModel.updateStereoSetting("eq_bass_boost", bassBoostDraft.toString())
                    },
                    testTag = "eq_bass_boost_slider"
                )
            }
        }

        // Odometer
        item {
            VeloSection(
                title = "Odómetro",
                icon = Icons.Rounded.Speed
            ) {
                VeloChipSelectorRow(
                    title = "Estilo",
                    monoKey = "odometer_mode",
                    options = StereoOptions.odometerModes,
                    selectedKey = settings.odometerMode,
                    onSelect = { viewModel.updateStereoSetting("odometer_mode", it) },
                    testTagPrefix = "odometer_mode"
                )
                VeloDivider()
                VeloChipSelectorRow(
                    title = "Fondo del odómetro",
                    monoKey = "odometer_bg",
                    options = StereoOptions.odometerBackgrounds,
                    selectedKey = settings.odometerBg,
                    onSelect = { viewModel.updateStereoSetting("odometer_bg", it) },
                    testTagPrefix = "odometer_bg"
                )
            }
        }

        // Visible Stereo Modules + reset_cards command
        item {
            VeloSection(
                title = "Tarjetas visibles en el estéreo",
                icon = Icons.Rounded.DashboardCustomize,
                tag = "show_*"
            ) {
                VeloSwitchRow("Reproductor", monoKey = "show_player", checked = settings.showPlayer, onCheckedChange = { viewModel.updateStereoSetting("show_player", it.toString()) }, testTag = "show_player_switch")
                VeloDivider()
                VeloSwitchRow("Mapas", monoKey = "show_maps", checked = settings.showMaps, onCheckedChange = { viewModel.updateStereoSetting("show_maps", it.toString()) }, testTag = "show_maps_switch")
                VeloDivider()
                VeloSwitchRow("Android Auto", monoKey = "show_android_auto", checked = settings.showAndroidAuto, onCheckedChange = { viewModel.updateStereoSetting("show_android_auto", it.toString()) }, testTag = "show_android_auto_switch")
                VeloDivider()
                VeloSwitchRow("Odómetro", monoKey = "show_odometer", checked = settings.showOdometer, onCheckedChange = { viewModel.updateStereoSetting("show_odometer", it.toString()) }, testTag = "show_odometer_switch")
                VeloDivider()
                VeloSwitchRow("Notificaciones", monoKey = "show_notifications", checked = settings.showNotifications, onCheckedChange = { viewModel.updateStereoSetting("show_notifications", it.toString()) }, testTag = "show_notifications_switch")
                VeloDivider()
                VeloSwitchRow("Ecualizador", monoKey = "show_equalizer", checked = settings.showEqualizer, onCheckedChange = { viewModel.updateStereoSetting("show_equalizer", it.toString()) }, testTag = "show_equalizer_switch")
                VeloDivider()
                VeloSwitchRow("Reloj", monoKey = "show_clock", checked = settings.showClock, onCheckedChange = { viewModel.updateStereoSetting("show_clock", it.toString()) }, testTag = "show_clock_switch")
                VeloDivider()
                VeloSwitchRow("Fotos", monoKey = "show_photos", checked = settings.showPhotos, onCheckedChange = { viewModel.updateStereoSetting("show_photos", it.toString()) }, testTag = "show_photos_switch")
                VeloDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Restablecer tarjetas", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Envía cmd: reset_cards",
                            style = VeloMonoStyle,
                            color = TextTertiary
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.resetCards() },
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.testTag("reset_cards_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            tint = NeonGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restablecer", color = NeonGreen)
                    }
                }
            }
        }

        // System Settings
        item {
            VeloSection(
                title = "Sistema",
                icon = Icons.Rounded.Tune
            ) {
                VeloChipSelectorRow(
                    title = "Fuente de GPS",
                    monoKey = "gps_source_mode",
                    options = StereoOptions.gpsSourceModes,
                    selectedKey = settings.gpsSourceMode,
                    onSelect = { viewModel.updateStereoSetting("gps_source_mode", it) },
                    testTagPrefix = "gps_source_mode"
                )
                VeloDivider()
                VeloChipSelectorRow(
                    title = "Modo de Android Auto",
                    monoKey = "aa_launch_mode",
                    options = StereoOptions.aaLaunchModes,
                    selectedKey = settings.aaLaunchMode,
                    onSelect = { viewModel.updateStereoSetting("aa_launch_mode", it) },
                    testTagPrefix = "aa_launch_mode"
                )
                VeloDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Paquete Android Auto", style = MaterialTheme.typography.bodyLarge)
                        Text("aa_package", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = aaPackageDraft,
                            onValueChange = { aaPackageDraft = it },
                            singleLine = true,
                            textStyle = VeloMonoStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                            placeholder = {
                                Text(
                                    "com.google.android.projection.gearhead",
                                    style = VeloMonoStyle,
                                    color = TextTertiary
                                )
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = NeonGreen,
                                unfocusedBorderColor = BorderSubtle,
                                cursorColor = NeonGreen,
                                focusedContainerColor = SurfaceHigh,
                                unfocusedContainerColor = SurfaceHigh
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("aa_package_input")
                        )
                        Button(
                            onClick = { viewModel.updateStereoSetting("aa_package", aaPackageDraft.trim()) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonGreen,
                                contentColor = OnNeonGreen
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                            modifier = Modifier.testTag("save_aa_package_button")
                        ) {
                            Text("Aplicar")
                        }
                    }
                }
                VeloDivider()
                VeloSwitchRow("Reloj 24 horas", monoKey = "use_24h_clock", checked = settings.use24hClock, onCheckedChange = { viewModel.updateStereoSetting("use_24h_clock", it.toString()) }, testTag = "use_24h_clock_switch")
                VeloDivider()
                VeloSwitchRow("Mostrar iconos", monoKey = "show_icons", checked = settings.showIcons, onCheckedChange = { viewModel.updateStereoSetting("show_icons", it.toString()) }, testTag = "show_icons_switch")
                VeloDivider()
                VeloSwitchRow("Inicio automático en modo único", monoKey = "auto_launch_single", checked = settings.autoLaunchSingle, onCheckedChange = { viewModel.updateStereoSetting("auto_launch_single", it.toString()) }, testTag = "auto_launch_single_switch")
                VeloDivider()
                VeloSwitchRow("Iniciar al encender estéreo", monoKey = "start_on_boot", checked = settings.startOnBoot, onCheckedChange = { viewModel.updateStereoSetting("start_on_boot", it.toString()) }, testTag = "stereo_start_on_boot_switch")
                VeloDivider()
                VeloSwitchRow("Pausar fotos", monoKey = "photos_paused", checked = settings.photosPaused, onCheckedChange = { viewModel.updateStereoSetting("photos_paused", it.toString()) }, testTag = "photos_paused_switch")
                VeloDivider()
                VeloSliderRow(
                    title = "Intervalo de fotos",
                    monoKey = "photo_interval",
                    valueText = "${photoIntervalDraft}s",
                    value = photoIntervalDraft.toFloat(),
                    valueRange = 3f..60f,
                    onValueChange = { photoIntervalDraft = it.roundToInt() },
                    onValueChangeFinished = {
                        viewModel.updateStereoSetting("photo_interval", photoIntervalDraft.toString())
                    },
                    testTag = "photo_interval_slider"
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Cada ajuste se guarda en DataStore y envía {\"t\":\"cfg\",\"k\":\"…\",\"v\":\"…\"} al instante.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
    }
}
