package pt.sightings.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.UserSummary
import pt.sightings.core.data.repository.AuthRepository
import pt.sightings.core.data.repository.ProfilePhotoRepository
import pt.sightings.core.data.repository.UserRepository

// --- People: followers, following -----------------------------------------------------------
// (Searching for people is in the Feed's Explore tab, in its People mode.)

enum class PeopleMode { FOLLOWERS, FOLLOWING }

data class PeopleUiState(
    val mode: PeopleMode,
    val results: List<UserSummary> = emptyList(),
    val isLoading: Boolean = true,
    val error: ErrorKind? = null,
)

class PeopleViewModel(
    private val mode: PeopleMode,
    private val userId: Long, // whose followers/following
    private val users: UserRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PeopleUiState(mode = mode))
    val uiState: StateFlow<PeopleUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        val result = when (mode) {
            PeopleMode.FOLLOWERS -> users.followers(userId)
            PeopleMode.FOLLOWING -> users.following(userId)
        }
        result
            .onSuccess { list -> _uiState.update { it.copy(results = list, isLoading = false) } }
            .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.errorKind) } }
    }

    companion object {
        fun factory(mode: PeopleMode, userId: Long, users: UserRepository): ViewModelProvider.Factory =
            viewModelFactory { initializer { PeopleViewModel(mode, userId, users) } }
    }
}

// --- Edit own profile ------------------------------------------------------------------------

data class EditProfileUiState(
    val userId: Long? = null,
    val username: String = "",
    val isPhotoBusy: Boolean = false,
    val bio: String = "",
    val interests: Set<Category> = emptySet(),
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val error: ErrorKind? = null,
    val isDone: Boolean = false,
)

class EditProfileViewModel(
    private val users: UserRepository,
    private val auth: AuthRepository,
    private val photos: ProfilePhotoRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditProfileUiState())
    val uiState: StateFlow<EditProfileUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        val id = auth.session.value?.userId ?: return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            users.user(id)
                .onSuccess { user ->
                    _uiState.update {
                        it.copy(
                            userId = user.id,
                            username = user.username,
                            bio = user.bio,
                            interests = user.interests.toSet(),
                            isLoading = false,
                        )
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.errorKind) } }
        }
    }

    fun onBioChange(text: String) = _uiState.update { it.copy(bio = text.take(280)) }

    fun onInterestToggled(category: Category) = _uiState.update {
        it.copy(interests = if (category in it.interests) it.interests - category else it.interests + category)
    }

    /** Uploaded straight away (not on Save), like most apps. */
    fun onPhotoPicked(image: ByteArray, mimeType: String) = changePhoto { photos.upload(image, mimeType) }

    fun onRemovePhoto() = changePhoto { photos.remove() }

    private fun changePhoto(action: suspend () -> Result<Unit>) {
        if (_uiState.value.isPhotoBusy) return
        _uiState.update { it.copy(isPhotoBusy = true, error = null) }
        viewModelScope.launch {
            action()
                .onSuccess { _uiState.update { it.copy(isPhotoBusy = false) } }
                .onFailure { e -> _uiState.update { it.copy(isPhotoBusy = false, error = e.errorKind) } }
        }
    }

    fun save() {
        val state = _uiState.value
        if (state.isSaving || state.isLoading) return
        _uiState.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            users.updateMe(state.bio, state.interests)
                .onSuccess { _uiState.update { it.copy(isSaving = false, isDone = true) } }
                .onFailure { e -> _uiState.update { it.copy(isSaving = false, error = e.errorKind) } }
        }
    }

    companion object {
        fun factory(users: UserRepository, auth: AuthRepository, photos: ProfilePhotoRepository): ViewModelProvider.Factory =
            viewModelFactory { initializer { EditProfileViewModel(users, auth, photos) } }
    }
}
