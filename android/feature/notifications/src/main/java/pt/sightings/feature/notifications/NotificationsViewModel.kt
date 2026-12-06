package pt.sightings.feature.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.model.AppNotification
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.repository.NotificationsRepository

data class NotificationsUiState(
    val items: List<AppNotification> = emptyList(),
    val isLoading: Boolean = true,
    val isOnline: Boolean = true,
    val error: ErrorKind? = null,
)

/**
 * The activity inbox. Opening it marks everything as read on the server (the badge clears), but
 * the items keep their "unread" look until the next visit so you can see what was new.
 */
class NotificationsViewModel(
    private val repository: NotificationsRepository,
    networkStatus: Flow<NetworkStatus>,
    private val onInboxChanged: () -> Unit,
) : ViewModel() {

    private val _uiState = MutableStateFlow(NotificationsUiState())
    val uiState: StateFlow<NotificationsUiState> = _uiState.asStateFlow()

    private var pollJob: Job? = null
    /** Ids already shown on this visit: they keep their unread look even after being marked read. */
    private val shownUnread = mutableSetOf<Long>()

    init {
        viewModelScope.launch {
            networkStatus.collect { status -> _uiState.update { it.copy(isOnline = status.isOnline) } }
        }
    }

    fun onVisible() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                load()
                delay(POLL_MS)
            }
        }
    }

    fun onHidden() {
        pollJob?.cancel()
        pollJob = null
        shownUnread.clear()
    }

    fun refresh() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        repository.list()
            .onSuccess { items ->
                items.filterNot { it.read }.forEach { shownUnread += it.id }
                _uiState.update {
                    it.copy(
                        items = items.map { n -> if (n.id in shownUnread) n.copy(read = false) else n },
                        isLoading = false,
                        error = null,
                    )
                }
                if (items.any { !it.read }) {
                    repository.markAllRead().onSuccess { onInboxChanged() }
                }
            }
            .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.errorKind) } }
    }

    companion object {
        private const val POLL_MS = 15_000L

        fun factory(
            repository: NotificationsRepository,
            networkStatus: Flow<NetworkStatus>,
            onInboxChanged: () -> Unit,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { NotificationsViewModel(repository, networkStatus, onInboxChanged) }
        }
    }
}
