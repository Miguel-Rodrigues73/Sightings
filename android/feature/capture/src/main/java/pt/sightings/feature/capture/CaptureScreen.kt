package pt.sightings.feature.capture

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import java.io.File
import java.util.Locale
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.PendingUpload
import pt.sightings.core.data.model.SightingSource
import pt.sightings.core.data.model.UploadState
import pt.sightings.core.ui.components.OfflineBanner
import pt.sightings.core.ui.components.SoundPlayer
import pt.sightings.core.ui.components.formatClock
import pt.sightings.core.ui.labelRes

private val LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureRoute(viewModel: CaptureViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // --- permissions, asked at the point of use ---------------------------------------------
    var askedLocation by rememberSaveable { mutableStateOf(false) }
    var askedNotifications by rememberSaveable { mutableStateOf(false) }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        viewModel.onLocationPermissionResult(result.values.any { it })
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.publish() // publish whatever the answer: notifications are optional
    }
    val microphoneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.onStartRecording() else viewModel.onMicrophoneDenied()
    }

    // Sensors run only while this screen is visible (registered on start, removed on stop).
    LifecycleStartEffect(Unit) {
        val granted = hasLocationPermission(context)
        viewModel.onScreenVisible(granted)
        if (!granted && !askedLocation) {
            askedLocation = true
            locationLauncher.launch(LOCATION_PERMISSIONS)
        }
        onStopOrDispose { viewModel.onScreenHidden() }
    }

    // --- camera and gallery ------------------------------------------------------------------
    var pendingCameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        pendingCameraUri?.let { viewModel.onPhotoTaken(it, success) }
        pendingCameraUri = null
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.onPhotoImported(uri.toString())
    }

    CaptureScreen(
        state = state,
        onTakePhoto = {
            val uri = newCaptureUri(context)
            pendingCameraUri = uri.toString()
            viewModel.onShutterPressed()
            try {
                cameraLauncher.launch(uri)
            } catch (_: ActivityNotFoundException) {
                pendingCameraUri = null
                viewModel.onCameraUnavailable()
            }
        },
        onPickFromGallery = {
            galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onAllowLocation = {
            val activity = context.findActivity()
            val canAskAgain = activity == null ||
                LOCATION_PERMISSIONS.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
            if (canAskAgain || !askedLocation) {
                askedLocation = true
                locationLauncher.launch(LOCATION_PERMISSIONS)
            } else {
                openAppSettings(context) // "Don't ask again": only the user can change it now
            }
        },
        onRetryLocation = { viewModel.onLocationPermissionResult(hasLocationPermission(context)) },
        onTitleChange = viewModel::onTitleChange,
        onDescriptionChange = viewModel::onDescriptionChange,
        onCategorySelected = viewModel::onCategorySelected,
        onPublish = {
            val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            if (needsNotificationPermission && !askedNotifications) {
                askedNotifications = true
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.publish()
            }
        },
        onRetryUpload = viewModel::retryUpload,
        onDiscardUpload = viewModel::discardUpload,
        onDiscardDraft = viewModel::discardDraft,
        onRecordSound = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) viewModel.onStartRecording() else microphoneLauncher.launch(Manifest.permission.RECORD_AUDIO)
        },
        onStopRecording = viewModel::onStopRecording,
        onRemoveSound = viewModel::onRemoveSound,
        onMessageShown = viewModel::onMessageShown,
        onManualLocationSet = viewModel::onManualLocationSet,
        onManualLocationCleared = viewModel::onManualLocationCleared,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CaptureScreen(
    state: CaptureUiState,
    onTakePhoto: () -> Unit,
    onPickFromGallery: () -> Unit,
    onAllowLocation: () -> Unit,
    onRetryLocation: () -> Unit,
    onTitleChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onCategorySelected: (Category) -> Unit,
    onPublish: () -> Unit,
    onRetryUpload: (Long) -> Unit,
    onDiscardUpload: (Long) -> Unit,
    onDiscardDraft: () -> Unit,
    onRecordSound: () -> Unit,
    onStopRecording: () -> Unit,
    onRemoveSound: () -> Unit,
    onMessageShown: () -> Unit,
    onManualLocationSet: (latitude: Double, longitude: Double) -> Unit,
    onManualLocationCleared: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.capture_discard_title)) },
            text = { Text(stringResource(R.string.capture_discard_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onDiscardDraft()
                }) { Text(stringResource(R.string.capture_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.capture_keep_editing)) }
            },
        )
    }
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.capture_title)) },
            actions = {
                // Once a photo is chosen, this is the way out (leaving the tab keeps the draft).
                if (state.photoUri != null && !state.isPublishing) {
                    TextButton(onClick = { confirmDiscard = true }) {
                        Icon(Icons.Default.Close, contentDescription = null)
                        Text(stringResource(R.string.capture_discard), modifier = Modifier.padding(start = 4.dp))
                    }
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (!state.isOnline) OfflineBanner(message = stringResource(R.string.capture_offline_banner))
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.lastPublishedTitle?.let { PublishedCard(it, state.isOnline, state.isLastPublishedLive) }
            state.message?.let { message ->
                LaunchedEffect(message) { kotlinx.coroutines.delay(4000); onMessageShown() }
                NoticeCard(
                    text = stringResource(
                        when (message) {
                            CaptureMessage.PUBLISH_FAILED -> R.string.capture_publish_failed
                            CaptureMessage.CAMERA_UNAVAILABLE -> R.string.capture_no_camera
                            CaptureMessage.MICROPHONE_UNAVAILABLE -> R.string.capture_sound_mic_busy
                            CaptureMessage.MICROPHONE_DENIED -> R.string.capture_sound_denied
                        },
                    ),
                    isWarning = true,
                )
            }

            LiveFieldData(state, onAllowLocation, onRetryLocation)

            // --- photo ---
            val photo = state.photoUri
            if (photo == null) {
                Text(stringResource(R.string.capture_photo_prompt), style = MaterialTheme.typography.titleMedium)
                Button(onClick = onTakePhoto, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.capture_take_photo))
                }
                OutlinedButton(onClick = onPickFromGallery, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.capture_from_gallery))
                }
                Text(
                    stringResource(R.string.capture_sources_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                AsyncImage(
                    model = photo,
                    contentDescription = stringResource(R.string.capture_preview),
                    contentScale = ContentScale.Fit, // the whole photo, portrait or landscape
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 420.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onTakePhoto, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.capture_retake))
                    }
                    OutlinedButton(onClick = onPickFromGallery, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.capture_other_photo))
                    }
                }
                var pickingLocation by rememberSaveable { mutableStateOf(false) }
                RecordedData(state, onAddLocation = { pickingLocation = true }, onClearLocation = onManualLocationCleared)
                if (pickingLocation) {
                    LocationPickerDialog(
                        initial = state.fieldData?.location,
                        here = state.liveLocation,
                        onConfirm = { lat, lng ->
                            onManualLocationSet(lat, lng)
                            pickingLocation = false
                        },
                        onDismiss = { pickingLocation = false },
                    )
                }
                if (state.canRecordSound) SoundSection(state, onRecordSound, onStopRecording, onRemoveSound)

                // --- details ---
                OutlinedTextField(
                    value = state.title,
                    onValueChange = onTitleChange,
                    label = { Text(stringResource(R.string.capture_field_title)) },
                    placeholder = { Text(stringResource(R.string.capture_field_title_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.capture_field_category), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Category.entries.forEach { category ->
                        FilterChip(
                            selected = state.category == category,
                            onClick = { onCategorySelected(category) },
                            label = { Text(stringResource(category.labelRes())) },
                        )
                    }
                }
                OutlinedTextField(
                    value = state.description,
                    onValueChange = onDescriptionChange,
                    label = { Text(stringResource(R.string.capture_field_description)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = onPublish, enabled = state.canPublish, modifier = Modifier.fillMaxWidth()) {
                    if (state.isPublishing) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.capture_publish))
                    }
                }
                Text(
                    stringResource(if (state.isOnline) R.string.capture_publish_hint else R.string.capture_publish_hint_offline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.pending.isNotEmpty()) {
                PendingUploads(state.pending, state.isOnline, onRetryUpload, onDiscardUpload)
            }
        }
    }
}

/** Live readings while framing the shot: proof that the app is reading the device's sensors. */
@Composable
private fun LiveFieldData(state: CaptureUiState, onAllowLocation: () -> Unit, onRetryLocation: () -> Unit) {
    Card {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.capture_live_title), style = MaterialTheme.typography.titleSmall)
            Reading(
                R.string.capture_compass,
                when {
                    !state.availability.compass -> stringResource(R.string.capture_not_available)
                    state.liveReadings.headingDeg == null -> stringResource(R.string.capture_waiting)
                    else -> headingText(state.liveReadings.headingDeg)
                },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Reading(R.string.capture_gps, locationText(state), modifier = Modifier.weight(1f))
                when (state.locationStatus) {
                    LocationStatus.NO_PERMISSION -> TextButton(onClick = onAllowLocation) {
                        Text(stringResource(R.string.capture_allow_location))
                    }
                    LocationStatus.UNAVAILABLE, LocationStatus.FOUND -> TextButton(onClick = onRetryLocation) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.cd_refresh_location))
                    }
                    LocationStatus.LOCATING -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
            if (state.availability.light) {
                Reading(
                    R.string.capture_light,
                    state.liveReadings.lightLux?.let { String.format(Locale.getDefault(), "%,.0f lx", it) }
                        ?: stringResource(R.string.capture_waiting),
                )
            }
            if (state.availability.pressure) {
                Reading(
                    R.string.capture_pressure,
                    state.liveReadings.pressureHpa?.let { String.format(Locale.getDefault(), "%.1f hPa", it) }
                        ?: stringResource(R.string.capture_waiting),
                )
            }
            if (state.locationStatus == LocationStatus.NO_PERMISSION) {
                Text(
                    stringResource(R.string.capture_location_denied),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** What will actually be stored with this sighting. */
@Composable
private fun SoundSection(
    state: CaptureUiState,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    onRemove: () -> Unit,
) {
    Card {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.capture_sound_title), style = MaterialTheme.typography.titleSmall)
            val sound = state.soundPath
            when {
                state.isRecording -> {
                    Text(
                        stringResource(
                            R.string.capture_sound_recording,
                            formatClock(state.recordingMillis),
                            formatClock(CaptureViewModel.MAX_RECORDING_MS),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    // Live microphone level: shows the hardware is really listening.
                    LinearProgressIndicator(progress = { state.soundLevel.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = onStop, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.capture_sound_stop))
                    }
                }
                sound != null -> {
                    SoundPlayer(sound, knownDurationMillis = state.soundDurationMillis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onRecord, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.capture_sound_again))
                        }
                        OutlinedButton(onClick = onRemove, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.capture_sound_remove))
                        }
                    }
                }
                else -> {
                    Text(
                        stringResource(R.string.capture_sound_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onRecord, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.capture_sound_record))
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordedData(state: CaptureUiState, onAddLocation: () -> Unit, onClearLocation: () -> Unit) {
    val data = state.fieldData ?: return
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.source == SightingSource.IMPORTED) {
                Text(stringResource(R.string.capture_imported_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.capture_imported_body), style = MaterialTheme.typography.bodySmall)
                // No sensor data, but you can say where it was taken: marked as set by hand.
                val manual = data.location
                if (manual == null) {
                    OutlinedButton(onClick = onAddLocation) { Text(stringResource(R.string.capture_add_location)) }
                } else {
                    Reading(
                        R.string.capture_manual_location,
                        String.format(Locale.US, "%.5f, %.5f", manual.latitude, manual.longitude),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onAddLocation) { Text(stringResource(R.string.capture_change_location)) }
                        TextButton(onClick = onClearLocation) { Text(stringResource(R.string.capture_remove_location)) }
                    }
                }
                return@Column
            }
            Text(stringResource(R.string.capture_recorded_title), style = MaterialTheme.typography.titleSmall)
            Reading(
                R.string.capture_gps,
                data.location?.let { String.format(Locale.US, "%.5f, %.5f", it.latitude, it.longitude) }
                    ?: stringResource(R.string.capture_not_recorded),
            )
            Reading(R.string.capture_compass, data.headingDeg?.let { headingText(it) } ?: stringResource(R.string.capture_not_recorded))
            data.lightLux?.let { Reading(R.string.capture_light, String.format(Locale.getDefault(), "%,.0f lx", it)) }
            data.pressureHpa?.let { Reading(R.string.capture_pressure, String.format(Locale.getDefault(), "%.1f hPa", it)) }
        }
    }
}

@Composable
private fun PendingUploads(
    pending: List<PendingUpload>,
    isOnline: Boolean,
    onRetry: (Long) -> Unit,
    onDiscard: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.capture_queue_title), style = MaterialTheme.typography.titleSmall)
        pending.forEach { upload ->
            Card {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(
                        model = File(upload.photoPath),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(upload.title, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(
                                when {
                                    upload.state == UploadState.FAILED -> R.string.capture_queue_failed
                                    upload.state == UploadState.UPLOADING -> R.string.capture_queue_uploading
                                    !isOnline -> R.string.capture_queue_waiting
                                    upload.lastError != null -> R.string.capture_queue_retrying
                                    else -> R.string.capture_queue_queued
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (upload.state == UploadState.FAILED) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (upload.state == UploadState.FAILED) {
                        TextButton(onClick = { onRetry(upload.id) }) { Text(stringResource(R.string.capture_queue_retry)) }
                        TextButton(onClick = { onDiscard(upload.id) }) { Text(stringResource(R.string.capture_queue_discard)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PublishedCard(title: String, isOnline: Boolean, isLive: Boolean) {
    NoticeCard(
        text = stringResource(
            when {
                isLive -> R.string.capture_published_live
                isOnline -> R.string.capture_published
                else -> R.string.capture_published_offline
            },
            title,
        ),
        isWarning = false,
    )
}

@Composable
private fun NoticeCard(text: String, isWarning: Boolean) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isWarning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(if (isWarning) Icons.Default.Warning else Icons.Default.CheckCircle, contentDescription = null)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Reading(label: Int, value: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun locationText(state: CaptureUiState): String {
    val location = state.liveLocation
    return when {
        location != null -> buildString {
            append(String.format(Locale.US, "%.5f, %.5f", location.latitude, location.longitude))
            location.accuracyMeters?.let { append(String.format(Locale.getDefault(), " (±%.0f m)", it)) }
        }
        state.locationStatus == LocationStatus.LOCATING -> stringResource(R.string.capture_locating)
        state.locationStatus == LocationStatus.NO_PERMISSION -> stringResource(R.string.capture_location_off)
        else -> stringResource(R.string.capture_not_available)
    }
}

private fun headingText(degrees: Double): String {
    val points = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val point = points[(((degrees % 360) + 360) % 360 / 45.0 + 0.5).toInt() % 8]
    return String.format(Locale.getDefault(), "%.0f° %s", degrees, point)
}

// --- Android plumbing ------------------------------------------------------------------------

private fun hasLocationPermission(context: Context): Boolean = LOCATION_PERMISSIONS.any {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

/** A private cache file the camera app may write to (shared through our FileProvider). */
private fun newCaptureUri(context: Context): Uri {
    val dir = File(context.cacheDir, "captures").apply { mkdirs() }
    val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.capture.fileprovider", file)
}

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
