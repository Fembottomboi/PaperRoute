package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ApproachDirection
import com.example.data.model.OptimizationMode
import com.example.data.model.RouteRecord
import com.example.data.model.RouteStop
import com.example.data.model.StopConfidence
import com.example.domain.ImportedSheetPage
import com.example.ui.state.AiTaskState
import com.example.ui.state.UiState
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RouteCyan
import com.example.ui.theme.SignalAmber

@Composable
fun RoutesScreen(
    routesState: UiState<List<RouteRecord>>,
    stopsState: UiState<List<RouteStop>>,
    selectedRouteId: String?,
    stagedPages: List<ImportedSheetPage>,
    regionHint: String,
    aiTaskState: AiTaskState,
    ruleCount: Int,
    onRegionHintChange: (String) -> Unit,
    onImportPhotos: (List<android.net.Uri>) -> Unit,
    onAddMorePhotos: (List<android.net.Uri>) -> Unit = onImportPhotos,
    onImportPdf: (android.net.Uri) -> Unit,
    onClearStaged: () -> Unit,
    onRotateStagedPage: (Int) -> Unit,
    onRotateAllStaged: () -> Unit,
    onDecodeStaged: () -> Unit,
    onCancelDecode: (Boolean) -> Unit,
    onSelectRoute: (String) -> Unit,
    onDeleteRoute: (String) -> Unit,
    onOptimizeRoute: (RouteRecord, List<RouteStop>) -> Unit,
    onSwitchOptimizationMode: (RouteRecord, OptimizationMode) -> Unit,
    onToggleStopCompleted: (RouteRecord, RouteStop, List<RouteStop>) -> Unit,
    onOpenMapForStop: (String?) -> Unit,
    onOpenTrainer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) onImportPhotos(uris)
    }

    val addPhotosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) onAddMorePhotos(uris)
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportPdf(uri)
    }

    val routes = (routesState as? UiState.Success)?.data ?: emptyList()
    val activeRoute = routes.firstOrNull { it.id == selectedRouteId } ?: routes.firstOrNull()
    val stops = (stopsState as? UiState.Success)?.data ?: emptyList()
    val orderedStops = if (activeRoute?.optimizationModeEnum == OptimizationMode.OPTIMIZED_FASTEST) {
        stops.sortedBy { it.optimizedOrder }
    } else {
        stops.sortedBy { it.originalOrder }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Upload & AI Decode Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Import Route Sheet",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Upload up to 20 route photos or a 20-page PDF. Active dictionary: $ruleCount rule(s).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = onOpenTrainer,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("open_trainer_shortcut_button")
                        ) {
                            Text("Teach Rules")
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalAmber,
                                contentColor = Color(0xFF1F1600)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("upload_photos_button")
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Photos", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("upload_pdf_button")
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("PDF Sheet")
                        }
                    }

                    AnimatedVisibility(visible = stagedPages.isNotEmpty()) {
                        Column(modifier = Modifier.padding(top = 14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${stagedPages.size}/20 page(s) ready to decode",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = RouteCyan,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onClearStaged,
                                    modifier = Modifier.testTag("clear_staged_pages_button")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear staged pages")
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalButton(
                                    onClick = onRotateAllStaged,
                                    enabled = aiTaskState !is AiTaskState.Running,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("rotate_all_staged_button")
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.RotateRight,
                                        contentDescription = "Rotate all 90 degrees",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Rotate All", style = MaterialTheme.typography.labelMedium)
                                }
                                if (stagedPages.size < 20) {
                                    OutlinedButton(
                                        onClick = {
                                            addPhotosLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        enabled = aiTaskState !is AiTaskState.Running,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("add_more_photos_button")
                                    ) {
                                        Icon(
                                            Icons.Rounded.PhotoLibrary,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Add More (${20 - stagedPages.size} left)", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(vertical = 8.dp)
                            ) {
                                items(stagedPages.size, key = { idx -> "${idx}_${stagedPages[idx].label}" }) { index ->
                                    val page = stagedPages[index]
                                    Box(
                                        modifier = Modifier
                                            .size(width = 96.dp, height = 128.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                                            .clickable(enabled = aiTaskState !is AiTaskState.Running) {
                                                onRotateStagedPage(index)
                                            }
                                            .testTag("staged_page_card_$index")
                                    ) {
                                        Image(
                                            bitmap = page.bitmap.asImageBitmap(),
                                            contentDescription = "${page.label} (tap to rotate)",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.6f),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                                .size(26.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                                                    contentDescription = "Rotate ${page.label}",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.7f),
                                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                        ) {
                                            Text(
                                                text = page.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = regionHint,
                                onValueChange = onRegionHintChange,
                                label = { Text("City / Area anchor (optional, e.g. Fort Myers, FL)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                                    .testTag("region_hint_input")
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Button(
                                onClick = onDecodeStaged,
                                enabled = aiTaskState !is AiTaskState.Running,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RouteCyan,
                                    contentColor = Color(0xFF001F29)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .testTag("decode_route_button")
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Decode & Optimize with AI", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // AI Progress / Status Banner
                    when (aiTaskState) {
                        is AiTaskState.Running -> {
                            Spacer(modifier = Modifier.height(12.dp))
                            Surface(
                                color = RouteCyan.copy(alpha = 0.11f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("decode_progress_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = RouteCyan
                                        )
                                        Text(
                                            text = aiTaskState.statusMessage,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = RouteCyan,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    LinearProgressIndicator(
                                        color = RouteCyan,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { onCancelDecode(false) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("cancel_decode_button")
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Cancel")
                                        }
                                        Button(
                                            onClick = { onCancelDecode(true) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = SignalAmber,
                                                contentColor = Color(0xFF1F1600)
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("cancel_and_new_upload_button")
                                        ) {
                                            Text("New Upload", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                        is AiTaskState.Error -> {
                            Spacer(modifier = Modifier.height(12.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = aiTaskState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        is AiTaskState.Success -> {
                            Spacer(modifier = Modifier.height(12.dp))
                            Surface(
                                color = EmeraldSuccess.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = aiTaskState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = EmeraldSuccess,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        AiTaskState.Idle -> Unit
                    }
                }
            }
        }

        // 2. Saved Routes Selector
        if (routesState is UiState.Loading) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        } else if (routesState is UiState.Error) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.15f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = routesState.message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else if (routes.isEmpty()) {
            item {
                EmptyRoutesPlaceholder(onUploadPhotos = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                })
            }
        } else {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(routes, key = { it.id }) { route ->
                        val isSelected = route.id == activeRoute?.id
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectRoute(route.id) },
                            label = {
                                Text(
                                    text = route.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SignalAmber.copy(alpha = 0.22f),
                                selectedLabelColor = SignalAmber
                            ),
                            modifier = Modifier.testTag("route_chip_${route.id}")
                        )
                    }
                }
            }

            if (activeRoute != null) {
                item {
                    ActiveRouteSummaryCard(
                        route = activeRoute,
                        stops = stops,
                        onOptimize = { onOptimizeRoute(activeRoute, stops) },
                        onSwitchMode = { mode -> onSwitchOptimizationMode(activeRoute, mode) },
                        onOpen3DMap = { onOpenMapForStop(null) },
                        onDeleteRoute = { onDeleteRoute(activeRoute.id) }
                    )
                }

                items(orderedStops, key = { it.id }) { stop ->
                    val displayIndex = if (activeRoute.optimizationModeEnum == OptimizationMode.OPTIMIZED_FASTEST) {
                        stop.optimizedOrder.toInt() + 1
                    } else {
                        stop.originalOrder.toInt() + 1
                    }
                    StopListCard(
                        sequenceNumber = displayIndex,
                        stop = stop,
                        onToggleCompleted = { onToggleStopCompleted(activeRoute, stop, stops) },
                        onInspectOnMap = { onOpenMapForStop(stop.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveRouteSummaryCard(
    route: RouteRecord,
    stops: List<RouteStop>,
    onOptimize: () -> Unit,
    onSwitchMode: (OptimizationMode) -> Unit,
    onOpen3DMap: () -> Unit,
    onDeleteRoute: () -> Unit
) {
    val isOptimized = route.optimizationModeEnum == OptimizationMode.OPTIMIZED_FASTEST
    val savedMiles = ((route.originalDistanceMiles - route.optimizedDistanceMiles) * 10.0).toInt() / 10.0
    val savedMins = (route.originalMinutes - route.optimizedMinutes).coerceAtLeast(0L)
    val completed = stops.count { it.completed }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = route.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$completed / ${stops.size} stops delivered • ${route.sourceTypeEnum.name} (${route.pageCount}p)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDeleteRoute,
                    modifier = Modifier.testTag("delete_route_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete route",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (route.rawHeaderNotes.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = SignalAmber.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = "Header gate codes and notes",
                            tint = SignalAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = route.rawHeaderNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Speed & Distance Comparison Banner
            Surface(
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (isOptimized) "FASTEST SEQUENCE" else "ORIGINAL SHEET ORDER",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isOptimized) RouteCyan else SignalAmber
                        )
                        Text(
                            text = if (isOptimized) {
                                "${route.optimizedDistanceMiles} mi • ~${route.optimizedMinutes} min"
                            } else {
                                "${route.originalDistanceMiles} mi • ~${route.originalMinutes} min"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (savedMiles > 0.0 || savedMins > 0L) {
                        Surface(
                            color = EmeraldSuccess.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "Saves $savedMiles mi / $savedMins min",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldSuccess,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = isOptimized,
                    onClick = { onSwitchMode(OptimizationMode.OPTIMIZED_FASTEST) },
                    label = { Text("Fastest Order") },
                    modifier = Modifier.testTag("mode_fastest_chip")
                )
                FilterChip(
                    selected = !isOptimized,
                    onClick = { onSwitchMode(OptimizationMode.ORIGINAL) },
                    label = { Text("Sheet Order") },
                    modifier = Modifier.testTag("mode_original_chip")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOptimize,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("reoptimize_route_button")
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Optimize")
                }

                Button(
                    onClick = onOpen3DMap,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RouteCyan,
                        contentColor = Color(0xFF001F29)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("open_3d_map_button")
                ) {
                    Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("3D Map", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun StopListCard(
    sequenceNumber: Int,
    stop: RouteStop,
    onToggleCompleted: () -> Unit,
    onInspectOnMap: () -> Unit
) {
    val dirIcon: ImageVector = when (stop.approachDirectionEnum) {
        ApproachDirection.LEFT -> Icons.Rounded.TurnLeft
        ApproachDirection.RIGHT -> Icons.Rounded.TurnRight
        ApproachDirection.VEER_LEFT -> Icons.Rounded.TurnSlightLeft
        ApproachDirection.VEER_RIGHT -> Icons.Rounded.TurnSlightRight
        ApproachDirection.MERGE -> Icons.Rounded.Merge
        ApproachDirection.START -> Icons.Rounded.Flag
        ApproachDirection.STRAIGHT -> Icons.Rounded.Straight
    }

    val accentColor = when {
        stop.completed -> EmeraldSuccess
        stop.confidenceEnum == StopConfidence.NEEDS_REVIEW -> SignalAmber
        else -> RouteCyan
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (stop.completed) {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspectOnMap)
            .testTag("stop_card_${stop.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accentColor.copy(alpha = 0.18f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "$sequenceNumber",
                        style = MaterialTheme.typography.titleSmall,
                        color = accentColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = dirIcon,
                        contentDescription = stop.approachDirection,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stop.streetName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (stop.shorthandCode.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = stop.shorthandCode,
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalAmber,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = stop.turnInstruction,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = stop.rawLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(top = 3.dp)
                )

                if (stop.gateCode.isNotBlank() || stop.deliveryNote.isNotBlank() ||
                    stop.prdCount > 0 || stop.srvCount > 0 || stop.drwCount > 0
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (stop.gateCode.isNotBlank()) {
                            Surface(
                                color = SignalAmber.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "Gate ${stop.gateCode}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalAmber,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (stop.prdCount > 0 || stop.srvCount > 0 || stop.drwCount > 0) {
                            Text(
                                text = "PRD ${stop.prdCount} · SRV ${stop.srvCount} · DRW ${stop.drwCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (stop.deliveryNote.isNotBlank()) {
                        Text(
                            text = stop.deliveryNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = RouteCyan,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }

            IconButton(
                onClick = onToggleCompleted,
                modifier = Modifier.testTag("toggle_stop_done_${stop.id}")
            ) {
                Icon(
                    imageVector = if (stop.completed) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (stop.completed) "Mark not delivered" else "Mark delivered",
                    tint = if (stop.completed) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyRoutesPlaceholder(onUploadPhotos: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_dispatch_hero),
                contentDescription = "Empty route dispatch map",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(14.dp))
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "No Routes Decoded Yet",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Upload a photo or PDF of your newspaper delivery list. Gemini will decode every turn, extract gate codes, and plot an optimized 3D route.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))
            FilledTonalButton(
                onClick = onUploadPhotos,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("empty_upload_photos_button")
            ) {
                Text("Select Route Sheet Photo")
            }
        }
    }
}
