package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.routing.LatLon
import com.example.routing.PlannedRouteOption
import androidx.compose.material3.MaterialTheme
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.SurfaceHigh
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File

private fun ensureOsmdroidConfigured(context: Context) {
    val config = Configuration.getInstance()
    config.userAgentValue = context.packageName.ifBlank { "VeloLinkAndroid" }
    val baseDir = File(context.cacheDir, "osmdroid").apply { mkdirs() }
    val tileDir = File(baseDir, "tiles").apply { mkdirs() }
    config.osmdroidBasePath = baseDir
    config.osmdroidTileCache = tileDir
}

private fun createDarkMapColorFilter(): ColorMatrixColorFilter {
    // Invert luminance gently and desaturate so neon green routes stand out over dark streets
    val matrix = ColorMatrix(
        floatArrayOf(
            -0.78f, 0f, 0f, 0f, 215f,
            0f, -0.78f, 0f, 0f, 220f,
            0f, 0f, -0.74f, 0f, 218f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    return ColorMatrixColorFilter(matrix)
}

private fun createDotMarkerDrawable(context: Context, fillColor: Int, strokeColor: Int): GradientDrawable {
    val density = context.resources.displayMetrics.density
    val sizePx = (18f * density).toInt().coerceAtLeast(24)
    val strokePx = (3f * density).toInt().coerceAtLeast(3)
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setSize(sizePx, sizePx)
        setColor(fillColor)
        setStroke(strokePx, strokeColor)
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
fun OsmdroidRouteMap(
    routes: List<PlannedRouteOption>,
    selectedRouteIndex: Int,
    origin: LatLon?,
    destination: LatLon?,
    onRouteTapped: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = context.resources.displayMetrics.density

    val darkFilter = remember { createDarkMapColorFilter() }
    val originDrawable = remember(context) {
        createDotMarkerDrawable(context, StatusInfo.toArgb(), AndroidColor.BLACK)
    }
    val accentColor = MaterialTheme.colorScheme.primary
    val accentArgb = accentColor.toArgb()
    val destinationDrawable = remember(context, accentArgb) {
        createDotMarkerDrawable(context, accentArgb, AndroidColor.BLACK)
    }

    val mapView = remember(context) {
        ensureOsmdroidConfigured(context)
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            minZoomLevel = 3.0
            maxZoomLevel = 19.0
            overlayManager.tilesOverlay.setColorFilter(darkFilter)
            overlayManager.tilesOverlay.loadingBackgroundColor = SurfaceHigh.toArgb()
            overlayManager.tilesOverlay.loadingLineColor = BorderSubtle.toArgb()
            controller.setZoom(12.0)
            controller.setCenter(GeoPoint(19.432608, -99.133209))
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        mapView.onResume()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    val renderKey = remember(routes, selectedRouteIndex, origin, destination, accentArgb) {
        "${routes.joinToString("|") { "${it.index}:${it.encodedPolyline.hashCode()}" }}|$selectedRouteIndex|${origin?.lat},${origin?.lon}|${destination?.lat},${destination?.lon}|$accentArgb"
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceHigh)
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .testTag("osm_route_map")
    ) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                if (view.tag == renderKey) return@AndroidView
                view.tag = renderKey

                view.overlays.clear()
                val allGeoPoints = ArrayList<GeoPoint>()

                // Draw unselected alternative routes behind in gray
                val alternatives = routes.filter { it.index != selectedRouteIndex }
                alternatives.forEach { route ->
                    val geoPoints = route.points.map { GeoPoint(it.lat, it.lon) }
                    allGeoPoints.addAll(geoPoints)
                    val altLine = Polyline(view).apply {
                        setPoints(geoPoints)
                        outlinePaint.apply {
                            color = AndroidColor.parseColor("#8A968F")
                            strokeWidth = 5f * density
                            strokeCap = Paint.Cap.ROUND
                            strokeJoin = Paint.Join.ROUND
                            isAntiAlias = true
                        }
                        title = route.label
                        setOnClickListener { _, _, _ ->
                            onRouteTapped(route.index)
                            true
                        }
                    }
                    view.overlays.add(altLine)
                }

                // Draw selected route on top with dark casing + bright neon green core
                val selected = routes.firstOrNull { it.index == selectedRouteIndex } ?: routes.firstOrNull()
                if (selected != null) {
                    val geoPoints = selected.points.map { GeoPoint(it.lat, it.lon) }
                    allGeoPoints.addAll(geoPoints)

                    val casing = Polyline(view).apply {
                        setPoints(geoPoints)
                        outlinePaint.apply {
                            color = AndroidColor.parseColor("#CC061A0E")
                            strokeWidth = 10f * density
                            strokeCap = Paint.Cap.ROUND
                            strokeJoin = Paint.Join.ROUND
                            isAntiAlias = true
                        }
                    }
                    val mainLine = Polyline(view).apply {
                        setPoints(geoPoints)
                        outlinePaint.apply {
                            color = accentArgb
                            strokeWidth = 6f * density
                            strokeCap = Paint.Cap.ROUND
                            strokeJoin = Paint.Join.ROUND
                            isAntiAlias = true
                        }
                        title = selected.label
                    }
                    view.overlays.add(casing)
                    view.overlays.add(mainLine)
                }

                origin?.let { o ->
                    val gp = GeoPoint(o.lat, o.lon)
                    allGeoPoints.add(gp)
                    val marker = Marker(view).apply {
                        position = gp
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = originDrawable
                        title = "Origen"
                    }
                    view.overlays.add(marker)
                }

                destination?.let { d ->
                    val gp = GeoPoint(d.lat, d.lon)
                    allGeoPoints.add(gp)
                    val marker = Marker(view).apply {
                        position = gp
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = destinationDrawable
                        title = "Destino"
                    }
                    view.overlays.add(marker)
                }

                if (allGeoPoints.size >= 2) {
                    val box = BoundingBox.fromGeoPointsSafe(allGeoPoints)
                    val paddingPx = (36f * density).toInt()
                    view.post {
                        try {
                            view.zoomToBoundingBox(box, false, paddingPx)
                        } catch (_: Exception) {
                            view.controller.setCenter(box.centerWithDateLine)
                        }
                    }
                } else if (allGeoPoints.size == 1) {
                    view.controller.setZoom(14.0)
                    view.controller.setCenter(allGeoPoints.first())
                }

                view.invalidate()
            }
        )
    }
}
