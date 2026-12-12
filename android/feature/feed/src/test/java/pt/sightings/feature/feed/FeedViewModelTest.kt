package pt.sightings.feature.feed

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import pt.sightings.core.data.model.Session
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SightingSource
import pt.sightings.core.data.model.SortOrder
import pt.sightings.core.data.model.UserSummary
import pt.sightings.core.data.repository.SightingRepository

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val online = flowOf(NetworkStatus(isOnline = true, isMetered = false))

    /** Collects uiState in the background, as the screen would. */
    private fun TestScope.startCollecting(viewModel: FeedViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
    }

    @Test
    fun `explore filters by category`() = runTest(dispatcher) {
        val repository = FakeSightingRepository(
            listOf(sighting(1, Category.BIRD), sighting(2, Category.FUNGI), sighting(3, Category.BIRD)),
        )
        val viewModel = FeedViewModel(repository, MutableStateFlow(null), online)
        startCollecting(viewModel)

        viewModel.onTabSelected(FeedTab.EXPLORE)
        viewModel.onCategorySelected(Category.BIRD)
        advanceUntilIdle()

        assertEquals(listOf(1L, 3L), viewModel.uiState.value.items.map { it.id })
        assertEquals(Category.BIRD, repository.lastExploreCategory) // server was asked too
    }

    @Test
    fun `failed refresh keeps cached items and exposes the error`() = runTest(dispatcher) {
        val repository = FakeSightingRepository(listOf(sighting(1, Category.PLANT)))
        repository.failWith = AppException(ErrorKind.NETWORK)
        val viewModel = FeedViewModel(repository, MutableStateFlow(null), online)
        startCollecting(viewModel)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, state.items.size)
        assertEquals(ErrorKind.NETWORK, state.error)
        assertFalse(state.isRefreshing)

        repository.failWith = null
        viewModel.refresh()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `logging in reloads the feed and shows it as personalised`() = runTest(dispatcher) {
        val repository = FakeSightingRepository(listOf(sighting(1, Category.BIRD)))
        val session = MutableStateFlow<Session?>(null)
        val viewModel = FeedViewModel(repository, session, online)
        startCollecting(viewModel)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isLoggedIn)
        assertEquals(1, repository.forYouRefreshes)

        repository.personalized = true
        session.value = Session(token = "t", userId = 7, username = "ana")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isLoggedIn)
        assertTrue(viewModel.uiState.value.isPersonalized)
        assertEquals(2, repository.forYouRefreshes)
    }

    @Test
    fun `nearby uses one location fix and keeps the old order without one`() = runTest(dispatcher) {
        val repository = FakeSightingRepository(listOf(sighting(1, Category.BIRD)))
        var fix: LatLng? = null
        val viewModel = FeedViewModel(repository, MutableStateFlow(null), online, locate = { fix })
        startCollecting(viewModel)
        viewModel.onTabSelected(FeedTab.EXPLORE)

        // No location (GPS off): stay on the previous sort and say why.
        viewModel.onSortSelected(SortOrder.NEARBY)
        advanceUntilIdle()
        assertEquals(SortOrder.RECENT, viewModel.uiState.value.filters.sort)
        assertTrue(viewModel.uiState.value.locationUnavailable)

        // With a fix: sort by it, and the server gets the position too.
        fix = LatLng(41.15, -8.61)
        viewModel.onSortSelected(SortOrder.NEARBY)
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(SortOrder.NEARBY, state.filters.sort)
        assertEquals(fix, state.filters.near)
        assertFalse(state.locationUnavailable)
        assertEquals(fix, repository.lastExploreNear)

        // Back to another sort: the position is dropped.
        viewModel.onSortSelected(SortOrder.POPULAR)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.filters.near)
    }

    @Test
    fun `people mode searches users with the same search box`() = runTest(dispatcher) {
        val searched = mutableListOf<String>()
        val viewModel = FeedViewModel(
            FakeSightingRepository(listOf(sighting(1, Category.BIRD))), MutableStateFlow(null), online,
            searchPeople = { query ->
                searched += query
                Result.success(listOf(UserSummary(id = 7, username = "ana_birds", bio = "")))
            },
        )
        startCollecting(viewModel)
        viewModel.onTabSelected(FeedTab.EXPLORE)

        // Typing in Sightings mode doesn't search people.
        viewModel.onQueryChange("ana")
        advanceUntilIdle()
        assertTrue(searched.isEmpty())

        // Switching keeps the text and searches it once (after the debounce).
        viewModel.onExploreModeSelected(ExploreMode.PEOPLE)
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(ExploreMode.PEOPLE, state.exploreMode)
        assertEquals("ana", state.filters.query)
        assertEquals(listOf("ana"), searched)
        assertEquals(listOf("ana_birds"), state.people.map { it.username })
        assertFalse(state.isRefreshing)
    }

    @Test
    fun `people search failing offline shows the error, and sightings mode keeps its own`() = runTest(dispatcher) {
        val viewModel = FeedViewModel(
            FakeSightingRepository(listOf(sighting(1, Category.BIRD))), MutableStateFlow(null), online,
            searchPeople = { Result.failure(AppException(ErrorKind.NETWORK)) },
        )
        startCollecting(viewModel)
        viewModel.onTabSelected(FeedTab.EXPLORE)
        viewModel.onExploreModeSelected(ExploreMode.PEOPLE)
        advanceUntilIdle()
        assertEquals(ErrorKind.NETWORK, viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.people.isEmpty())

        viewModel.onExploreModeSelected(ExploreMode.SIGHTINGS)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.error) // the sightings refresh worked
        assertEquals(1, viewModel.uiState.value.items.size)
    }

    @Test
    fun `distance between Porto and Lisbon is about 274 km`() {
        val porto = LatLng(41.1496, -8.6109)
        val km = porto.distanceTo(38.7223, -9.1393) / 1_000
        assertTrue("was $km", km in 270.0..280.0)
    }
}

private class FakeSightingRepository(initial: List<Sighting>) : SightingRepository {
    private val cache = MutableStateFlow(initial)
    var failWith: AppException? = null
    var personalized = false
    var forYouRefreshes = 0
    var lastExploreCategory: Category? = null
    var lastExploreNear: LatLng? = null

    override fun observeExplore(query: String, category: Category?, sort: SortOrder, near: LatLng?): Flow<List<Sighting>> =
        cache.map { list -> list.filter { category == null || it.category == category } }

    override fun observeForYou(): Flow<List<Sighting>> = cache

    override fun observeInArea(area: MapArea, category: Category?): Flow<List<Sighting>> = cache

    override suspend fun refreshArea(area: MapArea, category: Category?): Result<Boolean> = Result.success(false)

    override fun observeSighting(id: Long): Flow<Sighting?> = cache.map { list -> list.find { it.id == id } }

    override suspend fun refreshExplore(query: String, category: Category?, sort: SortOrder, near: LatLng?): Result<Unit> {
        lastExploreCategory = category
        lastExploreNear = near
        return failWith?.let { Result.failure(it) } ?: Result.success(Unit)
    }

    override suspend fun refreshForYou(): Result<Boolean> {
        forYouRefreshes++
        return failWith?.let { Result.failure(it) } ?: Result.success(personalized)
    }

    override fun observeByAuthor(authorId: Long): Flow<List<Sighting>> =
        cache.map { list -> list.filter { it.authorId == authorId } }

    override suspend fun refreshByAuthor(authorId: Long): Result<Unit> = Result.success(Unit)

    override suspend fun refreshSighting(id: Long): Result<Unit> = Result.success(Unit)

    override suspend fun registerView(id: Long) = Unit

    override fun observeByIds(ids: List<Long>): Flow<List<Sighting>> = cache.map { list -> list.filter { it.id in ids } }

    override suspend fun ensureCached(ids: List<Long>): Result<Unit> = Result.success(Unit)

    override suspend fun delete(id: Long): Result<Unit> = Result.success(Unit)
}

private fun sighting(id: Long, category: Category) = Sighting(
    id = id, authorId = 1, authorUsername = "ana", title = "Sighting $id", description = "",
    category = category, source = SightingSource.LIVE, photoUrl = "", thumbUrl = "",
    latitude = null, longitude = null, headingDeg = null, lightLux = null, pressureHpa = null,
    takenAtMillis = 0, createdAtMillis = id, viewCount = 0, commentCount = 0, likeCount = 0,
    ratingCount = 0, ratingAvg = 0.0, popularity = 0,
)
