package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditLocationAlt
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.protocol.IncomingMessage
import com.example.routing.GooglePolyline
import com.example.routing.LatLon
import com.example.routing.PlaceSuggestion
import com.example.routing.PlannedRouteOption
import com.example.routing.RouteFormatting
import com.example.ui.components.OsmdroidRouteMap
import com.example.ui.components.VeloDivider
import com.example.ui.components.VeloSection
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.SurfaceHigh
import com.example.ui.theme.SurfaceHighest
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.VeloMonoStyle

@Composable
fun RoutePlannerSection(
    state: RoutePlannerUiState,
    activeStereoRoute: IncomingMessage.Route?,
    phoneGps: LatLon?,
    isConnected: Boolean,
    onOriginQueryChange: (String) -> Unit,
    onToggleEditOrigin: (Boolean) -> Unit,
    onSearchOrigin: () -> Unit,
    onSelectOrigin: (PlaceSuggestion) -> Unit,
    onResetOriginToGps: () -> Unit,
    onDestinationQueryChange: (String) -> Unit,
    onSearchDestination: () -> Unit,
    onSelectDestination: (PlaceSuggestion) -> Unit,
    onSelectRouteIndex: (Int) -> Unit,
    onSendRoute: () -> Unit,
    onClearRoute: () -> Unit
) {
    val stereoRouteAsOption = remember(activeStereoRoute) {
        activeStereoRoute?.takeIf { !it.clr && it.poly.isNotBlank() }?.let { r ->
            val decoded = GooglePolyline.decode(r.poly)
            if (decoded.size >= 2) {
                PlannedRouteOption(
                    index = r.idx,
                    label = r.lbl.ifBlank { "Ruta en estéreo" },
                    distanceMeters = r.dist,
                    durationSeconds = r.dur,
                    points = decoded,
                    encodedPolyline = r.poly
                )
            } else null
        }
    }

    val displayedRoutes = if (state.routeOptions.isNotEmpty()) {
        state.routeOptions
    } else {
        listOfNotNull(stereoRouteAsOption)
    }

    val displayedSelectedIndex = if (state.routeOptions.isNotEmpty()) {
        state.selectedRouteIndex
    } else {
        stereoRouteAsOption?.index ?: 0
    }

    val effectiveOrigin = state.customOrigin?.latLon
        ?: phoneGps
        ?: activeStereoRoute?.let { r ->
            if (r.olat != null && r.olon != null) LatLon(r.olat, r.olon) else null
        }

    val effectiveDestination = state.selectedDestination?.latLon
        ?: activeStereoRoute?.takeIf { !it.clr }?.let { LatLon(it.dlat, it.dlon) }

    val selectedOption = state.routeOptions.firstOrNull { it.index == state.selectedRouteIndex }
        ?: state.routeOptions.firstOrNull()

    val hasAnyRoute = state.routeOptions.isNotEmpty() || activeStereoRoute != null

    VeloSection(
        title = "Ruta al estéreo",
        icon = Icons.Rounded.Route,
        tag = if (isConnected) "OSM" else "sin enlace"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Origin row ("Origen: Mi GPS" by default, editable for any pair of places)
            if (!state.editingOrigin) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SurfaceHigh)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (state.customOrigin == null) Icons.Rounded.MyLocation else Icons.Rounded.Place,
                            contentDescription = null,
                            tint = StatusInfo,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.customOrigin == null) "Origen: Mi GPS" else "Origen: ${state.customOrigin.shortName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val gpsHint = when {
                                state.customOrigin != null -> state.customOrigin.displayName
                                phoneGps != null -> "GPS listo (${"%.4f".format(phoneGps.lat)}, ${"%.4f".format(phoneGps.lon)})"
                                else -> "Esperando señal GPS del teléfono"
                            }
                            Text(
                                text = gpsHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.customOrigin != null) {
                            IconButton(
                                onClick = onResetOriginToGps,
                                modifier = Modifier.testTag("route_reset_origin_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = "Usar Mi GPS",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { onToggleEditOrigin(true) },
                            modifier = Modifier.testTag("route_edit_origin_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EditLocationAlt,
                                contentDescription = "Cambiar origen",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = state.originQuery,
                            onValueChange = onOriginQueryChange,
                            singleLine = true,
                            label = { Text("Origen personalizado") },
                            placeholder = { Text("Escribe un punto de salida", color = TextTertiary) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearchOrigin() }),
                            colors = routeTextFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("route_origin_input")
                        )
                        IconButton(
                            onClick = onSearchOrigin,
                            enabled = !state.isSearchingOrigin,
                            modifier = Modifier.testTag("route_origin_search_button")
                        ) {
                            if (state.isSearchingOrigin) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Buscar origen",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(
                            onClick = { onToggleEditOrigin(false) },
                            modifier = Modifier.testTag("route_origin_cancel_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancelar origen personalizado",
                                tint = TextSecondary
                            )
                        }
                    }
                    if (state.originSuggestions.isNotEmpty()) {
                        SuggestionList(
                            suggestions = state.originSuggestions,
                            testTagPrefix = "route_origin_suggestion",
                            onSelect = onSelectOrigin
                        )
                    }
                }
            }

            // Destination search field + button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.destinationQuery,
                    onValueChange = onDestinationQueryChange,
                    singleLine = true,
                    label = { Text("Destino") },
                    placeholder = { Text("Ej. Ángel de la Independencia", color = TextTertiary) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchDestination() }),
                    colors = routeTextFieldColors(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("route_destination_input")
                )
                Button(
                    onClick = onSearchDestination,
                    enabled = !state.isSearchingDestination && state.destinationQuery.trim().length >= 2,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SurfaceHighest,
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("route_destination_search_button")
                ) {
                    if (state.isSearchingDestination) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Buscar destino",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Destination suggestions (up to 5)
            if (state.destinationSuggestions.isNotEmpty()) {
                SuggestionList(
                    suggestions = state.destinationSuggestions,
                    testTagPrefix = "route_dest_suggestion",
                    onSelect = onSelectDestination
                )
            }

            // Loading / error feedback
            if (state.isCalculatingRoutes) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Calculando rutas con OSRM…",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            state.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusError,
                    modifier = Modifier.testTag("route_error_text")
                )
            }

            // Active route received from stereo notice
            if (activeStereoRoute != null && !activeStereoRoute.clr) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = buildString {
                            append("En estéreo: ")
                            append(activeStereoRoute.name.ifBlank { "Ruta activa" })
                            if (activeStereoRoute.dist > 0.0) {
                                append(" · ")
                                append(RouteFormatting.formatSummary(activeStereoRoute.dist, activeStereoRoute.dur))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // OpenStreetMap route comparison map
            OsmdroidRouteMap(
                routes = displayedRoutes,
                selectedRouteIndex = displayedSelectedIndex,
                origin = effectiveOrigin,
                destination = effectiveDestination,
                onRouteTapped = onSelectRouteIndex
            )

            // Horizontal route option chips ("Mejor ruta", "Más rápida", "Más corta", "Alternativa 2"...)
            if (state.routeOptions.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.routeOptions, key = { it.index }) { option ->
                        val isSelected = option.index == state.selectedRouteIndex
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectRouteIndex(option.index) },
                            label = {
                                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = RouteFormatting.formatSummary(option.distanceMeters, option.durationSeconds),
                                        style = VeloMonoStyle,
                                        maxLines = 1
                                    )
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = SurfaceHigh,
                                labelColor = TextSecondary,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = BorderSubtle,
                                selectedBorderColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("route_option_chip_${option.index}")
                        )
                    }
                }
            }

            // Action buttons: Enviar al estéreo & Quitar ruta
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSendRoute,
                    enabled = selectedOption != null && state.selectedDestination != null && !state.isCalculatingRoutes,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("send_route_button")
                ) {
                    Icon(
                        imageVector = if (state.routeSentConfirmation) Icons.Rounded.CheckCircle else Icons.Rounded.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.routeSentConfirmation) "Ruta enviada" else "Enviar al estéreo",
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onClearRoute,
                    enabled = hasAnyRoute || state.selectedDestination != null,
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.55f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("clear_route_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Quitar ruta",
                        tint = StatusError,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Quitar ruta", color = StatusError, maxLines = 1)
                }
            }

            Text(
                text = "Búsqueda con Nominatim y cálculo con OSRM sin API key. La polilínea se compacta (~140 pts) para Wi-Fi y Bluetooth.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
        }
    }
}

@Composable
private fun SuggestionList(
    suggestions: List<PlaceSuggestion>,
    testTagPrefix: String,
    onSelect: (PlaceSuggestion) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceHigh)
            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
    ) {
        suggestions.forEachIndexed { index, place ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onSelect(place) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("${testTagPrefix}_$index"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Place,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = place.shortName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = place.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (index < suggestions.lastIndex) {
                VeloDivider()
            }
        }
    }
}

@Composable
private fun routeTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = BorderSubtle,
    cursorColor = MaterialTheme.colorScheme.primary,
    focusedContainerColor = SurfaceHigh,
    unfocusedContainerColor = SurfaceHigh,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = TextSecondary,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary
)
