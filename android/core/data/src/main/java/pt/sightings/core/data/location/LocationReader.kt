package pt.sightings.core.data.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One-shot location (not continuous tracking), via Google Play services' fused provider. Used
 * when taking a live photo and when sorting the feed by distance. Returns null when unavailable
 * (no permission, GPS off, timeout); callers degrade.
 */
class LocationReader(context: Context) {

    private val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)

    @SuppressLint("MissingPermission") // screens only call this after the permission is granted
    suspend fun current(): Location? = try {
        val cancellation = CancellationTokenSource()
        try {
            withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
                client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellation.token).await()
            } ?: client.lastLocation.await()
        } finally {
            cancellation.cancel() // stop the GPS request if we timed out or the screen closed
        }
    } catch (e: SecurityException) {
        null
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }

    private companion object {
        const val LOCATION_TIMEOUT_MS = 10_000L
    }
}
