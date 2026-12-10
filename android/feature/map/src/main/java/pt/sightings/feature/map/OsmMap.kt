package pt.sightings.feature.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.LatLng
import pt.sightings.core.data.model.MapArea
import pt.sightings.core.data.model.Sighting
import java.io.File
import kotlin.math.hypot

/**
 * OpenStreetMap (osmdroid's View) inside Compose. Shows [sightings] as pins, reports the area on
 * screen as it moves, and carries out [cameraMove] orders. Tiles are cached on the phone, so
 * areas you've already looked at still show offline.
 */
@Composable
internal fun OsmMap(
    sightings: List<Sighting>,
    selectedId: Long?,
    myLocation: LatLng?,
    initialCamera: MapCamera,
    cameraMove: CameraMove?,
    onCameraMoveDone: () -> Unit,
    onAreaChanged: (MapArea, MapCamera) -> Unit,
    /** The ids of every pin at the tapped spot, the tapped one first (overlapping pins). */
    onSightingClick: (List<Long>) -> Unit,
    onMapClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val map = remember { SightingsMapView(context, initialCamera) }
    map.onAreaChanged = onAreaChanged
    map.onSightingClick = onSightingClick
    map.onMapClick = onMapClick

    // osmdroid needs to know when the screen is shown and hidden (tile loading, sensors).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map.view.onResume()
                Lifecycle.Event.ON_PAUSE -> map.view.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            map.view.onDetach()
        }
    }

    LaunchedEffect(cameraMove?.id) {
        cameraMove?.let {
            map.move(it.camera, it.animate)
            onCameraMoveDone()
        }
    }

    // Zoomed in, the most popular pins become little photos. Thumbnails come through Coil, so
    // they share its memory and disk cache with the rest of the app.
    val photos = remember { mutableStateMapOf<Long, Bitmap>() }
    val requested = remember { mutableSetOf<Long>() }
    val loads = rememberCoroutineScope() // not restarted when the pins change, so loads finish
    val zoomedIn = map.zoomedIn
    val photoCandidates = if (zoomedIn) sightings.take(PHOTO_PINS) else emptyList()
    LaunchedEffect(photoCandidates.map { it.id }) {
        photoCandidates.filter { requested.add(it.id) }.forEach { sighting ->
            loads.launch {
                val bitmap = loadThumbnail(context, sighting.thumbUrl)
                if (bitmap == null) {
                    requested.remove(sighting.id) // e.g. offline: tried again next time
                    return@launch
                }
                photos[sighting.id] = bitmap
            }
        }
    }

    AndroidView(
        factory = { map.view },
        update = { map.show(sightings, selectedId, myLocation, if (zoomedIn) photos else emptyMap()) },
        // A View inside Compose isn't clipped to its box by default, and osmdroid draws tiles
        // beyond its edges while it redraws: without this the map could cover the filter bar.
        modifier = modifier.clipToBounds(),
    )
}

private suspend fun loadThumbnail(context: Context, url: String): Bitmap? {
    if (url.isBlank()) return null
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(THUMB_PX)
        .allowHardware(false) // drawn into the pin's Canvas
        .build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
    return (result.drawable as? BitmapDrawable)?.bitmap
}

/** Owns the MapView: its set-up, the pins on it and the camera. */
private class SightingsMapView(context: Context, initialCamera: MapCamera) {

    var onAreaChanged: (MapArea, MapCamera) -> Unit = { _, _ -> }
    var onSightingClick: (List<Long>) -> Unit = {}
    var onMapClick: () -> Unit = {}

    /** Compose state, so the pins switch between dots and photos as you zoom. */
    var zoomedIn by mutableStateOf(initialCamera.zoom >= PHOTO_ZOOM)
        private set

    private val pins = PinIcons(context)
    private val density = context.resources.displayMetrics.density
    private val markers = mutableMapOf<Long, PinMarker>()
    private var order: List<Long> = emptyList() // the pins' ids, most popular first
    private var meMarker: Marker? = null

    val view: MapView

    init {
        configureOsmdroid(context)
        view = MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true) // pinch to zoom, two fingers to rotate is off by default
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setTilesScaledToDpi(true) // readable labels on high-density screens
            setVerticalMapRepetitionEnabled(false)
            setScrollableAreaLimitLatitude(MapView.getTileSystem().maxLatitude, MapView.getTileSystem().minLatitude, 0)
            setMinZoomLevel(3.0)
            setMaxZoomLevel(19.0)
            controller.setZoom(initialCamera.zoom)
            controller.setCenter(GeoPoint(initialCamera.latitude, initialCamera.longitude))
            // A tap on the map itself (not on a pin) closes the sighting card. Added first, so pins
            // drawn above it get the tap before it does.
            overlays.add(
                MapEventsOverlay(object : MapEventsReceiver {
                    override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                        onMapClick()
                        return true
                    }

                    override fun longPressHelper(p: GeoPoint?): Boolean = false
                }),
            )
            overlays.add(CopyrightOverlay(context)) // "© OpenStreetMap contributors", required by OSM
            addMapListener(
                DelayedMapListener(
                    object : MapListener {
                        override fun onScroll(event: ScrollEvent?): Boolean = report()
                        override fun onZoom(event: ZoomEvent?): Boolean = report()
                    },
                    REPORT_DELAY_MS,
                ),
            )
            addMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean = false
                override fun onZoom(event: ZoomEvent?): Boolean {
                    zoomedIn = zoomLevelDouble >= PHOTO_ZOOM
                    return false
                }
            })
            addOnFirstLayoutListener { _, _, _, _, _ -> report() }
        }
    }

    private fun report(): Boolean {
        val box = view.boundingBox
        val center = view.mapCenter
        onAreaChanged(
            MapArea(south = box.latSouth, west = box.lonWest, north = box.latNorth, east = box.lonEast),
            MapCamera(center.latitude, center.longitude, view.zoomLevelDouble),
        )
        return false
    }

    fun move(camera: MapCamera, animate: Boolean) {
        val point = GeoPoint(camera.latitude, camera.longitude)
        if (animate) {
            view.controller.animateTo(point, camera.zoom, MOVE_ANIMATION_MS)
        } else {
            view.controller.setZoom(camera.zoom)
            view.controller.setCenter(point)
        }
    }

    /** Brings the pins in line with [sightings]: only what changed is added, removed or redrawn. */
    fun show(sightings: List<Sighting>, selectedId: Long?, myLocation: LatLng?, photos: Map<Long, Bitmap>) {
        val wanted = sightings.filter { it.latitude != null && it.longitude != null }.associateBy { it.id }
        order = wanted.keys.toList()
        markers.keys.filter { it !in wanted }.forEach { id -> markers.remove(id)?.let { view.overlays.remove(it.marker) } }

        wanted.values.forEach { sighting ->
            val pin = markers.getOrPut(sighting.id) { PinMarker(newMarker(sighting.id)).also { view.overlays.add(it.marker) } }
            pin.marker.position = GeoPoint(sighting.latitude!!, sighting.longitude!!)
            val selected = sighting.id == selectedId
            val photo = photos[sighting.id]
            val look = PinLook(sighting.category, selected, photo)
            if (look != pin.look) {
                pin.marker.icon = if (photo != null) pins.photo(photo, sighting.category, selected) else pins.dot(sighting.category, selected)
                pin.marker.setAnchor(Marker.ANCHOR_CENTER, if (photo != null) Marker.ANCHOR_BOTTOM else Marker.ANCHOR_CENTER)
                pin.look = look
            }
        }

        // The selected pin, then you, are drawn last so nothing covers them.
        selectedId?.let { markers[it] }?.let { pin ->
            view.overlays.remove(pin.marker)
            view.overlays.add(pin.marker)
        }
        meMarker?.let { view.overlays.remove(it) }
        meMarker = myLocation?.let { here ->
            Marker(view).apply {
                position = GeoPoint(here.latitude, here.longitude)
                icon = pins.me
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                setOnMarkerClickListener { _, _ -> true } // not a sighting: nothing to open
            }.also { view.overlays.add(it) }
        }
        view.invalidate()
    }

    // Handling the click ourselves (returning true) replaces osmdroid's bubble with our own card.
    private fun newMarker(id: Long) = Marker(view).apply {
        setOnMarkerClickListener { marker, _ ->
            onSightingClick(pinsAt(id, marker))
            true
        }
    }

    /**
     * Pins drawn on top of each other at this zoom (within a pin's width on screen), so the card
     * can step through all of them: the tapped one first, then the others most popular first.
     */
    private fun pinsAt(tappedId: Long, tapped: Marker): List<Long> {
        val projection = view.projection
        val here = projection.toPixels(tapped.position, null)
        val reach = (if (zoomedIn) OVERLAP_PHOTO_DP else OVERLAP_DOT_DP) * density
        val near = order.filter { id ->
            val marker = markers[id]?.marker ?: return@filter false
            val there = projection.toPixels(marker.position, null)
            hypot((there.x - here.x).toFloat(), (there.y - here.y).toFloat()) <= reach
        }
        return listOf(tappedId) + near.filter { it != tappedId }
    }
}

private class PinMarker(val marker: Marker, var look: PinLook? = null)

/** What a pin looks like; the icon is redrawn only when this changes. */
private data class PinLook(val category: Category, val selected: Boolean, val photo: Bitmap?)

/** OpenStreetMap's tile policy asks apps to identify themselves; tiles are cached in app storage. */
private fun configureOsmdroid(context: Context) {
    val config = Configuration.getInstance()
    config.load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    config.userAgentValue = context.packageName
    val base = File(context.cacheDir, "osmdroid")
    config.osmdroidBasePath = base
    config.osmdroidTileCache = File(base, "tiles")
}

private const val PHOTO_ZOOM = 15.0
private const val OVERLAP_DOT_DP = 14f // dots are 18 dp wide
private const val OVERLAP_PHOTO_DP = 36f // photo pins are 44 dp wide
private const val PHOTO_PINS = 60 // the most popular in view get photos; the rest stay dots
private const val THUMB_PX = 200
private const val REPORT_DELAY_MS = 150L
private const val MOVE_ANIMATION_MS = 700L
