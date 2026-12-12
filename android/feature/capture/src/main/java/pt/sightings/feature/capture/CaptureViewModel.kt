package pt.sightings.feature.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pt.sightings.core.data.location.LocationReader
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.PendingUpload
import pt.sightings.core.data.model.SightingDraft
import pt.sightings.core.data.model.SightingSource
import pt.sightings.core.data.upload.UploadRepository

data class GeoPoint(val latitude: Double, val longitude: Double, val accuracyMeters: Float?)

/** The field data stored with the photo, frozen at the moment the shutter button was pressed. */
data class FieldData(
    val location: GeoPoint? = null,
    val headingDeg: Double? = null,
    val lightLux: Double? = null,
    val pressureHpa: Double? = null,
    val takenAtMillis: Long = System.currentTimeMillis(),
)

enum class LocationStatus { NO_PERMISSION, LOCATING, FOUND, UNAVAILABLE }

enum class CaptureMessage { PUBLISH_FAILED, CAMERA_UNAVAILABLE, MICROPHONE_UNAVAILABLE, MICROPHONE_DENIED }

data class CaptureUiState(
    val photoUri: String? = null,
    val source: SightingSource? = null,
    val title: String = "",
    val description: String = "",
    val category: Category? = null,
    /** Live values for the on-screen compass and readings. */
    val liveReadings: SensorReadings = SensorReadings(),
    val liveLocation: GeoPoint? = null,
    val locationStatus: LocationStatus = LocationStatus.NO_PERMISSION,
    val availability: SensorAvailability = SensorAvailability(),
    /** What will be saved: frozen at capture time (live) or empty (imported). */
    val fieldData: FieldData? = null,
    val pending: List<PendingUpload> = emptyList(),
    // --- optional sound, recorded with the microphone ---
    val canRecordSound: Boolean = false,
    val isRecording: Boolean = false,
    val recordingMillis: Long = 0,
    /** Loudness 0..1 while recording, for the level meter. */
    val soundLevel: Float = 0f,
    /** The kept recording (a file in the app's cache). */
    val soundPath: String? = null,
    val soundDurationMillis: Long = 0,
    val isPublishing: Boolean = false,
    val isOnline: Boolean = true,
    /** Title of the sighting just published, for the confirmation card. */
    val lastPublishedTitle: String? = null,
    /** Its row in the upload queue; once that row has appeared and gone again, it's live. */
    val lastPublishedPendingId: Long? = null,
    val lastPublishedSeenInQueue: Boolean = false,
    val message: CaptureMessage? = null,
) {
    val canPublish: Boolean
        get() = photoUri != null && title.isNotBlank() && category != null && !isPublishing && !isRecording

    /** The confirmation card switches to "Published ✓" when the upload has finished. */
    val isLastPublishedLive: Boolean
        get() = lastPublishedSeenInQueue && pending.none { it.id == lastPublishedPendingId }
}

class CaptureViewModel(
    private val uploads: UploadRepository,
    private val sensors: FieldSensors,
    private val locationReader: LocationReader,
    networkStatus: Flow<NetworkStatus>,
    private val recorder: SoundRecorder,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        CaptureUiState(availability = sensors.availability, canRecordSound = recorder.isAvailable),
    )
    private var recordingJob: Job? = null
    val uiState: StateFlow<CaptureUiState> = _uiState.asStateFlow()

    /** Field data frozen when the shutter was pressed, applied once the camera returns a photo. */
    private var frozenAtShutter: FieldData? = null
    private var locationJob: Job? = null

    init {
        viewModelScope.launch {
            sensors.readings.collect { readings -> _uiState.update { it.copy(liveReadings = readings) } }
        }
        viewModelScope.launch {
            uploads.observePending().collect { list ->
                _uiState.update { state ->
                    val inQueue = list.any { it.id == state.lastPublishedPendingId }
                    state.copy(pending = list, lastPublishedSeenInQueue = state.lastPublishedSeenInQueue || inQueue)
                }
            }
        }
        viewModelScope.launch {
            networkStatus.collect { status -> _uiState.update { it.copy(isOnline = status.isOnline) } }
        }
    }

    // --- lifecycle: sensors only run while the screen is visible ------------------------------

    fun onScreenVisible(hasLocationPermission: Boolean) {
        sensors.start()
        onLocationPermissionResult(hasLocationPermission)
    }

    fun onScreenHidden() {
        sensors.stop()
        if (_uiState.value.isRecording) onStopRecording() // keep what was recorded so far
    }

    fun onLocationPermissionResult(granted: Boolean) {
        if (!granted) {
            _uiState.update { it.copy(locationStatus = LocationStatus.NO_PERMISSION) }
            return
        }
        if (locationJob?.isActive == true) return
        locationJob = viewModelScope.launch {
            _uiState.update {
                it.copy(locationStatus = if (it.liveLocation == null) LocationStatus.LOCATING else LocationStatus.FOUND)
            }
            val location = locationReader.current()
            _uiState.update { state ->
                if (location == null) {
                    state.copy(locationStatus = if (state.liveLocation == null) LocationStatus.UNAVAILABLE else LocationStatus.FOUND)
                } else {
                    state.copy(
                        liveLocation = GeoPoint(location.latitude, location.longitude, if (location.hasAccuracy()) location.accuracy else null),
                        locationStatus = LocationStatus.FOUND,
                    )
                }
            }
        }
    }

    // --- photo ---------------------------------------------------------------------------------

    /** Called just before launching the camera: the direction you're facing *now* is what counts. */
    fun onShutterPressed() {
        val state = _uiState.value
        frozenAtShutter = FieldData(
            location = state.liveLocation,
            headingDeg = state.liveReadings.headingDeg,
            lightLux = state.liveReadings.lightLux,
            pressureHpa = state.liveReadings.pressureHpa,
            takenAtMillis = System.currentTimeMillis(),
        )
    }

    fun onPhotoTaken(uri: String, success: Boolean) {
        if (!success) return // cancelled in the camera app: keep whatever we had
        val state = _uiState.value
        // If the ViewModel was recreated while the camera was open, fall back to current values.
        val frozen = frozenAtShutter ?: FieldData(
            location = state.liveLocation,
            headingDeg = state.liveReadings.headingDeg,
            lightLux = state.liveReadings.lightLux,
            pressureHpa = state.liveReadings.pressureHpa,
        )
        // GPS may have found us while the camera was open.
        val withLocation = if (frozen.location == null) frozen.copy(location = state.liveLocation) else frozen
        frozenAtShutter = null
        _uiState.update {
            it.copy(photoUri = uri, source = SightingSource.LIVE, fieldData = withLocation, lastPublishedTitle = null)
        }
    }

    fun onCameraUnavailable() = _uiState.update { it.copy(message = CaptureMessage.CAMERA_UNAVAILABLE) }

    /** Gallery photos weren't taken by this app: no sensor data is attached, and they're labelled "Imported". */
    fun onPhotoImported(uri: String) = _uiState.update {
        it.copy(photoUri = uri, source = SightingSource.IMPORTED, fieldData = FieldData(), lastPublishedTitle = null)
    }

    /**
     * Gallery photos only: where it was taken, marked by hand on a map. Live photos keep their
     * GPS location, which can't be changed. Published as an imported sighting, so it is always
     * shown as "set by hand" and never counts as a GPS location.
     */
    fun onManualLocationSet(latitude: Double, longitude: Double) = _uiState.update {
        if (it.source != SightingSource.IMPORTED) {
            it
        } else {
            it.copy(fieldData = (it.fieldData ?: FieldData()).copy(location = GeoPoint(latitude, longitude, null)))
        }
    }

    fun onManualLocationCleared() = _uiState.update {
        if (it.source != SightingSource.IMPORTED) it else it.copy(fieldData = it.fieldData?.copy(location = null))
    }

    // --- form ----------------------------------------------------------------------------------

    fun onTitleChange(text: String) = _uiState.update { it.copy(title = text.take(80)) }

    fun onDescriptionChange(text: String) = _uiState.update { it.copy(description = text.take(1000)) }

    fun onCategorySelected(category: Category) = _uiState.update { it.copy(category = category) }

    fun onMessageShown() = _uiState.update { it.copy(message = null) }

    // --- sound ---------------------------------------------------------------------------------

    /** Called once the screen has the microphone permission. */
    fun onStartRecording() {
        if (_uiState.value.isRecording) return
        if (!recorder.start()) {
            _uiState.update { it.copy(message = CaptureMessage.MICROPHONE_UNAVAILABLE) }
            return
        }
        _uiState.value.soundPath?.let { File(it).delete() } // replaced by the new recording
        _uiState.update { it.copy(isRecording = true, recordingMillis = 0, soundLevel = 0f, soundPath = null) }
        recordingJob = viewModelScope.launch {
            var elapsed = 0L
            while (isActive) {
                delay(TICK_MS)
                elapsed += TICK_MS
                _uiState.update { it.copy(recordingMillis = elapsed, soundLevel = recorder.level()) }
                if (elapsed >= MAX_RECORDING_MS) {
                    onStopRecording()
                    break
                }
            }
        }
    }

    fun onStopRecording() {
        if (!_uiState.value.isRecording) return
        recordingJob?.cancel()
        recordingJob = null
        val file = recorder.stop()
        _uiState.update {
            it.copy(
                isRecording = false,
                soundLevel = 0f,
                soundPath = file?.absolutePath,
                soundDurationMillis = if (file != null) it.recordingMillis else 0,
            )
        }
    }

    fun onMicrophoneDenied() = _uiState.update { it.copy(message = CaptureMessage.MICROPHONE_DENIED) }

    fun onRemoveSound() {
        _uiState.value.soundPath?.let { File(it).delete() }
        _uiState.update { it.copy(soundPath = null, soundDurationMillis = 0) }
    }

    /** Throws away the photo and everything typed: back to the start of Post. */
    fun discardDraft() {
        frozenAtShutter = null
        recordingJob?.cancel()
        recorder.cancel()
        _uiState.value.soundPath?.let { File(it).delete() }
        _uiState.update {
            CaptureUiState(
                availability = it.availability,
                canRecordSound = it.canRecordSound,
                liveReadings = it.liveReadings,
                liveLocation = it.liveLocation,
                locationStatus = it.locationStatus,
                pending = it.pending,
                isOnline = it.isOnline,
            )
        }
    }

    fun publish() {
        val state = _uiState.value
        if (!state.canPublish) return
        val photo = state.photoUri ?: return
        val category = state.category ?: return
        val data = state.fieldData ?: FieldData()
        _uiState.update { it.copy(isPublishing = true, message = null) }
        viewModelScope.launch {
            uploads.enqueue(
                SightingDraft(
                    photoUri = photo,
                    title = state.title,
                    description = state.description,
                    category = category,
                    source = state.source ?: SightingSource.IMPORTED,
                    latitude = data.location?.latitude,
                    longitude = data.location?.longitude,
                    headingDeg = data.headingDeg,
                    lightLux = data.lightLux,
                    pressureHpa = data.pressureHpa,
                    takenAtMillis = data.takenAtMillis,
                    audioPath = state.soundPath,
                ),
            ).onSuccess { pendingId ->
                // Saved on the phone: reset the form. The upload continues in the background.
                _uiState.update {
                    CaptureUiState(
                        availability = it.availability,
                        canRecordSound = it.canRecordSound,
                        liveReadings = it.liveReadings,
                        liveLocation = it.liveLocation,
                        locationStatus = it.locationStatus,
                        pending = it.pending,
                        isOnline = it.isOnline,
                        lastPublishedTitle = state.title.trim(),
                        lastPublishedPendingId = pendingId,
                        lastPublishedSeenInQueue = it.pending.any { upload -> upload.id == pendingId },
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isPublishing = false, message = CaptureMessage.PUBLISH_FAILED) }
            }
        }
    }

    fun retryUpload(id: Long) {
        viewModelScope.launch { uploads.retry(id) }
    }

    fun discardUpload(id: Long) {
        viewModelScope.launch { uploads.discard(id) }
    }

    override fun onCleared() {
        sensors.stop()
        recorder.cancel()
    }

    companion object {
        fun factory(
            uploads: UploadRepository,
            sensors: FieldSensors,
            locationReader: LocationReader,
            networkStatus: Flow<NetworkStatus>,
            recorder: SoundRecorder,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { CaptureViewModel(uploads, sensors, locationReader, networkStatus, recorder) }
        }

        const val MAX_RECORDING_MS = 30_000L
        private const val TICK_MS = 100L
    }
}
