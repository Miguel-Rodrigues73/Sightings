package pt.sightings.feature.capture

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

data class SensorReadings(
    val headingDeg: Double? = null,
    val lightLux: Double? = null,
    val pressureHpa: Double? = null,
)

/** Which sensors this device has. Missing ones are simply left out (device-based adaptation). */
data class SensorAvailability(
    val compass: Boolean = false,
    val light: Boolean = false,
    val pressure: Boolean = false,
)

/**
 * Compass (rotation vector), ambient light and barometer, live while the capture screen is
 * visible. Listeners are registered in [start] and removed in [stop] (tied to the screen's
 * lifecycle) so the sensors never run in the background and drain the battery.
 */
class FieldSensors(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val rotation: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val light: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val pressure: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE)

    val availability = SensorAvailability(compass = rotation != null, light = light != null, pressure = pressure != null)

    private val _readings = MutableStateFlow(SensorReadings())
    val readings: StateFlow<SensorReadings> = _readings.asStateFlow()

    private val rotationMatrix = FloatArray(9)
    private val cameraMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    fun start() {
        val manager = sensorManager ?: return
        rotation?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        light?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        pressure?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                // The phone is held upright to take a photo: remap axes so the azimuth is the
                // direction the back camera points at, not the direction of the phone's top edge.
                SensorManager.remapCoordinateSystem(rotationMatrix, SensorManager.AXIS_X, SensorManager.AXIS_Z, cameraMatrix)
                SensorManager.getOrientation(cameraMatrix, orientation)
                val degrees = (Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0
                _readings.update { current ->
                    // Ignore tiny jitter so the on-screen value doesn't flicker.
                    val previous = current.headingDeg
                    if (previous != null && angleDifference(previous, degrees) < 1.0) current
                    else current.copy(headingDeg = degrees)
                }
            }
            Sensor.TYPE_LIGHT -> _readings.update { it.copy(lightLux = event.values[0].toDouble()) }
            Sensor.TYPE_PRESSURE -> _readings.update { it.copy(pressureHpa = event.values[0].toDouble()) }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private fun angleDifference(a: Double, b: Double): Double {
        val diff = abs(a - b) % 360.0
        return if (diff > 180.0) 360.0 - diff else diff
    }
}

/**
 * One-shot location (not continuous tracking: we only need where the photo was taken), via
 * Google Play services' fused provider. Returns null when unavailable; callers degrade.
 */
class LocationReader(context: Context) {

    private val client = LocationServices.getFusedLocationProviderClient(context)

    @SuppressLint("MissingPermission") // the screen only calls this after the permission is granted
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
