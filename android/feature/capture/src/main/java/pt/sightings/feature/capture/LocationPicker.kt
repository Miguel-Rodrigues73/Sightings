package pt.sightings.feature.capture

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import pt.sightings.core.ui.theme.SightingsGreen
import java.io.File
import org.osmdroid.util.GeoPoint as MapPoint

/**
 * Where was this gallery photo taken? A full-screen map with a pin fixed in the middle: you move
 * the map until the pin sits on the place, then confirm. Only for imported photos: a live
 * photo's location always comes from GPS. The result is labelled "set by hand" everywhere.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocationPickerDialog(
    /** The location already chosen, if any (the map starts there). */
    initial: GeoPoint?,
    /** The phone's current GPS fix, for "Use where I am now"; null if there is none. */
    here: GeoPoint?,
    onConfirm: (latitude: Double, longitude: Double) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val start = initial ?: here
    val map = remember {
        configureOsmdroid(context)
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setTilesScaledToDpi(true)
            setVerticalMapRepetitionEnabled(false)
            setMinZoomLevel(3.0)
            setMaxZoomLevel(19.0)
            controller.setZoom(if (start != null) 16.0 else 12.0)
            controller.setCenter(MapPoint(start?.latitude ?: PORTO_LAT, start?.longitude ?: PORTO_LNG))
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            map.onDetach()
        }
    }

    // A full-screen dialog can reach under the phone's navigation bar, and on some phones the
    // insets that would keep it clear aren't reported. So nothing sits at the bottom edge:
    // confirm (Done) and cancel (X) are in the top bar, and the other controls are at the top.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                TopAppBar(
                    title = { Text(stringResource(R.string.picker_title)) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.picker_cancel))
                        }
                    },
                    actions = {
                        TextButton(onClick = {
                            val centre = map.mapCenter
                            onConfirm(centre.latitude, centre.longitude)
                        }) {
                            Text(stringResource(R.string.picker_done))
                        }
                    },
                    windowInsets = WindowInsets(0, 0, 0, 0),
                )
                Text(
                    stringResource(R.string.picker_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(factory = { map }, modifier = Modifier.fillMaxSize().clipToBounds())
                    // The pin stays in the middle; its tip marks the spot.
                    Icon(
                        Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = SightingsGreen,
                        modifier = Modifier.align(Alignment.Center).offset(y = (-20).dp).size(40.dp),
                    )
                    // OpenStreetMap's licence asks for this credit on the map.
                    Text(
                        stringResource(R.string.picker_osm_credit),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                    )
                    if (here != null) {
                        ExtendedFloatingActionButton(
                            onClick = { map.controller.animateTo(MapPoint(here.latitude, here.longitude), 17.0, 600L) },
                            modifier = Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 12.dp),
                        ) {
                            Text(stringResource(R.string.picker_use_here))
                        }
                    }
                }
            }
        }
    }
}

/** OpenStreetMap's tile policy asks apps to identify themselves; tiles are cached in app storage. */
private fun configureOsmdroid(context: Context) {
    val config = Configuration.getInstance()
    config.load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    config.userAgentValue = context.packageName
    val base = File(context.cacheDir, "osmdroid")
    config.osmdroidBasePath = base
    config.osmdroidTileCache = File(base, "tiles")
}

/** Porto, when there is neither a chosen location nor a GPS fix. */
private const val PORTO_LAT = 41.1579
private const val PORTO_LNG = -8.6291
