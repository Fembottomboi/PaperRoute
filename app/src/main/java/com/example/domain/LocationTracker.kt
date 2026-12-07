package com.example.domain

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class CarrierLocation(
    val latitude: Double,
    val longitude: Double,
    val bearingDeg: Float,
    val accuracyMeters: Float
)

class LocationTracker(context: Context) {
    private val fusedClient = LocationServices.getFusedLocationProviderClient(context.applicationContext)

    @SuppressLint("MissingPermission")
    fun observeLocation(): Flow<CarrierLocation> = callbackFlow {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
            .setMinUpdateIntervalMillis(1500L)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                trySend(
                    CarrierLocation(
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        bearingDeg = loc.bearing,
                        accuracyMeters = loc.accuracy
                    )
                )
            }
        }

        fusedClient.lastLocation.addOnSuccessListener { last ->
            if (last != null) {
                trySend(
                    CarrierLocation(
                        latitude = last.latitude,
                        longitude = last.longitude,
                        bearingDeg = last.bearing,
                        accuracyMeters = last.accuracy
                    )
                )
            }
        }

        fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        awaitClose { fusedClient.removeLocationUpdates(callback) }
    }
}
