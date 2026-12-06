package pt.sightings.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import pt.sightings.core.data.model.Badge
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.User
import pt.sightings.core.ui.components.Avatar
import pt.sightings.core.ui.components.BadgeChip
import pt.sightings.core.ui.components.ErrorBanner
import pt.sightings.core.ui.components.LoadingState
import pt.sightings.core.ui.components.OfflineBanner
import pt.sightings.core.ui.labelRes
import pt.sightings.core.ui.messageRes
import pt.sightings.core.ui.theme.SightingsTheme

@Composable
fun ProfileRoute(
    viewModel: ProfileViewModel,
    showBack: Boolean,
    onBack: () -> Unit,
    onSightingClick: (Long) -> Unit,
    onFollowersClick: (Long) -> Unit,
    onFollowingClick: (Long) -> Unit,
    onEditProfile: () -> Unit,
    onMyLists: () -> Unit,
    onMyStats: () -> Unit,
    onMessage: (userId: Long, username: String) -> Unit,
    onLogin: () -> Unit,
    onCreateAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Reload whenever the screen is shown again (after editing, following from a list...).
    LaunchedEffect(Unit) { viewModel.refresh() }
    ProfileScreen(
        state = state,
        showBack = showBack,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onToggleFollow = { if (state.isLoggedIn) viewModel.onToggleFollow() else onLogin() },
        onLogout = viewModel::onLogout,
        onSightingClick = onSightingClick,
        onFollowersClick = onFollowersClick,
        onFollowingClick = onFollowingClick,
        onEditProfile = onEditProfile,
        onMyLists = onMyLists,
        onMyStats = onMyStats,
        onMessage = { userId, username -> if (state.isLoggedIn) onMessage(userId, username) else onLogin() },
        onLogin = onLogin,
        onCreateAccount = onCreateAccount,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: ProfileUiState,
    showBack: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleFollow: () -> Unit,
    onLogout: () -> Unit,
    onSightingClick: (Long) -> Unit,
    onFollowersClick: (Long) -> Unit,
    onFollowingClick: (Long) -> Unit,
    onEditProfile: () -> Unit,
    onMyLists: () -> Unit,
    onMyStats: () -> Unit,
    onMessage: (userId: Long, username: String) -> Unit,
    onLogin: () -> Unit,
    onCreateAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    state.user?.username?.let { "@$it" } ?: stringResource(R.string.profile_title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                if (showBack) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                }
            },
            actions = {
                if (state.isOwnProfile) {
                    IconButton(onClick = onEditProfile) {
                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.cd_edit_profile))
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = stringResource(R.string.cd_logout))
                    }
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (!state.isOnline) OfflineBanner()
        state.error?.let { ErrorBanner(stringResource(it.messageRes()), onRetry = onRefresh) }

        when {
            state.needsLogin -> LoggedOutProfile(onLogin, onCreateAccount)
            state.user == null && state.isLoading -> LoadingState()
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 150.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ProfileHeader(
                        state = state,
                        onToggleFollow = onToggleFollow,
                        onFollowersClick = onFollowersClick,
                        onFollowingClick = onFollowingClick,
                        onMyLists = onMyLists,
                        onMyStats = onMyStats,
                        onMessage = onMessage,
                    )
                }
                if (state.sightings.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            stringResource(if (state.isOwnProfile) R.string.profile_no_sightings_own else R.string.profile_no_sightings),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(state.sightings, key = { it.id }) { sighting ->
                    SightingTile(sighting, onClick = { onSightingClick(sighting.id) })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileHeader(
    state: ProfileUiState,
    onToggleFollow: () -> Unit,
    onFollowersClick: (Long) -> Unit,
    onFollowingClick: (Long) -> Unit,
    onMyLists: () -> Unit,
    onMyStats: () -> Unit,
    onMessage: (userId: Long, username: String) -> Unit,
) {
    val user = state.user ?: return
    val resources = LocalContext.current.resources
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Avatar(user.username, size = 64.dp, userId = user.id)
            Column(modifier = Modifier.weight(1f)) {
                Text("@" + user.username, style = MaterialTheme.typography.titleLarge)
                Text(
                    resources.getQuantityString(R.plurals.sightings_count, state.sightings.size, state.sightings.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (user.bio.isNotBlank()) {
            Text(user.bio, style = MaterialTheme.typography.bodyLarge)
        }
        if (user.interests.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                user.interests.forEach { category -> InterestBadge(category) }
            }
        }
        if (state.earnedBadges.isNotEmpty()) {
            Text(stringResource(R.string.profile_badges_title), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.earnedBadges.forEach { badge -> BadgeChip(badge) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { onFollowersClick(user.id) }) {
                Text(resources.getQuantityString(R.plurals.followers_count, user.followersCount, user.followersCount))
            }
            TextButton(onClick = { onFollowingClick(user.id) }) {
                Text(stringResource(R.string.following_count, user.followingCount))
            }
        }
        if (state.isOwnProfile) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onMyLists, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_my_lists))
                }
                OutlinedButton(onClick = onMyStats, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_my_stats))
                }
            }
        } else {
            val enabled = state.isOnline && !state.isFollowBusy
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (user.isFollowing == true) {
                    OutlinedButton(onClick = onToggleFollow, enabled = enabled, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.action_following))
                    }
                } else {
                    Button(onClick = onToggleFollow, enabled = enabled, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.action_follow))
                    }
                }
                OutlinedButton(onClick = { onMessage(user.id, user.username) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_message))
                }
            }
        }
    }
}

@Composable
private fun InterestBadge(category: Category) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            stringResource(category.labelRes()),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SightingTile(sighting: Sighting, onClick: () -> Unit) {
    Card(onClick = onClick) {
        AsyncImage(
            model = sighting.thumbUrl,
            contentDescription = sighting.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Text(
            sighting.title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Composable
private fun LoggedOutProfile(onLogin: () -> Unit, onCreateAccount: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.profile_logged_out), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onLogin, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_login)) }
        OutlinedButton(onClick = onCreateAccount, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_create_account))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ProfilePreview() {
    SightingsTheme {
        ProfileScreen(
            state = ProfileUiState(
                userId = 2,
                currentUserId = 1,
                user = User(2, "ana_birds", "Birdwatcher from Porto.", listOf(Category.BIRD, Category.HERP), 12, 3, false),
                earnedBadges = listOf(
                    Badge("BIRDER", "Birder", "Publish 5 bird sightings", 5, 6, true),
                    Badge("WELL_FOLLOWED", "Well followed", "Have 5 followers", 5, 12, true),
                ),
            ),
            showBack = true, onBack = {}, onRefresh = {}, onToggleFollow = {}, onLogout = {}, onSightingClick = {},
            onFollowersClick = {}, onFollowingClick = {}, onEditProfile = {}, onMyLists = {}, onMyStats = {}, onMessage = { _, _ -> }, onLogin = {}, onCreateAccount = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun LoggedOutPreview() {
    SightingsTheme {
        LoggedOutProfile(onLogin = {}, onCreateAccount = {})
    }
}
