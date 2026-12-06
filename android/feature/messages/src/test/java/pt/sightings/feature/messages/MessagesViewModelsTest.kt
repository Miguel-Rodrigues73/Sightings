package pt.sightings.feature.messages

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
import pt.sightings.core.data.error.AppException
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.ChatMessage
import pt.sightings.core.data.model.Conversation
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.Session
import pt.sightings.core.data.model.User
import pt.sightings.core.data.model.UserSummary
import pt.sightings.core.data.repository.MessagesRepository
import pt.sightings.core.data.repository.UserRepository

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesViewModelsTest {

    private val dispatcher = StandardTestDispatcher()
    private val online = flowOf(NetworkStatus(isOnline = true, isMetered = false))
    private val session = MutableStateFlow<Session?>(Session("t", userId = 1, username = "ana"))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `chat loads, sends, and never shows a polled message twice`() = runTest(dispatcher) {
        val repo = FakeMessages(chat = mutableListOf(message(1, from = 2, "Hi Ana")))
        val viewModel = ChatViewModel(2, "rui", repo, session, online)

        viewModel.onVisible()
        runCurrent() // first poll: the whole chat
        assertEquals(listOf("Hi Ana"), viewModel.uiState.value.messages.map { it.body })

        viewModel.onDraftChange("Hello!")
        assertTrue(viewModel.uiState.value.canSend)
        viewModel.onSend()
        runCurrent()
        val state = viewModel.uiState.value
        assertEquals(listOf("Hi Ana", "Hello!"), state.messages.map { it.body })
        assertEquals("", state.draft)
        assertEquals("rui", repo.lastUsernameHint) // fallback name if users-service is down

        // The next poll returns the message we just sent: still shown once.
        repo.chat += state.messages.last()
        dispatcher.scheduler.advanceTimeBy(5_000)
        runCurrent()
        assertEquals(2, viewModel.uiState.value.messages.size)
        viewModel.onHidden()
    }

    @Test
    fun `a failed send keeps the draft and reports the error`() = runTest(dispatcher) {
        val repo = FakeMessages(sendError = AppException(ErrorKind.SERVICE_UNAVAILABLE))
        val viewModel = ChatViewModel(2, "rui", repo, session, online)
        viewModel.onDraftChange("Are you there?")
        viewModel.onSend()
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals("Are you there?", state.draft)
        assertEquals(ErrorKind.SERVICE_UNAVAILABLE, state.error)
        assertFalse(state.isSending)
    }

    @Test
    fun `send to someone lists who you follow and shares the sighting once`() = runTest(dispatcher) {
        val repo = FakeMessages()
        val viewModel = ShareSightingViewModel(sightingId = 7, users = FakeUsers(), messages = repo, session = session)
        advanceUntilIdle()
        val rui = viewModel.uiState.value.people.single()
        assertEquals("rui", rui.username)

        viewModel.onNoteChange("Look!")
        viewModel.send(rui)
        viewModel.send(rui) // double tap while sending: ignored
        advanceUntilIdle()
        assertEquals(SendState.SENT, viewModel.uiState.value.sendStates[rui.id])
        assertEquals(1, repo.sent.size)
        assertEquals(7L, repo.sent.single().sightingId)
        assertEquals("Look!", repo.sent.single().body)
    }

    private fun message(id: Long, from: Long, body: String, sightingId: Long? = null) =
        ChatMessage(id, from, if (from == 1L) "ana" else "rui", if (from == 1L) 2 else 1, body, sightingId, null, 0, false)

    private inner class FakeMessages(
        val chat: MutableList<ChatMessage> = mutableListOf(),
        private val sendError: AppException? = null,
    ) : MessagesRepository {
        val sent = mutableListOf<ChatMessage>()
        var lastUsernameHint: String? = null

        override suspend fun conversations() = Result.success(emptyList<Conversation>())

        // Ignores afterId on purpose: a poll racing a send can return a message we already have.
        override suspend fun chat(userId: Long, afterId: Long?) = Result.success(chat.toList())

        override suspend fun send(userId: Long, body: String, sightingId: Long?, usernameHint: String?): Result<ChatMessage> {
            if (sendError != null) return Result.failure(sendError)
            lastUsernameHint = usernameHint
            val created = message(100L + sent.size, from = 1, body, sightingId)
            sent += created
            return Result.success(created)
        }

        override suspend fun unreadCount() = Result.success(0)
    }

    private class FakeUsers : UserRepository {
        override suspend fun user(id: Long) = Result.success(User(id, "rui", "", emptyList(), 0, 0, false))
        override suspend fun search(query: String) = Result.success(listOf(UserSummary(1, "ana", ""), UserSummary(2, "rui", "")))
        override suspend fun followers(userId: Long) = Result.success(emptyList<UserSummary>())
        override suspend fun following(userId: Long) = Result.success(listOf(UserSummary(2, "rui", "")))
        override suspend fun setFollowing(userId: Long, follow: Boolean) = Result.success(Unit)
        override suspend fun updateMe(bio: String, interests: Set<Category>) =
            Result.success(User(1, "ana", bio, interests.toList(), 0, 0, null))
    }
}
