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
import pt.sightings.core.data.model.LatLng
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
    /** Your position when sorting by [SortOrder.NEARBY]. */
    val near: LatLng? = null,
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
    /** Increases every time the user changes search/category/sort: the list jumps to the top. */
    val scrollToTopSignal: Int = 0,
    /** Getting a GPS fix for the nearby sort. */
    val isLocating: Boolean = false,
    /** Nearby was tapped but there is no location (permission denied, GPS off, timeout). */
    val locationUnavailable: Boolean = false,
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
    /** One GPS fix, or null. Only called after the screen got the location permission. */
    private val locate: suspend () -> LatLng? = { null },
) : ViewModel() {

    private data class LocationStatus(val isLocating: Boolean = false, val unavailable: Boolean = false)
    private val location = MutableStateFlow(LocationStatus())

    private val tab = MutableStateFlow(FeedTab.FOR_YOU)
    private val filters = MutableStateFlow(FeedFilters())
    private val refreshing = MutableStateFlow(emptySet<FeedTab>())
    private val errors = MutableStateFlow(emptyMap<FeedTab, ErrorKind>())
    private val personalized = MutableStateFlow(false)
    private val scrollToTop = MutableStateFlow(0)

    private val items: Flow<List<Sighting>> = combine(tab, filters, ::Pair)
        .flatMapLatest { (currentTab, currentFilters) ->
            when (currentTab) {
                FeedTab.FOR_YOU -> repository.observeForYou()
                FeedTab.EXPLORE -> repository.observeExplore(
                    currentFilters.query,
                    currentFilters.category,
                    currentFilters.sort,
                    currentFilters.near,
                )
            }
        }

    private val environment = combine(session, networkStatus) { s, network ->
        (s != null) to network.isOnline
    }

    private data class Status(
        val refreshing: Set<FeedTab>,
        val errors: Map<FeedTab, ErrorKind>,
        val personalized: Boolean,
        val scrollToTop: Int,
        val location: LocationStatus,
    )

    private val status = combine(refreshing, errors, personalized, scrollToTop, location, ::Status)

    val uiState: StateFlow<FeedUiState> =
        combine(tab, filters, items, environment, status) { currentTab, currentFilters, list, env, st ->
            FeedUiState(
                tab = currentTab,
                filters = currentFilters,
                items = list,
                isLoggedIn = env.first,
                isPersonalized = st.personalized,
                isOnline = env.second,
                isRefreshing = currentTab in st.refreshing,
                error = st.errors[currentTab],
                scrollToTopSignal = st.scrollToTop,
                isLocating = st.location.isLocating,
                locationUnavailable = st.location.unavailable,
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

    fun onQueryChange(query: String) = changeFilters { it.copy(query = query) }

    fun onCategorySelected(category: Category?) = changeFilters { it.copy(category = category) }

    fun onSortSelected(sort: SortOrder) {
        if (sort != SortOrder.NEARBY) {
            location.value = LocationStatus()
            changeFilters { it.copy(sort = sort, near = null) }
            return
        }
        if (location.value.isLocating) return
        location.value = LocationStatus(isLocating = true)
        viewModelScope.launch {
            val here = locate()
            if (here == null) {
                location.value = LocationStatus(unavailable = true) // keep the previous order
            } else {
                location.value = LocationStatus()
                changeFilters { it.copy(sort = SortOrder.NEARBY, near = here) }
            }
        }
    }

    /** The user said no to the location permission: say why Nearby can't work. */
    fun onLocationDenied() {
        location.value = LocationStatus(unavailable = true)
    }

    private fun changeFilters(change: (FeedFilters) -> FeedFilters) {
        filters.update(change)
        scrollToTop.update { it + 1 }
    }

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
        repository.refreshExplore(current.query, current.category, current.sort, current.near)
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
            locate: suspend () -> LatLng?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { FeedViewModel(repository, session, networkStatus, locate) }
        }
    }
}
