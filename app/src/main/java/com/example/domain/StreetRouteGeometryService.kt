package com.example.domain

import android.util.Log
import com.example.data.model.RouteStop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

private const val TAG = "StreetRouteGeometry"

data class LatLngPoint(
    val latitude: Double,
    val longitude: Double
)

data class StreetSegmentPath(
    val fromKey: String,
    val toKey: String,
    val points: List<LatLngPoint>,
    val snappedToStreet: Boolean
)

data class StreetRouteResult(
    val routeId: String,
    val optimizationModeName: String,
    val coordSignature: String,
    val segments: List<StreetSegmentPath>,
    val snappedLegCount: Int,
    val totalLegCount: Int,
    val roadDistanceMiles: Double,
    val roadMinutes: Long
)

object StreetRouteGeometryService {

    private const val OSRM_BASE_URL = "https://router.project-osrm.org/route/v1/driving/"
    private const val MAX_STOPS_PER_CHUNK = 40
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val TOTAL_FETCH_BUDGET_MS = 25_000L
    private const val METERS_PER_MILE = 1609.344

    fun stopKey(stop: RouteStop, index: Int): String =
        stop.id.ifBlank { "idx_$index" }

    fun computeCoordSignature(orderedStops: List<RouteStop>): String {
        if (orderedStops.isEmpty()) return "empty"
        val sb = StringBuilder(orderedStops.size * 24)
        orderedStops.forEachIndexed { index, stop ->
            sb.append(stopKey(stop, index))
            sb.append(':')
            sb.append(String.format(java.util.Locale.US, "%.5f,%.5f;", stop.latitude, stop.longitude))
        }
        return sb.toString().hashCode().toString()
    }

    suspend fun fetchStreetRoute(
        routeId: String,
        optimizationModeName: String,
        orderedStops: List<RouteStop>
    ): StreetRouteResult = withContext(Dispatchers.IO) {
        val signature = computeCoordSignature(orderedStops)
        val indexedValid = orderedStops.mapIndexedNotNull { idx, stop ->
            if (isRoutableCoord(stop.latitude, stop.longitude)) {
                stopKey(stop, idx) to stop
            } else {
                null
            }
        }

        if (indexedValid.size < 2) {
            return@withContext StreetRouteResult(
                routeId = routeId,
                optimizationModeName = optimizationModeName,
                coordSignature = signature,
                segments = emptyList(),
                snappedLegCount = 0,
                totalLegCount = 0,
                roadDistanceMiles = 0.0,
                roadMinutes = 0L
            )
        }

        // Build overlapping chunks of MAX_STOPS_PER_CHUNK stops (step = MAX_STOPS_PER_CHUNK - 1)
        val chunks = mutableListOf<List<Pair<String, RouteStop>>>()
        var start = 0
        val step = (MAX_STOPS_PER_CHUNK - 1).coerceAtLeast(1)
        while (start < indexedValid.size - 1) {
            val end = minOf(indexedValid.size, start + MAX_STOPS_PER_CHUNK)
            chunks.add(indexedValid.subList(start, end))
            if (end == indexedValid.size) break
            start += step
        }

        val semaphore = Semaphore(3)
        val chunkResults = withTimeoutOrNull(TOTAL_FETCH_BUDGET_MS) {
            coroutineScope {
                chunks.map { chunk ->
                    async {
                        semaphore.withPermit {
                            fetchChunkWithBisection(chunk)
                        }
                    }
                }.awaitAll()
            }
        }

        val allSegments = if (chunkResults != null) {
            chunkResults.flatMap { it.segments }
        } else {
            Log.w(TAG, "Street routing total budget reached; using partial/direct fallback")
            buildDirectFallbackSegments(indexedValid)
        }

        val totalMeters = chunkResults?.sumOf { it.totalMeters } ?: 0.0
        val totalSeconds = chunkResults?.sumOf { it.totalSeconds } ?: 0.0
        val snappedCount = allSegments.count { it.snappedToStreet }

        StreetRouteResult(
            routeId = routeId,
            optimizationModeName = optimizationModeName,
            coordSignature = signature,
            segments = allSegments,
            snappedLegCount = snappedCount,
            totalLegCount = allSegments.size,
            roadDistanceMiles = ((totalMeters / METERS_PER_MILE) * 100.0).toInt() / 100.0,
            roadMinutes = (totalSeconds / 60.0).toLong()
        )
    }

    private data class ChunkFetchResult(
        val segments: List<StreetSegmentPath>,
        val totalMeters: Double,
        val totalSeconds: Double
    )

    private suspend fun fetchChunkWithBisection(
        chunk: List<Pair<String, RouteStop>>
    ): ChunkFetchResult {
        if (chunk.size < 2) return ChunkFetchResult(emptyList(), 0.0, 0.0)

        val response = queryOsrmChunk(chunk)
        if (response != null) {
            val parsed = parseOsrmLegsFromJson(response, chunk)
            if (parsed != null) {
                return ChunkFetchResult(
                    segments = parsed.first,
                    totalMeters = parsed.second,
                    totalSeconds = parsed.third
                )
            }
        }

        // If a chunk fails (e.g., 1 unroutable coordinate) and can be split, bisect so all other streets still snap
        if (chunk.size > 2) {
            val mid = chunk.size / 2
            val left = fetchChunkWithBisection(chunk.subList(0, mid + 1))
            val right = fetchChunkWithBisection(chunk.subList(mid, chunk.size))
            return ChunkFetchResult(
                segments = left.segments + right.segments,
                totalMeters = left.totalMeters + right.totalMeters,
                totalSeconds = left.totalSeconds + right.totalSeconds
            )
        }

        return ChunkFetchResult(
            segments = buildDirectFallbackSegments(chunk),
            totalMeters = 0.0,
            totalSeconds = 0.0
        )
    }

    private fun queryOsrmChunk(chunk: List<Pair<String, RouteStop>>): String? {
        var conn: HttpURLConnection? = null
        return try {
            val coordsParam = chunk.joinToString(";") { (_, stop) ->
                String.format(java.util.Locale.US, "%.6f,%.6f", stop.longitude, stop.latitude)
            }
            val url = URL("$OSRM_BASE_URL$coordsParam?overview=full&geometries=geojson&steps=true")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "PressRoute-Android/1.0")
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "OSRM returned HTTP $code for ${chunk.size} stops")
                return null
            }
            BufferedReader(InputStreamReader(conn.inputStream)).use { reader ->
                reader.readText()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "OSRM request failed for ${chunk.size} stops: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Parses OSRM `routes[0].legs` GeoJSON steps into one street-following polyline per stop-to-stop leg.
     * Pure JVM-safe parser for unit testing.
     */
    fun parseOsrmLegsFromJson(
        jsonText: String,
        chunk: List<Pair<String, RouteStop>>
    ): Triple<List<StreetSegmentPath>, Double, Double>? {
        if (chunk.size < 2 || jsonText.isBlank()) return null
        return try {
            val root = JSONObject(jsonText)
            if (!root.optString("code").equals("Ok", ignoreCase = true)) return null
            val routes = root.optJSONArray("routes") ?: return null
            if (routes.length() == 0) return null
            val route0 = routes.getJSONObject(0)
            val totalMeters = route0.optDouble("distance", 0.0)
            val totalSeconds = route0.optDouble("duration", 0.0)
            val legs = route0.optJSONArray("legs") ?: return null

            val expectedLegs = chunk.size - 1
            if (legs.length() < expectedLegs) return null

            val segments = ArrayList<StreetSegmentPath>(expectedLegs)
            for (i in 0 until expectedLegs) {
                val (fromKey, fromStop) = chunk[i]
                val (toKey, toStop) = chunk[i + 1]
                val legObj = legs.getJSONObject(i)
                val steps = legObj.optJSONArray("steps")
                val legPoints = mutableListOf<LatLngPoint>()

                if (steps != null) {
                    for (s in 0 until steps.length()) {
                        val stepObj = steps.getJSONObject(s)
                        val geom = stepObj.optJSONObject("geometry") ?: continue
                        val coords = geom.optJSONArray("coordinates") ?: continue
                        for (c in 0 until coords.length()) {
                            val pair = coords.getJSONArray(c)
                            if (pair.length() >= 2) {
                                val lon = pair.getDouble(0)
                                val lat = pair.getDouble(1)
                                val pt = LatLngPoint(latitude = lat, longitude = lon)
                                val last = legPoints.lastOrNull()
                                if (last == null ||
                                    abs(last.latitude - pt.latitude) > 1e-6 ||
                                    abs(last.longitude - pt.longitude) > 1e-6
                                ) {
                                    legPoints.add(pt)
                                }
                            }
                        }
                    }
                }

                if (legPoints.size >= 2) {
                    segments.add(
                        StreetSegmentPath(
                            fromKey = fromKey,
                            toKey = toKey,
                            points = legPoints,
                            snappedToStreet = true
                        )
                    )
                } else {
                    segments.add(
                        StreetSegmentPath(
                            fromKey = fromKey,
                            toKey = toKey,
                            points = listOf(
                                LatLngPoint(fromStop.latitude, fromStop.longitude),
                                LatLngPoint(toStop.latitude, toStop.longitude)
                            ),
                            snappedToStreet = false
                        )
                    )
                }
            }
            Triple(segments, totalMeters, totalSeconds)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse OSRM route JSON: ${e.message}")
            null
        }
    }

    private fun buildDirectFallbackSegments(
        chunk: List<Pair<String, RouteStop>>
    ): List<StreetSegmentPath> {
        val out = ArrayList<StreetSegmentPath>((chunk.size - 1).coerceAtLeast(0))
        for (i in 0 until chunk.size - 1) {
            val (k1, s1) = chunk[i]
            val (k2, s2) = chunk[i + 1]
            out.add(
                StreetSegmentPath(
                    fromKey = k1,
                    toKey = k2,
                    points = listOf(
                        LatLngPoint(s1.latitude, s1.longitude),
                        LatLngPoint(s2.latitude, s2.longitude)
                    ),
                    snappedToStreet = false
                )
            )
        }
        return out
    }

    private fun isRoutableCoord(lat: Double, lng: Double): Boolean {
        return lat.isFinite() && lng.isFinite() &&
            lat in -85.0..85.0 && lng in -180.0..180.0 &&
            !(lat == 0.0 && lng == 0.0)
    }
}
