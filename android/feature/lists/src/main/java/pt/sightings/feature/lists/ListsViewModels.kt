package pt.sightings.feature.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.model.FavoriteList
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.repository.ListsRepository
import pt.sightings.core.data.repository.SightingRepository

/** Which name dialog (if any) is open. */
sealed interface ListDialog {
    data object Create : ListDialog
    data class Rename(val list: FavoriteList) : ListDialog
    data class Delete(val list: FavoriteList) : ListDialog
}

// --- My lists --------------------------------------------------------------------------------

data class MyListsUiState(
    val lists: List<FavoriteList> = emptyList(),
    val isLoading: Boolean = true,
    val dialog: ListDialog? = null,
    val isSaving: Boolean = false,
    val error: ErrorKind? = null,
)

class MyListsViewModel(private val repository: ListsRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(MyListsUiState())
    val uiState: StateFlow<MyListsUiState> = _uiState.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            repository.myLists()
                .onSuccess { lists -> _uiState.update { it.copy(lists = lists, isLoading = false, error = null) } }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.errorKind) } }
        }
    }

    fun openDialog(dialog: ListDialog) = _uiState.update { it.copy(dialog = dialog, error = null) }

    fun dismissDialog() = _uiState.update { it.copy(dialog = null) }

    /** Name confirmed in the Create or Rename dialog; "confirmed" for Delete. */
    fun confirmDialog(name: String) {
        val dialog = _uiState.value.dialog ?: return
        _uiState.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            val result = when (dialog) {
                ListDialog.Create -> repository.create(name).map { }
                is ListDialog.Rename -> repository.rename(dialog.list.id, name).map { }
                is ListDialog.Delete -> repository.delete(dialog.list.id)
            }
            result
                .onSuccess {
                    _uiState.update { it.copy(dialog = null, isSaving = false) }
                    refresh()
                }
                .onFailure { e -> _uiState.update { it.copy(isSaving = false, error = e.errorKind) } }
        }
    }

    companion object {
        fun factory(repository: ListsRepository): ViewModelProvider.Factory =
            viewModelFactory { initializer { MyListsViewModel(repository) } }
    }
}

// --- One list --------------------------------------------------------------------------------

data class ListDetailUiState(
    val name: String = "",
    val sightingIds: List<Long> = emptyList(),
    val sightings: List<Sighting> = emptyList(),
    val isLoading: Boolean = true,
    val error: ErrorKind? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ListDetailViewModel(
    private val listId: Long,
    private val lists: ListsRepository,
    private val sightings: SightingRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ListDetailUiState())
    val uiState: StateFlow<ListDetailUiState> = _uiState.asStateFlow()

    init {
        // The list only stores ids; the sightings themselves come from the local cache.
        viewModelScope.launch {
            _uiState.map { it.sightingIds }.distinctUntilChanged()
                .flatMapLatest { ids -> sightings.observeByIds(ids) }
                .collect { list -> _uiState.update { it.copy(sightings = list) } }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            lists.detail(listId)
                .onSuccess { detail ->
                    _uiState.update { it.copy(name = detail.name, sightingIds = detail.sightingIds, isLoading = false, error = null) }
                    sightings.ensureCached(detail.sightingIds) // download any we haven't seen yet
                }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.errorKind) } }
        }
    }

    fun remove(sightingId: Long) {
        val before = _uiState.value.sightingIds
        _uiState.update { it.copy(sightingIds = before - sightingId) } // optimistic
        viewModelScope.launch {
            lists.setContains(listId, sightingId, contains = false)
                .onFailure { e -> _uiState.update { it.copy(sightingIds = before, error = e.errorKind) } }
        }
    }

    companion object {
        fun factory(listId: Long, lists: ListsRepository, sightings: SightingRepository): ViewModelProvider.Factory =
            viewModelFactory { initializer { ListDetailViewModel(listId, lists, sightings) } }
    }
}

// --- Save a sighting to lists ----------------------------------------------------------------

data class SaveToListUiState(
    val lists: List<FavoriteList> = emptyList(),
    val isLoading: Boolean = true,
    val showCreateDialog: Boolean = false,
    val isSaving: Boolean = false,
    val error: ErrorKind? = null,
)

class SaveToListViewModel(
    private val sightingId: Long,
    private val repository: ListsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SaveToListUiState())
    val uiState: StateFlow<SaveToListUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            repository.myLists(markSightingId = sightingId)
                .onSuccess { lists -> _uiState.update { it.copy(lists = lists, isLoading = false, error = null) } }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.errorKind) } }
        }
    }

    /** Checkbox: optimistic, rolled back if the server refuses. */
    fun toggle(list: FavoriteList) {
        val add = list.contains != true
        updateList(list.id) { it.copy(contains = add, itemCount = it.itemCount + if (add) 1 else -1) }
        viewModelScope.launch {
            repository.setContains(list.id, sightingId, add).onFailure { e ->
                updateList(list.id) { list }
                _uiState.update { it.copy(error = e.errorKind) }
            }
        }
    }

    fun showCreateDialog(show: Boolean) = _uiState.update { it.copy(showCreateDialog = show, error = null) }

    /** New list, with this sighting already in it. */
    fun createAndAdd(name: String) {
        _uiState.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            repository.create(name)
                .onSuccess { created ->
                    repository.setContains(created.id, sightingId, true)
                    _uiState.update { it.copy(isSaving = false, showCreateDialog = false) }
                    refresh()
                }
                .onFailure { e -> _uiState.update { it.copy(isSaving = false, error = e.errorKind) } }
        }
    }

    private fun updateList(id: Long, change: (FavoriteList) -> FavoriteList) = _uiState.update { state ->
        state.copy(lists = state.lists.map { if (it.id == id) change(it) else it })
    }

    companion object {
        fun factory(sightingId: Long, repository: ListsRepository): ViewModelProvider.Factory =
            viewModelFactory { initializer { SaveToListViewModel(sightingId, repository) } }
    }
}
