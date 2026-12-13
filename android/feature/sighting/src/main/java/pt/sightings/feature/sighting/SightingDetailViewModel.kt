package pt.sightings.feature.sighting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.model.Comment
import pt.sightings.core.data.model.Engagement
import pt.sightings.core.data.model.NetworkStatus
import pt.sightings.core.data.model.ReportReason
import pt.sightings.core.data.model.Session
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.repository.EngagementRepository
import pt.sightings.core.data.repository.SightingRepository

data class SightingDetailUiState(
    val sighting: Sighting? = null,
    /** true until we either have the sighting or know it doesn't exist. */
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val engagement: Engagement? = null,
    val comments: List<Comment> = emptyList(),
    val commentsLoaded: Boolean = false,
    val commentDraft: String = "",
    val isPostingComment: Boolean = false,
    val isUpdatingReaction: Boolean = false,
    val currentUserId: Long? = null,
    val isOnline: Boolean = true,
    /** On mobile data the screen shows the thumbnail instead of the full photo. */
    val isMetered: Boolean = false,
    val error: ErrorKind? = null,
    /** Why the ratings/likes summary or the comments couldn't be loaded (e.g. engagement-service is down). */
    val engagementError: ErrorKind? = null,
    val commentsError: ErrorKind? = null,
    val isDeleting: Boolean = false,
    /** Set once the sighting was deleted: the screen closes itself. */
    val isDeleted: Boolean = false,
) {
    val isLoggedIn: Boolean get() = currentUserId != null
    val isOwnSighting: Boolean get() = sighting != null && sighting.authorId == currentUserId
    /** Online, but engagement didn't answer: say so instead of showing empty or stale reactions. */
    val engagementDown: Boolean get() = isOnline && engagementError != null
    val commentsDown: Boolean get() = isOnline && commentsError != null
    val canPostComment: Boolean
        get() = isLoggedIn && isOnline && !commentsDown && commentDraft.isNotBlank() && !isPostingComment
}

/**
 * The sighting itself comes from the Room cache (works offline). Engagement (ratings, likes,
 * comments) is online-only and loaded separately, so one failing never blocks the other.
 */
class SightingDetailViewModel(
    private val sightingId: Long,
    private val sightings: SightingRepository,
    private val engagementRepository: EngagementRepository,
    session: Flow<Session?>,
    networkStatus: Flow<NetworkStatus>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SightingDetailUiState())
    val uiState: StateFlow<SightingDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            sightings.observeSighting(sightingId).collect { sighting ->
                _uiState.update {
                    it.copy(sighting = sighting, isLoading = sighting == null && it.isLoading && !it.notFound)
                }
            }
        }
        viewModelScope.launch {
            networkStatus.collect { status ->
                _uiState.update { it.copy(isOnline = status.isOnline, isMetered = status.isMetered) }
            }
        }
        viewModelScope.launch {
            networkStatus.map { it.isOnline }.distinctUntilChanged().drop(1).filter { it }.collect { refresh() }
        }
        // "My rating" and "liked by me" depend on who is logged in.
        viewModelScope.launch {
            session.map { it?.userId }.distinctUntilChanged().collect { userId ->
                _uiState.update { it.copy(currentUserId = userId) }
                loadEngagement()
            }
        }
        viewModelScope.launch { sightings.registerView(sightingId) }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            sightings.refreshSighting(sightingId).onFailure { e ->
                val kind = e.errorKind
                _uiState.update {
                    if (kind == ErrorKind.NOT_FOUND) it.copy(notFound = true, isLoading = false)
                    // No network but we have it cached: that's fine, the offline banner says so.
                    else it.copy(isLoading = false, error = if (it.sighting == null) kind else it.error)
                }
            }
        }
        viewModelScope.launch { loadEngagement() }
        viewModelScope.launch { loadComments() }
    }

    fun onCommentDraftChange(text: String) = _uiState.update { it.copy(commentDraft = text.take(500)) }

    fun onPostComment() {
        val state = _uiState.value
        if (!state.canPostComment) return
        _uiState.update { it.copy(isPostingComment = true, error = null) }
        viewModelScope.launch {
            engagementRepository.addComment(sightingId, state.commentDraft)
                .onSuccess { comment ->
                    _uiState.update {
                        it.copy(comments = it.comments + comment, commentDraft = "", isPostingComment = false)
                    }
                    afterReaction()
                }
                .onFailure { e -> _uiState.update { it.copy(isPostingComment = false, error = e.errorKind) } }
        }
    }

    fun onDeleteComment(commentId: Long) {
        viewModelScope.launch {
            engagementRepository.deleteComment(commentId)
                .onSuccess {
                    _uiState.update { state -> state.copy(comments = state.comments.filterNot { it.id == commentId }) }
                    afterReaction()
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.errorKind) } }
        }
    }

    /** Sets your rating, 0–5 stars. Giving the value you already gave changes nothing. */
    fun onRate(stars: Int) {
        if (stars !in 0..5 || _uiState.value.engagement?.myRating == stars) return
        react { engagementRepository.rate(sightingId, stars) }
    }

    /** Takes your rating away completely: it leaves the average and stops counting for badges. */
    fun onRemoveRating() {
        if (_uiState.value.engagement?.myRating == null) return
        react { engagementRepository.removeRating(sightingId) }
    }

    fun onToggleLike() {
        val liked = _uiState.value.engagement?.likedByMe == true
        react { engagementRepository.setLiked(sightingId, !liked) }
    }

    /** Flags the sighting (not your own). Reporting again with another reason replaces it. */
    fun onReport(reason: ReportReason) {
        val state = _uiState.value
        if (state.isOwnSighting || state.engagement?.myReport == reason) return
        react { engagementRepository.report(sightingId, reason) }
    }

    fun onWithdrawReport() {
        if (_uiState.value.engagement?.myReport == null) return
        react { engagementRepository.withdrawReport(sightingId) }
    }

    fun onErrorShown() = _uiState.update { it.copy(error = null) }

    /** Only offered for your own sightings (the server checks it too). */
    fun onDelete() {
        if (_uiState.value.isDeleting) return
        _uiState.update { it.copy(isDeleting = true, error = null) }
        viewModelScope.launch {
            sightings.delete(sightingId)
                .onSuccess { _uiState.update { it.copy(isDeleting = false, isDeleted = true) } }
                .onFailure { e -> _uiState.update { it.copy(isDeleting = false, error = e.errorKind) } }
        }
    }

    private fun react(call: suspend () -> Result<Engagement>) {
        if (_uiState.value.isUpdatingReaction) return
        _uiState.update { it.copy(isUpdatingReaction = true, error = null) }
        viewModelScope.launch {
            call()
                .onSuccess { engagement -> _uiState.update { it.copy(engagement = engagement, isUpdatingReaction = false) } }
                .onFailure { e -> _uiState.update { it.copy(isUpdatingReaction = false, error = e.errorKind) } }
            afterReaction()
        }
    }

    /** Keep the cached copy's counters (shown in feeds) in step with what we just changed. */
    private suspend fun afterReaction() {
        sightings.refreshSighting(sightingId)
        loadEngagement()
    }

    private suspend fun loadEngagement() {
        engagementRepository.summary(sightingId)
            .onSuccess { engagement -> _uiState.update { it.copy(engagement = engagement, engagementError = null) } }
            .onFailure { e -> _uiState.update { it.copy(engagementError = e.errorKind) } }
    }

    private suspend fun loadComments() {
        engagementRepository.comments(sightingId)
            .onSuccess { comments ->
                _uiState.update { it.copy(comments = comments, commentsLoaded = true, commentsError = null) }
            }
            .onFailure { e -> _uiState.update { it.copy(commentsError = e.errorKind) } }
    }

    companion object {
        fun factory(
            sightingId: Long,
            sightings: SightingRepository,
            engagement: EngagementRepository,
            session: Flow<Session?>,
            networkStatus: Flow<NetworkStatus>,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { SightingDetailViewModel(sightingId, sightings, engagement, session, networkStatus) }
        }
    }
}
