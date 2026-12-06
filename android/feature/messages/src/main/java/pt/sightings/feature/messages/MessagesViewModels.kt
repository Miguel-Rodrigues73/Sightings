package pt.sightings.feature.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.model.ChatMessage
import pt.sightings.core.data.model.Conversation
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.Session
import pt.sightings.core.data.model.UserSummary
import pt.sightings.core.data.repository.MessagesRepository
import pt.sightings.core.data.repository.UserRepository

/**
 * Runs [block] every [periodMillis] while the screen is visible (the Route calls start/stop from
 * a lifecycle effect), so a hidden screen never polls the server.
 */
internal class Poller(private val periodMillis: Long, private val block: suspend () -> Unit) {
    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                block()
                delay(periodMillis)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}

// --- Conversations -----------------------------------------------------------------------------

data class ConversationsUiState(
    val conversations: List<Conversation> = emptyList(),
    val isLoading: Boolean = true,
    val isOnline: Boolean = true,
    val error: ErrorKind? = null,
)

class ConversationsViewModel(
    private val messages: MessagesRepository,
    networkStatus: Flow<NetworkStatus>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConversationsUiState())
    val uiState: StateFlow<ConversationsUiState> = _uiState.asStateFlow()

    private val poller = Poller(POLL_MS) { load() }

    init {
        viewModelScope.launch {
            networkStatus.collect { status -> _uiState.update { it.copy(isOnline = status.isOnline) } }
        }
    }

    fun onVisible() = poller.start(viewModelScope)

    fun onHidden() = poller.stop()

    fun refresh() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        messages.conversations()
            .onSuccess { list -> _uiState.update { it.copy(conversations = list, isLoading = false, error = null) } }
            // Keep what is already on screen; just say why it may be out of date.
            .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.errorKind) } }
    }

    companion object {
        private const val POLL_MS = 10_000L

        fun factory(messages: MessagesRepository, networkStatus: Flow<NetworkStatus>): ViewModelProvider.Factory =
            viewModelFactory { initializer { ConversationsViewModel(messages, networkStatus) } }
    }
}

// --- One chat ----------------------------------------------------------------------------------

data class ChatUiState(
    val otherUsername: String,
    val otherUserId: Long? = null,
    val myUserId: Long? = null,
    val messages: List<ChatMessage> = emptyList(),
    val draft: String = "",
    val isLoading: Boolean = true,
    val isSending: Boolean = false,
    val isOnline: Boolean = true,
    val error: ErrorKind? = null,
) {
    val canSend: Boolean get() = isOnline && !isSending && draft.isNotBlank()
}

class ChatViewModel(
    private val otherUserId: Long,
    otherUsername: String,
    private val messages: MessagesRepository,
    session: StateFlow<Session?>,
    networkStatus: Flow<NetworkStatus>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState(otherUsername = otherUsername, otherUserId = otherUserId, myUserId = session.value?.userId))
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val poller = Poller(POLL_MS) { loadNewer() }

    init {
        viewModelScope.launch {
            networkStatus.collect { status -> _uiState.update { it.copy(isOnline = status.isOnline) } }
        }
        viewModelScope.launch {
            session.collect { s -> _uiState.update { it.copy(myUserId = s?.userId) } }
        }
    }

    fun onVisible() = poller.start(viewModelScope)

    fun onHidden() = poller.stop()

    fun onDraftChange(text: String) = _uiState.update { it.copy(draft = text.take(MAX_LENGTH)) }

    fun onErrorShown() = _uiState.update { it.copy(error = null) }

    fun onSend() {
        val state = _uiState.value
        if (!state.canSend) return
        _uiState.update { it.copy(isSending = true, error = null) }
        viewModelScope.launch {
            messages.send(otherUserId, state.draft, usernameHint = state.otherUsername)
                .onSuccess { sent ->
                    _uiState.update { it.copy(messages = merge(it.messages, listOf(sent)), draft = "", isSending = false) }
                }
                // The draft stays in the box, so nothing typed is lost.
                .onFailure { e -> _uiState.update { it.copy(isSending = false, error = e.errorKind) } }
        }
    }

    /** First load: the latest page. Afterwards: only messages newer than the last one shown. */
    private suspend fun loadNewer() {
        val lastId = _uiState.value.messages.lastOrNull()?.id
        messages.chat(otherUserId, afterId = lastId)
            .onSuccess { newer ->
                _uiState.update { it.copy(messages = merge(it.messages, newer), isLoading = false, error = null) }
            }
            .onFailure { e ->
                // A failed background poll on an open chat shouldn't keep flashing errors.
                _uiState.update { it.copy(isLoading = false, error = if (it.messages.isEmpty()) e.errorKind else it.error) }
            }
    }

    companion object {
        private const val POLL_MS = 4_000L
        const val MAX_LENGTH = 1000

        /** Polling and sending can return the same message; keep one copy, in id order. */
        internal fun merge(current: List<ChatMessage>, incoming: List<ChatMessage>): List<ChatMessage> =
            (current + incoming).associateBy { it.id }.values.sortedBy { it.id }

        fun factory(
            otherUserId: Long,
            otherUsername: String,
            messages: MessagesRepository,
            session: StateFlow<Session?>,
            networkStatus: Flow<NetworkStatus>,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ChatViewModel(otherUserId, otherUsername, messages, session, networkStatus) }
        }
    }
}

// --- Send a sighting to someone ----------------------------------------------------------------

enum class SendState { IDLE, SENDING, SENT, FAILED }

data class ShareUiState(
    val query: String = "",
    /** People you follow first; replaced by search results while typing. */
    val people: List<UserSummary> = emptyList(),
    val note: String = "",
    val sendStates: Map<Long, SendState> = emptyMap(),
    val isLoading: Boolean = true,
    val error: ErrorKind? = null,
)

class ShareSightingViewModel(
    private val sightingId: Long,
    private val users: UserRepository,
    private val messages: MessagesRepository,
    private val session: StateFlow<Session?>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShareUiState())
    val uiState: StateFlow<ShareUiState> = _uiState.asStateFlow()

    private val query = MutableStateFlow("")

    init {
        viewModelScope.launch {
            query.collectLatest { text ->
                if (text.isBlank()) {
                    val me = session.value?.userId
                    if (me == null) {
                        _uiState.update { it.copy(isLoading = false) }
                    } else {
                        show(users.following(me))
                    }
                } else {
                    delay(SEARCH_DEBOUNCE_MS) // a new keystroke cancels this one (collectLatest)
                    show(users.search(text).map { list -> list.filter { it.id != session.value?.userId } })
                }
            }
        }
    }

    fun onQueryChange(text: String) {
        _uiState.update { it.copy(query = text) }
        query.value = text
    }

    fun onNoteChange(text: String) = _uiState.update { it.copy(note = text.take(ChatViewModel.MAX_LENGTH)) }

    fun send(user: UserSummary) {
        val current = _uiState.value.sendStates[user.id]
        if (current == SendState.SENDING || current == SendState.SENT) return
        setSendState(user.id, SendState.SENDING)
        viewModelScope.launch {
            messages.send(user.id, _uiState.value.note, sightingId, usernameHint = user.username)
                .onSuccess { setSendState(user.id, SendState.SENT) }
                .onFailure { e ->
                    setSendState(user.id, SendState.FAILED)
                    _uiState.update { it.copy(error = e.errorKind) }
                }
        }
    }

    private fun setSendState(userId: Long, state: SendState) =
        _uiState.update { it.copy(sendStates = it.sendStates + (userId to state)) }

    private fun show(result: Result<List<UserSummary>>) {
        result
            .onSuccess { people -> _uiState.update { it.copy(people = people, isLoading = false, error = null) } }
            .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.errorKind) } }
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 300L

        fun factory(
            sightingId: Long,
            users: UserRepository,
            messages: MessagesRepository,
            session: StateFlow<Session?>,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ShareSightingViewModel(sightingId, users, messages, session) }
        }
    }
}
