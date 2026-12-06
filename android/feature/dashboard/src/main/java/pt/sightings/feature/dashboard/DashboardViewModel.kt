package pt.sightings.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.model.DashboardStats
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.repository.StatsRepository

data class DashboardUiState(
    val stats: DashboardStats? = null,
    val isLoading: Boolean = true,
    val isOnline: Boolean = true,
    /** Set only when there is nothing at all to show. */
    val error: ErrorKind? = null,
)

class DashboardViewModel(
    private val repository: StatsRepository,
    networkStatus: Flow<NetworkStatus>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            networkStatus.collect { status ->
                val cameBack = status.isOnline && !_uiState.value.isOnline
                _uiState.update { it.copy(isOnline = status.isOnline) }
                if (cameBack && _uiState.value.stats?.fromCache != false) refresh() // back online: fresh numbers
            }
        }
        refresh()
    }

    fun refresh() {
        _uiState.update { it.copy(isLoading = it.stats == null) }
        viewModelScope.launch {
            repository.myStats()
                .onSuccess { stats -> _uiState.update { it.copy(stats = stats, isLoading = false, error = null) } }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = if (it.stats == null) e.errorKind else null) } }
        }
    }

    companion object {
        fun factory(repository: StatsRepository, networkStatus: Flow<NetworkStatus>): ViewModelProvider.Factory =
            viewModelFactory { initializer { DashboardViewModel(repository, networkStatus) } }
    }
}
