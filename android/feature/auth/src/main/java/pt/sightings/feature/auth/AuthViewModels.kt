package pt.sightings.feature.auth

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
import pt.sightings.core.data.repository.AuthRepository

private val USERNAME_PATTERN = Regex("^[A-Za-z0-9_.]{3,30}$")
private const val MIN_PASSWORD = 6

data class LoginUiState(
    val username: String = "",
    val password: String = "",
    val isSubmitting: Boolean = false,
    val error: ErrorKind? = null,
    val isDone: Boolean = false,
) {
    val canSubmit: Boolean get() = username.isNotBlank() && password.length >= MIN_PASSWORD && !isSubmitting
}

class LoginViewModel(private val auth: AuthRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun onUsernameChange(value: String) = _uiState.update { it.copy(username = value, error = null) }

    fun onPasswordChange(value: String) = _uiState.update { it.copy(password = value, error = null) }

    fun submit() {
        val state = _uiState.value
        if (!state.canSubmit) return
        _uiState.update { it.copy(isSubmitting = true, error = null) }
        viewModelScope.launch {
            auth.login(state.username, state.password)
                .onSuccess { _uiState.update { it.copy(isSubmitting = false, isDone = true) } }
                .onFailure { e -> _uiState.update { it.copy(isSubmitting = false, error = e.errorKind) } }
        }
    }

    companion object {
        fun factory(auth: AuthRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { LoginViewModel(auth) }
        }
    }
}

data class RegisterUiState(
    val username: String = "",
    val password: String = "",
    val bio: String = "",
    val interests: Set<Category> = emptySet(),
    val isSubmitting: Boolean = false,
    val error: ErrorKind? = null,
    val isDone: Boolean = false,
) {
    val isUsernameValid: Boolean get() = USERNAME_PATTERN.matches(username)
    val canSubmit: Boolean get() = isUsernameValid && password.length >= MIN_PASSWORD && !isSubmitting
}

class RegisterViewModel(private val auth: AuthRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(RegisterUiState())
    val uiState: StateFlow<RegisterUiState> = _uiState.asStateFlow()

    fun onUsernameChange(value: String) = _uiState.update { it.copy(username = value.trim(), error = null) }

    fun onPasswordChange(value: String) = _uiState.update { it.copy(password = value, error = null) }

    fun onBioChange(value: String) = _uiState.update { it.copy(bio = value.take(280)) }

    fun onInterestToggled(category: Category) = _uiState.update {
        it.copy(interests = if (category in it.interests) it.interests - category else it.interests + category)
    }

    fun submit() {
        val state = _uiState.value
        if (!state.canSubmit) return
        _uiState.update { it.copy(isSubmitting = true, error = null) }
        viewModelScope.launch {
            auth.register(state.username, state.password, state.bio, state.interests)
                .onSuccess { _uiState.update { it.copy(isSubmitting = false, isDone = true) } }
                .onFailure { e -> _uiState.update { it.copy(isSubmitting = false, error = e.errorKind) } }
        }
    }

    companion object {
        fun factory(auth: AuthRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { RegisterViewModel(auth) }
        }
    }
}
