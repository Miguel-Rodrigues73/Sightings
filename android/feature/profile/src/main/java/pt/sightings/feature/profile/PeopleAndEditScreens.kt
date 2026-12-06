package pt.sightings.feature.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.UserSummary
import pt.sightings.core.ui.components.Avatar
import pt.sightings.core.ui.components.EmptyState
import pt.sightings.core.ui.components.ErrorBanner
import pt.sightings.core.ui.components.LoadingState
import pt.sightings.core.ui.labelRes
import pt.sightings.core.ui.messageRes

// --- People list (search / followers / following) -------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleRoute(
    viewModel: PeopleViewModel,
    onBack: () -> Unit,
    onUserClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    stringResource(
                        when (state.mode) {
                            PeopleMode.SEARCH -> R.string.people_search_title
                            PeopleMode.FOLLOWERS -> R.string.people_followers_title
                            PeopleMode.FOLLOWING -> R.string.people_following_title
                        },
                    ),
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (state.mode == PeopleMode.SEARCH) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                placeholder = { Text(stringResource(R.string.people_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onQueryChange("") }) {
                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.cd_clear))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        state.error?.let { ErrorBanner(stringResource(it.messageRes()), onRetry = viewModel::retry) }
        when {
            state.isLoading && state.results.isEmpty() -> LoadingState()
            state.results.isEmpty() && state.error == null -> EmptyState(
                stringResource(if (state.mode == PeopleMode.SEARCH) R.string.people_none_found else R.string.people_none),
            )
            else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                items(state.results, key = { it.id }) { user -> UserRow(user, onClick = { onUserClick(user.id) }) }
            }
        }
    }
}

@Composable
private fun UserRow(user: UserSummary, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(user.username, userId = user.id)
        Column(modifier = Modifier.weight(1f)) {
            Text("@" + user.username, style = MaterialTheme.typography.titleSmall)
            if (user.bio.isNotBlank()) {
                Text(
                    user.bio,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// --- Edit profile ----------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditProfileRoute(
    viewModel: EditProfileViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.isDone) { if (state.isDone) onDone() }

    // The system photo picker: no storage permission needed. The file is read off the main
    // thread and uploaded as-is (the server fixes rotation and crops it to a square).
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val resolver = context.contentResolver
                val bytes = withContext(Dispatchers.IO) {
                    runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                }
                if (bytes != null) viewModel.onPhotoPicked(bytes, resolver.getType(uri) ?: "image/jpeg")
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.edit_profile_title)) },
            navigationIcon = {
                IconButton(onClick = onDone) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
            },
            actions = {
                if (state.isSaving) {
                    CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                } else {
                    TextButton(onClick = viewModel::save, enabled = !state.isLoading) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        state.error?.let { ErrorBanner(stringResource(it.messageRes()), onRetry = viewModel::load) }
        if (state.isLoading) {
            LoadingState()
            return@Column
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Avatar(state.username, size = 88.dp, userId = state.userId)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (state.isPhotoBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        OutlinedButton(
                            onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        ) {
                            Text(stringResource(R.string.action_change_photo))
                        }
                        TextButton(onClick = viewModel::onRemovePhoto) {
                            Text(stringResource(R.string.action_remove_photo))
                        }
                    }
                }
            }
            OutlinedTextField(
                value = state.bio,
                onValueChange = viewModel::onBioChange,
                label = { Text(stringResource(R.string.field_bio)) },
                supportingText = { Text("${state.bio.length}/280") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.edit_interests), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.edit_interests_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Category.entries.forEach { category ->
                    FilterChip(
                        selected = category in state.interests,
                        onClick = { viewModel.onInterestToggled(category) },
                        label = { Text(stringResource(category.labelRes())) },
                    )
                }
            }
        }
    }
}
