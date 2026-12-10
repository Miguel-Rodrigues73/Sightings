package pt.sightings.feature.profile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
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
import pt.sightings.core.data.model.Badge
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.LatLng
import pt.sightings.core.data.model.MapArea
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.Session
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SortOrder
import pt.sightings.core.data.model.User
import pt.sightings.core.data.model.UserSummary
import pt.sightings.core.data.repository.AuthRepository
import pt.sightings.core.data.repository.SightingRepository
import pt.sightings.core.data.repository.UserRepository

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val online = flowOf(NetworkStatus(isOnline = true, isMetered = false))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `my profile tab asks visitors to log in, then follows the logged-in user`() = runTest(dispatcher) {
        val auth = FakeAuth(session = null)
        val viewModel = ProfileViewModel(null, FakeUsers(), FakeSightings(), auth, online)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.needsLogin)

        auth.session.value = Session("t", userId = 1, username = "ana")
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertFalse(state.needsLogin)
        assertTrue(state.isOwnProfile)
        assertEquals("ana", state.user?.username)
    }

    @Test
    fun `follow is optimistic and rolls back when the server fails`() = runTest(dispatcher) {
        val users = FakeUsers()
        val viewModel = ProfileViewModel(2, users, FakeSightings(), FakeAuth(Session("t", 1, "ana")), online)
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.user?.followersCount)

        viewModel.onToggleFollow()
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.value.user?.isFollowing)
        assertEquals(1, viewModel.uiState.value.user?.followersCount)

        users.failFollow = true
        viewModel.onToggleFollow() // unfollow attempt fails -> back to "following"
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(true, state.user?.isFollowing)
        assertEquals(1, state.user?.followersCount)
        assertEquals(ErrorKind.NETWORK, state.error)
    }

    @Test
    fun `profile shows only earned badges, and still loads when badges fail`() = runTest(dispatcher) {
        val badges = listOf(
            Badge("BIRDER", "Birder", "Publish 5 bird sightings", 5, 6, earned = true),
            Badge("CRITIC", "Critic", "Rate 10 sightings", 10, 3, earned = false),
        )
        val withBadges = ProfileViewModel(2, FakeUsers(), FakeSightings(), FakeAuth(Session("t", 1, "ana")), online) {
            Result.success(badges)
        }
        advanceUntilIdle()
        assertEquals(listOf("BIRDER"), withBadges.uiState.value.earnedBadges.map { it.id })

        val statsDown = ProfileViewModel(2, FakeUsers(), FakeSightings(), FakeAuth(Session("t", 1, "ana")), online) {
            Result.failure(AppException(ErrorKind.SERVER))
        }
        advanceUntilIdle()
        val state = statsDown.uiState.value
        assertEquals("rui", state.user?.username)
        assertTrue(state.earnedBadges.isEmpty())
        assertNull(state.error)
    }

    @Test
    fun `cannot follow yourself`() = runTest(dispatcher) {
        val users = FakeUsers()
        val viewModel = ProfileViewModel(1, users, FakeSightings(), FakeAuth(Session("t", 1, "ana")), online)
        advanceUntilIdle()
        viewModel.onToggleFollow()
        advanceUntilIdle()
        assertEquals(0, users.followCalls)
        assertNull(viewModel.uiState.value.error)
    }
}

private class FakeAuth(session: Session?) : AuthRepository {
    override val session = MutableStateFlow(session)
    override suspend fun login(username: String, password: String) = Result.success(Unit)
    override suspend fun register(username: String, password: String, bio: String, interests: Set<Category>) =
        Result.success(Unit)
    override suspend fun logout() { session.value = null }
}

private class FakeUsers : UserRepository {
    private val people = mutableMapOf(
        1L to User(1, "ana", "", emptyList(), followersCount = 0, followingCount = 0, isFollowing = null),
        2L to User(2, "rui", "", emptyList(), followersCount = 0, followingCount = 0, isFollowing = false),
    )
    var failFollow = false
    var followCalls = 0

    override suspend fun user(id: Long) = people[id]?.let { Result.success(it) }
        ?: Result.failure(AppException(ErrorKind.NOT_FOUND))
    override suspend fun search(query: String) = Result.success(emptyList<UserSummary>())
    override suspend fun followers(userId: Long) = Result.success(emptyList<UserSummary>())
    override suspend fun following(userId: Long) = Result.success(emptyList<UserSummary>())
    override suspend fun setFollowing(userId: Long, follow: Boolean): Result<Unit> {
        followCalls++
        if (failFollow) return Result.failure(AppException(ErrorKind.NETWORK))
        val user = people.getValue(userId)
        people[userId] = user.copy(isFollowing = follow, followersCount = user.followersCount + if (follow) 1 else -1)
        return Result.success(Unit)
    }
    override suspend fun updateMe(bio: String, interests: Set<Category>) = Result.success(people.getValue(1))
}

private class FakeSightings : SightingRepository {
    private val cache = MutableStateFlow(emptyList<Sighting>())
    override fun observeExplore(query: String, category: Category?, sort: SortOrder, near: LatLng?): Flow<List<Sighting>> = cache
    override fun observeForYou(): Flow<List<Sighting>> = cache
    override fun observeInArea(area: MapArea, category: Category?): Flow<List<Sighting>> = cache
    override suspend fun refreshArea(area: MapArea, category: Category?) = Result.success(false)
    override fun observeSighting(id: Long): Flow<Sighting?> = cache.map { null }
    override fun observeByAuthor(authorId: Long): Flow<List<Sighting>> = cache
    override suspend fun refreshByAuthor(authorId: Long) = Result.success(Unit)
    override suspend fun refreshExplore(query: String, category: Category?, sort: SortOrder, near: LatLng?) = Result.success(Unit)
    override suspend fun refreshForYou() = Result.success(false)
    override suspend fun refreshSighting(id: Long) = Result.success(Unit)
    override suspend fun registerView(id: Long) = Unit
    override fun observeByIds(ids: List<Long>): Flow<List<Sighting>> = cache
    override suspend fun ensureCached(ids: List<Long>) = Result.success(Unit)
    override suspend fun delete(id: Long) = Result.success(Unit)
}
