package pt.sightings.feature.lists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.model.FavoriteList
import pt.sightings.core.ui.components.EmptyState
import pt.sightings.core.ui.components.ErrorBanner
import pt.sightings.core.ui.components.LoadingState
import pt.sightings.core.ui.components.SightingTile
import pt.sightings.core.ui.messageRes

// --- My lists --------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyListsRoute(
    viewModel: MyListsViewModel,
    onBack: () -> Unit,
    onOpenList: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() } // also when coming back from a list
    val resources = LocalContext.current.resources

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.lists_title)) },
            navigationIcon = { BackButton(onBack) },
            actions = {
                IconButton(onClick = { viewModel.openDialog(ListDialog.Create) }) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.lists_new))
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (state.dialog == null) {
            state.error?.let { ErrorBanner(stringResource(it.messageRes()), onRetry = viewModel::refresh) }
        }
        when {
            state.isLoading -> LoadingState()
            state.lists.isEmpty() -> EmptyState(stringResource(R.string.lists_empty))
            else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                items(state.lists, key = { it.id }) { list ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenList(list.id) }
                            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(list.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                resources.getQuantityString(R.plurals.lists_count, list.itemCount, list.itemCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { viewModel.openDialog(ListDialog.Rename(list)) }) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.lists_rename))
                        }
                        IconButton(onClick = { viewModel.openDialog(ListDialog.Delete(list)) }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.lists_delete))
                        }
                    }
                }
            }
        }
    }

    when (val dialog = state.dialog) {
        ListDialog.Create -> NameDialog(
            title = stringResource(R.string.lists_new),
            initial = "",
            isSaving = state.isSaving,
            error = state.error,
            onConfirm = viewModel::confirmDialog,
            onDismiss = viewModel::dismissDialog,
        )
        is ListDialog.Rename -> NameDialog(
            title = stringResource(R.string.lists_rename),
            initial = dialog.list.name,
            isSaving = state.isSaving,
            error = state.error,
            onConfirm = viewModel::confirmDialog,
            onDismiss = viewModel::dismissDialog,
        )
        is ListDialog.Delete -> AlertDialog(
            onDismissRequest = viewModel::dismissDialog,
            title = { Text(stringResource(R.string.lists_delete_title, dialog.list.name)) },
            text = { Text(stringResource(R.string.lists_delete_body)) },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmDialog("") }, enabled = !state.isSaving) {
                    Text(stringResource(R.string.lists_delete))
                }
            },
            dismissButton = { TextButton(onClick = viewModel::dismissDialog) { Text(stringResource(R.string.action_cancel)) } },
        )
        null -> Unit
    }
}

// --- One list --------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListDetailRoute(
    viewModel: ListDetailViewModel,
    onBack: () -> Unit,
    onSightingClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.name) },
            navigationIcon = { BackButton(onBack) },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        state.error?.let { ErrorBanner(stringResource(it.messageRes()), onRetry = viewModel::refresh) }
        when {
            state.isLoading -> LoadingState()
            state.sightingIds.isEmpty() -> EmptyState(stringResource(R.string.lists_detail_empty))
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 150.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.sightings, key = { it.id }) { sighting ->
                    Box {
                        SightingTile(sighting, onClick = { onSightingClick(sighting.id) })
                        FilledTonalIconButton(
                            onClick = { viewModel.remove(sighting.id) },
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.lists_remove_item))
                        }
                    }
                }
            }
        }
    }
}

// --- Save to list ------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveToListRoute(
    viewModel: SaveToListViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.save_title)) },
            navigationIcon = { BackButton(onDone) },
            actions = {
                TextButton(onClick = onDone) { Text(stringResource(R.string.action_done)) }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (!state.showCreateDialog) {
            state.error?.let { ErrorBanner(stringResource(it.messageRes()), onRetry = viewModel::refresh) }
        }
        if (state.isLoading) {
            LoadingState()
        } else {
            LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                item {
                    TextButton(onClick = { viewModel.showCreateDialog(true) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(stringResource(R.string.save_new_list), modifier = Modifier.padding(start = 8.dp))
                    }
                }
                if (state.lists.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.save_no_lists),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(state.lists, key = { it.id }) { list -> CheckRow(list, onToggle = { viewModel.toggle(list) }) }
            }
        }
    }
    if (state.showCreateDialog) {
        NameDialog(
            title = stringResource(R.string.save_new_list),
            initial = "",
            isSaving = state.isSaving,
            error = state.error,
            onConfirm = viewModel::createAndAdd,
            onDismiss = { viewModel.showCreateDialog(false) },
        )
    }
}

@Composable
private fun CheckRow(list: FavoriteList, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = list.contains == true, onCheckedChange = { onToggle() })
        Text(list.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            list.itemCount.toString(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 16.dp),
        )
    }
}

// --- shared --------------------------------------------------------------------------------

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    isSaving: Boolean,
    error: ErrorKind?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.lists_name)) },
                    singleLine = true,
                )
                error?.let {
                    Text(
                        stringResource(if (it == ErrorKind.CONFLICT) R.string.lists_name_taken else it.messageRes()),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank() && !isSaving) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
