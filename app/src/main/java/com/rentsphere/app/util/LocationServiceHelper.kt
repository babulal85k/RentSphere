package com.rentsphere.app.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

data class ResolvedDeviceLocation(
    val latitude: Double,
    val longitude: Double,
    val city: String = "",
    val state: String = "",
    val pinCode: String = "",
    val addressLine: String = ""
)

object LocationServiceHelper {

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocation(context: Context): Result<ResolvedDeviceLocation> = runCatching {
        if (!hasLocationPermission(context)) {
            throw SecurityException("Location permission is required to detect your current GPS position.")
        }

        val fusedClient = LocationServices.getFusedLocationProviderClient(context)
        val cts = CancellationTokenSource()

        val location = runCatching {
            fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await()
        }.getOrNull() ?: runCatching {
            fusedClient.lastLocation.await()
        }.getOrNull()
            ?: throw IllegalStateException("Unable to read GPS signal right now. Please turn on device Location (GPS) and retry.")

        val lat = location.latitude
        val lng = location.longitude
        val geocoded = reverseGeocode(context, lat, lng)

        ResolvedDeviceLocation(
            latitude = lat,
            longitude = lng,
            city = geocoded?.locality?.ifBlank { geocoded.subAdminArea.orEmpty() }.orEmpty(),
            state = geocoded?.adminArea.orEmpty(),
            pinCode = geocoded?.postalCode?.filter { it.isDigit() }?.take(6).orEmpty(),
            addressLine = geocoded?.getAddressLine(0).orEmpty()
        )
    }

    private suspend fun reverseGeocode(context: Context, lat: Double, lng: Double): android.location.Address? {
        if (!Geocoder.isPresent()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val geocoder = Geocoder(context, Locale.getDefault())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(lat, lng, 1) { addresses ->
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
                }
            }.getOrNull()
        }
    }
}
