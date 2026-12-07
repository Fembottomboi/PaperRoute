package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GEMINI_VOICES
import com.example.ai.GeminiAudioPlayer
import com.example.ai.RouteAiService
import com.example.ai.describeAiError
import com.example.data.model.LanguageRule
import com.example.data.model.MessageRole
import com.example.data.model.OptimizationMode
import com.example.data.model.RouteRecord
import com.example.data.model.RouteSourceType
import com.example.data.model.RouteStop
import com.example.data.model.RuleSource
import com.example.data.model.TrainerMessage
import com.example.data.model.TurnBehavior
import com.example.data.repository.RouteRepository
import com.example.domain.CarrierLocation
import com.example.domain.GeocodingAndOptimizer
import com.example.domain.ImportedSheetPage
import com.example.domain.LocationTracker
import com.example.domain.MediaPageLoader
import com.example.domain.StreetRouteGeometryService
import com.example.domain.StreetRouteResult
import com.example.ui.state.AiTaskState
import com.example.ui.state.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "PressRouteVM"
private const val STOP_TIMEOUT_MS = 5000L

class PressRouteViewModel(
    private val repository: RouteRepository,
    private val aiService: RouteAiService,
    private val currentUserId: String,
    private val appContext: Context
) : ViewModel() {

    private val prefs = appContext.getSharedPreferences("pressroute_prefs", Context.MODE_PRIVATE)
    private val locationTracker = LocationTracker(appContext)
    private val audioPlayer = GeminiAudioPlayer()
    private var locationJob: Job? = null
    private var decodeJob: Job? = null
    private var cancelRequestedJob: Job? = null
    private var ttsJob: Job? = null
    private var streetRouteJob: Job? = null
    private var activeStreetFetchKey: String? = null
    private val streetRouteCache = mutableMapOf<String, StreetRouteResult>()

    val routesState: StateFlow<UiState<List<RouteRecord>>> = repository.observeRoutes(currentUserId)
        .map<List<RouteRecord>, UiState<List<RouteRecord>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing routes", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load routes"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    private val _selectedRouteId = MutableStateFlow<String?>(null)
    val selectedRouteId: StateFlow<String?> = _selectedRouteId.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val stopsState: StateFlow<UiState<List<RouteStop>>> = _selectedRouteId
        .flatMapLatest { routeId ->
            if (routeId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeStops(currentUserId, routeId)
                    .map<List<RouteStop>, UiState<List<RouteStop>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing stops", rootError)
                        emit(UiState.Error(rootError.message ?: "Failed to load stops"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Success(emptyList())
        )

    val rulesState: StateFlow<UiState<List<LanguageRule>>> = repository.observeLanguageRules(currentUserId)
        .map<List<LanguageRule>, UiState<List<LanguageRule>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing language rules", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load language rules"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val trainerMessagesState: StateFlow<UiState<List<TrainerMessage>>> =
        repository.observeTrainerMessages(currentUserId)
            .map<List<TrainerMessage>, UiState<List<TrainerMessage>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing trainer messages", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load trainer messages"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    private val _stagedPages = MutableStateFlow<List<ImportedSheetPage>>(emptyList())
    val stagedPages: StateFlow<List<ImportedSheetPage>> = _stagedPages.asStateFlow()

    private val _stagedSourceType = MutableStateFlow(RouteSourceType.PHOTOS)
    val stagedSourceType: StateFlow<RouteSourceType> = _stagedSourceType.asStateFlow()

    private val _regionHint = MutableStateFlow("")
    val regionHint: StateFlow<String> = _regionHint.asStateFlow()

    private val _aiTaskState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val aiTaskState: StateFlow<AiTaskState> = _aiTaskState.asStateFlow()

    private val _trainerBusy = MutableStateFlow(false)
    val trainerBusy: StateFlow<Boolean> = _trainerBusy.asStateFlow()

    private val _selectedStopId = MutableStateFlow<String?>(null)
    val selectedStopId: StateFlow<String?> = _selectedStopId.asStateFlow()

    private val _gpsEnabled = MutableStateFlow(false)
    val gpsEnabled: StateFlow<Boolean> = _gpsEnabled.asStateFlow()

    private val _carrierLocation = MutableStateFlow<CarrierLocation?>(null)
    val carrierLocation: StateFlow<CarrierLocation?> = _carrierLocation.asStateFlow()

    private val _statusNotice = MutableStateFlow<String?>(null)
    val statusNotice: StateFlow<String?> = _statusNotice.asStateFlow()

    private val _optimizedStreetOverlay = MutableStateFlow<StreetRouteResult?>(null)
    val optimizedStreetOverlay: StateFlow<StreetRouteResult?> = _optimizedStreetOverlay.asStateFlow()

    private val _sheetStreetOverlay = MutableStateFlow<StreetRouteResult?>(null)
    val sheetStreetOverlay: StateFlow<StreetRouteResult?> = _sheetStreetOverlay.asStateFlow()

    private val _isLoadingStreetOverlay = MutableStateFlow(false)
    val isLoadingStreetOverlay: StateFlow<Boolean> = _isLoadingStreetOverlay.asStateFlow()

    private val _selectedVoice = MutableStateFlow(
        prefs.getString("gemini_voice", GEMINI_VOICES.first().first) ?: GEMINI_VOICES.first().first
    )
    val selectedVoice: StateFlow<String> = _selectedVoice.asStateFlow()

    private val _autoSpeakReplies = MutableStateFlow(
        prefs.getBoolean("auto_speak_replies", true)
    )
    val autoSpeakReplies: StateFlow<Boolean> = _autoSpeakReplies.asStateFlow()

    private val _ttsLoadingMessageId = MutableStateFlow<String?>(null)
    val ttsLoadingMessageId: StateFlow<String?> = _ttsLoadingMessageId.asStateFlow()

    private val _playingMessageId = MutableStateFlow<String?>(null)
    val playingMessageId: StateFlow<String?> = _playingMessageId.asStateFlow()

    fun selectRoute(routeId: String) {
        if (_selectedRouteId.value != routeId) {
            _selectedRouteId.value = routeId
            _selectedStopId.value = null
        }
    }

    fun ensureRouteSelected(routes: List<RouteRecord>) {
        val current = _selectedRouteId.value
        if (routes.isNotEmpty() && (current == null || routes.none { it.id == current })) {
            _selectedRouteId.value = routes.first().id
        } else if (routes.isEmpty()) {
            _selectedRouteId.value = null
        }
    }

    fun selectStop(stopId: String?) {
        _selectedStopId.value = stopId
    }

    fun updateRegionHint(value: String) {
        _regionHint.value = value
    }

    fun clearStatusNotice() {
        _statusNotice.value = null
    }

    fun clearAiTaskState() {
        _aiTaskState.value = AiTaskState.Idle
    }

    private fun cancelActiveDecodeJob() {
        val active = decodeJob
        if (active != null) {
            cancelRequestedJob = active
            active.cancel()
        }
        decodeJob = null
    }

    fun cancelDecodeAndOptimize(clearStaged: Boolean) {
        cancelActiveDecodeJob()
        _aiTaskState.value = AiTaskState.Idle
        if (clearStaged) {
            _stagedPages.value = emptyList()
            _statusNotice.value = "Canceled decoding. Upload new route photos or a PDF."
        } else {
            _statusNotice.value = "Canceled route decoding."
        }
    }

    fun importPhotoUris(uris: List<Uri>, append: Boolean = false) {
        if (uris.isEmpty()) return
        cancelActiveDecodeJob()
        viewModelScope.launch {
            val existing = if (append) _stagedPages.value else emptyList()
            val remainingSlots = (MediaPageLoader.MAX_PAGES - existing.size).coerceAtLeast(0)
            if (remainingSlots == 0) {
                _statusNotice.value = "Maximum of ${MediaPageLoader.MAX_PAGES} pages already staged."
                return@launch
            }
            val urisToLoad = uris.take(remainingSlots)
            _aiTaskState.value = AiTaskState.Running("Loading ${urisToLoad.size} route photo(s)...")
            try {
                val loaded = MediaPageLoader.loadPhotos(appContext, urisToLoad)
                if (loaded.isEmpty()) {
                    _aiTaskState.value = AiTaskState.Error("Could not read selected images.")
                } else {
                    val combined = (existing + loaded).take(MediaPageLoader.MAX_PAGES).mapIndexed { idx, page ->
                        if (append && page.label.startsWith("Photo ")) {
                            page.copy(label = "Photo ${idx + 1}")
                        } else {
                            page
                        }
                    }
                    _stagedPages.value = combined
                    _stagedSourceType.value = RouteSourceType.PHOTOS
                    _aiTaskState.value = AiTaskState.Idle
                    if (uris.size > remainingSlots) {
                        _statusNotice.value = "Added ${loaded.size} photo(s) (max ${MediaPageLoader.MAX_PAGES} per batch)."
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load photo URIs", e)
                _aiTaskState.value = AiTaskState.Error(e.localizedMessage ?: "Failed to load photos.")
            }
        }
    }

    fun importPdfUri(uri: Uri) {
        cancelActiveDecodeJob()
        viewModelScope.launch {
            _aiTaskState.value = AiTaskState.Running("Rendering PDF route pages...")
            try {
                val pages = MediaPageLoader.loadPdfPages(appContext, uri)
                if (pages.isEmpty()) {
                    _aiTaskState.value = AiTaskState.Error("No pages could be rendered from this PDF.")
                } else {
                    _stagedPages.value = pages
                    _stagedSourceType.value = RouteSourceType.PDF
                    _aiTaskState.value = AiTaskState.Idle
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to render PDF URI", e)
                _aiTaskState.value = AiTaskState.Error(e.localizedMessage ?: "Failed to read PDF.")
            }
        }
    }

    fun clearStagedPages() {
        _stagedPages.value = emptyList()
    }

    fun rotateStagedPage(index: Int) {
        val current = _stagedPages.value
        if (index !in current.indices) return
        _stagedPages.value = current.mapIndexed { idx, page ->
            if (idx == index) page.copy(bitmap = MediaPageLoader.rotateBitmap90(page.bitmap)) else page
        }
    }

    fun rotateAllStagedPages() {
        val current = _stagedPages.value
        if (current.isEmpty()) return
        _stagedPages.value = current.map { page ->
            page.copy(bitmap = MediaPageLoader.rotateBitmap90(page.bitmap))
        }
    }

    fun decodeStagedRoute(onRouteCreated: () -> Unit = {}) {
        val pages = _stagedPages.value
        if (pages.isEmpty()) {
            _aiTaskState.value = AiTaskState.Error("Upload route photos or a PDF first.")
            return
        }
        val activeRules = (rulesState.value as? UiState.Success)?.data ?: emptyList()
        val hint = _regionHint.value.trim()
        val sourceType = _stagedSourceType.value

        cancelActiveDecodeJob()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            var routeCreatedSuccessfully = false
            try {
                _aiTaskState.value = AiTaskState.Running("Decoding ${pages.size} sheet page(s) with Gemini AI...")
                val decoded = aiService.decodeRoutePages(
                    pages = pages.map { it.bitmap },
                    rules = activeRules,
                    regionHint = hint,
                    onProgress = { progressMsg ->
                        if (decodeJob === currentJob) {
                            _aiTaskState.value = AiTaskState.Running(progressMsg)
                        }
                    }
                )
                if (decoded.stops.isEmpty()) {
                    _aiTaskState.value = AiTaskState.Error(
                        "No stops were detected on those pages. Try a sharper photo or teach the AI your sheet format."
                    )
                    return@launch
                }

                _aiTaskState.value = AiTaskState.Running("Geocoding ${decoded.stops.size} stops & optimizing route...")
                val loc = _carrierLocation.value
                val effectiveRegion = hint.ifBlank { decoded.detectedRegion }
                val placedStops = GeocodingAndOptimizer.geocodeAndPlaceStops(
                    context = appContext,
                    stops = decoded.stops,
                    regionHint = effectiveRegion,
                    anchorLat = loc?.latitude,
                    anchorLng = loc?.longitude
                )

                val optimization = withContext(Dispatchers.Default) {
                    GeocodingAndOptimizer.optimizeForShortestDistanceAndTime(placedStops)
                }
                val routeRecord = RouteRecord(
                    userId = currentUserId,
                    title = decoded.routeTitle,
                    regionHint = effectiveRegion,
                    rawHeaderNotes = decoded.headerNotes,
                    sourceType = sourceType.name,
                    pageCount = pages.size.toLong(),
                    optimizationMode = OptimizationMode.OPTIMIZED_FASTEST.name,
                    originalDistanceMiles = optimization.originalDistanceMiles,
                    optimizedDistanceMiles = optimization.optimizedDistanceMiles,
                    originalMinutes = optimization.originalMinutes,
                    optimizedMinutes = optimization.optimizedMinutes,
                    stopCount = optimization.updatedStops.size.toLong(),
                    completedCount = 0L
                )

                _aiTaskState.value = AiTaskState.Running("Saving ${optimization.updatedStops.size} stops to your account...")
                val saveResult = repository.saveDecodedRouteWithStops(
                    userId = currentUserId,
                    route = routeRecord,
                    stops = optimization.updatedStops
                )
                saveResult.fold(
                    onSuccess = { newRouteId ->
                        _stagedPages.value = emptyList()
                        _selectedRouteId.value = newRouteId
                        _selectedStopId.value = null
                        _aiTaskState.value = AiTaskState.Running("Tracing optimized route along streets...")
                        val optimizedOrdered = optimization.updatedStops.sortedBy { it.optimizedOrder }
                        val streetResult = runCatching {
                            StreetRouteGeometryService.fetchStreetRoute(
                                routeId = newRouteId,
                                optimizationModeName = OptimizationMode.OPTIMIZED_FASTEST.name,
                                orderedStops = optimizedOrdered
                            )
                        }.getOrNull()
                        if (streetResult != null && streetResult.snappedLegCount > 0) {
                            val key = "$newRouteId|${OptimizationMode.OPTIMIZED_FASTEST.name}|${streetResult.coordSignature}"
                            streetRouteCache[key] = streetResult
                            _optimizedStreetOverlay.value = streetResult
                        }
                        val failedNote = if (decoded.failedPageNumbers.isNotEmpty()) {
                            " (page ${decoded.failedPageNumbers.joinToString(", ")} skipped after timeout)"
                        } else {
                            ""
                        }
                        _aiTaskState.value = AiTaskState.Success(
                            "Decoded ${optimization.updatedStops.size} stops (${optimization.optimizedDistanceMiles} mi)$failedNote"
                        )
                        if (decoded.failedPageNumbers.isNotEmpty()) {
                            _statusNotice.value = "Page(s) ${decoded.failedPageNumbers.joinToString(", ")} timed out; other pages decoded."
                        }
                        routeCreatedSuccessfully = true
                    },
                    onFailure = { err ->
                        _aiTaskState.value = AiTaskState.Error(
                            err.localizedMessage ?: "Failed to save decoded route."
                        )
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "Route decode timed out", e)
                _aiTaskState.value = AiTaskState.Error(
                    "AI decoding timed out before finishing. Try 1 clearer photo at a time or tap Decode & Optimize again."
                )
            } catch (e: CancellationException) {
                val userCancelled = cancelRequestedJob === currentJob
                if (userCancelled) {
                    if (_aiTaskState.value is AiTaskState.Running) {
                        _aiTaskState.value = AiTaskState.Idle
                    }
                    throw e
                }
                Log.w(TAG, "Route decode interrupted unexpectedly", e)
                if (_aiTaskState.value is AiTaskState.Running) {
                    _aiTaskState.value = AiTaskState.Error(
                        "Route decoding was interrupted before finishing. Please tap Decode & Optimize again."
                    )
                }
                if (!coroutineContext.isActive) {
                    throw e
                }
            } catch (e: Exception) {
                val detail = describeAiError(e)
                Log.e(TAG, "Route decode failed: $detail", e)
                _aiTaskState.value = AiTaskState.Error(detail)
            } finally {
                if (cancelRequestedJob === currentJob) {
                    cancelRequestedJob = null
                }
                if (decodeJob === currentJob) {
                    decodeJob = null
                }
            }
            if (routeCreatedSuccessfully) {
                runCatching { onRouteCreated() }
                    .onFailure { err -> Log.w(TAG, "Post-decode navigation callback failed", err) }
            }
        }
        decodeJob = job
        job.start()
    }

    fun optimizeActiveRoute(route: RouteRecord, stops: List<RouteStop>) {
        if (stops.isEmpty()) return
        cancelActiveDecodeJob()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            _aiTaskState.value = AiTaskState.Running("Recalculating shortest driving order...")
            try {
                val loc = _carrierLocation.value
                val needsGeocode = stops.any { !it.geocoded || (it.latitude == 0.0 && it.longitude == 0.0) }
                val placed = if (needsGeocode) {
                    GeocodingAndOptimizer.geocodeAndPlaceStops(
                        context = appContext,
                        stops = stops,
                        regionHint = route.regionHint,
                        anchorLat = loc?.latitude,
                        anchorLng = loc?.longitude
                    )
                } else {
                    stops
                }
                val opt = withContext(Dispatchers.Default) {
                    GeocodingAndOptimizer.optimizeForShortestDistanceAndTime(placed)
                }
                repository.applyOptimizedOrder(
                    userId = currentUserId,
                    routeId = route.id,
                    mode = OptimizationMode.OPTIMIZED_FASTEST,
                    stopsWithNewOrder = opt.updatedStops,
                    originalDistanceMiles = opt.originalDistanceMiles,
                    optimizedDistanceMiles = opt.optimizedDistanceMiles,
                    originalMinutes = opt.originalMinutes,
                    optimizedMinutes = opt.optimizedMinutes
                ).fold(
                    onSuccess = {
                        _aiTaskState.value = AiTaskState.Running("Tracing optimized route along streets...")
                        val optimizedOrdered = opt.updatedStops.sortedBy { it.optimizedOrder }
                        val streetResult = runCatching {
                            StreetRouteGeometryService.fetchStreetRoute(
                                routeId = route.id,
                                optimizationModeName = OptimizationMode.OPTIMIZED_FASTEST.name,
                                orderedStops = optimizedOrdered
                            )
                        }.getOrNull()
                        if (streetResult != null && streetResult.snappedLegCount > 0) {
                            val key = "${route.id}|${OptimizationMode.OPTIMIZED_FASTEST.name}|${streetResult.coordSignature}"
                            streetRouteCache[key] = streetResult
                            _optimizedStreetOverlay.value = streetResult
                        }
                        val savedMi = ((opt.originalDistanceMiles - opt.optimizedDistanceMiles) * 10.0).toInt() / 10.0
                        _aiTaskState.value = AiTaskState.Success(
                            if (savedMi > 0.0) "Optimized! Saved $savedMi mi" else "Fastest route sequence active"
                        )
                    },
                    onFailure = { err ->
                        _aiTaskState.value = AiTaskState.Error(err.localizedMessage ?: "Failed to save optimization.")
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "Optimize timed out", e)
                _aiTaskState.value = AiTaskState.Error("Route optimization timed out. Please try again.")
            } catch (e: CancellationException) {
                val userCancelled = cancelRequestedJob === currentJob
                if (userCancelled) {
                    if (_aiTaskState.value is AiTaskState.Running) {
                        _aiTaskState.value = AiTaskState.Idle
                    }
                    throw e
                }
                Log.w(TAG, "Optimize interrupted unexpectedly", e)
                if (_aiTaskState.value is AiTaskState.Running) {
                    _aiTaskState.value = AiTaskState.Error("Route optimization was interrupted. Please try again.")
                }
                if (!coroutineContext.isActive) {
                    throw e
                }
            } catch (e: Exception) {
                val detail = describeAiError(e)
                Log.e(TAG, "Optimize failed: $detail", e)
                _aiTaskState.value = AiTaskState.Error(detail)
            } finally {
                if (cancelRequestedJob === currentJob) {
                    cancelRequestedJob = null
                }
                if (decodeJob === currentJob) {
                    decodeJob = null
                }
            }
        }
        decodeJob = job
        job.start()
    }

    fun realignStopsToMap(route: RouteRecord, stops: List<RouteStop>, regionOverride: String = "") {
        if (stops.isEmpty()) return
        cancelActiveDecodeJob()
        val effectiveRegion = regionOverride.trim().ifBlank { route.regionHint }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            _statusNotice.value = "Snapping ${stops.size} stops to real streets..."
            try {
                val loc = _carrierLocation.value
                val placed = GeocodingAndOptimizer.geocodeAndPlaceStops(
                    context = appContext,
                    stops = stops,
                    regionHint = effectiveRegion,
                    anchorLat = loc?.latitude,
                    anchorLng = loc?.longitude
                )
                val opt = withContext(Dispatchers.Default) {
                    GeocodingAndOptimizer.optimizeForShortestDistanceAndTime(placed)
                }
                repository.applyOptimizedOrder(
                    userId = currentUserId,
                    routeId = route.id,
                    mode = route.optimizationModeEnum,
                    stopsWithNewOrder = opt.updatedStops,
                    originalDistanceMiles = opt.originalDistanceMiles,
                    optimizedDistanceMiles = opt.optimizedDistanceMiles,
                    originalMinutes = opt.originalMinutes,
                    optimizedMinutes = opt.optimizedMinutes
                ).fold(
                    onSuccess = {
                        val ordered = if (route.optimizationModeEnum == OptimizationMode.OPTIMIZED_FASTEST) {
                            opt.updatedStops.sortedBy { it.optimizedOrder }
                        } else {
                            opt.updatedStops.sortedBy { it.originalOrder }
                        }
                        val streetResult = runCatching {
                            StreetRouteGeometryService.fetchStreetRoute(
                                routeId = route.id,
                                optimizationModeName = route.optimizationModeEnum.name,
                                orderedStops = ordered
                            )
                        }.getOrNull()
                        if (streetResult != null && streetResult.snappedLegCount > 0) {
                            val key = "${route.id}|${route.optimizationModeEnum.name}|${streetResult.coordSignature}"
                            streetRouteCache[key] = streetResult
                            if (route.optimizationModeEnum == OptimizationMode.OPTIMIZED_FASTEST) {
                                _optimizedStreetOverlay.value = streetResult
                            } else {
                                _sheetStreetOverlay.value = streetResult
                            }
                        }
                        val snapped = opt.updatedStops.count { it.geocoded }
                        _statusNotice.value = "Snapped $snapped/${opt.updatedStops.size} stops to real street coordinates."
                    },
                    onFailure = { err ->
                        _statusNotice.value = err.localizedMessage ?: "Failed to save updated map coordinates."
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Map pin re-alignment failed", e)
                _statusNotice.value = e.localizedMessage ?: "Failed to re-align stops."
            } finally {
                if (decodeJob === currentJob) {
                    decodeJob = null
                }
            }
        }
        decodeJob = job
        job.start()
    }

    fun ensureStreetRouteOverlay(
        route: RouteRecord,
        stops: List<RouteStop>,
        includeBothModes: Boolean = false
    ) {
        if (stops.size < 2) {
            _optimizedStreetOverlay.value = null
            _sheetStreetOverlay.value = null
            _isLoadingStreetOverlay.value = false
            return
        }

        val modesToFetch = if (includeBothModes) {
            listOf(OptimizationMode.OPTIMIZED_FASTEST, OptimizationMode.ORIGINAL)
        } else {
            listOf(route.optimizationModeEnum)
        }

        val orderedByMode = modesToFetch.associateWith { mode ->
            if (mode == OptimizationMode.OPTIMIZED_FASTEST) {
                stops.sortedBy { it.optimizedOrder }
            } else {
                stops.sortedBy { it.originalOrder }
            }
        }

        val missingModes = mutableListOf<OptimizationMode>()
        modesToFetch.forEach { mode ->
            val ordered = orderedByMode.getValue(mode)
            val sig = StreetRouteGeometryService.computeCoordSignature(ordered)
            val key = "${route.id}|${mode.name}|$sig"
            val cached = streetRouteCache[key]?.takeIf { it.snappedLegCount > 0 }
            if (cached != null) {
                if (mode == OptimizationMode.OPTIMIZED_FASTEST) {
                    _optimizedStreetOverlay.value = cached
                } else {
                    _sheetStreetOverlay.value = cached
                }
            } else {
                missingModes.add(mode)
            }
        }

        if (missingModes.isEmpty()) {
            _isLoadingStreetOverlay.value = false
            return
        }

        val requestKey = missingModes.joinToString("&") { mode ->
            val ordered = orderedByMode.getValue(mode)
            "${route.id}|${mode.name}|${StreetRouteGeometryService.computeCoordSignature(ordered)}"
        }

        if (activeStreetFetchKey == requestKey && streetRouteJob?.isActive == true) {
            return
        }

        streetRouteJob?.cancel()
        activeStreetFetchKey = requestKey
        streetRouteJob = viewModelScope.launch {
            _isLoadingStreetOverlay.value = true
            try {
                missingModes.forEach { mode ->
                    val ordered = orderedByMode.getValue(mode)
                    val sig = StreetRouteGeometryService.computeCoordSignature(ordered)
                    val cacheKey = "${route.id}|${mode.name}|$sig"
                    val result = StreetRouteGeometryService.fetchStreetRoute(
                        routeId = route.id,
                        optimizationModeName = mode.name,
                        orderedStops = ordered
                    )
                    if (result.snappedLegCount > 0) {
                        streetRouteCache[cacheKey] = result
                    }
                    if (activeStreetFetchKey == requestKey) {
                        if (mode == OptimizationMode.OPTIMIZED_FASTEST) {
                            _optimizedStreetOverlay.value = result
                        } else {
                            _sheetStreetOverlay.value = result
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Street overlay fetch failed", e)
            } finally {
                if (activeStreetFetchKey == requestKey) {
                    _isLoadingStreetOverlay.value = false
                }
            }
        }
    }

    fun switchOptimizationMode(route: RouteRecord, mode: OptimizationMode) {
        viewModelScope.launch {
            repository.setOptimizationMode(currentUserId, route.id, mode).onFailure { err ->
                _statusNotice.value = err.localizedMessage ?: "Could not switch route mode"
            }
        }
    }

    fun toggleStopCompleted(route: RouteRecord, stop: RouteStop, allStops: List<RouteStop>) {
        viewModelScope.launch {
            val newCompleted = !stop.completed
            val newCount = allStops.count { if (it.id == stop.id) newCompleted else it.completed }.toLong()
            repository.toggleStopCompleted(
                userId = currentUserId,
                routeId = route.id,
                stopId = stop.id,
                completed = newCompleted,
                newCompletedCount = newCount
            ).onFailure { err ->
                _statusNotice.value = err.localizedMessage ?: "Could not update stop status"
            }
        }
    }

    fun deleteRoute(routeId: String) {
        viewModelScope.launch {
            repository.deleteRouteWithStops(currentUserId, routeId).fold(
                onSuccess = {
                    if (_selectedRouteId.value == routeId) {
                        _selectedRouteId.value = null
                        _selectedStopId.value = null
                    }
                    _statusNotice.value = "Route deleted"
                },
                onFailure = { err ->
                    _statusNotice.value = err.localizedMessage ?: "Failed to delete route"
                }
            )
        }
    }

    fun saveManualRule(
        token: String,
        meaning: String,
        behavior: TurnBehavior,
        exampleLine: String
    ) {
        viewModelScope.launch {
            val rule = LanguageRule(
                userId = currentUserId,
                token = token.trim(),
                meaning = meaning.trim(),
                turnBehavior = behavior.name,
                exampleLine = exampleLine.trim(),
                source = RuleSource.USER_MANUAL.name
            )
            repository.saveLanguageRule(currentUserId, rule).fold(
                onSuccess = { _statusNotice.value = "Saved rule '${rule.token}'" },
                onFailure = { err -> _statusNotice.value = err.localizedMessage ?: "Failed to save rule" }
            )
        }
    }

    fun updateExistingRule(
        ruleId: String,
        token: String,
        meaning: String,
        behavior: TurnBehavior,
        exampleLine: String
    ) {
        viewModelScope.launch {
            repository.updateLanguageRule(
                userId = currentUserId,
                ruleId = ruleId,
                token = token,
                meaning = meaning,
                turnBehavior = behavior,
                exampleLine = exampleLine
            ).fold(
                onSuccess = { _statusNotice.value = "Updated rule '$token'" },
                onFailure = { err -> _statusNotice.value = err.localizedMessage ?: "Failed to update rule" }
            )
        }
    }

    fun deleteRule(ruleId: String) {
        viewModelScope.launch {
            repository.deleteLanguageRule(currentUserId, ruleId).onFailure { err ->
                _statusNotice.value = err.localizedMessage ?: "Failed to delete rule"
            }
        }
    }

    fun seedCommonShorthandRules() {
        viewModelScope.launch {
            repository.seedStarterShorthandRules(currentUserId).fold(
                onSuccess = { _statusNotice.value = "Loaded common carrier shorthand rules" },
                onFailure = { err -> _statusNotice.value = err.localizedMessage ?: "Failed to seed rules" }
            )
        }
    }

    fun selectGeminiVoice(voiceName: String) {
        _selectedVoice.value = voiceName
        prefs.edit().putString("gemini_voice", voiceName).apply()
        _statusNotice.value = "Gemini Coach voice set to $voiceName"
    }

    fun previewGeminiVoice(voiceName: String) {
        speakTextInternal(
            messageId = "__preview_$voiceName",
            text = "Hi carrier, I'm $voiceName. Ready to help teach your route rules.",
            voiceName = voiceName
        )
    }

    fun setAutoSpeakReplies(enabled: Boolean) {
        _autoSpeakReplies.value = enabled
        prefs.edit().putBoolean("auto_speak_replies", enabled).apply()
        if (!enabled) {
            stopSpeaking()
        }
    }

    fun speakMessage(messageId: String, text: String) {
        if (_playingMessageId.value == messageId || _ttsLoadingMessageId.value == messageId) {
            stopSpeaking()
            return
        }
        speakTextInternal(
            messageId = messageId,
            text = text,
            voiceName = _selectedVoice.value
        )
    }

    private fun speakTextInternal(messageId: String, text: String, voiceName: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        stopSpeaking()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            _ttsLoadingMessageId.value = messageId
            try {
                val audio = aiService.generateCoachVoiceAudio(clean, voiceName)
                if (ttsJob !== currentJob) return@launch
                _ttsLoadingMessageId.value = null
                _playingMessageId.value = messageId
                audioPlayer.playPcmAudio(audio.audioBytes, audio.mimeType)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val detail = describeAiError(e)
                Log.e(TAG, "Gemini TTS failed: $detail", e)
                _statusNotice.value = "Gemini voice unavailable: $detail"
            } finally {
                if (_ttsLoadingMessageId.value == messageId) {
                    _ttsLoadingMessageId.value = null
                }
                if (_playingMessageId.value == messageId) {
                    _playingMessageId.value = null
                }
                if (ttsJob === currentJob) {
                    ttsJob = null
                }
            }
        }
        ttsJob = job
        job.start()
    }

    fun stopSpeaking() {
        ttsJob?.cancel()
        ttsJob = null
        audioPlayer.stop()
        _ttsLoadingMessageId.value = null
        _playingMessageId.value = null
    }

    fun sendTrainerMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _trainerBusy.value) return
        val currentRules = (rulesState.value as? UiState.Success)?.data ?: emptyList()
        val history = (trainerMessagesState.value as? UiState.Success)?.data ?: emptyList()
        val activeRoute = (routesState.value as? UiState.Success)?.data?.firstOrNull {
            it.id == _selectedRouteId.value
        }
        val activeStops = (stopsState.value as? UiState.Success)?.data ?: emptyList()
        val activeSummary = if (activeRoute != null) {
            "Route '${activeRoute.title}' (${activeStops.size} stops). Sample lines: " +
                activeStops.take(6).joinToString(" | ") { it.rawLine }
        } else {
            ""
        }

        viewModelScope.launch {
            _trainerBusy.value = true
            try {
                repository.addTrainerMessage(
                    currentUserId,
                    TrainerMessage(
                        userId = currentUserId,
                        role = MessageRole.USER.name,
                        text = trimmed,
                        ruleApplied = false
                    )
                )

                val aiReply = aiService.sendTrainerFeedback(
                    userMessage = trimmed,
                    history = history,
                    currentRules = currentRules,
                    activeRouteSummary = activeSummary
                )

                val saveMsgResult = repository.addTrainerMessage(
                    currentUserId,
                    TrainerMessage(
                        userId = currentUserId,
                        role = MessageRole.MODEL.name,
                        text = aiReply.replyText,
                        proposedRuleToken = aiReply.proposedToken,
                        proposedRuleMeaning = aiReply.proposedMeaning,
                        proposedRuleBehavior = aiReply.proposedBehavior,
                        proposedRuleExample = aiReply.proposedExample,
                        ruleApplied = false
                    )
                )
                if (_autoSpeakReplies.value) {
                    val savedId = saveMsgResult.getOrNull() ?: "latest_reply"
                    speakMessage(savedId, aiReply.replyText)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val detail = describeAiError(e)
                Log.e(TAG, "Trainer chat failed: $detail", e)
                _statusNotice.value = detail
            } finally {
                _trainerBusy.value = false
            }
        }
    }

    fun applyProposedRuleFromMessage(message: TrainerMessage) {
        val token = message.proposedRuleToken ?: return
        val meaning = message.proposedRuleMeaning ?: return
        val behavior = TurnBehavior.fromRaw(message.proposedRuleBehavior)
        viewModelScope.launch {
            val rule = LanguageRule(
                userId = currentUserId,
                token = token,
                meaning = meaning,
                turnBehavior = behavior.name,
                exampleLine = message.proposedRuleExample.orEmpty(),
                source = RuleSource.AI_TRAINED.name
            )
            repository.saveLanguageRule(currentUserId, rule).fold(
                onSuccess = {
                    if (message.id.isNotBlank()) {
                        repository.markTrainerRuleApplied(currentUserId, message.id)
                    }
                    _statusNotice.value = "Saved '$token' to your route dictionary"
                },
                onFailure = { err ->
                    _statusNotice.value = err.localizedMessage ?: "Could not apply rule"
                }
            )
        }
    }

    fun redecodeActiveRouteWithCurrentRules() {
        val route = (routesState.value as? UiState.Success)?.data?.firstOrNull {
            it.id == _selectedRouteId.value
        } ?: return
        val stops = (stopsState.value as? UiState.Success)?.data ?: return
        val rules = (rulesState.value as? UiState.Success)?.data ?: emptyList()
        if (stops.isEmpty()) return

        cancelActiveDecodeJob()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            _aiTaskState.value = AiTaskState.Running("Re-decoding ${stops.size} stops with your rules...")
            try {
                val updated = aiService.redecodeStopsWithRules(
                    existingStops = stops,
                    rules = rules,
                    routeTitle = route.title,
                    headerNotes = route.rawHeaderNotes,
                    regionHint = route.regionHint
                )
                repository.updateDecodedStops(currentUserId, route.id, updated).fold(
                    onSuccess = {
                        _aiTaskState.value = AiTaskState.Success("Updated route instructions with your rules")
                    },
                    onFailure = { err ->
                        _aiTaskState.value = AiTaskState.Error(err.localizedMessage ?: "Failed to save re-decoded stops")
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "Re-decode timed out", e)
                _aiTaskState.value = AiTaskState.Error("Re-decoding timed out. Please try again.")
            } catch (e: CancellationException) {
                val userCancelled = cancelRequestedJob === currentJob
                if (userCancelled) {
                    if (_aiTaskState.value is AiTaskState.Running) {
                        _aiTaskState.value = AiTaskState.Idle
                    }
                    throw e
                }
                Log.w(TAG, "Re-decode interrupted unexpectedly", e)
                if (_aiTaskState.value is AiTaskState.Running) {
                    _aiTaskState.value = AiTaskState.Error("Re-decoding was interrupted. Please try again.")
                }
                if (!coroutineContext.isActive) {
                    throw e
                }
            } catch (e: Exception) {
                val detail = describeAiError(e)
                Log.e(TAG, "Re-decode failed: $detail", e)
                _aiTaskState.value = AiTaskState.Error(detail)
            } finally {
                if (cancelRequestedJob === currentJob) {
                    cancelRequestedJob = null
                }
                if (decodeJob === currentJob) {
                    decodeJob = null
                }
            }
        }
        decodeJob = job
        job.start()
    }

    fun startLiveGps() {
        if (locationJob != null) return
        _gpsEnabled.value = true
        locationJob = viewModelScope.launch {
            try {
                locationTracker.observeLocation().collect { loc ->
                    _carrierLocation.value = loc
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Live GPS stream ended", e)
                _gpsEnabled.value = false
                _statusNotice.value = "Live GPS unavailable: ${e.localizedMessage ?: "permission or sensor error"}"
            }
        }
    }

    fun stopLiveGps() {
        locationJob?.cancel()
        locationJob = null
        _gpsEnabled.value = false
    }

    override fun onCleared() {
        super.onCleared()
        locationJob?.cancel()
        streetRouteJob?.cancel()
        cancelActiveDecodeJob()
        stopSpeaking()
    }
}
