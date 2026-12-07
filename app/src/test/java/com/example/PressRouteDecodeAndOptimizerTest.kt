package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiTimeoutException
import com.example.ai.DecodedRouteResult
import com.example.ai.RouteAiService
import com.example.ai.describeAiError
import com.example.data.model.ApproachDirection
import com.example.data.model.LanguageRule
import com.example.data.model.RouteRecord
import com.example.data.model.RouteStop
import com.example.data.model.StopConfidence
import com.example.data.repository.RouteRepository
import com.example.domain.GeocodingAndOptimizer
import com.example.domain.StreetRouteGeometryService
import com.example.ui.state.AiTaskState
import com.example.ui.viewmodel.PressRouteViewModel
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PressRouteDecodeAndOptimizerTest {

    private lateinit var context: Context
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("1:1234567890:android:abcdef123456")
                    .setApiKey("test-api-key")
                    .setProjectId("test-project-id")
                    .build()
            )
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createTempPhotoUri(): Uri {
        val file = File(context.cacheDir, "test_route_${System.nanoTime()}.jpg")
        val bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        return Uri.fromFile(file)
    }

    private fun createFakeRepo(): RouteRepository {
        val app = FirebaseApp.getInstance()
        val db = FirebaseFirestore.getInstance(app)
        val auth = FirebaseAuth.getInstance(app)
        return object : RouteRepository(db, auth) {
            override suspend fun saveDecodedRouteWithStops(
                userId: String,
                route: RouteRecord,
                stops: List<RouteStop>
            ): Result<String> = Result.success("route-saved-1")
        }
    }

    private fun TestScope.awaitCondition(
        timeoutMs: Long = 10_000L,
        condition: () -> Boolean
    ) {
        val deadlineNs = System.nanoTime() + timeoutMs * 1_000_000L
        while (!condition() && System.nanoTime() < deadlineNs) {
            advanceUntilIdle()
            if (!condition()) {
                Thread.sleep(10)
            }
        }
        advanceUntilIdle()
        assertTrue("Timed out waiting for async condition", condition())
    }

    private fun TestScope.importPhotoAndWait(vm: PressRouteViewModel) {
        vm.importPhotoUris(listOf(createTempPhotoUri()))
        awaitCondition { vm.stagedPages.value.size == 1 && vm.aiTaskState.value == AiTaskState.Idle }
    }

    @Test
    fun `timeout during decode shows Error state instead of resetting silently to Idle`() = runTest(testDispatcher) {
        val aiService = object : RouteAiService() {
            override suspend fun decodeRoutePages(
                pages: List<Bitmap>,
                rules: List<LanguageRule>,
                regionHint: String,
                onProgress: (String) -> Unit
            ): DecodedRouteResult {
                onProgress("Analyzing route sheet with Gemini AI...")
                throw AiTimeoutException("Gemini AI timed out test")
            }
        }

        val vm = PressRouteViewModel(
            repository = createFakeRepo(),
            aiService = aiService,
            currentUserId = "user-1",
            appContext = context
        )

        importPhotoAndWait(vm)
        vm.decodeStagedRoute()
        advanceUntilIdle()

        val state = vm.aiTaskState.value
        assertTrue("Expected Error state on AI timeout, got $state", state is AiTaskState.Error)
        assertEquals("Gemini AI timed out test", (state as AiTaskState.Error).message)
        assertEquals(1, vm.stagedPages.value.size)
    }

    @Test
    fun `raw TimeoutCancellationException shows Error state instead of resetting to Idle`() = runTest(testDispatcher) {
        val aiService = object : RouteAiService() {
            override suspend fun decodeRoutePages(
                pages: List<Bitmap>,
                rules: List<LanguageRule>,
                regionHint: String,
                onProgress: (String) -> Unit
            ): DecodedRouteResult {
                onProgress("Analyzing route sheet with Gemini AI...")
                withTimeout(1L) {
                    delay(500L)
                }
                error("unreachable")
            }
        }

        val vm = PressRouteViewModel(
            repository = createFakeRepo(),
            aiService = aiService,
            currentUserId = "user-1",
            appContext = context
        )

        importPhotoAndWait(vm)
        vm.decodeStagedRoute()
        advanceUntilIdle()

        val state = vm.aiTaskState.value
        assertTrue("Expected Error state on TimeoutCancellationException, got $state", state is AiTaskState.Error)
        assertTrue((state as AiTaskState.Error).message.contains("timed out", ignoreCase = true))
    }

    @Test
    fun `unexpected internal CancellationException shows Error state instead of resetting to Idle`() = runTest(testDispatcher) {
        val aiService = object : RouteAiService() {
            override suspend fun decodeRoutePages(
                pages: List<Bitmap>,
                rules: List<LanguageRule>,
                regionHint: String,
                onProgress: (String) -> Unit
            ): DecodedRouteResult {
                onProgress("Analyzing route sheet with Gemini AI...")
                throw CancellationException("Internal stream closed")
            }
        }

        val vm = PressRouteViewModel(
            repository = createFakeRepo(),
            aiService = aiService,
            currentUserId = "user-1",
            appContext = context
        )

        importPhotoAndWait(vm)
        vm.decodeStagedRoute()
        advanceUntilIdle()

        val state = vm.aiTaskState.value
        assertTrue("Expected Error state on unexpected cancellation, got $state", state is AiTaskState.Error)
        assertTrue((state as AiTaskState.Error).message.contains("interrupted", ignoreCase = true))
    }

    @Test
    fun `explicit user cancel resets state to Idle and supports New Upload`() = runTest(testDispatcher) {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val aiService = object : RouteAiService() {
            override suspend fun decodeRoutePages(
                pages: List<Bitmap>,
                rules: List<LanguageRule>,
                regionHint: String,
                onProgress: (String) -> Unit
            ): DecodedRouteResult {
                onProgress("Analyzing route sheet with Gemini AI...")
                started.complete(Unit)
                gate.await()
                error("should be cancelled")
            }
        }

        val vm = PressRouteViewModel(
            repository = createFakeRepo(),
            aiService = aiService,
            currentUserId = "user-1",
            appContext = context
        )

        importPhotoAndWait(vm)
        vm.decodeStagedRoute()
        awaitCondition { started.isCompleted }
        assertTrue(vm.aiTaskState.value is AiTaskState.Running)

        vm.cancelDecodeAndOptimize(clearStaged = false)
        advanceUntilIdle()
        assertEquals(AiTaskState.Idle, vm.aiTaskState.value)
        assertEquals(1, vm.stagedPages.value.size)

        vm.cancelDecodeAndOptimize(clearStaged = true)
        assertEquals(0, vm.stagedPages.value.size)
    }

    @Test
    fun `successful decode triggers onRouteCreated and clears staged pages`() = runTest(testDispatcher) {
        val aiService = object : RouteAiService() {
            override suspend fun decodeRoutePages(
                pages: List<Bitmap>,
                rules: List<LanguageRule>,
                regionHint: String,
                onProgress: (String) -> Unit
            ): DecodedRouteResult {
                onProgress("Decoding route sheet (420 chars)...")
                return DecodedRouteResult(
                    routeTitle = "Route 442 Mon",
                    detectedRegion = "Fort Myers, FL",
                    headerNotes = "Gate #1590",
                    stops = listOf(
                        RouteStop(
                            originalOrder = 0,
                            rawLine = "START -- CENTRAL DEPOT",
                            shorthandCode = "START",
                            turnInstruction = "Start at Central Depot",
                            streetName = "Central Depot",
                            approachDirection = ApproachDirection.START.name,
                            confidence = StopConfidence.HIGH.name
                        ),
                        RouteStop(
                            originalOrder = 1,
                            rawLine = "R -- COLONIAL BLVD>",
                            shorthandCode = "R",
                            turnInstruction = "Turn right onto Colonial Blvd",
                            streetName = "Colonial Blvd",
                            approachDirection = ApproachDirection.RIGHT.name,
                            confidence = StopConfidence.HIGH.name
                        )
                    )
                )
            }
        }

        val vm = PressRouteViewModel(
            repository = createFakeRepo(),
            aiService = aiService,
            currentUserId = "user-1",
            appContext = context
        )

        importPhotoAndWait(vm)

        var navigatedToMap = false
        vm.decodeStagedRoute(onRouteCreated = { navigatedToMap = true })
        awaitCondition(timeoutMs = 10_000L) {
            vm.aiTaskState.value is AiTaskState.Success || vm.aiTaskState.value is AiTaskState.Error
        }

        assertTrue("Expected Success, got ${vm.aiTaskState.value}", vm.aiTaskState.value is AiTaskState.Success)
        assertTrue(navigatedToMap)
        assertEquals(0, vm.stagedPages.value.size)
        assertEquals("route-saved-1", vm.selectedRouteId.value)
    }

    @Test
    fun `optimizer reduces distance on zigzag stops without NaN`() {
        val stops = listOf(
            RouteStop(id = "0", originalOrder = 0, streetName = "Start", latitude = 26.560, longitude = -81.870),
            RouteStop(id = "1", originalOrder = 1, streetName = "Far North", latitude = 26.620, longitude = -81.870),
            RouteStop(id = "2", originalOrder = 2, streetName = "Near Start", latitude = 26.562, longitude = -81.870),
            RouteStop(id = "3", originalOrder = 3, streetName = "Same Point", latitude = 26.620, longitude = -81.870)
        )

        val result = GeocodingAndOptimizer.optimizeForShortestDistanceAndTime(stops)
        assertTrue(result.optimizedDistanceMiles <= result.originalDistanceMiles)
        assertTrue(result.optimizedMinutes >= 1L)
        assertEquals(4, result.updatedStops.size)
        assertEquals(setOf(0L, 1L, 2L, 3L), result.updatedStops.map { it.optimizedOrder }.toSet())
    }

    private fun newUnknownException(message: String, cause: Throwable): UnknownException =
        UnknownException::class.java
            .getConstructor(String::class.java, Throwable::class.java)
            .newInstance(message, cause)

    @Test
    fun `describeAiError unwraps UnknownException network and IO causes instead of generic message`() {
        val streamDrop = newUnknownException(
            "Something unexpected happened.",
            IOException("Connection reset by peer")
        )
        val formattedStreamDrop = describeAiError(streamDrop)
        assertTrue(formattedStreamDrop.contains("Connection reset by peer"))
        assertTrue(!formattedStreamDrop.equals("Something unexpected happened.", ignoreCase = true))

        val dnsError = newUnknownException(
            "Something unexpected happened.",
            UnknownHostException("firebasevertexai.googleapis.com")
        )
        val formattedDns = describeAiError(dnsError)
        assertTrue(formattedDns.contains("VPN", ignoreCase = true) || formattedDns.contains("Wi-Fi", ignoreCase = true))
        assertTrue(formattedDns.contains("firebasevertexai.googleapis.com"))
    }

    @Test
    fun `ViewModel decode surfaces underlying cause when AI throws UnknownException`() = runTest(testDispatcher) {
        val aiService = object : RouteAiService() {
            override suspend fun decodeRoutePages(
                pages: List<Bitmap>,
                rules: List<LanguageRule>,
                regionHint: String,
                onProgress: (String) -> Unit
            ): DecodedRouteResult {
                throw newUnknownException(
                    "Something unexpected happened.",
                    IllegalStateException("Mock inner decoder failure")
                )
            }
        }

        val vm = PressRouteViewModel(
            repository = createFakeRepo(),
            aiService = aiService,
            currentUserId = "user-1",
            appContext = context
        )

        importPhotoAndWait(vm)
        vm.decodeStagedRoute()
        advanceUntilIdle()

        val state = vm.aiTaskState.value
        assertTrue("Expected Error state, got $state", state is AiTaskState.Error)
        val msg = (state as AiTaskState.Error).message
        assertTrue("Expected inner cause in '$msg'", msg.contains("Mock inner decoder failure"))
    }

    @Test
    fun `describeAiError never leaks generic Something unexpected happened when wrapped`() {
        val wrapped = IllegalStateException(
            "Error on page 2/4",
            newUnknownException("Something unexpected happened.", IOException("Socket closed"))
        )
        val msg = describeAiError(wrapped)
        assertTrue(msg.contains("page 2/4"))
        assertTrue(msg.contains("Socket closed"))
        assertTrue(!msg.contains("Something unexpected happened."))
    }

    @Test
    fun `rotateStagedPage and rotateAllStagedPages swap dimensions by 90 degrees`() = runTest(testDispatcher) {
        val wideFile = File(context.cacheDir, "wide_route_${System.nanoTime()}.jpg")
        val wideBmp = Bitmap.createBitmap(300, 120, Bitmap.Config.ARGB_8888)
        FileOutputStream(wideFile).use { out -> wideBmp.compress(Bitmap.CompressFormat.JPEG, 90, out) }

        val vm = PressRouteViewModel(
            repository = createFakeRepo(),
            aiService = RouteAiService(),
            currentUserId = "user-1",
            appContext = context
        )
        vm.importPhotoUris(listOf(Uri.fromFile(wideFile)))
        awaitCondition { vm.stagedPages.value.size == 1 && vm.aiTaskState.value == AiTaskState.Idle }

        val initial = vm.stagedPages.value.first().bitmap
        assertTrue(initial.width > initial.height)

        vm.rotateAllStagedPages()
        val rotated = vm.stagedPages.value.first().bitmap
        assertTrue("Expected rotated height > width, got ${rotated.width}x${rotated.height}", rotated.height > rotated.width)
    }

    @Test
    fun `importPhotoUris supports 20 photos and appends up to 20 max`() = runTest(testDispatcher) {
        val vm = PressRouteViewModel(
            repository = createFakeRepo(),
            aiService = RouteAiService(),
            currentUserId = "user-1",
            appContext = context
        )
        val batch1 = (1..12).map { createTempPhotoUri() }
        vm.importPhotoUris(batch1, append = false)
        awaitCondition { vm.stagedPages.value.size == 12 && vm.aiTaskState.value == AiTaskState.Idle }

        val batch2 = (1..10).map { createTempPhotoUri() }
        vm.importPhotoUris(batch2, append = true)
        awaitCondition { vm.stagedPages.value.size == 20 && vm.aiTaskState.value == AiTaskState.Idle }
        assertEquals("Photo 20", vm.stagedPages.value.last().label)
    }

    @Test
    fun `decodeRoutePages decodes 20 pages concurrently while preserving exact stop order`() = runTest(testDispatcher) {
        val activeCalls = AtomicInteger(0)
        val maxObservedConcurrency = AtomicInteger(0)

        val aiService = object : RouteAiService() {
            override suspend fun decodeSinglePage(
                pageIndex: Int,
                totalPages: Int,
                bitmap: Bitmap,
                rules: List<LanguageRule>,
                regionHint: String,
                preferUnary: AtomicBoolean,
                onCharsProgress: (Int) -> Unit,
                onStatusMessage: (String) -> Unit
            ): DecodedRouteResult {
                val now = activeCalls.incrementAndGet()
                maxObservedConcurrency.updateAndGet { prev -> maxOf(prev, now) }
                try {
                    delay((20 - pageIndex) * 5L)
                    return DecodedRouteResult(
                        routeTitle = if (pageIndex == 0) "Route 20P" else "",
                        detectedRegion = "Fort Myers, FL",
                        headerNotes = if (pageIndex == 0) "Gate #1234" else "",
                        stops = listOf(
                            RouteStop(
                                originalOrder = 0L,
                                rawLine = "R -- STREET ${pageIndex + 1}A",
                                streetName = "Street ${pageIndex + 1}A"
                            ),
                            RouteStop(
                                originalOrder = 1L,
                                rawLine = "L -- STREET ${pageIndex + 1}B",
                                streetName = "Street ${pageIndex + 1}B"
                            )
                        )
                    )
                } finally {
                    activeCalls.decrementAndGet()
                }
            }
        }

        val bitmaps = List(20) { Bitmap.createBitmap(64, 64, Bitmap.Config.RGB_565) }
        val result = aiService.decodeRoutePages(bitmaps, emptyList(), "Fort Myers, FL")

        assertTrue("Expected concurrent page decoding, maxObserved=${maxObservedConcurrency.get()}", maxObservedConcurrency.get() in 2..3)
        assertEquals(40, result.stops.size)
        assertEquals("Street 1A", result.stops[0].streetName)
        assertEquals("Street 20B", result.stops[39].streetName)
        assertEquals((0L..39L).toList(), result.stops.map { it.originalOrder })
        assertTrue(result.failedPageNumbers.isEmpty())
    }

    @Test
    fun `decodeRoutePages preserves decoded pages when one page hits transient timeout`() = runTest(testDispatcher) {
        val aiService = object : RouteAiService() {
            override suspend fun decodeSinglePage(
                pageIndex: Int,
                totalPages: Int,
                bitmap: Bitmap,
                rules: List<LanguageRule>,
                regionHint: String,
                preferUnary: AtomicBoolean,
                onCharsProgress: (Int) -> Unit,
                onStatusMessage: (String) -> Unit
            ): DecodedRouteResult {
                if (pageIndex == 1) {
                    throw AiTimeoutException("Page 2 timed out")
                }
                return DecodedRouteResult(
                    routeTitle = "Route Partial",
                    detectedRegion = "Cape Coral, FL",
                    headerNotes = "",
                    stops = listOf(RouteStop(streetName = "Stop Page ${pageIndex + 1}"))
                )
            }
        }

        val bitmaps = List(4) { Bitmap.createBitmap(64, 64, Bitmap.Config.RGB_565) }
        val result = aiService.decodeRoutePages(bitmaps, emptyList(), "Cape Coral, FL")

        assertEquals(3, result.stops.size)
        assertEquals(listOf("Stop Page 1", "Stop Page 3", "Stop Page 4"), result.stops.map { it.streetName })
        assertEquals(listOf(2), result.failedPageNumbers)
    }

    @Test
    fun `optimizer and Firestore create maps support 1200+ stops from 20 route pages`() {
        val stops = (0 until 1250).map { i ->
            RouteStop(
                id = "s$i",
                originalOrder = i.toLong(),
                optimizedOrder = i.toLong(),
                streetName = "Street $i",
                latitude = 26.55 + (i % 40) * 0.001,
                longitude = -81.88 + (i / 40) * 0.001
            )
        }
        val opt = GeocodingAndOptimizer.optimizeForShortestDistanceAndTime(stops)
        assertEquals(1250, opt.updatedStops.size)
        assertEquals(1249L, opt.updatedStops.maxOf { it.optimizedOrder })

        val routeMap = RouteRecord(title = "Big Route", pageCount = 20L, stopCount = 1250L).toCreateMap("u1")
        assertEquals(1250L, routeMap["stopCount"])
        val lastStopMap = opt.updatedStops.last().toCreateMap("u1", "r1")
        assertEquals(1249L, lastStopMap["originalOrder"])
    }

    @Test
    fun `post-decode navigation failure does not turn Success state into Error`() = runTest(testDispatcher) {
        val aiService = object : RouteAiService() {
            override suspend fun decodeRoutePages(
                pages: List<Bitmap>,
                rules: List<LanguageRule>,
                regionHint: String,
                onProgress: (String) -> Unit
            ): DecodedRouteResult = DecodedRouteResult(
                routeTitle = "Route 162",
                detectedRegion = "Fort Myers, FL",
                headerNotes = "",
                stops = listOf(RouteStop(originalOrder = 0, rawLine = "R -- MAIN ST", streetName = "Main St"))
            )
        }

        val vm = PressRouteViewModel(
            repository = createFakeRepo(),
            aiService = aiService,
            currentUserId = "user-1",
            appContext = context
        )
        importPhotoAndWait(vm)

        vm.decodeStagedRoute(onRouteCreated = { throw IllegalStateException("NavHost test error") })
        awaitCondition { vm.aiTaskState.value is AiTaskState.Success || vm.aiTaskState.value is AiTaskState.Error }

        assertTrue("Expected Success despite navigation callback exception, got ${vm.aiTaskState.value}", vm.aiTaskState.value is AiTaskState.Success)
    }

    @Test
    fun `cleanAndDedupeStops strips turn-only markers, street headers before houses, and duplicates`() {
        val service = RouteAiService()
        val rawStops = listOf(
            RouteStop(rawLine = "U-TURN", shorthandCode = "U-TURN", turnInstruction = "Make U-Turn", streetName = "U-TURN"),
            RouteStop(rawLine = "X -- NE 3RD TER", shorthandCode = "X", turnInstruction = "Cross NE 3rd Ter", streetName = "NE 3rd Ter"),
            RouteStop(rawLine = "NP", shorthandCode = "", turnInstruction = "NP", streetName = "NP"),
            RouteStop(rawLine = "R -- NE 2ND TER", shorthandCode = "R", turnInstruction = "Turn right onto NE 2nd Ter", streetName = "NE 2nd Ter"),
            RouteStop(rawLine = "<- 2426", shorthandCode = "R", turnInstruction = "Deliver left 2426", streetName = "2426 NE 2nd Ter"),
            RouteStop(rawLine = "<- 2426", shorthandCode = "R", turnInstruction = "Deliver left 2426", streetName = "2426 NE 2nd Ter"),
            RouteStop(rawLine = "<- 2420", shorthandCode = "", turnInstruction = "Deliver left 2420", streetName = "2420 NE 2nd Ter")
        )

        val cleaned = service.cleanAndDedupeStops(rawStops)
        assertEquals(2, cleaned.size)
        assertEquals("2426 NE 2nd Ter", cleaned[0].streetName)
        assertTrue(cleaned[0].turnInstruction.contains("NE 2nd Ter", ignoreCase = true))
        assertEquals("2420 NE 2nd Ter", cleaned[1].streetName)
        assertEquals(listOf(0L, 1L), cleaned.map { it.originalOrder })
    }

    @Test
    fun `filterOutlierPoints rejects cross-state geocoder mismatches beyond cluster radius`() {
        val capeCoralAnchorLat = 26.5629
        val capeCoralAnchorLng = -81.9495
        val candidates = mapOf(
            0 to (26.6451 to -81.9410), // valid Cape Coral point
            1 to (26.6472 to -81.9395), // valid Cape Coral point
            2 to (44.9778 to -93.2650)  // stray Minneapolis false positive
        )

        val filtered = GeocodingAndOptimizer.filterOutlierPoints(
            candidates = candidates,
            anchorLat = capeCoralAnchorLat,
            anchorLng = capeCoralAnchorLng
        )
        assertEquals(setOf(0, 1), filtered.keys)
    }

    @Test
    fun `placeStopsFromGeocodes interpolates un-geocoded house along same geocoded street`() {
        val stops = listOf(
            RouteStop(id = "0", originalOrder = 0, streetName = "2400 NE 2nd Ter"),
            RouteStop(id = "1", originalOrder = 1, streetName = "2450 NE 2nd Ter"),
            RouteStop(id = "2", originalOrder = 2, streetName = "2500 NE 2nd Ter")
        )
        val pass1Hits = mapOf(
            0 to (26.6500 to -81.9400),
            2 to (26.6520 to -81.9400)
        )

        val placed = GeocodingAndOptimizer.placeStopsFromGeocodes(
            stops = stops,
            pass1Hits = pass1Hits,
            streetCenters = mapOf("ne 2nd ter" to (26.6510 to -81.9400)),
            fallbackLat = 26.5629,
            fallbackLng = -81.9495
        )

        assertTrue(placed.all { it.geocoded })
        assertEquals(26.6510, placed[1].latitude, 0.0001)
        assertEquals(-81.9400, placed[1].longitude, 0.0001)
    }

    @Test
    fun `parseOsrmLegsFromJson extracts street-following coordinates per stop leg and deduplicates junctions`() {
        val stops = listOf(
            "s0" to RouteStop(id = "s0", streetName = "2400 NE 2nd Ter", latitude = 26.6500, longitude = -81.9400),
            "s1" to RouteStop(id = "s1", streetName = "1725 NE 21st Ave", latitude = 26.6550, longitude = -81.9350),
            "s2" to RouteStop(id = "s2", streetName = "1403 NE Van Loon Ln", latitude = 26.6580, longitude = -81.9320)
        )
        val osrmJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 1850.5,
                  "duration": 210.0,
                  "legs": [
                    {
                      "steps": [
                        {
                          "geometry": {
                            "type": "LineString",
                            "coordinates": [[-81.9400, 26.6500], [-81.9380, 26.6500], [-81.9380, 26.6530]]
                          }
                        },
                        {
                          "geometry": {
                            "type": "LineString",
                            "coordinates": [[-81.9380, 26.6530], [-81.9350, 26.6550]]
                          }
                        }
                      ]
                    },
                    {
                      "steps": [
                        {
                          "geometry": {
                            "type": "LineString",
                            "coordinates": [[-81.9350, 26.6550], [-81.9320, 26.6550], [-81.9320, 26.6580]]
                          }
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = StreetRouteGeometryService.parseOsrmLegsFromJson(osrmJson, stops)
        assertTrue(parsed != null)
        val (segments, meters, seconds) = parsed!!
        assertEquals(2, segments.size)
        assertEquals(1850.5, meters, 0.01)
        assertEquals(210.0, seconds, 0.01)

        // First leg has 4 unique street vertices (junction [-81.9380, 26.6530] deduplicated)
        assertEquals("s0", segments[0].fromKey)
        assertEquals("s1", segments[0].toKey)
        assertTrue(segments[0].snappedToStreet)
        assertEquals(4, segments[0].points.size)
        assertEquals(26.6530, segments[0].points[2].latitude, 0.0001)

        // Second leg turns right-angle corner along street grid
        assertEquals("s1", segments[1].fromKey)
        assertEquals("s2", segments[1].toKey)
        assertTrue(segments[1].snappedToStreet)
        assertEquals(3, segments[1].points.size)
    }
}
