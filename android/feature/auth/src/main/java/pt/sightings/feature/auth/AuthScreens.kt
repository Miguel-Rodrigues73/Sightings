package pt.sightings.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.model.Category
import pt.sightings.core.ui.labelRes
import pt.sightings.core.ui.messageRes
import pt.sightings.core.ui.theme.SightingsTheme

// --- Login ----------------------------------------------------------------------------------

@Composable
fun LoginRoute(
    viewModel: LoginViewModel,
    onLoggedIn: () -> Unit,
    onCreateAccount: () -> Unit,
    onContinueAsVisitor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.isDone) { if (state.isDone) onLoggedIn() }
    LoginScreen(
        state = state,
        onUsernameChange = viewModel::onUsernameChange,
        onPasswordChange = viewModel::onPasswordChange,
        onSubmit = viewModel::submit,
        onCreateAccount = onCreateAccount,
        onContinueAsVisitor = onContinueAsVisitor,
        modifier = modifier,
    )
}

@Composable
fun LoginScreen(
    state: LoginUiState,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onCreateAccount: () -> Unit,
    onContinueAsVisitor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AuthColumn(modifier) {
        Text(stringResource(R.string.login_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.login_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = state.username,
            onValueChange = onUsernameChange,
            label = { Text(stringResource(R.string.field_username)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        PasswordField(state.password, onPasswordChange, onDone = onSubmit)
        state.error?.let {
            ErrorText(if (it == ErrorKind.UNAUTHORIZED) R.string.login_error_credentials else it.messageRes())
        }
        SubmitButton(R.string.action_login, enabled = state.canSubmit, isLoading = state.isSubmitting, onClick = onSubmit)
        TextButton(onClick = onCreateAccount) { Text(stringResource(R.string.action_create_account)) }
        TextButton(onClick = onContinueAsVisitor) { Text(stringResource(R.string.action_continue_visitor)) }
    }
}

// --- Register -------------------------------------------------------------------------------

@Composable
fun RegisterRoute(
    viewModel: RegisterViewModel,
    onRegistered: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.isDone) { if (state.isDone) onRegistered() }
    RegisterScreen(
        state = state,
        onUsernameChange = viewModel::onUsernameChange,
        onPasswordChange = viewModel::onPasswordChange,
        onBioChange = viewModel::onBioChange,
        onInterestToggled = viewModel::onInterestToggled,
        onSubmit = viewModel::submit,
        onBack = onBack,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RegisterScreen(
    state: RegisterUiState,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onBioChange: (String) -> Unit,
    onInterestToggled: (Category) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AuthColumn(modifier) {
        Text(stringResource(R.string.register_title), style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            value = state.username,
            onValueChange = onUsernameChange,
            label = { Text(stringResource(R.string.field_username)) },
            supportingText = { Text(stringResource(R.string.register_username_rules)) },
            isError = state.username.isNotEmpty() && !state.isUsernameValid,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        PasswordField(state.password, onPasswordChange, onDone = {})
        OutlinedTextField(
            value = state.bio,
            onValueChange = onBioChange,
            label = { Text(stringResource(R.string.field_bio)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.register_interests), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Category.entries.forEach { category ->
                FilterChip(
                    selected = category in state.interests,
                    onClick = { onInterestToggled(category) },
                    label = { Text(stringResource(category.labelRes())) },
                )
            }
        }
        state.error?.let {
            ErrorText(if (it == ErrorKind.CONFLICT) R.string.register_error_taken else it.messageRes())
        }
        SubmitButton(R.string.action_register, enabled = state.canSubmit, isLoading = state.isSubmitting, onClick = onSubmit)
        TextButton(onClick = onBack) { Text(stringResource(R.string.action_have_account)) }
    }
}

// --- shared pieces --------------------------------------------------------------------------

@Composable
private fun AuthColumn(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun PasswordField(value: String, onValueChange: (String) -> Unit, onDone: () -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(R.string.field_password)) },
        supportingText = { Text(stringResource(R.string.password_rules)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ErrorText(message: Int) {
    Text(stringResource(message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SubmitButton(label: Int, enabled: Boolean, isLoading: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        if (isLoading) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Text(stringResource(label))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LoginPreview() {
    SightingsTheme {
        LoginScreen(
            state = LoginUiState(username = "ana_birds", error = ErrorKind.UNAUTHORIZED),
            onUsernameChange = {}, onPasswordChange = {}, onSubmit = {}, onCreateAccount = {}, onContinueAsVisitor = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun RegisterPreview() {
    SightingsTheme {
        RegisterScreen(
            state = RegisterUiState(username = "ana", interests = setOf(Category.BIRD)),
            onUsernameChange = {}, onPasswordChange = {}, onBioChange = {}, onInterestToggled = {}, onSubmit = {}, onBack = {},
        )
    }
}
