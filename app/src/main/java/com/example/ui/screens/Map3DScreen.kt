package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.OptimizationMode
import com.example.data.model.RouteRecord
import com.example.data.model.RouteStop
import com.example.domain.CarrierLocation
import com.example.domain.GeocodingAndOptimizer
import com.example.domain.LatLngPoint
import com.example.domain.StreetRouteGeometryService
import com.example.domain.StreetRouteResult
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RouteCyan
import com.example.ui.theme.SignalAmber
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlin.math.hypot
import kotlin.math.min

private const val TAG = "Map3DScreen"

private const val SOURCE_ORIG_LINE = "pressroute-orig-line-source"
private const val LAYER_ORIG_LINE_CASING = "pressroute-orig-line-casing"
private const val LAYER_ORIG_LINE = "pressroute-orig-line-layer"
private const val LAYER_ORIG_ARROWS = "pressroute-orig-arrows-layer"

private const val SOURCE_ACTIVE_LINE = "pressroute-active-line-source"
private const val LAYER_ACTIVE_LINE_CASING = "pressroute-active-line-casing"
private const val LAYER_ACTIVE_LINE = "pressroute-active-line-layer"
private const val LAYER_ACTIVE_ARROWS = "pressroute-active-arrows-layer"

private const val IMAGE_ARROW_WHITE = "pressroute-arrow-white"
private const val IMAGE_ARROW_AMBER = "pressroute-arrow-amber"

private const val SOURCE_STOPS = "pressroute-stops-source"
private const val LAYER_STOPS_PULSE = "pressroute-stops-pulse-layer"
private const val LAYER_STOPS_CIRCLE = "pressroute-stops-circle-layer"

private const val SOURCE_BADGES = "pressroute-badges-source"
private const val LAYER_BADGES = "pressroute-badges-layer"

private const val SOURCE_CALLOUT = "pressroute-callout-source"
private const val LAYER_CALLOUT = "pressroute-callout-layer"
private const val IMAGE_SELECTED_CALLOUT = "pressroute-selected-callout"

private const val SOURCE_GPS = "pressroute-gps-source"
private const val LAYER_GPS_HALO = "pressroute-gps-halo-layer"
private const val LAYER_GPS_RING = "pressroute-gps-ring-layer"
private const val LAYER_GPS_DOT = "pressroute-gps-dot-layer"

private enum class BasemapMode(val label: String, val styleUrl: String?) {
    DARK("Dark", "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json"),
    STREETS("Streets", "https://basemaps.cartocdn.com/gl/voyager-gl-style/style.json"),
    OSM_RASTER("OSM", null)
}

private val OSM_RASTER_STYLE_JSON = """
{
  "version": 8,
  "name": "OSM Raster Fallback",
  "sources": {
    "osm-raster": {
      "type": "raster",
      "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
      "tileSize": 256,
      "maxzoom": 19,
      "attribution": "© OpenStreetMap contributors"
    }
  },
  "layers": [
    {
      "id": "osm-raster-layer",
      "type": "raster",
      "source": "osm-raster",
      "minzoom": 0,
      "maxzoom": 20
    }
  ]
}
""".trimIndent()

@Composable
fun Map3DScreen(
    activeRoute: RouteRecord?,
    stops: List<RouteStop>,
    selectedStopId: String?,
    gpsEnabled: Boolean,
    carrierLocation: CarrierLocation?,
    optimizedStreetOverlay: StreetRouteResult? = null,
    sheetStreetOverlay: StreetRouteResult? = null,
    isLoadingStreetOverlay: Boolean = false,
    onSelectStop: (String?) -> Unit,
    onSwitchOptimizationMode: (RouteRecord, OptimizationMode) -> Unit,
    onToggleStopCompleted: (RouteRecord, RouteStop, List<RouteStop>) -> Unit,
    onEnableGps: () -> Unit,
    onDisableGps: () -> Unit,
    onRealignMapPins: (RouteRecord, List<RouteStop>, String) -> Unit = { _, _, _ -> },
    onRequestStreetRoute: (RouteRecord, List<RouteStop>, Boolean) -> Unit = { _, _, _ -> },
    onGoToRoutes: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    var permissionDeniedNote by remember { mutableStateOf(false) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            permissionDeniedNote = false
            onEnableGps()
        } else {
            permissionDeniedNote = true
            onDisableGps()
        }
    }

    if (activeRoute == null || stops.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(DeepSlate)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.widthIn(max = 460.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Route,
                        contentDescription = null,
                        tint = RouteCyan,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No Active 3D Route",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Import and decode a newspaper route sheet photo or PDF on the Routes tab to overlay it on the street map.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onGoToRoutes,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalAmber,
                            contentColor = Color(0xFF1F1600)
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("map_go_to_routes_button")
                    ) {
                        Text("Upload Route Sheet", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        return
    }

    val isOptimized = activeRoute.optimizationModeEnum == OptimizationMode.OPTIMIZED_FASTEST
    var showBothRoutes by remember(activeRoute.id) { mutableStateOf(false) }

    val optimizedOrderedStops = remember(stops) { stops.sortedBy { it.optimizedOrder } }
    val originalOrderedStops = remember(stops) { stops.sortedBy { it.originalOrder } }
    val activeOrderedStops = remember(stops, isOptimized, showBothRoutes) {
        if (showBothRoutes || isOptimized) optimizedOrderedStops else originalOrderedStops
    }

    val selectedStop = remember(activeOrderedStops, selectedStopId) {
        activeOrderedStops.firstOrNull { it.id == selectedStopId }
            ?: activeOrderedStops.firstOrNull { !it.completed }
            ?: activeOrderedStops.firstOrNull()
    }
    val selectedIdx = activeOrderedStops.indexOfFirst { it.id == selectedStop?.id }.coerceAtLeast(0)
    val ungeocodedCount = remember(stops) { stops.count { !it.geocoded } }

    var basemapMode by remember { mutableStateOf(BasemapMode.DARK) }
    var is3DTilt by remember { mutableStateOf(true) }
    var isTopBarVisible by remember { mutableStateOf(true) }
    var isBottomHudVisible by remember { mutableStateOf(true) }
    var showRealignDialog by remember { mutableStateOf(false) }
    var realignRegionInput by remember(activeRoute.id, activeRoute.regionHint) {
        mutableStateOf(activeRoute.regionHint)
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember { mutableStateOf<Style?>(null) }
    var hasFittedInitialRouteId by remember { mutableStateOf<String?>(null) }

    val currentOrderedStops by rememberUpdatedState(activeOrderedStops)
    val currentOnSelectStop by rememberUpdatedState(onSelectStop)

    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)
        MapView(context).apply {
            onCreate(null)
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    // Load or switch MapLibre style safely, falling back to OSM raster if vector style host fails
    LaunchedEffect(mapLibreMap, basemapMode) {
        val map = mapLibreMap ?: return@LaunchedEffect
        loadedStyle = null
        val builder = if (basemapMode.styleUrl != null) {
            Style.Builder().fromUri(basemapMode.styleUrl!!)
        } else {
            Style.Builder().fromJson(OSM_RASTER_STYLE_JSON)
        }
        map.setStyle(builder) { style ->
            ensureOverlayLayers(style)
            loadedStyle = style
        }
    }

    val optimizedSig = remember(optimizedOrderedStops) {
        StreetRouteGeometryService.computeCoordSignature(optimizedOrderedStops)
    }
    val sheetSig = remember(originalOrderedStops) {
        StreetRouteGeometryService.computeCoordSignature(originalOrderedStops)
    }
    val matchingOptimizedOverlay = remember(optimizedStreetOverlay, activeRoute.id, optimizedSig) {
        optimizedStreetOverlay?.takeIf {
            it.routeId == activeRoute.id &&
                it.optimizationModeName == OptimizationMode.OPTIMIZED_FASTEST.name &&
                it.coordSignature == optimizedSig
        }
    }
    val matchingSheetOverlay = remember(sheetStreetOverlay, activeRoute.id, sheetSig) {
        sheetStreetOverlay?.takeIf {
            it.routeId == activeRoute.id &&
                it.optimizationModeName == OptimizationMode.ORIGINAL.name &&
                it.coordSignature == sheetSig
        }
    }

    LaunchedEffect(activeRoute.id, activeRoute.optimizationModeEnum, showBothRoutes, optimizedSig, sheetSig) {
        onRequestStreetRoute(activeRoute, stops, showBothRoutes)
    }

    // Update GeoJSON route overlay layers whenever style, stops, street geometry, selection, mode, or GPS updates
    LaunchedEffect(
        loadedStyle,
        activeOrderedStops,
        optimizedOrderedStops,
        originalOrderedStops,
        matchingOptimizedOverlay,
        matchingSheetOverlay,
        selectedStop?.id,
        isOptimized,
        showBothRoutes,
        gpsEnabled,
        carrierLocation
    ) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateOverlayData(
            style = style,
            activeOrderedStops = activeOrderedStops,
            optimizedOrderedStops = optimizedOrderedStops,
            originalOrderedStops = originalOrderedStops,
            optimizedOverlay = matchingOptimizedOverlay,
            sheetOverlay = matchingSheetOverlay,
            selectedStop = selectedStop,
            selectedIdx = selectedIdx,
            isOptimized = isOptimized,
            showBothRoutes = showBothRoutes,
            gpsEnabled = gpsEnabled,
            carrierLocation = carrierLocation
        )
    }

    // Fit full route on initial route load, or focus smoothly when user cycles stops
    val bottomHudReservePx = with(density) { 230.dp.roundToPx() }
    val topBarReservePx = with(density) { 96.dp.roundToPx() }
    val compactTopPadPx = with(density) { 48.dp.roundToPx() }
    val compactBottomPadPx = with(density) { 64.dp.roundToPx() }
    val effectiveTopPadPx = if (isTopBarVisible) topBarReservePx else compactTopPadPx
    val effectiveBottomPadPx = if (isBottomHudVisible) bottomHudReservePx else compactBottomPadPx
    val sidePadPx = with(density) { 48.dp.roundToPx() }

    LaunchedEffect(mapLibreMap, loadedStyle, activeRoute.id, activeOrderedStops.size) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (loadedStyle == null || activeOrderedStops.isEmpty()) return@LaunchedEffect
        if (hasFittedInitialRouteId != activeRoute.id) {
            fitRouteBounds(
                map = map,
                stops = activeOrderedStops,
                is3DTilt = is3DTilt,
                padLeft = sidePadPx,
                padTop = topBarReservePx,
                padRight = sidePadPx,
                padBottom = bottomHudReservePx
            )
            hasFittedInitialRouteId = activeRoute.id
        }
    }

    LaunchedEffect(mapLibreMap, selectedStop?.id) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val stop = selectedStop ?: return@LaunchedEffect
        if (hasFittedInitialRouteId != activeRoute.id) return@LaunchedEffect
        if (!isValidCoordinate(stop.latitude, stop.longitude)) return@LaunchedEffect
        val currentZoom = map.cameraPosition.zoom
        val targetZoom = if (currentZoom < 14.5) 16.0 else currentZoom
        val pos = CameraPosition.Builder()
            .target(LatLng(stop.latitude, stop.longitude))
            .zoom(targetZoom)
            .tilt(if (is3DTilt) 48.0 else 0.0)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 650)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DeepSlate)
    ) {
        AndroidView(
            factory = {
                mapView.apply {
                    addOnDidFailLoadingMapListener { errorMessage ->
                        Log.w(TAG, "Map style failed to load ($errorMessage); switching to OSM fallback")
                        if (basemapMode != BasemapMode.OSM_RASTER) {
                            basemapMode = BasemapMode.OSM_RASTER
                        }
                    }
                    getMapAsync { map ->
                        map.uiSettings.isCompassEnabled = false
                        map.uiSettings.isLogoEnabled = false
                        map.uiSettings.isAttributionEnabled = false
                        map.uiSettings.isTiltGesturesEnabled = true
                        map.uiSettings.isRotateGesturesEnabled = true
                        map.uiSettings.setCompassMargins(0, topBarReservePx, 24, 0)

                        val initialTarget = currentOrderedStops.firstOrNull {
                            isValidCoordinate(it.latitude, it.longitude)
                        }?.let { LatLng(it.latitude, it.longitude) } ?: LatLng(26.5629, -81.8723)

                        map.cameraPosition = CameraPosition.Builder()
                            .target(initialTarget)
                            .zoom(14.5)
                            .tilt(if (is3DTilt) 48.0 else 0.0)
                            .bearing(-18.0)
                            .build()

                        map.addOnMapClickListener { clickLatLng ->
                            val tapPt = map.projection.toScreenLocation(clickLatLng)
                            var closestStopId: String? = null
                            var bestDistPx = with(density) { 36.dp.toPx() }
                            currentOrderedStops.forEach { stop ->
                                if (!isValidCoordinate(stop.latitude, stop.longitude)) return@forEach
                                val stopPt = map.projection.toScreenLocation(
                                    LatLng(stop.latitude, stop.longitude)
                                )
                                val d = hypot(tapPt.x - stopPt.x, tapPt.y - stopPt.y)
                                if (d < bestDistPx) {
                                    bestDistPx = d
                                    closestStopId = stop.id
                                }
                            }
                            if (closestStopId != null) {
                                currentOnSelectStop(closestStopId)
                                isBottomHudVisible = true
                                true
                            } else {
                                false
                            }
                        }

                        mapLibreMap = map
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("map_3d_canvas")
        )

        // Top Telemetry & Controls Bar (Dismissible)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnimatedVisibility(
                visible = isTopBarVisible,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut()
            ) {
                Surface(
                    color = DeepSlate.copy(alpha = 0.90f),
                    shape = RoundedCornerShape(18.dp),
                    tonalElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (showBothRoutes) {
                                    Surface(shape = CircleShape, color = RouteCyan, modifier = Modifier.size(9.dp)) {}
                                    Text(
                                        text = "Fastest",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RouteCyan,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Surface(shape = CircleShape, color = SignalAmber, modifier = Modifier.size(9.dp)) {}
                                    Text(
                                        text = "Sheet",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SignalAmber,
                                        fontWeight = FontWeight.Bold
                                    )
                                } else {
                                    Text(
                                        text = activeRoute.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        basemapMode = when (basemapMode) {
                                            BasemapMode.DARK -> BasemapMode.STREETS
                                            BasemapMode.STREETS -> BasemapMode.DARK
                                            BasemapMode.OSM_RASTER -> BasemapMode.STREETS
                                        }
                                    },
                                    modifier = Modifier.testTag("map_style_toggle_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Layers,
                                        contentDescription = "Switch map style (${basemapMode.label})",
                                        tint = if (basemapMode == BasemapMode.STREETS) SignalAmber else RouteCyan
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        if (gpsEnabled) {
                                            onDisableGps()
                                        } else {
                                            val hasFine = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.ACCESS_FINE_LOCATION
                                            ) == PackageManager.PERMISSION_GRANTED
                                            val hasCoarse = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (hasFine || hasCoarse) {
                                                onEnableGps()
                                            } else {
                                                locationPermissionLauncher.launch(
                                                    arrayOf(
                                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                                    )
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("map_gps_toggle_button")
                                ) {
                                    Icon(
                                        imageVector = if (gpsEnabled) Icons.Rounded.GpsFixed else Icons.Rounded.GpsOff,
                                        contentDescription = if (gpsEnabled) "Disable live GPS" else "Enable live GPS",
                                        tint = if (gpsEnabled) RouteCyan else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                IconButton(
                                    onClick = { isTopBarVisible = false },
                                    modifier = Modifier.testTag("map_hide_top_bar_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = "Hide route controls",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = isOptimized && !showBothRoutes,
                            onClick = {
                                showBothRoutes = false
                                onSwitchOptimizationMode(activeRoute, OptimizationMode.OPTIMIZED_FASTEST)
                            },
                            label = { Text("Fastest (${activeRoute.optimizedDistanceMiles}mi)") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = RouteCyan.copy(alpha = 0.22f),
                                selectedLabelColor = RouteCyan
                            ),
                            modifier = Modifier.testTag("map_fastest_chip")
                        )
                        FilterChip(
                            selected = !isOptimized && !showBothRoutes,
                            onClick = {
                                showBothRoutes = false
                                onSwitchOptimizationMode(activeRoute, OptimizationMode.ORIGINAL)
                            },
                            label = { Text("Sheet (${activeRoute.originalDistanceMiles}mi)") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SignalAmber.copy(alpha = 0.22f),
                                selectedLabelColor = SignalAmber
                            ),
                            modifier = Modifier.testTag("map_original_chip")
                        )
                        FilterChip(
                            selected = showBothRoutes,
                            onClick = {
                                showBothRoutes = !showBothRoutes
                                if (showBothRoutes && !isOptimized) {
                                    onSwitchOptimizationMode(activeRoute, OptimizationMode.OPTIMIZED_FASTEST)
                                }
                            },
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Surface(shape = CircleShape, color = RouteCyan, modifier = Modifier.size(7.dp)) {}
                                    Surface(shape = CircleShape, color = SignalAmber, modifier = Modifier.size(7.dp)) {}
                                    Text("Both")
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                selectedLabelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier.testTag("map_both_routes_chip")
                        )
                    }

                    if (ungeocodedCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$ungeocodedCount/${stops.size} stops estimated",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalAmber
                            )
                            TextButton(
                                onClick = { showRealignDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .heightIn(min = 32.dp)
                                    .testTag("map_realign_pins_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    tint = RouteCyan,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Snap Pins to Streets",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RouteCyan,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (isLoadingStreetOverlay) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 2.dp,
                                color = RouteCyan
                            )
                            Text(
                                text = "Tracing route along actual streets...",
                                style = MaterialTheme.typography.labelSmall,
                                color = RouteCyan
                            )
                        }
                    }
                }
            }
            }

            if (permissionDeniedNote) {
                Surface(
                    color = SignalAmber.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "Location permission denied — map remains interactive without live GPS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SignalAmber,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Compact Top-Left Restore Pill when route controls card is tucked away
        AnimatedVisibility(
            visible = !isTopBarVisible,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        ) {
            Surface(
                onClick = { isTopBarVisible = true },
                color = DeepSlate.copy(alpha = 0.90f),
                shape = RoundedCornerShape(24.dp),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("map_show_top_bar_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Show route controls",
                        tint = RouteCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = when {
                            showBothRoutes -> "Both"
                            isOptimized -> "Fastest"
                            else -> "Sheet"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (isLoadingStreetOverlay) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 2.dp,
                            color = RouteCyan
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Right-side Map Controls (3D Tilt, Zoom, Fit Route, Recenter Stop)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SmallFloatingActionButton(
                onClick = {
                    is3DTilt = !is3DTilt
                    val map = mapLibreMap ?: return@SmallFloatingActionButton
                    val nextPos = CameraPosition.Builder(map.cameraPosition)
                        .tilt(if (is3DTilt) 48.0 else 0.0)
                        .build()
                    map.animateCamera(CameraUpdateFactory.newCameraPosition(nextPos), 450)
                },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (is3DTilt) RouteCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("map_tilt_toggle_button")
            ) {
                Text(
                    text = if (is3DTilt) "3D" else "2D",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            SmallFloatingActionButton(
                onClick = { mapLibreMap?.animateCamera(CameraUpdateFactory.zoomIn(), 280) },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("map_zoom_in_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Zoom in map")
            }
            SmallFloatingActionButton(
                onClick = { mapLibreMap?.animateCamera(CameraUpdateFactory.zoomOut(), 280) },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("map_zoom_out_button")
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Zoom out map")
            }
            SmallFloatingActionButton(
                onClick = {
                    val map = mapLibreMap ?: return@SmallFloatingActionButton
                    fitRouteBounds(
                        map = map,
                        stops = activeOrderedStops,
                        is3DTilt = is3DTilt,
                        padLeft = sidePadPx,
                        padTop = effectiveTopPadPx,
                        padRight = sidePadPx,
                        padBottom = effectiveBottomPadPx
                    )
                },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = RouteCyan,
                modifier = Modifier.testTag("map_fit_route_button")
            ) {
                Icon(Icons.Rounded.FitScreen, contentDescription = "Fit entire route on map")
            }
            SmallFloatingActionButton(
                onClick = {
                    val map = mapLibreMap ?: return@SmallFloatingActionButton
                    val stop = selectedStop
                    if (stop != null && isValidCoordinate(stop.latitude, stop.longitude)) {
                        val pos = CameraPosition.Builder()
                            .target(LatLng(stop.latitude, stop.longitude))
                            .zoom(16.4)
                            .tilt(if (is3DTilt) 48.0 else 0.0)
                            .bearing(-15.0)
                            .build()
                        map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 550)
                    } else {
                        fitRouteBounds(
                            map = map,
                            stops = activeOrderedStops,
                            is3DTilt = is3DTilt,
                            padLeft = sidePadPx,
                            padTop = effectiveTopPadPx,
                            padRight = sidePadPx,
                            padBottom = effectiveBottomPadPx
                        )
                    }
                },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = SignalAmber,
                modifier = Modifier.testTag("map_recenter_button")
            ) {
                Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "Center on active stop")
            }
        }

        // Bottom Active Stop HUD
        if (selectedStop != null) {
            val liveDistText = if (gpsEnabled && carrierLocation != null) {
                val miles = GeocodingAndOptimizer.haversineMiles(
                    carrierLocation.latitude,
                    carrierLocation.longitude,
                    selectedStop.latitude,
                    selectedStop.longitude
                )
                String.format("%.2f mi away", miles)
            } else {
                null
            }

            AnimatedVisibility(
                visible = isBottomHudVisible,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (selectedStop.completed) EmeraldSuccess else SignalAmber,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "${selectedIdx + 1}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Color(0xFF0B111E),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedStop.streetName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append("Stop ${selectedIdx + 1} of ${activeOrderedStops.size}")
                                            if (!selectedStop.geocoded) append(" • Est. pin")
                                            if (liveDistText != null) append(" • $liveDistText")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = RouteCyan
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (selectedStop.shorthandCode.isNotBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = selectedStop.shorthandCode,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = SignalAmber,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { isBottomHudVisible = false },
                                    modifier = Modifier.testTag("map_hide_stop_card_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Hide stop card",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = selectedStop.turnInstruction,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (selectedStop.gateCode.isNotBlank() || selectedStop.deliveryNote.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selectedStop.gateCode.isNotBlank()) {
                                Surface(
                                    color = SignalAmber.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Rounded.Key, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(14.dp))
                                        Text(
                                            text = selectedStop.gateCode,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = SignalAmber
                                        )
                                    }
                                }
                            }
                            if (selectedStop.deliveryNote.isNotBlank()) {
                                Text(
                                    text = selectedStop.deliveryNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val prevIdx = (selectedIdx - 1).coerceAtLeast(0)
                                onSelectStop(activeOrderedStops[prevIdx].id)
                            },
                            enabled = selectedIdx > 0,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("map_prev_stop_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = "Previous stop")
                        }

                        Button(
                            onClick = {
                                onToggleStopCompleted(activeRoute, selectedStop, stops)
                                if (!selectedStop.completed && selectedIdx + 1 < activeOrderedStops.size) {
                                    onSelectStop(activeOrderedStops[selectedIdx + 1].id)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selectedStop.completed) MaterialTheme.colorScheme.surfaceContainerHighest else EmeraldSuccess,
                                contentColor = if (selectedStop.completed) MaterialTheme.colorScheme.onSurface else Color(0xFF00210E)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("map_mark_delivered_button")
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (selectedStop.completed) "Delivered (Undo)" else "Mark Delivered",
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val nextIdx = (selectedIdx + 1).coerceAtMost(activeOrderedStops.lastIndex)
                                onSelectStop(activeOrderedStops[nextIdx].id)
                            },
                            enabled = selectedIdx < activeOrderedStops.lastIndex,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("map_next_stop_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = "Next stop")
                        }
                    }
                }
            }
            }

            // Compact Bottom-Left Restore Pill when active stop card is tucked away
            AnimatedVisibility(
                visible = !isBottomHudVisible,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
            ) {
                Surface(
                    onClick = { isBottomHudVisible = true },
                    color = DeepSlate.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(24.dp),
                    tonalElevation = 6.dp,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("map_show_stop_card_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (selectedStop.completed) EmeraldSuccess else SignalAmber,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${selectedIdx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFF0B111E),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(
                            text = "Stop ${selectedIdx + 1}/${activeOrderedStops.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = "Show stop card",
                            tint = RouteCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    if (showRealignDialog) {
        AlertDialog(
            onDismissRequest = { showRealignDialog = false },
            title = { Text("Snap Pins to Streets") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter the city and state for this route so Android Geocoder matches each address to its exact street coordinates.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = realignRegionInput,
                        onValueChange = { realignRegionInput = it },
                        label = { Text("City, State (e.g. Cape Coral, FL)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRealignDialog = false
                        hasFittedInitialRouteId = null
                        onRealignMapPins(activeRoute, stops, realignRegionInput)
                    }
                ) {
                    Text("Snap Now")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRealignDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun isValidCoordinate(lat: Double, lng: Double): Boolean {
    return lat.isFinite() && lng.isFinite() &&
        lat in -85.0..85.0 && lng in -180.0..180.0 &&
        !(lat == 0.0 && lng == 0.0)
}

private fun fitRouteBounds(
    map: MapLibreMap,
    stops: List<RouteStop>,
    is3DTilt: Boolean,
    padLeft: Int,
    padTop: Int,
    padRight: Int,
    padBottom: Int
) {
    val validCoords = stops.filter { isValidCoordinate(it.latitude, it.longitude) }
        .map { LatLng(it.latitude, it.longitude) }
    if (validCoords.isEmpty()) return

    if (validCoords.size == 1) {
        val pos = CameraPosition.Builder()
            .target(validCoords.first())
            .zoom(16.0)
            .tilt(if (is3DTilt) 48.0 else 0.0)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 600)
        return
    }

    val builder = LatLngBounds.Builder()
    validCoords.forEach { builder.include(it) }
    val bounds = builder.build()
    if (bounds.latitudeSpan < 0.0005 && bounds.longitudeSpan < 0.0005) {
        val pos = CameraPosition.Builder()
            .target(bounds.center)
            .zoom(16.0)
            .tilt(if (is3DTilt) 48.0 else 0.0)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 600)
    } else {
        map.animateCamera(
            CameraUpdateFactory.newLatLngBounds(bounds, padLeft, padTop, padRight, padBottom),
            650
        )
    }
}

private fun ensureOverlayLayers(style: Style) {
    val emptyCollection = FeatureCollection.fromFeatures(emptyArray())

    if (style.getImage(IMAGE_ARROW_WHITE) == null) {
        style.addImage(IMAGE_ARROW_WHITE, createArrowChevronBitmap("#FFFFFF", "#0B111E"))
    }
    if (style.getImage(IMAGE_ARROW_AMBER) == null) {
        style.addImage(IMAGE_ARROW_AMBER, createArrowChevronBitmap("#FFFBEB", "#78350F"))
    }

    if (style.getSource(SOURCE_ORIG_LINE) == null) {
        style.addSource(GeoJsonSource(SOURCE_ORIG_LINE, emptyCollection))
        style.addLayer(
            LineLayer(LAYER_ORIG_LINE_CASING, SOURCE_ORIG_LINE).withProperties(
                PropertyFactory.lineColor(android.graphics.Color.parseColor("#0B111E")),
                PropertyFactory.lineWidth(7.6f),
                PropertyFactory.lineOpacity(0.84f),
                PropertyFactory.lineOffset(3.0f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(LAYER_ORIG_LINE, SOURCE_ORIG_LINE).withProperties(
                PropertyFactory.lineColor(android.graphics.Color.parseColor("#FFB800")),
                PropertyFactory.lineWidth(4.4f),
                PropertyFactory.lineOpacity(0.92f),
                PropertyFactory.lineOffset(3.0f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            SymbolLayer(LAYER_ORIG_ARROWS, SOURCE_ORIG_LINE).withProperties(
                PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                PropertyFactory.symbolSpacing(68f),
                PropertyFactory.iconImage(IMAGE_ARROW_AMBER),
                PropertyFactory.iconSize(0.56f),
                PropertyFactory.iconOffset(arrayOf(0f, 3.0f)),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconKeepUpright(false),
                PropertyFactory.iconAllowOverlap(false),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }

    if (style.getSource(SOURCE_ACTIVE_LINE) == null) {
        style.addSource(GeoJsonSource(SOURCE_ACTIVE_LINE, emptyCollection))
        style.addLayer(
            LineLayer(LAYER_ACTIVE_LINE_CASING, SOURCE_ACTIVE_LINE).withProperties(
                PropertyFactory.lineColor(android.graphics.Color.parseColor("#0B111E")),
                PropertyFactory.lineWidth(9.2f),
                PropertyFactory.lineOpacity(0.88f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(LAYER_ACTIVE_LINE, SOURCE_ACTIVE_LINE).withProperties(
                PropertyFactory.lineColor(
                    Expression.match(
                        Expression.get("status"),
                        Expression.color(android.graphics.Color.parseColor("#38BDF8")),
                        Expression.stop("done", Expression.color(android.graphics.Color.parseColor("#34D399"))),
                        Expression.stop("sheet", Expression.color(android.graphics.Color.parseColor("#FFB800")))
                    )
                ),
                PropertyFactory.lineWidth(5.2f),
                PropertyFactory.lineOpacity(0.96f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            SymbolLayer(LAYER_ACTIVE_ARROWS, SOURCE_ACTIVE_LINE).withProperties(
                PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                PropertyFactory.symbolSpacing(56f),
                PropertyFactory.iconImage(
                    Expression.match(
                        Expression.get("status"),
                        Expression.literal(IMAGE_ARROW_WHITE),
                        Expression.stop("sheet", Expression.literal(IMAGE_ARROW_AMBER))
                    )
                ),
                PropertyFactory.iconSize(0.60f),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconKeepUpright(false),
                PropertyFactory.iconAllowOverlap(false),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }

    if (style.getSource(SOURCE_STOPS) == null) {
        style.addSource(GeoJsonSource(SOURCE_STOPS, emptyCollection))
        style.addLayer(
            CircleLayer(LAYER_STOPS_PULSE, SOURCE_STOPS).withProperties(
                PropertyFactory.circleColor(android.graphics.Color.parseColor("#FFB800")),
                PropertyFactory.circleOpacity(0.28f),
                PropertyFactory.circleRadius(
                    Expression.match(
                        Expression.get("selected"),
                        Expression.literal(0f),
                        Expression.stop(1, Expression.literal(21f))
                    )
                )
            )
        )
        style.addLayer(
            CircleLayer(LAYER_STOPS_CIRCLE, SOURCE_STOPS).withProperties(
                PropertyFactory.circleColor(
                    Expression.match(
                        Expression.get("status"),
                        Expression.color(android.graphics.Color.parseColor("#38BDF8")),
                        Expression.stop("selected", Expression.color(android.graphics.Color.parseColor("#FFB800"))),
                        Expression.stop("done", Expression.color(android.graphics.Color.parseColor("#34D399"))),
                        Expression.stop("estimated", Expression.color(android.graphics.Color.parseColor("#94A3B8")))
                    )
                ),
                PropertyFactory.circleRadius(
                    Expression.match(
                        Expression.get("selected"),
                        Expression.literal(6.5f),
                        Expression.stop(1, Expression.literal(11.5f))
                    )
                ),
                PropertyFactory.circleStrokeColor(android.graphics.Color.parseColor("#0B111E")),
                PropertyFactory.circleStrokeWidth(2.2f)
            )
        )
    }

    if (style.getSource(SOURCE_BADGES) == null) {
        style.addSource(GeoJsonSource(SOURCE_BADGES, emptyCollection))
        style.addLayer(
            SymbolLayer(LAYER_BADGES, SOURCE_BADGES).withProperties(
                PropertyFactory.iconImage(Expression.get("badgeId")),
                PropertyFactory.iconSize(1.0f),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }

    if (style.getSource(SOURCE_CALLOUT) == null) {
        style.addSource(GeoJsonSource(SOURCE_CALLOUT, emptyCollection))
        style.addLayer(
            SymbolLayer(LAYER_CALLOUT, SOURCE_CALLOUT).withProperties(
                PropertyFactory.iconImage(IMAGE_SELECTED_CALLOUT),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconOffset(arrayOf(0f, -20f)),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }

    if (style.getSource(SOURCE_GPS) == null) {
        style.addSource(GeoJsonSource(SOURCE_GPS, emptyCollection))
        style.addLayer(
            CircleLayer(LAYER_GPS_HALO, SOURCE_GPS).withProperties(
                PropertyFactory.circleColor(android.graphics.Color.parseColor("#38BDF8")),
                PropertyFactory.circleOpacity(0.24f),
                PropertyFactory.circleRadius(20f)
            )
        )
        style.addLayer(
            CircleLayer(LAYER_GPS_RING, SOURCE_GPS).withProperties(
                PropertyFactory.circleColor(android.graphics.Color.WHITE),
                PropertyFactory.circleRadius(8.5f)
            )
        )
        style.addLayer(
            CircleLayer(LAYER_GPS_DOT, SOURCE_GPS).withProperties(
                PropertyFactory.circleColor(android.graphics.Color.parseColor("#38BDF8")),
                PropertyFactory.circleRadius(5.5f)
            )
        )
    }
}

private fun updateOverlayData(
    style: Style,
    activeOrderedStops: List<RouteStop>,
    optimizedOrderedStops: List<RouteStop>,
    originalOrderedStops: List<RouteStop>,
    optimizedOverlay: StreetRouteResult?,
    sheetOverlay: StreetRouteResult?,
    selectedStop: RouteStop?,
    selectedIdx: Int,
    isOptimized: Boolean,
    showBothRoutes: Boolean,
    gpsEnabled: Boolean,
    carrierLocation: CarrierLocation?
) {
    // Separate Blue and Yellow lanes slightly when showing both routes simultaneously on shared streets
    val activeLaneOffset = if (showBothRoutes) -2.5f else 0f
    style.getLayerAs<LineLayer>(LAYER_ACTIVE_LINE_CASING)?.setProperties(PropertyFactory.lineOffset(activeLaneOffset))
    style.getLayerAs<LineLayer>(LAYER_ACTIVE_LINE)?.setProperties(PropertyFactory.lineOffset(activeLaneOffset))
    style.getLayerAs<SymbolLayer>(LAYER_ACTIVE_ARROWS)?.setProperties(
        PropertyFactory.iconOffset(arrayOf(0f, activeLaneOffset))
    )

    // 1. Yellow Original Sheet street-snapped overlay (rendered whenever "Both" is toggled on)
    val origFeatures = if (showBothRoutes) {
        buildSegmentFeatures(
            orderedStops = originalOrderedStops,
            streetOverlay = sheetOverlay,
            statusProvider = { _, _ -> "sheet" }
        )
    } else {
        emptyList()
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_ORIG_LINE)
        ?.setGeoJson(FeatureCollection.fromFeatures(origFeatures))

    // 2. Primary route overlay (Blue Optimized when Fastest or Both, Yellow Sheet when Sheet-only)
    val primaryStops = if (showBothRoutes || isOptimized) optimizedOrderedStops else originalOrderedStops
    val primaryOverlay = if (showBothRoutes || isOptimized) optimizedOverlay else sheetOverlay
    val primaryIsBlue = showBothRoutes || isOptimized
    val segmentFeatures = buildSegmentFeatures(
        orderedStops = primaryStops,
        streetOverlay = primaryOverlay,
        statusProvider = { s1, s2 ->
            when {
                s1.completed && s2.completed -> "done"
                primaryIsBlue -> "active"
                else -> "sheet"
            }
        }
    )
    style.getSourceAs<GeoJsonSource>(SOURCE_ACTIVE_LINE)
        ?.setGeoJson(FeatureCollection.fromFeatures(segmentFeatures))

    // 3. Stop circles for all stops
    val stopFeatures = activeOrderedStops.mapNotNull { stop ->
        if (!isValidCoordinate(stop.latitude, stop.longitude)) return@mapNotNull null
        val isSel = stop.id == selectedStop?.id
        val status = when {
            isSel -> "selected"
            stop.completed -> "done"
            !stop.geocoded -> "estimated"
            else -> "pending"
        }
        Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude)).apply {
            addStringProperty("status", status)
            addNumberProperty("selected", if (isSel) 1 else 0)
        }
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_STOPS)
        ?.setGeoJson(FeatureCollection.fromFeatures(stopFeatures))

    // 4. Numbered bitmap badges for active window of stops (start..selected+16, drawn farthest/pending first)
    val windowStart = (selectedIdx - 2).coerceAtLeast(0)
    val windowEnd = min(activeOrderedStops.lastIndex, selectedIdx + 16)
    val badgeFeatures = mutableListOf<Feature>()
    if (windowStart <= windowEnd) {
        for (i in windowStart..windowEnd) {
            if (i == selectedIdx) continue
            val stop = activeOrderedStops[i]
            if (!isValidCoordinate(stop.latitude, stop.longitude)) continue
            val fillHex = if (stop.completed) "#34D399" else "#38BDF8"
            val badgeId = "badge_${i + 1}_$fillHex"
            if (style.getImage(badgeId) == null) {
                style.addImage(badgeId, createSequenceBadgeBitmap(i + 1, fillHex, isLarge = false))
            }
            val f = Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude))
            f.addStringProperty("badgeId", badgeId)
            badgeFeatures.add(f)
        }
    }
    // Ensure selected stop badge renders last on top
    if (selectedStop != null && isValidCoordinate(selectedStop.latitude, selectedStop.longitude)) {
        val selBadgeId = "badge_${selectedIdx + 1}_#FFB800"
        if (style.getImage(selBadgeId) == null) {
            style.addImage(selBadgeId, createSequenceBadgeBitmap(selectedIdx + 1, "#FFB800", isLarge = true))
        }
        badgeFeatures.add(
            Feature.fromGeometry(Point.fromLngLat(selectedStop.longitude, selectedStop.latitude)).apply {
                addStringProperty("badgeId", selBadgeId)
            }
        )
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_BADGES)
        ?.setGeoJson(FeatureCollection.fromFeatures(badgeFeatures))

    // 5. Floating street + gate code callout pill above the selected stop
    val calloutFeatures = if (selectedStop != null && isValidCoordinate(selectedStop.latitude, selectedStop.longitude)) {
        val labelText = buildString {
            append(selectedStop.streetName.take(26))
            if (selectedStop.gateCode.isNotBlank()) {
                append(" [${selectedStop.gateCode}]")
            }
        }
        style.addImage(IMAGE_SELECTED_CALLOUT, createCalloutPillBitmap(labelText))
        listOf(Feature.fromGeometry(Point.fromLngLat(selectedStop.longitude, selectedStop.latitude)))
    } else {
        emptyList()
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_CALLOUT)
        ?.setGeoJson(FeatureCollection.fromFeatures(calloutFeatures))

    // 6. Live GPS Beacon
    val gpsFeatures = if (gpsEnabled && carrierLocation != null &&
        isValidCoordinate(carrierLocation.latitude, carrierLocation.longitude)
    ) {
        listOf(Feature.fromGeometry(Point.fromLngLat(carrierLocation.longitude, carrierLocation.latitude)))
    } else {
        emptyList()
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_GPS)
        ?.setGeoJson(FeatureCollection.fromFeatures(gpsFeatures))
}

private fun createSequenceBadgeBitmap(
    sequence: Int,
    fillHex: String,
    isLarge: Boolean
): Bitmap {
    val size = if (isLarge) 76 else 56
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f
    val radius = size / 2f - 4f

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#0B111E")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, radius + 2.5f, borderPaint)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor(fillHex)
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, radius - 1.5f, fillPaint)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#0B111E")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = when {
            sequence >= 100 && isLarge -> 26f
            sequence >= 100 -> 19f
            isLarge -> 32f
            else -> 23f
        }
    }
    val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(sequence.toString(), cx, textY, textPaint)
    return bmp
}

private fun createCalloutPillBitmap(text: String): Bitmap {
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#F8FAFC")
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = 30f
    }
    val padH = 22f
    val padV = 12f
    val textWidth = textPaint.measureText(text).coerceAtLeast(60f)
    val width = (textWidth + padH * 2).toInt().coerceAtLeast(100)
    val height = (textPaint.textSize + padV * 2 + 8f).toInt()

    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val rect = RectF(2f, 2f, width - 2f, height - 2f)

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#E60B111E")
        style = Paint.Style.FILL
    }
    canvas.drawRoundRect(rect, 18f, 18f, bgPaint)

    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#FFB800")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    canvas.drawRoundRect(rect, 18f, 18f, strokePaint)

    val baseline = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(text, padH, baseline, textPaint)
    return bmp
}

private fun buildSegmentFeatures(
    orderedStops: List<RouteStop>,
    streetOverlay: StreetRouteResult?,
    statusProvider: (RouteStop, RouteStop) -> String
): List<Feature> {
    val streetSegmentsByPair = buildStreetSegmentMap(streetOverlay)
    val validIndexed = orderedStops.mapIndexedNotNull { idx, stop ->
        if (isValidCoordinate(stop.latitude, stop.longitude)) {
            StreetRouteGeometryService.stopKey(stop, idx) to stop
        } else {
            null
        }
    }
    val features = ArrayList<Feature>((validIndexed.size - 1).coerceAtLeast(0))
    for (i in 0 until validIndexed.size - 1) {
        val (k1, s1) = validIndexed[i]
        val (k2, s2) = validIndexed[i + 1]
        val snappedPts = streetSegmentsByPair["$k1->$k2"]
        val linePoints = if (snappedPts != null && snappedPts.size >= 2) {
            snappedPts.map { Point.fromLngLat(it.longitude, it.latitude) }
        } else {
            listOf(
                Point.fromLngLat(s1.longitude, s1.latitude),
                Point.fromLngLat(s2.longitude, s2.latitude)
            )
        }
        val f = Feature.fromGeometry(LineString.fromLngLats(linePoints))
        f.addStringProperty("status", statusProvider(s1, s2))
        features.add(f)
    }
    return features
}

private fun createArrowChevronBitmap(
    fillHex: String,
    outlineHex: String
): Bitmap {
    val size = 36
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    // Drawn pointing right (+X / East) so MapLibre SYMBOL_PLACEMENT_LINE aligns forward along driving direction
    val chevron = Path().apply {
        moveTo(11f, 7f)
        lineTo(26f, 18f)
        lineTo(11f, 29f)
    }
    val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor(outlineHex)
        style = Paint.Style.STROKE
        strokeWidth = 6.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor(fillHex)
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    canvas.drawPath(chevron, outlinePaint)
    canvas.drawPath(chevron, fillPaint)
    return bmp
}

private fun buildStreetSegmentMap(
    streetOverlay: StreetRouteResult?
): Map<String, List<LatLngPoint>> {
    val segments = streetOverlay?.segments ?: return emptyMap()
    val map = HashMap<String, List<LatLngPoint>>(segments.size)
    segments.forEach { seg ->
        map["${seg.fromKey}->${seg.toKey}"] = seg.points
    }
    return map
}
