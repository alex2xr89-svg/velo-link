package com.example.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.StereoPhotoRepository
import com.example.data.StoredStereoPhoto
import com.example.model.ConnectionStatus
import com.example.model.StereoOptions
import com.example.routing.LatLon
import com.example.ui.components.VeloChipSelectorRow
import com.example.ui.components.VeloDivider
import com.example.ui.components.VeloMenuSectionCard
import com.example.ui.components.VeloSection
import com.example.ui.components.VeloSliderRow
import com.example.ui.components.VeloSubScreenHeader
import com.example.ui.components.VeloSwitchRow
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.StatusError
import com.example.ui.theme.SurfaceHigh
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.VeloMonoStyle
import com.example.ui.theme.resolveAccentColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

private enum class StereoSubScreen {
    HUB,
    ROUTE,
    APPEARANCE,
    PHOTOS,
    AUDIO,
    ODOMETER,
    CARDS,
    SYSTEM
}

@Composable
fun StereoSettingsTab(
    viewModel: VeloLinkViewModel,
    resetTick: Int = 0,
    contentPadding: PaddingValues = PaddingValues(16.dp)
) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary

    val settings by viewModel.stereoSettings.collectAsStateWithLifecycle()
    val stereoPhotos by viewModel.stereoPhotos.collectAsStateWithLifecycle()
    val photosBusy by viewModel.photosBusy.collectAsStateWithLifecycle()
    val routeState by viewModel.routeState.collectAsStateWithLifecycle()
    val activeStereoRoute by viewModel.activeStereoRoute.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val connectionStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val isConnected = connectionStatus is ConnectionStatus.Connected
    val phoneGps = remember(telemetry.lastLat, telemetry.lastLon) {
        if (telemetry.lastLat != null && telemetry.lastLon != null) {
            LatLon(telemetry.lastLat!!, telemetry.lastLon!!)
        } else {
            viewModel.currentPhoneGps()
        }
    }

    var currentScreen by rememberSaveable { mutableStateOf(StereoSubScreen.HUB) }
    LaunchedEffect(resetTick) {
        if (resetTick > 0) currentScreen = StereoSubScreen.HUB
    }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(StereoPhotoRepository.MAX_PHOTOS)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addStereoPhotos(uris)
        }
    }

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
    val activeAccentOption = remember(settings.accentStyle) {
        StereoOptions.accentStyles.firstOrNull { it.key == settings.accentStyle }
    }
    val activeAccentSwatch = remember(settings.accentStyle) {
        resolveAccentColor(settings.accentStyle)
    }
    val visibleCardsCount = listOf(
        settings.showPlayer,
        settings.showMaps,
        settings.showAndroidAuto,
        settings.showOdometer,
        settings.showNotifications,
        settings.showEqualizer,
        settings.showClock,
        settings.showPhotos
    ).count { it }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (currentScreen) {
            StereoSubScreen.HUB -> {
                // Quick sync buttons
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.sendAllSettings() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accent,
                                contentColor = onAccent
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
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("read_stereo_cfg_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Leer estéreo", color = accent)
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "SECCIONES",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                item {
                    VeloMenuSectionCard(
                        title = "Ruta al estéreo",
                        subtitle = activeStereoRoute?.name?.takeIf { it.isNotBlank() }
                            ?: "Planificador de viajes y envío al mapa OpenStreetMap",
                        icon = Icons.Rounded.Navigation,
                        badgeText = if (activeStereoRoute != null) "Activa" else "Mapa",
                        onClick = { currentScreen = StereoSubScreen.ROUTE },
                        testTag = "menu_route_planner"
                    )
                }

                item {
                    val accentLabel = activeAccentOption?.let { "${it.group} · ${it.label}" } ?: settings.accentStyle
                    VeloMenuSectionCard(
                        title = "Apariencia y colores",
                        subtitle = "Tema, 16 colores Neón, 16 Normales, fondo, opacidad y escala ($accentLabel)",
                        icon = Icons.Rounded.Palette,
                        swatchPreview = activeAccentSwatch,
                        onClick = { currentScreen = StereoSubScreen.APPEARANCE },
                        testTag = "menu_appearance"
                    )
                }

                item {
                    VeloMenuSectionCard(
                        title = "Fotos para el estéreo",
                        subtitle = "Galería, vista previa y envío por lotes",
                        icon = Icons.Rounded.Image,
                        badgeText = "${stereoPhotos.size}/${StereoPhotoRepository.MAX_PHOTOS}",
                        onClick = { currentScreen = StereoSubScreen.PHOTOS },
                        testTag = "menu_photos"
                    )
                }

                item {
                    VeloMenuSectionCard(
                        title = "Visualizador y ecualizador",
                        subtitle = if (settings.eqEnabled) "EQ activo · ${settings.eqPreset} · Graves ${settings.eqBassBoost}"
                        else "Estilo visualizador, preset de audio y refuerzo de graves",
                        icon = Icons.Rounded.GraphicEq,
                        onClick = { currentScreen = StereoSubScreen.AUDIO },
                        testTag = "menu_audio"
                    )
                }

                item {
                    val modeLabel = StereoOptions.odometerModes.firstOrNull { it.key == settings.odometerMode }?.label
                        ?: settings.odometerMode
                    VeloMenuSectionCard(
                        title = "Odómetro",
                        subtitle = "Estilo $modeLabel y fondo del tablero",
                        icon = Icons.Rounded.Speed,
                        onClick = { currentScreen = StereoSubScreen.ODOMETER },
                        testTag = "menu_odometer"
                    )
                }

                item {
                    VeloMenuSectionCard(
                        title = "Tarjetas visibles",
                        subtitle = "Activa o restablece las tarjetas de la pantalla principal",
                        icon = Icons.Rounded.DashboardCustomize,
                        badgeText = "$visibleCardsCount/8",
                        onClick = { currentScreen = StereoSubScreen.CARDS },
                        testTag = "menu_cards"
                    )
                }

                item {
                    VeloMenuSectionCard(
                        title = "Sistema",
                        subtitle = "GPS, Android Auto, reloj 24h, inicio automático e intervalo de fotos",
                        icon = Icons.Rounded.Tune,
                        onClick = { currentScreen = StereoSubScreen.SYSTEM },
                        testTag = "menu_system"
                    )
                }
            }

            StereoSubScreen.ROUTE -> {
                item {
                    VeloSubScreenHeader(
                        title = "Ruta al estéreo",
                        subtitle = "Nominatim · OSRM · OpenStreetMap",
                        onBack = { currentScreen = StereoSubScreen.HUB }
                    )
                }
                item {
                    RoutePlannerSection(
                        state = routeState,
                        activeStereoRoute = activeStereoRoute,
                        phoneGps = phoneGps,
                        isConnected = isConnected,
                        onOriginQueryChange = viewModel::onRouteOriginQueryChange,
                        onToggleEditOrigin = viewModel::setEditingRouteOrigin,
                        onSearchOrigin = viewModel::searchRouteOriginNow,
                        onSelectOrigin = viewModel::selectRouteOrigin,
                        onResetOriginToGps = viewModel::resetRouteOriginToGps,
                        onDestinationQueryChange = viewModel::onRouteDestinationQueryChange,
                        onSearchDestination = viewModel::searchRouteDestinationNow,
                        onSelectDestination = viewModel::selectRouteDestination,
                        onSelectRouteIndex = viewModel::selectRouteOption,
                        onSendRoute = viewModel::sendSelectedRouteToStereo,
                        onClearRoute = viewModel::clearRoute
                    )
                }
            }

            StereoSubScreen.APPEARANCE -> {
                item {
                    VeloSubScreenHeader(
                        title = "Apariencia y colores",
                        subtitle = "El color se aplica en vivo en Velo Link y se envía al estéreo",
                        onBack = { currentScreen = StereoSubScreen.HUB }
                    )
                }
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
            }

            StereoSubScreen.PHOTOS -> {
                item {
                    VeloSubScreenHeader(
                        title = "Fotos para el estéreo",
                        subtitle = "${stereoPhotos.size} de ${StereoPhotoRepository.MAX_PHOTOS} fotos",
                        onBack = { currentScreen = StereoSubScreen.HUB }
                    )
                }
                item {
                    VeloSection(
                        title = "Galería",
                        icon = Icons.Rounded.Image,
                        tag = "${stereoPhotos.size}/${StereoPhotoRepository.MAX_PHOTOS}"
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (stereoPhotos.isEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(SurfaceHigh)
                                        .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 14.dp, vertical = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AddPhotoAlternate,
                                        contentDescription = null,
                                        tint = TextTertiary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = "Sin fotos guardadas. Elige hasta 15 imágenes (640 px JPEG).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            } else {
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(stereoPhotos, key = { it.id }) { photo ->
                                        StereoPhotoThumbnail(
                                            photo = photo,
                                            onRemove = { viewModel.removeStereoPhoto(photo.id) }
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        multiPhotoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    enabled = !photosBusy && stereoPhotos.size < StereoPhotoRepository.MAX_PHOTOS,
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("pick_photos_button")
                                ) {
                                    if (photosBusy) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AddPhotoAlternate,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Elegir fotos", color = accent, maxLines = 1)
                                }

                                OutlinedButton(
                                    onClick = { viewModel.clearAllPhotos() },
                                    enabled = !photosBusy,
                                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.55f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                                    modifier = Modifier.testTag("clear_photos_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Limpiar fotos",
                                        tint = StatusError,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Limpiar", color = StatusError, maxLines = 1)
                                }
                            }

                            if (stereoPhotos.isNotEmpty() && isConnected) {
                                Button(
                                    onClick = { viewModel.sendAllPhotosToStereo() },
                                    enabled = !photosBusy,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = accent,
                                        contentColor = onAccent
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("send_photos_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Enviar al estéreo (${stereoPhotos.size})")
                                }
                            }

                            Text(
                                text = if (isConnected) {
                                    "Al agregar fotos nuevas se envían automáticamente (clr: false). 'Enviar al estéreo' reemplaza toda la galería (clr: true)."
                                } else {
                                    "Se guardan localmente en el teléfono. Conecta el estéreo para mostrar el botón de envío."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary
                            )
                        }
                    }
                }
            }

            StereoSubScreen.AUDIO -> {
                item {
                    VeloSubScreenHeader(
                        title = "Visualizador y ecualizador",
                        subtitle = "Estilo visual y ajuste de graves",
                        onBack = { currentScreen = StereoSubScreen.HUB }
                    )
                }
                item {
                    VeloSection(
                        title = "Audio",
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
            }

            StereoSubScreen.ODOMETER -> {
                item {
                    VeloSubScreenHeader(
                        title = "Odómetro",
                        subtitle = "Estilo y fondo de la tarjeta de velocidad",
                        onBack = { currentScreen = StereoSubScreen.HUB }
                    )
                }
                item {
                    VeloSection(
                        title = "Diseño del odómetro",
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
            }

            StereoSubScreen.CARDS -> {
                item {
                    VeloSubScreenHeader(
                        title = "Tarjetas visibles",
                        subtitle = "$visibleCardsCount de 8 tarjetas activas",
                        onBack = { currentScreen = StereoSubScreen.HUB }
                    )
                }
                item {
                    VeloSection(
                        title = "Pantalla principal del estéreo",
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
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Restablecer", color = accent)
                            }
                        }
                    }
                }
            }

            StereoSubScreen.SYSTEM -> {
                item {
                    VeloSubScreenHeader(
                        title = "Sistema",
                        subtitle = "GPS, Android Auto, reloj y fotos",
                        onBack = { currentScreen = StereoSubScreen.HUB }
                    )
                }
                item {
                    VeloSection(
                        title = "Configuración del estéreo",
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
                                        focusedBorderColor = accent,
                                        unfocusedBorderColor = BorderSubtle,
                                        cursorColor = accent,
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
                                        containerColor = accent,
                                        contentColor = onAccent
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
    }
}

@Composable
private fun StereoPhotoThumbnail(
    photo: StoredStereoPhoto,
    onRemove: () -> Unit
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = photo.filePath) {
        value = withContext(Dispatchers.IO) {
            try {
                BitmapFactory.decodeFile(
                    photo.filePath,
                    BitmapFactory.Options().apply { inSampleSize = 2 }
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceHigh)
            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
    ) {
        bitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Foto guardada para el estéreo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        IconButton(
            onClick = onRemove,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .testTag("remove_photo_${photo.id}")
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Eliminar foto",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
