package pt.sightings.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.model.Badge
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.User
import pt.sightings.core.data.repository.AuthRepository
import pt.sightings.core.data.repository.SightingRepository
import pt.sightings.core.data.repository.UserRepository

data class ProfileUiState(
    /** Whose profile this is. null = the "my profile" tab while logged out. */
    val userId: Long? = null,
    val user: User? = null,
    val sightings: List<Sighting> = emptyList(),
    /** Badges this person has earned (from stats-service); empty if none or it can't be reached. */
    val earnedBadges: List<Badge> = emptyList(),
    val currentUserId: Long? = null,
    val isLoading: Boolean = false,
    val isFollowBusy: Boolean = false,
    val isOnline: Boolean = true,
    val error: ErrorKind? = null,
) {
    val isLoggedIn: Boolean get() = currentUserId != null
    val isOwnProfile: Boolean get() = userId != null && userId == currentUserId
    val needsLogin: Boolean get() = userId == null
}

/**
 * One ViewModel for both "my profile" (targetUserId = null: follows the logged-in user) and
 * other people's profiles. Sightings come from the cache; the profile itself is online-only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModel(
    private val targetUserId: Long?,
    private val users: UserRepository,
    private val sightings: SightingRepository,
    private val auth: AuthRepository,
    networkStatus: Flow<NetworkStatus>,
    /** Someone's badges. Optional so the profile works (without badges) when it isn't given. */
    private val loadBadges: suspend (userId: Long) -> Result<List<Badge>> = { Result.success(emptyList()) },
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState(userId = targetUserId))
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            auth.session.map { it?.userId }.distinctUntilChanged().collect { currentUserId ->
                val profileId = targetUserId ?: currentUserId
                _uiState.update {
                    it.copy(
                        currentUserId = currentUserId,
                        userId = profileId,
                        user = if (profileId == it.userId) it.user else null,
                        sightings = if (profileId == it.userId) it.sightings else emptyList(),
                        earnedBadges = if (profileId == it.userId) it.earnedBadges else emptyList(),
                        error = null,
                    )
                }
                refresh()
            }
        }
        viewModelScope.launch {
            _uiState.map { it.userId }.distinctUntilChanged()
                .flatMapLatest { id -> if (id == null) emptyFlow() else sightings.observeByAuthor(id) }
                .collect { list -> _uiState.update { it.copy(sightings = list) } }
        }
        viewModelScope.launch {
            networkStatus.collect { status -> _uiState.update { it.copy(isOnline = status.isOnline) } }
        }
    }

    fun refresh() {
        val id = _uiState.value.userId ?: return
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            sightings.refreshByAuthor(id) // cached list updates by itself
            // Badges are extra: if stats-service is down the profile still shows, just without them.
            launch {
                loadBadges(id).onSuccess { badges ->
                    _uiState.update { if (it.userId == id) it.copy(earnedBadges = badges.filter { b -> b.earned }) else it }
                }
            }
            users.user(id)
                .onSuccess { user -> _uiState.update { it.copy(user = user, isLoading = false, error = null) } }
                .onFailure { e ->
                    val kind = e.errorKind
                    // Our own account no longer exists (e.g. the backend was reset): log out
                    // instead of showing a broken profile.
                    if (kind == ErrorKind.NOT_FOUND && _uiState.value.isOwnProfile) auth.logout()
                    _uiState.update { it.copy(isLoading = false, error = if (kind == ErrorKind.NOT_FOUND && it.isOwnProfile) null else kind) }
                }
        }
    }

    /** Optimistic: the button and counter change at once, and roll back if the server refuses. */
    fun onToggleFollow() {
        val state = _uiState.value
        val user = state.user ?: return
        if (state.isOwnProfile || !state.isLoggedIn || state.isFollowBusy) return
        val follow = user.isFollowing != true
        val optimistic = user.copy(
            isFollowing = follow,
            followersCount = (user.followersCount + if (follow) 1 else -1).coerceAtLeast(0),
        )
        _uiState.update { it.copy(user = optimistic, isFollowBusy = true, error = null) }
        viewModelScope.launch {
            users.setFollowing(user.id, follow)
                .onSuccess { _uiState.update { it.copy(isFollowBusy = false) } }
                .onFailure { e -> _uiState.update { it.copy(user = user, isFollowBusy = false, error = e.errorKind) } }
        }
    }

    fun onLogout() {
        viewModelScope.launch { auth.logout() }
    }

    companion object {
        fun factory(
            targetUserId: Long?,
            users: UserRepository,
            sightings: SightingRepository,
            auth: AuthRepository,
            networkStatus: Flow<NetworkStatus>,
            loadBadges: suspend (userId: Long) -> Result<List<Badge>>,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ProfileViewModel(targetUserId, users, sightings, auth, networkStatus, loadBadges) }
        }
    }
}
