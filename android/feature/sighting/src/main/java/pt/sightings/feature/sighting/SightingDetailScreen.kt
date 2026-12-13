package pt.sightings.feature.sighting

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt
import pt.sightings.core.data.model.Comment
import pt.sightings.core.data.model.Engagement
import pt.sightings.core.data.model.ReportReason
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SightingSource
import pt.sightings.core.ui.components.Avatar
import pt.sightings.core.ui.components.EmptyState
import pt.sightings.core.ui.components.ErrorBanner
import pt.sightings.core.ui.components.LoadingState
import pt.sightings.core.ui.components.OfflineBanner
import pt.sightings.core.ui.components.SoundPlayer
import pt.sightings.core.ui.labelRes
import pt.sightings.core.ui.messageRes

@Composable
fun SightingDetailRoute(
    viewModel: SightingDetailViewModel,
    onBack: () -> Unit,
    onLoginRequired: () -> Unit,
    onAuthorClick: (Long) -> Unit,
    onSaveToList: (Long) -> Unit,
    onSendToUser: (sightingId: Long, title: String) -> Unit,
    onShowOnMap: (sightingId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state.isDeleted) { if (state.isDeleted) onBack() }
    SightingDetailScreen(
        state = state,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onRate = { stars -> if (state.isLoggedIn) viewModel.onRate(stars) else onLoginRequired() },
        onRemoveRating = viewModel::onRemoveRating,
        onToggleLike = { if (state.isLoggedIn) viewModel.onToggleLike() else onLoginRequired() },
        onCommentDraftChange = viewModel::onCommentDraftChange,
        onPostComment = viewModel::onPostComment,
        onDeleteComment = viewModel::onDeleteComment,
        onLoginRequired = onLoginRequired,
        onAuthorClick = onAuthorClick,
        onShare = { sighting -> shareSighting(context, sighting) },
        onOpenMap = { sighting -> onShowOnMap(sighting.id) }, // the app's own map, centred on it
        onSaveToList = { id -> if (state.isLoggedIn) onSaveToList(id) else onLoginRequired() },
        onSendToUser = { id, title -> if (state.isLoggedIn) onSendToUser(id, title) else onLoginRequired() },
        onDelete = viewModel::onDelete,
        onReport = viewModel::onReport,
        onWithdrawReport = viewModel::onWithdrawReport,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SightingDetailScreen(
    state: SightingDetailUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRate: (Int) -> Unit,
    onRemoveRating: () -> Unit,
    onToggleLike: () -> Unit,
    onCommentDraftChange: (String) -> Unit,
    onPostComment: () -> Unit,
    onDeleteComment: (Long) -> Unit,
    onLoginRequired: () -> Unit,
    onAuthorClick: (Long) -> Unit,
    onShare: (Sighting) -> Unit,
    onOpenMap: (Sighting) -> Unit,
    onSaveToList: (Long) -> Unit,
    onSendToUser: (sightingId: Long, title: String) -> Unit,
    onDelete: () -> Unit,
    onReport: (ReportReason) -> Unit,
    onWithdrawReport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.sighting?.title.orEmpty(), maxLines = 1) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
            },
            actions = {
                state.sighting?.let { sighting ->
                    IconButton(onClick = { onSaveToList(sighting.id) }, enabled = state.isOnline) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = stringResource(R.string.cd_save_to_list))
                    }
                    IconButton(onClick = { onSendToUser(sighting.id, sighting.title) }, enabled = state.isOnline) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.cd_send_to_user))
                    }
                    IconButton(onClick = { onShare(sighting) }) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.cd_share))
                    }
                    if (state.isOwnSighting) {
                        IconButton(onClick = { confirmDelete = true }, enabled = state.isOnline && !state.isDeleting) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (!state.isOnline) OfflineBanner()
        state.error?.let { ErrorBanner(stringResource(it.messageRes()), onRetry = onRefresh) }

        val sighting = state.sighting
        when {
            sighting != null -> DetailContent(
                state = state,
                sighting = sighting,
                onRate = onRate,
                onRemoveRating = onRemoveRating,
                onToggleLike = onToggleLike,
                onCommentDraftChange = onCommentDraftChange,
                onPostComment = onPostComment,
                onDeleteComment = onDeleteComment,
                onLoginRequired = onLoginRequired,
                onAuthorClick = onAuthorClick,
                onOpenMap = onOpenMap,
                onReport = onReport,
                onWithdrawReport = onWithdrawReport,
            )
            state.notFound -> EmptyState(stringResource(R.string.detail_not_found))
            state.isLoading -> LoadingState()
            else -> EmptyState(stringResource(R.string.detail_not_cached))
        }
    }
}

@Composable
private fun DetailContent(
    state: SightingDetailUiState,
    sighting: Sighting,
    onRate: (Int) -> Unit,
    onRemoveRating: () -> Unit,
    onToggleLike: () -> Unit,
    onCommentDraftChange: (String) -> Unit,
    onPostComment: () -> Unit,
    onDeleteComment: (Long) -> Unit,
    onLoginRequired: () -> Unit,
    onAuthorClick: (Long) -> Unit,
    onOpenMap: (Sighting) -> Unit,
    onReport: (ReportReason) -> Unit,
    onWithdrawReport: () -> Unit,
) {
    var reporting by remember { mutableStateOf(false) }
    if (reporting) {
        ReportDialog(
            current = state.engagement?.myReport,
            onSend = { reason -> reporting = false; onReport(reason) },
            onWithdraw = { reporting = false; onWithdrawReport() },
            onDismiss = { reporting = false },
        )
    }
    val warnings = reportWarnings(state.engagement?.reportCounts.orEmpty())
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Photo(sighting, useThumbnail = state.isMetered) }
        item { Header(sighting, onAuthorClick) }
        if (warnings.isNotEmpty()) item { ReportWarnings(warnings) }
        item {
            Reactions(
                engagement = state.engagement,
                sighting = sighting,
                isOwnSighting = state.isOwnSighting,
                enabled = state.isOnline && !state.isUpdatingReaction && !state.engagementDown,
                available = !state.engagementDown,
                onRate = onRate,
                onRemoveRating = onRemoveRating,
                onToggleLike = onToggleLike,
            )
        }
        sighting.audioUrl?.let { url -> item { RecordedSound(url) } }
        item { FieldData(sighting, onOpenMap) }
        // Anyone but the author can flag it; visitors are asked to log in first.
        if (!state.isOwnSighting) {
            item {
                ReportButtonRow(
                    myReport = state.engagement?.myReport,
                    enabled = state.isOnline && !state.isUpdatingReaction && !state.engagementDown,
                    onClick = { if (state.isLoggedIn) reporting = true else onLoginRequired() },
                )
            }
        }
        item {
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            // Without engagement's own count, the cached sighting's count beats an empty list.
            val commentCount = state.engagement?.commentCount
                ?: if (state.commentsLoaded) state.comments.size else sighting.commentCount
            Text(
                stringResource(R.string.comments_title, commentCount),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            )
        }
        if (!state.isOnline && !state.commentsLoaded) {
            item { Hint(stringResource(R.string.comments_offline)) }
        } else if (state.commentsDown || state.engagementDown) {
            item { Hint(stringResource(R.string.comments_unavailable)) }
        } else if (state.commentsLoaded && state.comments.isEmpty()) {
            item { Hint(stringResource(R.string.comments_empty)) }
        }
        items(state.comments, key = { it.id }) { comment ->
            CommentRow(
                comment = comment,
                canDelete = comment.authorId == state.currentUserId && state.isOnline,
                onDelete = { onDeleteComment(comment.id) },
                onAuthorClick = { onAuthorClick(comment.authorId) },
            )
        }
        item {
            if (state.isLoggedIn) {
                CommentInput(state, onCommentDraftChange, onPostComment)
            } else {
                TextButton(onClick = onLoginRequired, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(stringResource(R.string.comments_login))
                }
            }
        }
    }
}

@Composable
private fun Photo(sighting: Sighting, useThumbnail: Boolean) {
    Column {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                // Fidelity adaptation: full-size photo on Wi-Fi, thumbnail on metered networks.
                .data(if (useThumbnail) sighting.thumbUrl else sighting.photoUrl)
                .crossfade(true)
                .build(),
            contentDescription = sighting.title,
            // Fit, not Crop: portrait photos are shown whole (lists and grids use cropped thumbnails).
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 200.dp, max = 520.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        if (useThumbnail) {
            Text(
                stringResource(R.string.detail_reduced_quality),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun Header(sighting: Sighting, onAuthorClick: (Long) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(sighting.title, style = MaterialTheme.typography.headlineSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(sighting.category.labelRes()) + " · ",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Avatar(
                sighting.authorUsername,
                size = 24.dp,
                userId = sighting.authorId,
                modifier = Modifier.padding(end = 6.dp).clickable { onAuthorClick(sighting.authorId) },
            )
            Text(
                "@" + sighting.authorUsername,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable { onAuthorClick(sighting.authorId) },
            )
            Text(
                " · " + DateUtils.getRelativeTimeSpanString(sighting.createdAtMillis),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (sighting.description.isNotBlank()) {
            Text(sighting.description, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun Reactions(
    engagement: Engagement?,
    sighting: Sighting,
    isOwnSighting: Boolean,
    enabled: Boolean,
    available: Boolean,
    onRate: (Int) -> Unit,
    onRemoveRating: () -> Unit,
    onToggleLike: () -> Unit,
) {
    val ratingAvg = engagement?.ratingAvg ?: sighting.ratingAvg
    val ratingCount = engagement?.ratingCount ?: sighting.ratingCount
    val likeCount = engagement?.likeCount ?: sighting.likeCount
    val resources = LocalContext.current.resources
    Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Your own rating if you gave one; otherwise the average (rounded) as a preview.
            val shown = engagement?.myRating ?: kotlin.math.round(ratingAvg).toInt()
            StarRatingBar(shown = shown, enabled = enabled && !isOwnSighting, onRate = onRate)
            Text(
                if (ratingCount > 0) {
                    String.format(Locale.getDefault(), "%.1f · ", ratingAvg) +
                        resources.getQuantityString(R.plurals.ratings, ratingCount, ratingCount)
                } else {
                    stringResource(R.string.rating_none)
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
            IconButton(onClick = onToggleLike, enabled = enabled) {
                Icon(
                    if (engagement?.likedByMe == true) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = stringResource(
                        if (engagement?.likedByMe == true) R.string.cd_unlike else R.string.cd_like,
                    ),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
            Text(likeCount.toString(), style = MaterialTheme.typography.bodyMedium)
        }
        val myRating = engagement?.myRating
        val views = resources.getQuantityString(R.plurals.views_detail, sighting.viewCount, sighting.viewCount)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    isOwnSighting -> stringResource(R.string.rating_own)
                    myRating != null -> stringResource(R.string.rating_yours, myRating)
                    // Rating can't be sent right now, so don't invite it.
                    !available -> views
                    else -> stringResource(R.string.rating_hint, views)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (myRating != null && !isOwnSighting) {
                TextButton(onClick = onRemoveRating, enabled = enabled) {
                    Text(stringResource(R.string.action_remove_rating))
                }
            }
        }
    }
}

/**
 * Five stars you can tap or slide across. A tap gives the star you touched (1–5). Sliding fills
 * the stars up to your finger as you move, with a small tick on each change, and sends the
 * value when you let go; sliding off to the left of the stars gives 0. Only one request is sent
 * per gesture. For TalkBack it behaves like a slider from 0 to 5.
 */
@Composable
private fun StarRatingBar(shown: Int, enabled: Boolean, onRate: (Int) -> Unit) {
    var dragValue by remember { mutableStateOf<Int?>(null) }
    // What you just picked stays on screen until the server answers (the bar is disabled while
    // it works and enabled again afterwards), so the stars don't jump back for a moment.
    var sentValue by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(enabled) { if (enabled) sentValue = null }
    val value = dragValue ?: sentValue ?: shown
    val haptics = LocalHapticFeedback.current
    val currentOnRate by rememberUpdatedState(onRate)
    fun send(stars: Int) {
        sentValue = stars
        currentOnRate(stars)
    }
    val starPx = with(LocalDensity.current) { STAR_SIZE.toPx() }
    val label = stringResource(R.string.cd_rating_bar)
    val stateText = LocalContext.current.resources.getQuantityString(R.plurals.cd_stars, value, value)
    Row(
        modifier = Modifier
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = stateText
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..5f, steps = 4)
                if (enabled) {
                    setProgress { target ->
                        send(target.roundToInt().coerceIn(0, 5))
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset -> send(starTapped(offset.x, starPx)) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun follow(x: Float) {
                    val next = starsUnderFinger(x, starPx)
                    if (next != dragValue) {
                        if (dragValue != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        dragValue = next
                    }
                }
                detectHorizontalDragGestures(
                    onDragStart = { offset -> follow(offset.x) },
                    onDragEnd = {
                        dragValue?.let { send(it) }
                        dragValue = null
                    },
                    onDragCancel = { dragValue = null },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        follow(change.position.x)
                    },
                )
            },
    ) {
        (1..5).forEach { star ->
            val filled = star <= value
            Icon(
                imageVector = if (filled) Icons.Filled.Star else Icons.Outlined.Star,
                contentDescription = null,
                tint = if (filled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(STAR_SIZE).padding(4.dp),
            )
        }
    }
}

private val STAR_SIZE = 36.dp

/** The star a tap landed on, 1–5. */
internal fun starTapped(x: Float, starPx: Float): Int = ((x / starPx).toInt() + 1).coerceIn(1, 5)

/**
 * How many stars a slide fills: up to and including the star under the finger. The left third of
 * the first star, and anything further left, is 0, so a zero is easy to reach.
 */
internal fun starsUnderFinger(x: Float, starPx: Float): Int =
    if (x < starPx * 0.3f) 0 else ceil(x / starPx).toInt().coerceIn(1, 5)

/** The sensor data recorded with a live capture: what makes this a *mobile* app. */
@Composable
private fun RecordedSound(url: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.detail_sound_title), style = MaterialTheme.typography.titleSmall)
            SoundPlayer(url) // streamed from the server when you press play
        }
    }
}

@Composable
private fun FieldData(sighting: Sighting, onOpenMap: (Sighting) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.field_data_title), style = MaterialTheme.typography.titleSmall)
            if (sighting.source == SightingSource.IMPORTED) {
                Text(stringResource(R.string.field_data_imported), style = MaterialTheme.typography.bodyMedium)
            }
            DataRow(
                R.string.field_taken,
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(sighting.takenAtMillis)),
            )
            val lat = sighting.latitude
            val lng = sighting.longitude
            if (lat != null && lng != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DataRow(
                        // An imported photo's location was marked by hand on a map, not measured.
                        if (sighting.source == SightingSource.IMPORTED) R.string.field_location_manual else R.string.field_location,
                        String.format(Locale.US, "%.5f, %.5f", lat, lng),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onOpenMap(sighting) }) {
                        Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.action_open_map), modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
            sighting.headingDeg?.let { heading ->
                DataRow(R.string.field_heading, stringResource(R.string.heading_value, heading.roundToInt() % 360, compassPoint(heading)))
            }
            sighting.lightLux?.let { lux ->
                DataRow(R.string.field_light, String.format(Locale.getDefault(), "%,.0f lx", lux))
            }
            sighting.pressureHpa?.let { hpa ->
                DataRow(R.string.field_pressure, String.format(Locale.getDefault(), "%.1f hPa", hpa))
            }
        }
    }
}

@Composable
private fun DataRow(label: Int, value: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CommentRow(comment: Comment, canDelete: Boolean, onDelete: () -> Unit, onAuthorClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Avatar(
            comment.authorUsername,
            size = 32.dp,
            userId = comment.authorId,
            modifier = Modifier.padding(top = 2.dp, end = 10.dp).clickable(onClick = onAuthorClick),
        )
        Column(modifier = Modifier.weight(1f)) {
            Row {
                Text(
                    "@" + comment.authorUsername,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onAuthorClick),
                )
                Text(
                    " · " + DateUtils.getRelativeTimeSpanString(comment.createdAtMillis),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(comment.text, style = MaterialTheme.typography.bodyMedium)
        }
        if (canDelete) {
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.cd_delete_comment))
            }
        }
    }
}

@Composable
private fun CommentInput(
    state: SightingDetailUiState,
    onCommentDraftChange: (String) -> Unit,
    onPostComment: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = state.commentDraft,
            onValueChange = onCommentDraftChange,
            placeholder = {
                Text(stringResource(if (state.isOnline) R.string.comment_hint else R.string.comment_hint_offline))
            },
            enabled = state.isOnline && !state.commentsDown,
            maxLines = 4,
            modifier = Modifier.weight(1f),
        )
        if (state.isPostingComment) {
            CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
        } else {
            IconButton(onClick = onPostComment, enabled = state.canPostComment) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.cd_send_comment))
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

private fun compassPoint(degrees: Double): String {
    val points = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    return points[(((degrees % 360) + 360) % 360 / 45.0 + 0.5).toInt() % 8]
}

private fun shareSighting(context: Context, sighting: Sighting) {
    val text = context.getString(R.string.share_text, sighting.title, sighting.authorUsername)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, sighting.title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.share_chooser)))
}

@Preview(showBackground = true)
@Composable
private fun DetailPreview() {
    pt.sightings.core.ui.theme.SightingsTheme {
        SightingDetailScreen(
            state = SightingDetailUiState(
                sighting = Sighting(
                    id = 1, authorId = 2, authorUsername = "ana_birds", title = "Little egret fishing",
                    description = "Low tide at the Douro estuary.", category = pt.sightings.core.data.model.Category.BIRD,
                    source = SightingSource.LIVE, photoUrl = "", thumbUrl = "", latitude = 41.142, longitude = -8.664,
                    headingDeg = 270.0, lightLux = 12000.0, pressureHpa = 1013.2, takenAtMillis = 0,
                    createdAtMillis = System.currentTimeMillis(), viewCount = 24, commentCount = 1, likeCount = 3,
                    ratingCount = 2, ratingAvg = 4.5, popularity = 50,
                ),
                isLoading = false,
                comments = listOf(Comment(1, 3, "rui.trails", "Great shot!", System.currentTimeMillis())),
                commentsLoaded = true,
                currentUserId = 3,
            ),
            onBack = {}, onRefresh = {}, onRate = {}, onRemoveRating = {}, onToggleLike = {}, onCommentDraftChange = {},
            onPostComment = {}, onDeleteComment = {}, onLoginRequired = {}, onAuthorClick = {},
            onShare = {}, onOpenMap = {}, onSaveToList = {}, onSendToUser = { _, _ -> }, onDelete = {},
            onReport = {}, onWithdrawReport = {},
        )
    }
}
