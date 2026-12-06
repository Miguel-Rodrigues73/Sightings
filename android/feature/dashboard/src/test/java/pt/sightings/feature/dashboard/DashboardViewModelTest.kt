package pt.sightings.feature.dashboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import pt.sightings.core.data.error.AppException
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.model.DashboardStats
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.repository.StatsRepository

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun stats(fromCache: Boolean = false) = DashboardStats(
        totals = null, perCategory = emptyList(), perMonth = emptyList(), topSightings = emptyList(),
        ratingHistogram = null, given = null, unavailable = listOf("sightings"), generatedAtMillis = 0, fromCache = fromCache,
    )

    @Test
    fun `nothing saved and offline shows the error`() = runTest(dispatcher) {
        val repo = FakeStats(Result.failure(AppException(ErrorKind.NETWORK)))
        val viewModel = DashboardViewModel(repo, MutableStateFlow(NetworkStatus(isOnline = false, isMetered = false)))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.stats)
        assertEquals(ErrorKind.NETWORK, viewModel.uiState.value.error)
    }

    @Test
    fun `saved numbers are shown offline and refreshed when the network comes back`() = runTest(dispatcher) {
        val network = MutableStateFlow(NetworkStatus(isOnline = false, isMetered = false))
        val repo = FakeStats(Result.success(stats(fromCache = true)))
        val viewModel = DashboardViewModel(repo, network)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.stats!!.fromCache)

        repo.next = Result.success(stats(fromCache = false))
        network.value = NetworkStatus(isOnline = true, isMetered = false)
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.value.stats!!.fromCache)
        assertEquals(2, repo.calls)
    }

    @Test
    fun `a failed refresh keeps the numbers already on screen`() = runTest(dispatcher) {
        val repo = FakeStats(Result.success(stats()))
        val viewModel = DashboardViewModel(repo, MutableStateFlow(NetworkStatus(isOnline = true, isMetered = false)))
        advanceUntilIdle()
        repo.next = Result.failure(AppException(ErrorKind.SERVICE_UNAVAILABLE))
        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(listOf("sightings"), viewModel.uiState.value.stats?.unavailable)
        assertNull(viewModel.uiState.value.error)
    }

    private class FakeStats(var next: Result<DashboardStats>) : StatsRepository {
        var calls = 0
        override suspend fun myStats(): Result<DashboardStats> {
            calls++
            return next
        }

        override suspend fun badges(userId: Long) = Result.success(emptyList<pt.sightings.core.data.model.Badge>())
    }
}
