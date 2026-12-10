package pt.sightings.feature.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.LatLng
import pt.sightings.core.data.model.MapArea
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.repository.SightingRepository

/** Where the map looks: its centre and zoom level (OpenStreetMap levels, 3 = world, 19 = street). */
data class MapCamera(val latitude: Double, val longitude: Double, val zoom: Double)

/** An order to move the map, carried out once by the map view ([id] tells two equal orders apart). */
data class CameraMove(val id: Int, val camera: MapCamera, val animate: Boolean)

data class MapUiState(
    /** Pins for the visible area, most popular first, always from the cache (works offline). */
    val sightings: List<Sighting> = emptyList(),
    val category: Category? = null,
    /** The sighting whose card is shown at the bottom. */
    val selected: Sighting? = null,
    /**
     * Pins that sit on top of each other where you tapped (ids, the selected one included). With
     * more than one, the card has arrows to step through them.
     */
    val selectedGroup: List<Long> = emptyList(),
    val myLocation: LatLng? = null,
    val isLoading: Boolean = false,
    /** The server had more sightings in this area than it sent: the most popular are shown. */
    val truncated: Boolean = false,
    val isLocating: Boolean = false,
    /** "My location" was tapped but there is none (permission denied, GPS off, timeout). */
    val locationUnavailable: Boolean = false,
    val isOnline: Boolean = true,
    val error: ErrorKind? = null,
    val cameraMove: CameraMove? = null,
)

/**
 * The sightings map. The map view reports the area on screen as it moves; pins come from the
 * Room cache for that area (so they show at once, and offline), and once the map stops moving
 * the area is fetched from the server, which updates the cache and so the pins.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class MapViewModel(
    focusSightingId: Long?,
    private val repository: SightingRepository,
    networkStatus: Flow<NetworkStatus>,
    private val locate: suspend () -> LatLng?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MapUiState())
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    /** Where the map was left, so it reopens in the same place after visiting a sighting. */
    var lastCamera: MapCamera = DEFAULT_CAMERA
        private set

    private val area = MutableStateFlow<MapArea?>(null)
    private val category = MutableStateFlow<Category?>(null)
    private var moves = 0
    private var opened = false

    init {
        viewModelScope.launch {
            combine(area.filterNotNull(), category) { visible, cat -> visible to cat }
                .flatMapLatest { (visible, cat) -> repository.observeInArea(visible, cat) }
                .collect { pins ->
                    _uiState.update { state ->
                        // Keep the card's data fresh (counters), but keep the card even when its
                        // pin has been panned off screen.
                        val selected = state.selected?.let { sel -> pins.find { it.id == sel.id } ?: sel }
                        state.copy(sightings = pins, selected = selected)
                    }
                }
        }
        viewModelScope.launch {
            // While the map is being dragged nothing is fetched; once it rests, that area is.
            combine(area.filterNotNull().debounce(AREA_DEBOUNCE_MS), category) { visible, cat -> visible to cat }
                .collectLatest { (visible, cat) -> fetch(visible, cat) }
        }
        viewModelScope.launch {
            networkStatus.collect { status ->
                val cameBack = status.isOnline && !_uiState.value.isOnline
                _uiState.update { it.copy(isOnline = status.isOnline, error = if (status.isOnline) it.error else null) }
                val visible = area.value
                if (cameBack && visible != null) fetch(visible, category.value)
            }
        }
        if (focusSightingId != null) focusOn(focusSightingId)
    }

    /**
     * Called each time the screen opens. The first time, without a sighting to show, it centres
     * on you if location is already allowed (it never asks for the permission by itself).
     */
    fun onOpened(hasLocationPermission: Boolean, hasFocus: Boolean) {
        if (opened) return
        opened = true
        if (!hasFocus && hasLocationPermission) onLocateMe(quiet = true)
    }

    fun onAreaChanged(visible: MapArea, camera: MapCamera) {
        lastCamera = camera
        area.value = visible
    }

    fun onCategorySelected(selected: Category?) {
        category.value = selected
        _uiState.update { state ->
            val keep = state.selected?.takeIf { selected == null || it.category == selected }
            val group = state.selectedGroup.filter { id ->
                selected == null || state.sightings.find { it.id == id }?.category == selected
            }
            state.copy(
                category = selected,
                selected = keep,
                selectedGroup = if (keep == null) emptyList() else group,
                truncated = false,
            )
        }
    }

    fun onSightingSelected(sighting: Sighting) =
        _uiState.update { it.copy(selected = sighting, selectedGroup = listOf(sighting.id)) }

    /** A tap on the map: [ids] are the pins at that spot, the tapped one first. */
    fun onPinsTapped(ids: List<Long>) = _uiState.update { state ->
        val group = ids.filter { id -> state.sightings.any { it.id == id } }
        val first = group.firstOrNull()?.let { id -> state.sightings.find { it.id == id } } ?: return@update state
        state.copy(selected = first, selectedGroup = group)
    }

    /** The arrows on the card: the next or previous of the pins at the same spot, wrapping round. */
    fun onNextInGroup() = stepInGroup(+1)

    fun onPreviousInGroup() = stepInGroup(-1)

    private fun stepInGroup(step: Int) = _uiState.update { state ->
        // Only the pins still on the map (one may have been filtered or panned away).
        val members = state.selectedGroup.mapNotNull { id -> state.sightings.find { it.id == id } }
        val current = members.indexOfFirst { it.id == state.selected?.id }
        if (members.size < 2 || current < 0) return@update state
        state.copy(selected = members[Math.floorMod(current + step, members.size)])
    }

    fun onSelectionCleared() = _uiState.update { it.copy(selected = null, selectedGroup = emptyList()) }

    fun onCameraMoveDone() = _uiState.update { it.copy(cameraMove = null) }

    /** One location fix, then the map flies there. [quiet]: on opening, no message if it fails. */
    fun onLocateMe(quiet: Boolean = false) {
        if (_uiState.value.isLocating) return
        _uiState.update { it.copy(isLocating = true, locationUnavailable = false) }
        viewModelScope.launch {
            val here = locate()
            _uiState.update { it.copy(isLocating = false, myLocation = here ?: it.myLocation, locationUnavailable = here == null && !quiet) }
            if (here != null) {
                move(MapCamera(here.latitude, here.longitude, maxOf(lastCamera.zoom, MY_LOCATION_ZOOM)), animate = !quiet)
            }
        }
    }

    fun onLocationDenied() = _uiState.update { it.copy(locationUnavailable = true) }

    fun onLocationMessageShown() = _uiState.update { it.copy(locationUnavailable = false) }

    fun onErrorShown() = _uiState.update { it.copy(error = null) }

    /** Opened from a sighting's page: select it and centre on it. */
    private fun focusOn(id: Long) {
        viewModelScope.launch {
            val sighting = repository.observeSighting(id).first()
                ?: repository.refreshSighting(id).let { repository.observeSighting(id).first() }
            val lat = sighting?.latitude
            val lng = sighting?.longitude
            if (sighting != null && lat != null && lng != null) {
                _uiState.update { it.copy(selected = sighting, selectedGroup = listOf(sighting.id)) }
                move(MapCamera(lat, lng, FOCUS_ZOOM), animate = false)
            }
        }
    }

    private suspend fun fetch(visible: MapArea, cat: Category?) {
        _uiState.update { it.copy(isLoading = true) }
        repository.refreshArea(visible, cat)
            .onSuccess { truncated -> _uiState.update { it.copy(isLoading = false, truncated = truncated, error = null) } }
            .onFailure { e ->
                // Offline is already shown by the banner; anything else gets a short message.
                _uiState.update { it.copy(isLoading = false, error = if (it.isOnline) e.errorKind else null) }
            }
    }

    private fun move(camera: MapCamera, animate: Boolean) {
        lastCamera = camera
        _uiState.update { it.copy(cameraMove = CameraMove(++moves, camera, animate)) }
    }

    companion object {
        /** Porto, where the demo sightings are, at city level. */
        val DEFAULT_CAMERA = MapCamera(41.1579, -8.6291, 13.0)
        const val FOCUS_ZOOM = 17.0
        const val MY_LOCATION_ZOOM = 15.0
        const val AREA_DEBOUNCE_MS = 400L

        fun factory(
            focusSightingId: Long?,
            repository: SightingRepository,
            networkStatus: Flow<NetworkStatus>,
            locate: suspend () -> LatLng?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { MapViewModel(focusSightingId, repository, networkStatus, locate) }
        }
    }
}
