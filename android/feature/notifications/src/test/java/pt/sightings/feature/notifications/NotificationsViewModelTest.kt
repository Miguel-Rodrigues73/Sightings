package pt.sightings.feature.notifications

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import pt.sightings.core.data.model.AppNotification
import pt.sightings.core.data.model.DeepLink
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.NotificationType
import pt.sightings.core.data.model.deepLink
import pt.sightings.core.data.repository.NotificationsRepository
import pt.sightings.core.data.repository.UnreadNotifications

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val online = flowOf(NetworkStatus(isOnline = true, isMetered = false))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `opening the inbox marks it read but keeps showing what was new`() = runTest(dispatcher) {
        val repo = FakeNotifications()
        var badgeRefreshes = 0
        val viewModel = NotificationsViewModel(repo, online, onInboxChanged = { badgeRefreshes++ })

        viewModel.onVisible()
        runCurrent()
        assertEquals(1, repo.markAllCalls)
        assertEquals(1, badgeRefreshes)
        assertFalse(viewModel.uiState.value.items.first { it.id == 2L }.read) // still highlighted

        // Next poll: the server now says they are read; this visit still highlights them.
        dispatcher.scheduler.advanceTimeBy(16_000)
        runCurrent()
        assertFalse(viewModel.uiState.value.items.first { it.id == 2L }.read)
        assertEquals(1, repo.markAllCalls) // nothing new to mark

        // Leaving and coming back: now they look read.
        viewModel.onHidden()
        viewModel.onVisible()
        runCurrent()
        assertTrue(viewModel.uiState.value.items.all { it.read })
        viewModel.onHidden()
    }

    @Test
    fun `each notification opens the right screen`() {
        fun n(type: NotificationType, actorId: Long?, sightingId: Long?) =
            AppNotification(1, type, actorId, "rui", "text", sightingId, 0, false)

        assertEquals(DeepLink.OpenChat(2, "rui"), n(NotificationType.MESSAGE, 2, 9).deepLink())
        assertEquals(DeepLink.OpenUser(2), n(NotificationType.FOLLOW, 2, null).deepLink())
        assertEquals(DeepLink.OpenSighting(9), n(NotificationType.LIKE, 2, 9).deepLink())
        assertEquals(DeepLink.OpenSighting(9), n(NotificationType.NEW_SIGHTING, 2, 9).deepLink())
        assertEquals(DeepLink.OpenSighting(9), n(NotificationType.REPORT, null, 9).deepLink()) // anonymous
        assertEquals(DeepLink.OpenActivity, n(NotificationType.OTHER, null, null).deepLink())
    }

    private class FakeNotifications : NotificationsRepository {
        private var items = listOf(
            AppNotification(2, NotificationType.LIKE, 2, "rui", "rui liked Robin", 5, 0, read = false),
            AppNotification(1, NotificationType.FOLLOW, 3, "marta", "marta started following you", null, 0, read = true),
        )
        var markAllCalls = 0

        override suspend fun list(afterId: Long?) = Result.success(items)
        override suspend fun unread() = Result.success(UnreadNotifications(items.count { !it.read }, 2))
        override suspend fun markAllRead(): Result<Unit> {
            markAllCalls++
            items = items.map { it.copy(read = true) }
            return Result.success(Unit)
        }
        override suspend fun markRead(id: Long) = Result.success(Unit)
    }
}
