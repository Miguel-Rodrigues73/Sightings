package pt.sightings.feature.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.Session
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SortOrder
import pt.sightings.core.data.repository.SightingRepository

enum class FeedTab { FOR_YOU, EXPLORE }

data class FeedFilters(
    val query: String = "",
    val category: Category? = null,
    val sort: SortOrder = SortOrder.RECENT,
)

data class FeedUiState(
    val tab: FeedTab = FeedTab.FOR_YOU,
    val filters: FeedFilters = FeedFilters(),
    val items: List<Sighting> = emptyList(),
    val isLoggedIn: Boolean = false,
    /** false = the server fell back to the popular feed (visitor, no follows/interests, or users-service down). */
    val isPersonalized: Boolean = false,
    val isOnline: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: ErrorKind? = null,
)

/**
 * Feed screen state. The list always comes from the local cache (offline-first); refreshes only
 * update the cache, and Room re-emits automatically.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class FeedViewModel(
    private val repository: SightingRepository,
    session: Flow<Session?>,
    networkStatus: Flow<NetworkStatus>,
) : ViewModel() {

    private val tab = MutableStateFlow(FeedTab.FOR_YOU)
    private val filters = MutableStateFlow(FeedFilters())
    private val refreshing = MutableStateFlow(emptySet<FeedTab>())
    private val errors = MutableStateFlow(emptyMap<FeedTab, ErrorKind>())
    private val personalized = MutableStateFlow(false)

    private val items: Flow<List<Sighting>> = combine(tab, filters, ::Pair)
        .flatMapLatest { (currentTab, currentFilters) ->
            when (currentTab) {
                FeedTab.FOR_YOU -> repository.observeForYou()
                FeedTab.EXPLORE -> repository.observeExplore(
                    currentFilters.query,
                    currentFilters.category,
                    currentFilters.sort,
                )
            }
        }

    private val environment = combine(session, networkStatus) { s, network ->
        (s != null) to network.isOnline
    }

    private val status = combine(refreshing, errors, personalized) { r, e, p -> Triple(r, e, p) }

    val uiState: StateFlow<FeedUiState> =
        combine(tab, filters, items, environment, status) { currentTab, currentFilters, list, env, st ->
            val (isRefreshingTabs, errorByTab, isPersonalized) = st
            FeedUiState(
                tab = currentTab,
                filters = currentFilters,
                items = list,
                isLoggedIn = env.first,
                isPersonalized = isPersonalized,
                isOnline = env.second,
                isRefreshing = currentTab in isRefreshingTabs,
                error = errorByTab[currentTab],
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedUiState())

    init {
        // The feed depends on who is logged in: reload it on login and logout.
        viewModelScope.launch {
            session.map { it?.userId }.distinctUntilChanged().collect { refreshForYou() }
        }
        // Explore: ask the server again when filters change (debounced while typing).
        viewModelScope.launch {
            filters.debounce(FILTER_DEBOUNCE_MS).distinctUntilChanged().collect { refreshExplore(it) }
        }
        // Back online: refresh what was missed.
        viewModelScope.launch {
            networkStatus.map { it.isOnline }.distinctUntilChanged().drop(1).filter { it }.collect { refresh() }
        }
    }

    fun onTabSelected(newTab: FeedTab) {
        tab.value = newTab
    }

    fun onQueryChange(query: String) = filters.update { it.copy(query = query) }

    fun onCategorySelected(category: Category?) = filters.update { it.copy(category = category) }

    fun onSortSelected(sort: SortOrder) = filters.update { it.copy(sort = sort) }

    fun refresh() {
        viewModelScope.launch {
            when (tab.value) {
                FeedTab.FOR_YOU -> refreshForYou()
                FeedTab.EXPLORE -> refreshExplore(filters.value)
            }
        }
    }

    private suspend fun refreshForYou() = track(FeedTab.FOR_YOU) {
        repository.refreshForYou().map { isPersonalized -> personalized.value = isPersonalized }
    }

    private suspend fun refreshExplore(current: FeedFilters) = track(FeedTab.EXPLORE) {
        repository.refreshExplore(current.query, current.category, current.sort)
    }

    /** Spinner and error bookkeeping per tab. A failed refresh keeps showing cached items. */
    private suspend fun track(target: FeedTab, block: suspend () -> Result<Unit>) {
        refreshing.update { it + target }
        val result = block()
        errors.update { current ->
            result.exceptionOrNull()?.let { current + (target to it.errorKind) } ?: (current - target)
        }
        refreshing.update { it - target }
    }

    companion object {
        const val FILTER_DEBOUNCE_MS = 400L

        fun factory(
            repository: SightingRepository,
            session: Flow<Session?>,
            networkStatus: Flow<NetworkStatus>,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { FeedViewModel(repository, session, networkStatus) }
        }
    }
}
