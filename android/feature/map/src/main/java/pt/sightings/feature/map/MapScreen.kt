package pt.sightings.feature.map

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.LatLng
import pt.sightings.core.data.model.MapArea
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SightingSource
import pt.sightings.core.ui.components.MetricsRow
import pt.sightings.core.ui.components.OfflineBanner
import pt.sightings.core.ui.components.distanceLabel
import pt.sightings.core.ui.isCompactHeight
import pt.sightings.core.ui.labelRes
import pt.sightings.core.ui.messageRes

/** Stateful entry point used by the navigation graph. */
@Composable
fun MapRoute(
    viewModel: MapViewModel,
    hasFocus: Boolean,
    /** False when the map is a bottom-bar tab (nothing to go back to). */
    showBack: Boolean,
    onBack: () -> Unit,
    onSightingClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) viewModel.onLocateMe() else viewModel.onLocationDenied()
    }
    LaunchedEffect(Unit) { viewModel.onOpened(hasLocationPermission(context), hasFocus) }

    MapScreen(
        state = state,
        initialCamera = viewModel.lastCamera,
        showBack = showBack,
        onBack = onBack,
        onCategorySelected = viewModel::onCategorySelected,
        onAreaChanged = viewModel::onAreaChanged,
        onPinClick = viewModel::onPinsTapped,
        onNextInGroup = viewModel::onNextInGroup,
        onPreviousInGroup = viewModel::onPreviousInGroup,
        onMapClick = viewModel::onSelectionCleared,
        onCameraMoveDone = viewModel::onCameraMoveDone,
        onLocateMe = {
            // Asked the moment you tap it (approximate location is enough).
            if (hasLocationPermission(context)) {
                viewModel.onLocateMe()
            } else {
                locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
        },
        onLocationMessageShown = viewModel::onLocationMessageShown,
        onErrorShown = viewModel::onErrorShown,
        onOpenSighting = onSightingClick,
        onDirections = { sighting -> openDirections(context, sighting) },
        modifier = modifier,
    )
}

/** Stateless: renders MapUiState and reports events. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    state: MapUiState,
    initialCamera: MapCamera,
    showBack: Boolean,
    onBack: () -> Unit,
    onCategorySelected: (Category?) -> Unit,
    onAreaChanged: (MapArea, MapCamera) -> Unit,
    onPinClick: (List<Long>) -> Unit,
    onNextInGroup: () -> Unit,
    onPreviousInGroup: () -> Unit,
    onMapClick: () -> Unit,
    onCameraMoveDone: () -> Unit,
    onLocateMe: () -> Unit,
    onLocationMessageShown: () -> Unit,
    onErrorShown: () -> Unit,
    onOpenSighting: (Long) -> Unit,
    onDirections: (Sighting) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Phone held sideways: no title bar, the back button moves next to the filters.
    val compact = isCompactHeight()
    val snackbar = remember { SnackbarHostState() }
    val locationMessage = stringResource(R.string.map_location_unavailable)
    LaunchedEffect(state.locationUnavailable) {
        if (state.locationUnavailable) {
            snackbar.showSnackbar(locationMessage)
            onLocationMessageShown()
        }
    }
    val errorMessage = state.error?.let { stringResource(it.messageRes()) }
    LaunchedEffect(errorMessage) {
        if (errorMessage != null) {
            snackbar.showSnackbar(errorMessage)
            onErrorShown()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (!compact) {
            TopAppBar(
                title = { Text(stringResource(R.string.map_title)) },
                navigationIcon = { if (showBack) BackButton(onBack) },
                windowInsets = WindowInsets(0, 0, 0, 0),
            )
        }
        CategoryFilter(
            selected = state.category,
            onSelected = onCategorySelected,
            showBack = compact && showBack,
            onBack = onBack,
        )
        if (!state.isOnline) OfflineBanner(message = stringResource(R.string.map_offline))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            OsmMap(
                sightings = state.sightings,
                selectedId = state.selected?.id,
                myLocation = state.myLocation,
                initialCamera = initialCamera,
                cameraMove = state.cameraMove,
                onCameraMoveDone = onCameraMoveDone,
                onAreaChanged = onAreaChanged,
                onSightingClick = onPinClick,
                onMapClick = onMapClick,
                modifier = Modifier.fillMaxSize(),
            )

            Column(
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (state.isLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                when {
                    state.truncated -> Hint(stringResource(R.string.map_truncated))
                    state.sightings.isEmpty() && !state.isLoading -> Hint(stringResource(R.string.map_empty_area))
                }
            }

            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FloatingActionButton(onClick = onLocateMe) {
                    if (state.isLocating) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.LocationOn, contentDescription = stringResource(R.string.cd_my_location))
                    }
                }
                state.selected?.let { sighting ->
                    // Where it sits among overlapping pins: "2 of 3", or null when it is alone.
                    val members = state.selectedGroup.filter { id -> state.sightings.any { it.id == id } }
                    val position = members.indexOf(sighting.id).takeIf { members.size > 1 && it >= 0 }
                    SelectedSightingCard(
                        sighting = sighting,
                        myLocation = state.myLocation,
                        groupPosition = position?.let { it + 1 to members.size },
                        onOpen = { onOpenSighting(sighting.id) },
                        onDirections = { onDirections(sighting) },
                        onPrevious = onPreviousInGroup,
                        onNext = onNextInGroup,
                        onClose = onMapClick,
                    )
                }
                SnackbarHost(snackbar)
            }
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
    }
}

/** Category chips; each has its pin colour, so the row is also the map's legend. */
@Composable
private fun CategoryFilter(
    selected: Category?,
    onSelected: (Category?) -> Unit,
    showBack: Boolean,
    onBack: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showBack) BackButton(onBack)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                item {
                    FilterChip(
                        selected = selected == null,
                        onClick = { onSelected(null) },
                        label = { Text(stringResource(R.string.filter_all)) },
                    )
                }
                items(Category.entries) { category ->
                    FilterChip(
                        selected = selected == category,
                        onClick = { onSelected(if (selected == category) null else category) },
                        label = { Text(stringResource(category.labelRes())) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(Color(categoryColor(category)), CircleShape),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.inverseSurface,
        modifier = Modifier.padding(8.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.inverseOnSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/** The card for the tapped pin: tap it (or View) to open the sighting. */
@Composable
private fun SelectedSightingCard(
    sighting: Sighting,
    myLocation: LatLng?,
    /** (position, total) among pins at the same spot, or null when there is only this one. */
    groupPosition: Pair<Int, Int>?,
    onOpen: () -> Unit,
    onDirections: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    Card(
        onClick = onOpen,
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.padding(start = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = sighting.thumbUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(sighting.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.map_by_author, stringResource(sighting.category.labelRes()), sighting.authorUsername),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sighting.source == SightingSource.IMPORTED) {
                    Text(
                        stringResource(R.string.map_location_by_hand),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val lat = sighting.latitude
                val lng = sighting.longitude
                if (myLocation != null && lat != null && lng != null) {
                    Text(
                        distanceLabel(myLocation.distanceTo(lat, lng)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                MetricsRow(sighting)
            }
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.Top)) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_close))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDirections) { Text(stringResource(R.string.action_directions)) }
            Spacer(modifier = Modifier.weight(1f))
            groupPosition?.let { (position, total) ->
                IconButton(onClick = onPrevious) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.cd_previous_here))
                }
                Text(
                    stringResource(R.string.map_group_position, position, total),
                    style = MaterialTheme.typography.labelLarge,
                )
                IconButton(onClick = onNext) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.cd_next_here))
                }
                Spacer(modifier = Modifier.weight(1f))
            }
            FilledTonalButton(onClick = onOpen) { Text(stringResource(R.string.action_view)) }
        }
    }
}

private fun hasLocationPermission(context: Context): Boolean =
    listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

/** Hands the place to a maps app for directions (or to openstreetmap.org if there is none). */
private fun openDirections(context: Context, sighting: Sighting) {
    val lat = sighting.latitude ?: return
    val lng = sighting.longitude ?: return
    val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(sighting.title)})")
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=16/$lat/$lng")))
    }
}
