package pt.sightings.feature.notifications

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.sightings.core.data.model.AppNotification
import pt.sightings.core.data.model.DeepLink
import pt.sightings.core.data.model.NotificationType
import pt.sightings.core.data.model.deepLink
import pt.sightings.core.ui.components.EmptyState
import pt.sightings.core.ui.components.ErrorBanner
import pt.sightings.core.ui.components.LoadingState
import pt.sightings.core.ui.components.OfflineBanner
import pt.sightings.core.ui.messageRes
import pt.sightings.core.ui.theme.SightingsTheme

@Composable
fun NotificationsRoute(
    viewModel: NotificationsViewModel,
    onOpen: (DeepLink) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onVisible()
        onPauseOrDispose { viewModel.onHidden() }
    }

    // Asked here, where it is useful: these notifications are what the permission is for.
    val context = LocalContext.current
    var permissionGranted by rememberSaveable { mutableStateOf(hasNotificationPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
    }

    NotificationsScreen(
        state = state,
        showPermissionCard = !permissionGranted,
        onAllowNotifications = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onRetry = viewModel::refresh,
        onOpen = { onOpen(it.deepLink()) },
        onBack = onBack,
        modifier = modifier,
    )
}

private fun hasNotificationPermission(context: android.content.Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    state: NotificationsUiState,
    showPermissionCard: Boolean,
    onAllowNotifications: () -> Unit,
    onRetry: () -> Unit,
    onOpen: (AppNotification) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        // Opened from the bell on the Feed (it used to be a bottom-bar tab), so it has a way back.
        TopAppBar(
            title = { Text(stringResource(R.string.activity_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (!state.isOnline) OfflineBanner(message = stringResource(pt.sightings.core.ui.R.string.offline_banner_short))
        state.error?.let { if (state.isOnline) ErrorBanner(stringResource(it.messageRes()), onRetry = onRetry) }
        if (showPermissionCard) {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.activity_permission_text), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onAllowNotifications, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.activity_permission_button))
                    }
                }
            }
        }
        when {
            state.isLoading -> LoadingState()
            state.items.isEmpty() -> EmptyState(stringResource(R.string.activity_empty))
            else -> LazyColumn {
                items(state.items, key = { it.id }) { item ->
                    NotificationRow(item, onClick = { onOpen(item) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(item: AppNotification, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (item.read) colors.surface else colors.primaryContainer.copy(alpha = 0.35f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(40.dp).background(colors.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(item.type.icon(), contentDescription = null, tint = colors.onSecondaryContainer)
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                item.text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (item.read) FontWeight.Normal else FontWeight.SemiBold,
            )
            Text(
                DateUtils.getRelativeTimeSpanString(item.createdAtMillis).toString(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
        if (!item.read) Box(modifier = Modifier.size(8.dp).background(colors.primary, CircleShape))
    }
}

private fun NotificationType.icon(): ImageVector = when (this) {
    NotificationType.FOLLOW -> Icons.Default.Person
    NotificationType.LIKE -> Icons.Default.Favorite
    NotificationType.COMMENT -> Icons.Default.Create
    NotificationType.RATING -> Icons.Default.Star
    NotificationType.NEW_SIGHTING -> Icons.Default.AddCircle
    NotificationType.MESSAGE -> Icons.Default.Email
    NotificationType.REPORT -> Icons.Default.Warning
    NotificationType.OTHER -> Icons.Default.Notifications
}

@Preview(showBackground = true)
@Composable
private fun NotificationsPreview() {
    val now = System.currentTimeMillis()
    SightingsTheme {
        NotificationsScreen(
            state = NotificationsUiState(
                isLoading = false,
                items = listOf(
                    AppNotification(3, NotificationType.LIKE, 2, "rui.trails", "rui.trails liked Hoopoe", 12, now, false),
                    AppNotification(2, NotificationType.FOLLOW, 3, "marta_fungi", "marta_fungi started following you", null, now - 3_600_000, true),
                ),
            ),
            showPermissionCard = true,
            onAllowNotifications = {}, onRetry = {}, onOpen = {}, onBack = {},
        )
    }
}
