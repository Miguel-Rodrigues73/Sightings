package pt.sightings.feature.map

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import pt.sightings.core.data.error.AppException
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.LatLng
import pt.sightings.core.data.model.MapArea
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SightingSource
import pt.sightings.core.data.model.SortOrder
import pt.sightings.core.data.repository.SightingRepository

@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val online = MutableStateFlow(NetworkStatus(isOnline = true, isMetered = false))

    // Porto's park and Lisbon, far apart.
    private val owl = sighting(1, Category.BIRD, 41.1597, -8.6596)
    private val fern = sighting(2, Category.PLANT, 41.1590, -8.6580)
    private val gull = sighting(3, Category.BIRD, 38.7223, -9.1393)
    private val park = MapArea(south = 41.15, west = -8.67, north = 41.17, east = -8.65)
    private val lisbon = MapArea(south = 38.70, west = -9.15, north = 38.74, east = -9.12)
    private val camera = MapCamera(41.16, -8.66, 16.0)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(
        repository: FakeMapRepository,
        focus: Long? = null,
        locate: suspend () -> LatLng? = { null },
    ) = MapViewModel(focus, repository, online, locate)

    @Test
    fun `pins follow the area on screen and the category`() = runTest(dispatcher) {
        val vm = viewModel(FakeMapRepository(listOf(owl, fern, gull)))
        vm.onAreaChanged(park, camera)
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L), vm.uiState.value.sightings.map { it.id })

        vm.onCategorySelected(Category.PLANT)
        advanceUntilIdle()
        assertEquals(listOf(2L), vm.uiState.value.sightings.map { it.id })

        vm.onAreaChanged(lisbon, camera)
        vm.onCategorySelected(Category.BIRD)
        advanceUntilIdle()
        assertEquals(listOf(3L), vm.uiState.value.sightings.map { it.id })
    }

    @Test
    fun `the server is asked only once the map stops moving`() = runTest(dispatcher) {
        val repository = FakeMapRepository(listOf(owl, fern, gull))
        val vm = viewModel(repository)
        // A drag reports several areas in quick succession...
        vm.onAreaChanged(lisbon, camera)
        advanceTimeBy(100)
        vm.onAreaChanged(park, camera)
        advanceTimeBy(100)
        assertTrue(repository.fetched.isEmpty())
        // ...and only where it came to rest is fetched.
        advanceUntilIdle()
        assertEquals(listOf(park), repository.fetched)
    }

    @Test
    fun `too many sightings in the area is reported, and offline is not an error`() = runTest(dispatcher) {
        val repository = FakeMapRepository(listOf(owl, fern, gull)).apply { truncated = true }
        val vm = viewModel(repository)
        vm.onAreaChanged(park, camera)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.truncated)

        online.value = NetworkStatus(isOnline = false, isMetered = false)
        repository.failWith = AppException(ErrorKind.NETWORK)
        vm.onAreaChanged(lisbon, camera)
        advanceUntilIdle()
        assertNull(vm.uiState.value.error) // the offline banner says it already
        assertEquals(listOf(gull.id), vm.uiState.value.sightings.map { it.id }) // pins still come from the cache
    }

    @Test
    fun `opened from a sighting, the map selects it and centres on it`() = runTest(dispatcher) {
        val vm = viewModel(FakeMapRepository(listOf(owl, fern)), focus = fern.id)
        advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals(fern.id, state.selected?.id)
        val move = state.cameraMove!!
        assertEquals(41.1590, move.camera.latitude, 1e-9)
        assertEquals(MapViewModel.FOCUS_ZOOM, move.camera.zoom, 0.0)
        assertFalse(move.animate)

        vm.onCameraMoveDone()
        assertNull(vm.uiState.value.cameraMove)
    }

    @Test
    fun `my location flies the map there, and says so when there is none`() = runTest(dispatcher) {
        var here: LatLng? = null
        val vm = viewModel(FakeMapRepository(emptyList()), locate = { here })
        vm.onLocateMe()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.locationUnavailable)
        assertNull(vm.uiState.value.cameraMove)

        here = LatLng(41.16, -8.66)
        vm.onLocateMe()
        advanceUntilIdle()
        val state = vm.uiState.value
        assertFalse(state.locationUnavailable)
        assertEquals(here, state.myLocation)
        assertTrue(state.cameraMove!!.animate)
    }

    @Test
    fun `on opening it centres on you quietly, only once, and only if location is allowed`() = runTest(dispatcher) {
        var calls = 0
        val vm = viewModel(FakeMapRepository(emptyList()), locate = { calls++; null })
        vm.onOpened(hasLocationPermission = false, hasFocus = false)
        advanceUntilIdle()
        assertEquals(0, calls)

        val allowed = viewModel(FakeMapRepository(emptyList()), locate = { calls++; null })
        allowed.onOpened(hasLocationPermission = true, hasFocus = false)
        allowed.onOpened(hasLocationPermission = true, hasFocus = false) // back from a sighting
        advanceUntilIdle()
        assertEquals(1, calls)
        assertFalse(allowed.uiState.value.locationUnavailable) // quiet: no message on opening
    }

    @Test
    fun `overlapping pins can be stepped through from the card`() = runTest(dispatcher) {
        val vm = viewModel(FakeMapRepository(listOf(owl, fern)))
        vm.onAreaChanged(park, camera)
        advanceUntilIdle()

        vm.onPinsTapped(listOf(fern.id, owl.id)) // fern was tapped, the owl sits under it
        assertEquals(fern.id, vm.uiState.value.selected?.id)
        assertEquals(listOf(fern.id, owl.id), vm.uiState.value.selectedGroup)

        vm.onNextInGroup()
        assertEquals(owl.id, vm.uiState.value.selected?.id)
        vm.onNextInGroup() // wraps round
        assertEquals(fern.id, vm.uiState.value.selected?.id)
        vm.onPreviousInGroup()
        assertEquals(owl.id, vm.uiState.value.selected?.id)

        // Filtering keeps only the matching ones; closing the card forgets the group.
        vm.onCategorySelected(Category.BIRD)
        assertEquals(listOf(owl.id), vm.uiState.value.selectedGroup)
        vm.onSelectionCleared()
        assertTrue(vm.uiState.value.selectedGroup.isEmpty())
    }

    @Test
    fun `filtering to another category closes a card that no longer matches`() = runTest(dispatcher) {
        val vm = viewModel(FakeMapRepository(listOf(owl, fern)))
        vm.onAreaChanged(park, camera)
        advanceUntilIdle()
        vm.onSightingSelected(owl)
        vm.onCategorySelected(Category.BIRD)
        assertEquals(owl.id, vm.uiState.value.selected?.id)
        vm.onCategorySelected(Category.PLANT)
        assertNull(vm.uiState.value.selected)
    }
}

private class FakeMapRepository(private val all: List<Sighting>) : SightingRepository {
    val fetched = mutableListOf<MapArea>()
    var truncated = false
    var failWith: AppException? = null

    override fun observeInArea(area: MapArea, category: Category?): Flow<List<Sighting>> =
        flowOf(
            all.filter { s ->
                val lat = s.latitude ?: return@filter false
                val lng = s.longitude ?: return@filter false
                lat in area.south..area.north && lng in area.west..area.east && (category == null || s.category == category)
            },
        )

    override suspend fun refreshArea(area: MapArea, category: Category?): Result<Boolean> {
        fetched += area
        return failWith?.let { Result.failure(it) } ?: Result.success(truncated)
    }

    override fun observeSighting(id: Long): Flow<Sighting?> = flowOf(all.find { it.id == id })
    override fun observeExplore(query: String, category: Category?, sort: SortOrder, near: LatLng?) = flowOf(all)
    override fun observeForYou(): Flow<List<Sighting>> = flowOf(all)
    override fun observeByAuthor(authorId: Long): Flow<List<Sighting>> = flowOf(all)
    override suspend fun refreshByAuthor(authorId: Long) = Result.success(Unit)
    override suspend fun refreshExplore(query: String, category: Category?, sort: SortOrder, near: LatLng?) = Result.success(Unit)
    override suspend fun refreshForYou() = Result.success(false)
    override suspend fun refreshSighting(id: Long) = Result.success(Unit)
    override suspend fun registerView(id: Long) = Unit
    override fun observeByIds(ids: List<Long>): Flow<List<Sighting>> = flowOf(all.filter { it.id in ids })
    override suspend fun ensureCached(ids: List<Long>) = Result.success(Unit)
    override suspend fun delete(id: Long) = Result.success(Unit)
}

private fun sighting(id: Long, category: Category, lat: Double, lng: Double) = Sighting(
    id = id, authorId = 1, authorUsername = "ana", title = "Sighting $id", description = "",
    category = category, source = SightingSource.LIVE, photoUrl = "", thumbUrl = "",
    latitude = lat, longitude = lng, headingDeg = null, lightLux = null, pressureHpa = null,
    takenAtMillis = 0, createdAtMillis = id, viewCount = 0, commentCount = 0, likeCount = 0,
    ratingCount = 0, ratingAvg = 0.0, popularity = 0,
)
