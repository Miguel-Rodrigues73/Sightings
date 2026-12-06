package pt.sightings.feature.messages

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.sightings.core.data.model.ChatMessage
import pt.sightings.core.data.model.Conversation
import pt.sightings.core.data.model.UserSummary
import pt.sightings.core.ui.components.Avatar
import pt.sightings.core.ui.components.EmptyState
import pt.sightings.core.ui.components.ErrorBanner
import pt.sightings.core.ui.components.LoadingState
import pt.sightings.core.ui.components.OfflineBanner
import pt.sightings.core.ui.messageRes
import pt.sightings.core.ui.theme.SightingsTheme

private val NoInsets = WindowInsets(0, 0, 0, 0)

// --- Conversations -----------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationsRoute(
    viewModel: ConversationsViewModel,
    onOpenChat: (userId: Long, username: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Poll only while the screen is on top and the app is in the foreground.
    LifecycleResumeEffect(Unit) {
        viewModel.onVisible()
        onPauseOrDispose { viewModel.onHidden() }
    }
    ConversationsScreen(state, onRetry = viewModel::refresh, onOpenChat = onOpenChat, modifier = modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationsScreen(
    state: ConversationsUiState,
    onRetry: () -> Unit,
    onOpenChat: (Long, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.messages_title)) }, windowInsets = NoInsets)
        if (!state.isOnline) OfflineBanner(message = stringResource(pt.sightings.core.ui.R.string.offline_banner_short))
        state.error?.let { if (state.isOnline) ErrorBanner(stringResource(it.messageRes()), onRetry = onRetry) }
        when {
            state.isLoading -> LoadingState()
            state.conversations.isEmpty() -> EmptyState(stringResource(R.string.messages_empty))
            else -> LazyColumn {
                items(state.conversations, key = { it.userId }) { conversation ->
                    ConversationRow(conversation, onClick = { onOpenChat(conversation.userId, conversation.username) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(conversation: Conversation, onClick: () -> Unit) {
    val unread = conversation.unread > 0
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(conversation.username, userId = conversation.userId)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                conversation.username,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal,
            )
            val preview = if (conversation.lastFromMe) {
                stringResource(R.string.messages_you_prefix, conversation.lastBody)
            } else {
                conversation.lastBody
            }
            Text(
                preview,
                style = MaterialTheme.typography.bodyMedium,
                color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                DateUtils.getRelativeTimeSpanString(conversation.lastAtMillis).toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (unread) Badge(modifier = Modifier.padding(top = 4.dp)) { Text(conversation.unread.toString()) }
        }
    }
}

// --- One chat ----------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoute(
    viewModel: ChatViewModel,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onSightingClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onVisible()
        onPauseOrDispose { viewModel.onHidden() }
    }
    ChatScreen(
        state = state,
        onBack = onBack,
        onOpenProfile = onOpenProfile,
        onSightingClick = onSightingClick,
        onDraftChange = viewModel::onDraftChange,
        onSend = viewModel::onSend,
        onErrorShown = viewModel::onErrorShown,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    state: ChatUiState,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onSightingClick: (Long) -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onErrorShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.let { stringResource(it.messageRes()) }

    // Jump to the newest message when one arrives (sent or polled).
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }
    LaunchedEffect(errorText) {
        if (errorText != null && state.messages.isNotEmpty()) {
            snackbar.showSnackbar(errorText)
            onErrorShown()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            // Keep the input above the keyboard (the bottom bar is hidden on this screen).
            .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(onClick = onOpenProfile),
                    ) {
                        Avatar(state.otherUsername, size = 32.dp, userId = state.otherUserId)
                        Text(state.otherUsername, modifier = Modifier.padding(start = 12.dp))
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                windowInsets = NoInsets,
            )
            if (!state.isOnline) OfflineBanner(message = stringResource(pt.sightings.core.ui.R.string.offline_banner_short))
            Box(modifier = Modifier.weight(1f)) {
                when {
                    state.isLoading -> LoadingState()
                    state.messages.isEmpty() && state.error != null ->
                        ErrorBanner(errorText.orEmpty(), onRetry = null)
                    state.messages.isEmpty() -> EmptyState(stringResource(R.string.chat_empty, state.otherUsername))
                    else -> LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(state.messages, key = { it.id }) { message ->
                            MessageBubble(message, mine = message.senderId == state.myUserId, onSightingClick = onSightingClick)
                        }
                    }
                }
            }
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = onDraftChange,
                    placeholder = {
                        Text(stringResource(if (state.isOnline) R.string.chat_hint else R.string.chat_hint_offline))
                    },
                    enabled = state.isOnline,
                    maxLines = 4,
                    modifier = Modifier.weight(1f),
                )
                if (state.isSending) {
                    CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onSend, enabled = state.canSend) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.cd_send))
                    }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class) // clickable Card
@Composable
private fun MessageBubble(message: ChatMessage, mine: Boolean, onSightingClick: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Column(
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 290.dp),
        ) {
            message.sightingId?.let { sightingId ->
                Card(
                    onClick = { onSightingClick(sightingId) },
                    colors = CardDefaults.cardColors(containerColor = colors.secondaryContainer),
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = colors.onSecondaryContainer)
                        Column(modifier = Modifier.padding(start = 10.dp)) {
                            Text(
                                stringResource(R.string.chat_shared_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSecondaryContainer,
                            )
                            Text(
                                message.sightingTitle ?: stringResource(R.string.chat_shared_untitled),
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
            if (message.body.isNotBlank()) {
                Text(
                    message.body,
                    color = if (mine) colors.onPrimary else colors.onSurface,
                    modifier = Modifier
                        .padding(top = if (message.sightingId != null) 4.dp else 0.dp)
                        .background(
                            color = if (mine) colors.primary else colors.surfaceVariant,
                            shape = RoundedCornerShape(16.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            Text(
                DateUtils.getRelativeTimeSpanString(message.createdAtMillis).toString(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp),
            )
        }
    }
}

// --- Send a sighting to someone ----------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSightingRoute(
    viewModel: ShareSightingViewModel,
    sightingTitle: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ShareSightingScreen(
        state = state,
        sightingTitle = sightingTitle,
        onDone = onDone,
        onQueryChange = viewModel::onQueryChange,
        onNoteChange = viewModel::onNoteChange,
        onSend = viewModel::send,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSightingScreen(
    state: ShareUiState,
    sightingTitle: String,
    onDone: () -> Unit,
    onQueryChange: (String) -> Unit,
    onNoteChange: (String) -> Unit,
    onSend: (UserSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.share_title)) },
            navigationIcon = {
                IconButton(onClick = onDone) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
            },
            windowInsets = NoInsets,
        )
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                sightingTitle,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedTextField(
                value = state.note,
                onValueChange = onNoteChange,
                label = { Text(stringResource(R.string.share_note)) },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.share_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
        }
        state.error?.let { ErrorBanner(stringResource(it.messageRes()), onRetry = null) }
        if (state.query.isBlank() && state.people.isNotEmpty()) {
            Text(
                stringResource(R.string.share_following),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        when {
            state.isLoading -> LoadingState()
            state.people.isEmpty() -> EmptyState(
                stringResource(if (state.query.isBlank()) R.string.share_no_following else R.string.share_no_results),
            )
            else -> LazyColumn(modifier = Modifier.weight(1f)) {
                items(state.people, key = { it.id }) { user ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(user.username, userId = user.id)
                        Text(
                            user.username,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        )
                        SendButton(state.sendStates[user.id] ?: SendState.IDLE, onClick = { onSend(user) })
                    }
                }
            }
        }
        Spacer(modifier = Modifier.padding(4.dp))
    }
}

@Composable
private fun SendButton(sendState: SendState, onClick: () -> Unit) {
    when (sendState) {
        SendState.SENDING -> CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        SendState.SENT -> OutlinedButton(onClick = {}, enabled = false) {
            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.share_sent), modifier = Modifier.padding(start = 4.dp))
        }
        SendState.IDLE, SendState.FAILED -> FilledTonalButton(onClick = onClick) {
            Text(stringResource(if (sendState == SendState.FAILED) R.string.share_retry else R.string.share_send))
        }
    }
}

// --- previews ----------------------------------------------------------------------------------

@Preview(showBackground = true)
@Composable
private fun ChatPreview() {
    val now = System.currentTimeMillis()
    SightingsTheme {
        ChatScreen(
            state = ChatUiState(
                otherUsername = "rui.trails",
                myUserId = 1,
                isLoading = false,
                messages = listOf(
                    ChatMessage(1, 2, "rui.trails", 1, "Look what I found", 5, "Wild foxglove", now - 60_000, true),
                    ChatMessage(2, 1, "ana_birds", 2, "Wow, where?", null, null, now, false),
                ),
            ),
            onBack = {}, onOpenProfile = {}, onSightingClick = {}, onDraftChange = {}, onSend = {}, onErrorShown = {},
        )
    }
}
