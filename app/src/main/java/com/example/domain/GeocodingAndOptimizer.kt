package com.example.domain

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.util.Log
import com.example.data.model.ApproachDirection
import com.example.data.model.RouteStop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "GeocodingAndOptimizer"

data class OptimizationResult(
    val updatedStops: List<RouteStop>,
    val originalDistanceMiles: Double,
    val optimizedDistanceMiles: Double,
    val originalMinutes: Long,
    val optimizedMinutes: Long
)

object GeocodingAndOptimizer {

    private const val EARTH_RADIUS_MILES = 3958.8
    private const val AVG_DELIVERY_SPEED_MPH = 26.0
    private const val STOP_DWELL_MINUTES = 0.45
    private const val PER_QUERY_TIMEOUT_MS = 1_800L
    private const val TOTAL_GEOCODE_BUDGET_MS = 14_000L
    private const val MAX_UNIQUE_GEOCODE_LOOKUPS = 140
    private const val MAX_CLUSTER_RADIUS_MILES = 45.0

    fun extractHouseNumber(streetName: String): Int? {
        val cleaned = streetName.replace("<", "").replace(">", "").trim()
        val match = Regex("^(\\d+)").find(cleaned) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    fun extractBaseStreet(streetName: String): String =
        streetName
            .replace("<", "")
            .replace(">", "")
            .trim()
            .replace(Regex("^\\d+[A-Za-z-]*\\s+"), "")
            .trim()

    fun filterOutlierPoints(
        candidates: Map<Int, Pair<Double, Double>>,
        anchorLat: Double?,
        anchorLng: Double?,
        maxRadiusMiles: Double = MAX_CLUSTER_RADIUS_MILES
    ): Map<Int, Pair<Double, Double>> {
        if (candidates.isEmpty()) return emptyMap()
        val refLat: Double
        val refLng: Double
        if (anchorLat != null && anchorLng != null) {
            refLat = anchorLat
            refLng = anchorLng
        } else if (candidates.size >= 3) {
            val sortedLats = candidates.values.map { it.first }.sorted()
            val sortedLngs = candidates.values.map { it.second }.sorted()
            refLat = sortedLats[sortedLats.size / 2]
            refLng = sortedLngs[sortedLngs.size / 2]
        } else {
            return candidates
        }
        return candidates.filterValues { (lat, lng) ->
            haversineMiles(refLat, refLng, lat, lng) <= maxRadiusMiles
        }
    }

    suspend fun geocodeAndPlaceStops(
        context: Context,
        stops: List<RouteStop>,
        regionHint: String,
        anchorLat: Double?,
        anchorLng: Double?
    ): List<RouteStop> = withContext(Dispatchers.IO) {
        if (stops.isEmpty()) return@withContext emptyList()

        val geocoderAvailable = Geocoder.isPresent()
        val geocoder = if (geocoderAvailable) Geocoder(context, Locale.US) else null

        var trustedAnchorLat = anchorLat
        var trustedAnchorLng = anchorLng
        var effectiveRegionHint = regionHint.trim()

        if (geocoder != null) {
            if (effectiveRegionHint.isNotBlank()) {
                val regionAddr = withTimeoutOrNull(PER_QUERY_TIMEOUT_MS) {
                    lookupAddress(geocoder, effectiveRegionHint)
                }
                if (regionAddr != null) {
                    trustedAnchorLat = regionAddr.latitude
                    trustedAnchorLng = regionAddr.longitude
                }
            } else {
                val anchorLatForReverse = trustedAnchorLat
                val anchorLngForReverse = trustedAnchorLng
                if (anchorLatForReverse != null && anchorLngForReverse != null) {
                    val reverseCity = withTimeoutOrNull(PER_QUERY_TIMEOUT_MS) {
                        reverseLookupCityState(geocoder, anchorLatForReverse, anchorLngForReverse)
                    }
                    if (!reverseCity.isNullOrBlank()) {
                        effectiveRegionHint = reverseCity
                    }
                }
            }
        }

        val baseLat = trustedAnchorLat ?: 26.5629
        val baseLng = trustedAnchorLng ?: -81.8723

        // Pass 1: exact stop street/house query (deduplicated)
        val exactQueryByIndex = stops.mapIndexed { idx, stop ->
            val cleanedStreet = stop.streetName.replace("<", "").replace(">", "").trim()
            if (geocoder == null || cleanedStreet.isBlank() ||
                cleanedStreet.contains("CENTRAL", ignoreCase = true)
            ) {
                idx to null
            } else {
                val query = if (effectiveRegionHint.isNotBlank()) "$cleanedStreet, $effectiveRegionHint" else cleanedStreet
                idx to query
            }
        }.toMap()

        val uniqueExactQueries = exactQueryByIndex.values
            .filterNotNull()
            .distinct()
            .take(MAX_UNIQUE_GEOCODE_LOOKUPS)
        val geocodedByExactQuery = mutableMapOf<String, Address?>()

        if (geocoder != null && uniqueExactQueries.isNotEmpty()) {
            withTimeoutOrNull(TOTAL_GEOCODE_BUDGET_MS) {
                coroutineScope {
                    uniqueExactQueries.chunked(8).forEach { chunk ->
                        val results = chunk.map { q ->
                            async {
                                q to withTimeoutOrNull(PER_QUERY_TIMEOUT_MS) {
                                    lookupAddress(geocoder, q)
                                }
                            }
                        }.awaitAll()
                        results.forEach { (q, addr) ->
                            geocodedByExactQuery[q] = addr
                        }
                    }
                }
            } ?: Log.w(TAG, "Exact geocoding budget elapsed; checking base streets")
        }

        val rawPass1Hits = mutableMapOf<Int, Pair<Double, Double>>()
        stops.forEachIndexed { idx, _ ->
            val query = exactQueryByIndex[idx] ?: return@forEachIndexed
            val addr = geocodedByExactQuery[query] ?: return@forEachIndexed
            rawPass1Hits[idx] = addr.latitude to addr.longitude
        }
        val pass1Hits = filterOutlierPoints(rawPass1Hits, trustedAnchorLat, trustedAnchorLng)

        // Refine trusted anchor from verified Pass 1 median if we didn't already have a city anchor
        if (trustedAnchorLat == null && pass1Hits.isNotEmpty()) {
            val lats = pass1Hits.values.map { it.first }.sorted()
            val lngs = pass1Hits.values.map { it.second }.sorted()
            trustedAnchorLat = lats[lats.size / 2]
            trustedAnchorLng = lngs[lngs.size / 2]
        }

        // Pass 2: base street fallback for stops missed by Pass 1
        val baseStreetByKey = mutableMapOf<String, MutableList<Pair<Double, Double>>>()
        pass1Hits.forEach { (idx, coord) ->
            val baseKey = extractBaseStreet(stops[idx].streetName).lowercase(Locale.US)
            if (baseKey.isNotBlank()) {
                baseStreetByKey.getOrPut(baseKey) { mutableListOf() }.add(coord)
            }
        }

        val missingBaseStreetQueries = mutableMapOf<String, String>()
        stops.forEachIndexed { idx, stop ->
            if (pass1Hits.containsKey(idx)) return@forEachIndexed
            val baseStreet = extractBaseStreet(stop.streetName)
            val baseKey = baseStreet.lowercase(Locale.US)
            if (geocoder != null &&
                baseStreet.isNotBlank() &&
                !baseStreet.contains("CENTRAL", ignoreCase = true) &&
                !baseStreetByKey.containsKey(baseKey) &&
                !missingBaseStreetQueries.containsKey(baseKey)
            ) {
                missingBaseStreetQueries[baseKey] = if (effectiveRegionHint.isNotBlank()) {
                    "$baseStreet, $effectiveRegionHint"
                } else {
                    baseStreet
                }
            }
        }

        if (geocoder != null && missingBaseStreetQueries.isNotEmpty()) {
            val pass2BudgetMs = 6_000L
            withTimeoutOrNull(pass2BudgetMs) {
                coroutineScope {
                    missingBaseStreetQueries.entries.toList().take(60).chunked(8).forEach { chunk ->
                        val results = chunk.map { (baseKey, query) ->
                            async {
                                baseKey to withTimeoutOrNull(PER_QUERY_TIMEOUT_MS) {
                                    lookupAddress(geocoder, query)
                                }
                            }
                        }.awaitAll()
                        results.forEach { (baseKey, addr) ->
                            if (addr != null) {
                                val refLat = trustedAnchorLat
                                val refLng = trustedAnchorLng
                                val withinCluster = refLat == null || refLng == null ||
                                    haversineMiles(
                                        refLat,
                                        refLng,
                                        addr.latitude,
                                        addr.longitude
                                    ) <= MAX_CLUSTER_RADIUS_MILES
                                if (withinCluster) {
                                    baseStreetByKey.getOrPut(baseKey) { mutableListOf() }
                                        .add(addr.latitude to addr.longitude)
                                }
                            }
                        }
                    }
                }
            }
        }

        val streetCenters = baseStreetByKey.mapValues { (_, coords) ->
            coords.map { it.first }.average() to coords.map { it.second }.average()
        }

        placeStopsFromGeocodes(
            stops = stops,
            pass1Hits = pass1Hits,
            streetCenters = streetCenters,
            fallbackLat = trustedAnchorLat ?: baseLat,
            fallbackLng = trustedAnchorLng ?: baseLng
        )
    }

    fun placeStopsFromGeocodes(
        stops: List<RouteStop>,
        pass1Hits: Map<Int, Pair<Double, Double>>,
        streetCenters: Map<String, Pair<Double, Double>>,
        fallbackLat: Double,
        fallbackLng: Double
    ): List<RouteStop> {
        if (stops.isEmpty()) return emptyList()

        // Precompute per-stop direct or street-level anchors
        val directOrStreetCoord = arrayOfNulls<Pair<Double, Double>>(stops.size)
        val isGeocoded = BooleanArray(stops.size)
        val streetFallbackSeenCount = mutableMapOf<String, Int>()

        // Index exact house-number hits per base street so houses on the same street interpolate smoothly
        val exactPointsByBaseStreet = mutableMapOf<String, MutableList<Triple<Int, Double, Double>>>()
        pass1Hits.forEach { (idx, coord) ->
            val baseKey = extractBaseStreet(stops[idx].streetName).lowercase(Locale.US)
            val house = extractHouseNumber(stops[idx].streetName)
            if (baseKey.isNotBlank() && house != null) {
                exactPointsByBaseStreet.getOrPut(baseKey) { mutableListOf() }
                    .add(Triple(house, coord.first, coord.second))
            }
        }

        for (idx in stops.indices) {
            val stop = stops[idx]
            val pass1 = pass1Hits[idx]
            if (pass1 != null) {
                directOrStreetCoord[idx] = pass1
                isGeocoded[idx] = true
                continue
            }

            val baseKey = extractBaseStreet(stop.streetName).lowercase(Locale.US)
            val streetCenter = streetCenters[baseKey]
            if (streetCenter != null) {
                val house = extractHouseNumber(stop.streetName)
                val streetSamples = exactPointsByBaseStreet[baseKey]?.sortedBy { it.first }
                val placedCoord = if (house != null && streetSamples != null && streetSamples.size >= 2) {
                    val first = streetSamples.first()
                    val last = streetSamples.last()
                    val span = (last.first - first.first).takeIf { it != 0 } ?: 1
                    val t = ((house - first.first).toDouble() / span.toDouble()).coerceIn(-0.4, 1.4)
                    val lat = first.second + (last.second - first.second) * t
                    val lng = first.third + (last.third - first.third) * t
                    lat to lng
                } else {
                    val seen = streetFallbackSeenCount.getOrDefault(baseKey, 0)
                    streetFallbackSeenCount[baseKey] = seen + 1
                    // Offset duplicate street hits slightly (~25ft) so markers stay on the road without stacking
                    val offsetLat = seen * 0.00007
                    val offsetLng = (if (seen % 2 == 0) 1 else -1) * (seen * 0.00004)
                    (streetCenter.first + offsetLat) to (streetCenter.second + offsetLng)
                }
                directOrStreetCoord[idx] = placedCoord
                isGeocoded[idx] = true
            }
        }

        val firstKnown = directOrStreetCoord.firstOrNull { it != null }
        var curLat = firstKnown?.first ?: fallbackLat
        var curLng = firstKnown?.second ?: fallbackLng
        var headingDeg = 0.0
        var prevBaseStreet = ""

        val finalStops = mutableListOf<RouteStop>()
        for (index in stops.indices) {
            val stop = stops[index]
            val known = directOrStreetCoord[index]
            val currentBaseStreet = extractBaseStreet(stop.streetName)
            val sameStreetAsPrev = currentBaseStreet.isNotBlank() &&
                currentBaseStreet.equals(prevBaseStreet, ignoreCase = true)

            if (known != null) {
                curLat = known.first
                curLng = known.second
                finalStops.add(
                    stop.copy(
                        latitude = known.first,
                        longitude = known.second,
                        geocoded = true
                    )
                )
            } else {
                // If bounded between two nearby geocoded stops (<= 2 mi), interpolate gently along the corridor
                val prevGeoIdx = (index - 1 downTo 0).firstOrNull { directOrStreetCoord[it] != null }
                val nextGeoIdx = (index + 1 until stops.size).firstOrNull { directOrStreetCoord[it] != null }
                val prevPt = prevGeoIdx?.let { directOrStreetCoord[it] }
                val nextPt = nextGeoIdx?.let { directOrStreetCoord[it] }

                if (prevPt != null && nextPt != null &&
                    haversineMiles(prevPt.first, prevPt.second, nextPt.first, nextPt.second) <= 2.5
                ) {
                    val span = (nextGeoIdx - prevGeoIdx).coerceAtLeast(1)
                    val t = (index - prevGeoIdx).toDouble() / span.toDouble()
                    curLat = prevPt.first + (nextPt.first - prevPt.first) * t
                    curLng = prevPt.second + (nextPt.second - prevPt.second) * t
                } else {
                    if (!sameStreetAsPrev) {
                        headingDeg = when (stop.approachDirectionEnum) {
                            ApproachDirection.LEFT -> headingDeg - 90.0
                            ApproachDirection.RIGHT -> headingDeg + 90.0
                            ApproachDirection.VEER_LEFT -> headingDeg - 38.0
                            ApproachDirection.VEER_RIGHT -> headingDeg + 38.0
                            ApproachDirection.MERGE -> headingDeg + 12.0
                            ApproachDirection.START, ApproachDirection.STRAIGHT -> headingDeg
                        }
                    }
                    val stepMiles = when {
                        index == 0 -> 0.0
                        sameStreetAsPrev -> 0.015
                        else -> 0.08 + ((index % 3) * 0.03)
                    }
                    val rad = Math.toRadians(headingDeg)
                    val dLat = (stepMiles * cos(rad)) / 69.0
                    val dLng = (stepMiles * sin(rad)) / (69.0 * cos(Math.toRadians(curLat)).coerceAtLeast(0.2))
                    curLat += dLat
                    curLng += dLng
                }
                finalStops.add(
                    stop.copy(
                        latitude = curLat,
                        longitude = curLng,
                        geocoded = false
                    )
                )
            }
            if (currentBaseStreet.isNotBlank()) {
                prevBaseStreet = currentBaseStreet
            }
        }
        return finalStops
    }

    private suspend fun reverseLookupCityState(
        geocoder: Geocoder,
        lat: Double,
        lng: Double
    ): String? {
        return try {
            val addr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine<Address?> { cont ->
                    geocoder.getFromLocation(
                        lat,
                        lng,
                        1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) cont.resume(addresses.firstOrNull())
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    )
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
            } ?: return null
            val city = addr.locality ?: addr.subAdminArea ?: return null
            val state = addr.adminArea ?: ""
            if (state.isNotBlank()) "$city, $state" else city
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun lookupAddress(geocoder: Geocoder, query: String): Address? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    // Explicitly override BOTH onGeocode and onError so Geocoder failures never hang the coroutine
                    geocoder.getFromLocationName(
                        query,
                        1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) {
                                    cont.resume(addresses.firstOrNull())
                                }
                            }

                            override fun onError(errorMessage: String?) {
                                Log.w(TAG, "Geocoder error for '$query': $errorMessage")
                                if (cont.isActive) {
                                    cont.resume(null)
                                }
                            }
                        }
                    )
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocationName(query, 1)?.firstOrNull()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Geocoder lookup failed for '$query'", e)
            null
        }
    }

    fun optimizeForShortestDistanceAndTime(stops: List<RouteStop>): OptimizationResult {
        if (stops.size <= 2) {
            val origDist = totalRouteMiles(stops)
            val mins = estimateMinutes(origDist, stops.size)
            val ordered = stops.mapIndexed { idx, s -> s.copy(optimizedOrder = idx.toLong()) }
            return OptimizationResult(ordered, origDist, origDist, mins, mins)
        }

        val originalOrdered = stops.sortedBy { it.originalOrder }
        val originalDist = totalRouteMiles(originalOrdered)
        val originalMins = estimateMinutes(originalDist, originalOrdered.size)

        val n = originalOrdered.size
        val lats = DoubleArray(n) { originalOrdered[it].latitude }
        val lngs = DoubleArray(n) { originalOrdered[it].longitude }
        val visited = BooleanArray(n)
        val tour = IntArray(n)
        tour[0] = 0
        visited[0] = true

        for (step in 1 until n) {
            val prevIdx = tour[step - 1]
            val pLat = lats[prevIdx]
            val pLng = lngs[prevIdx]
            var bestIdx = -1
            var bestCost = Double.POSITIVE_INFINITY
            for (cand in 1 until n) {
                if (!visited[cand]) {
                    val dist = haversineMiles(pLat, pLng, lats[cand], lngs[cand]) * 1.24
                    if (dist < bestCost) {
                        bestCost = dist
                        bestIdx = cand
                    }
                }
            }
            if (bestIdx == -1) {
                bestIdx = (1 until n).first { !visited[it] }
            }
            tour[step] = bestIdx
            visited[bestIdx] = true
        }

        val maxIterations = if (n > 300) 40 else 120
        val twoOptWindow = if (n > 300) 100 else n
        var improved = true
        var iterations = 0
        while (improved && iterations < maxIterations) {
            improved = false
            iterations++
            for (i in 1 until n - 1) {
                val jLimit = minOf(n, i + twoOptWindow)
                val aIdx = tour[i - 1]
                val bIdx = tour[i]
                val abDist = haversineMiles(lats[aIdx], lngs[aIdx], lats[bIdx], lngs[bIdx]) * 1.24
                for (j in i + 1 until jLimit) {
                    val cIdx = tour[j]
                    val dIdx = if (j + 1 < n) tour[j + 1] else -1

                    val cdDist = if (dIdx >= 0) {
                        haversineMiles(lats[cIdx], lngs[cIdx], lats[dIdx], lngs[dIdx]) * 1.24
                    } else 0.0
                    val bdDist = if (dIdx >= 0) {
                        haversineMiles(lats[bIdx], lngs[bIdx], lats[dIdx], lngs[dIdx]) * 1.24
                    } else 0.0
                    val acDist = haversineMiles(lats[aIdx], lngs[aIdx], lats[cIdx], lngs[cIdx]) * 1.24

                    val currentEdge = abDist + cdDist
                    val swappedEdge = acDist + bdDist
                    if (swappedEdge + 1e-5 < currentEdge) {
                        reverseSubarray(tour, i, j)
                        improved = true
                    }
                }
            }
        }

        val optimizedRankByOrigIdx = IntArray(n)
        for (rank in 0 until n) {
            optimizedRankByOrigIdx[tour[rank]] = rank
        }

        val updatedStops = originalOrdered.mapIndexed { idx, stop ->
            stop.copy(optimizedOrder = optimizedRankByOrigIdx[idx].toLong())
        }
        val optimizedOrdered = updatedStops.sortedBy { it.optimizedOrder }
        val optDist = totalRouteMiles(optimizedOrdered)
        val optMins = estimateMinutes(optDist, optimizedOrdered.size)

        return OptimizationResult(
            updatedStops = updatedStops,
            originalDistanceMiles = originalDist,
            optimizedDistanceMiles = optDist,
            originalMinutes = originalMins,
            optimizedMinutes = optMins
        )
    }

    private fun reverseSubarray(arr: IntArray, start: Int, end: Int) {
        var l = start
        var r = end
        while (l < r) {
            val tmp = arr[l]
            arr[l] = arr[r]
            arr[r] = tmp
            l++
            r--
        }
    }

    fun totalRouteMiles(orderedStops: List<RouteStop>): Double {
        if (orderedStops.size < 2) return 0.0
        var sum = 0.0
        for (i in 0 until orderedStops.size - 1) {
            sum += roadDistanceMiles(orderedStops[i], orderedStops[i + 1])
        }
        return (sum * 100.0).toInt() / 100.0
    }

    fun estimateMinutes(distanceMiles: Double, stopCount: Int): Long {
        val driveMinutes = (distanceMiles / AVG_DELIVERY_SPEED_MPH) * 60.0
        val dwellMinutes = stopCount * STOP_DWELL_MINUTES
        return (driveMinutes + dwellMinutes).toLong().coerceAtLeast(1L)
    }

    fun haversineMiles(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = (sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2))
            .coerceIn(0.0, 1.0)
        val c = 2 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_MILES * c
    }

    private fun roadDistanceMiles(a: RouteStop, b: RouteStop): Double {
        return haversineMiles(a.latitude, a.longitude, b.latitude, b.longitude) * 1.24
    }
}
