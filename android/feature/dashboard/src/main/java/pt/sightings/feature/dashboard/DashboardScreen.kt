package pt.sightings.feature.dashboard

import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import pt.sightings.core.data.model.Badge
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.DashboardStats
import pt.sightings.core.data.model.GivenCounts
import pt.sightings.core.data.model.MonthCount
import pt.sightings.core.data.model.StatsTotals
import pt.sightings.core.data.model.TopSighting
import pt.sightings.core.ui.components.BadgeTile
import pt.sightings.core.ui.components.ErrorBanner
import pt.sightings.core.ui.components.LoadingState
import pt.sightings.core.ui.components.OfflineBanner
import pt.sightings.core.ui.labelRes
import pt.sightings.core.ui.messageRes
import pt.sightings.core.ui.theme.SightingsTheme
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun DashboardRoute(
    viewModel: DashboardViewModel,
    onBack: () -> Unit,
    onSightingClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DashboardScreen(state, onBack = onBack, onRefresh = viewModel::refresh, onSightingClick = onSightingClick, modifier = modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    state: DashboardUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSightingClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.dashboard_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
            },
            actions = {
                IconButton(onClick = onRefresh, enabled = state.isOnline) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.cd_refresh))
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (!state.isOnline) OfflineBanner(message = stringResource(pt.sightings.core.ui.R.string.offline_banner_short))
        val stats = state.stats
        val error = state.error
        when {
            state.isLoading -> LoadingState()
            stats != null -> DashboardContent(stats, onSightingClick)
            error != null -> ErrorBanner(stringResource(error.messageRes()), onRetry = onRefresh)
        }
    }
}

@Composable
private fun DashboardContent(stats: DashboardStats, onSightingClick: (Long) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (stats.fromCache) {
            item {
                Notice(
                    stringResource(
                        R.string.dashboard_from_cache,
                        DateUtils.getRelativeTimeSpanString(stats.generatedAtMillis).toString(),
                    ),
                )
            }
        }
        if (stats.unavailable.isNotEmpty()) {
            item { Notice(stringResource(R.string.dashboard_partial, stats.unavailable.joinToString())) }
        }

        stats.totals?.let { totals -> item { TotalsSection(totals) } }

        if (stats.badges.isNotEmpty()) {
            item {
                Section(
                    stringResource(R.string.dashboard_badges_title, stats.badges.count { it.earned }, stats.badges.size),
                ) {
                    BadgeGrid(stats.badges)
                }
            }
        }

        val histogram = stats.ratingHistogram
        if (histogram != null && histogram.sum() > 0) {
            item {
                Section(stringResource(R.string.dashboard_ratings_title)) {
                    BarChart(
                        values = histogram,
                        labels = histogram.indices.map { "$it★" },
                        description = stringResource(R.string.dashboard_ratings_title),
                    )
                }
            }
        }

        if (stats.totals != null) {
            item {
                Section(stringResource(R.string.dashboard_history_title)) {
                    BarChart(
                        values = stats.perMonth.map { it.count },
                        labels = stats.perMonth.map { monthLabel(it.month) },
                        description = stringResource(R.string.dashboard_history_title),
                    )
                }
            }
        }

        if (stats.perCategory.isNotEmpty()) {
            item {
                Section(stringResource(R.string.dashboard_categories_title)) {
                    CategoryBars(stats.perCategory)
                }
            }
        }

        if (stats.topSightings.isNotEmpty()) {
            item {
                Section(stringResource(R.string.dashboard_top_title)) {
                    stats.topSightings.forEach { TopSightingRow(it, onClick = { onSightingClick(it.id) }) }
                }
            }
        }

        stats.given?.let { given ->
            item {
                Section(stringResource(R.string.dashboard_given_title)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile(given.likes.toString(), stringResource(R.string.dashboard_given_likes), Modifier.weight(1f))
                        StatTile(given.ratings.toString(), stringResource(R.string.dashboard_given_ratings), Modifier.weight(1f))
                        StatTile(given.comments.toString(), stringResource(R.string.dashboard_given_comments), Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun TotalsSection(totals: StatsTotals) {
    if (totals.sightings == 0) {
        Notice(stringResource(R.string.dashboard_no_sightings))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                totals.sightings.toString(),
                stringResource(R.string.dashboard_sightings, totals.live, totals.imported),
                Modifier.weight(1f),
            )
            StatTile(totals.views.toString(), stringResource(R.string.dashboard_views), Modifier.weight(1f))
            StatTile(totals.likes.toString(), stringResource(R.string.dashboard_likes), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(totals.comments.toString(), stringResource(R.string.dashboard_comments), Modifier.weight(1f))
            StatTile(totals.ratings.toString(), stringResource(R.string.dashboard_ratings), Modifier.weight(1f))
            StatTile(
                if (totals.ratings == 0) "–" else "%.1f★".format(totals.avgRating),
                stringResource(R.string.dashboard_avg_rating),
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
            .padding(12.dp),
    )
}

/**
 * A small vertical bar chart drawn on a Canvas: one bar per value, the count above it and the
 * label under it. Bars, counts and labels share the same equal-width slots, so they line up.
 */
@Composable
private fun BarChart(values: List<Int>, labels: List<String>, description: String) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val barColor = MaterialTheme.colorScheme.primary
    val baseColor = MaterialTheme.colorScheme.outlineVariant
    val summary = labels.zip(values).joinToString { (label, value) -> "$label: $value" }
    Column(modifier = Modifier.semantics { contentDescription = "$description. $summary" }) {
        Row {
            values.forEach { value ->
                Text(
                    value.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
            val slot = size.width / values.size
            val barWidth = slot * 0.55f
            values.forEachIndexed { index, value ->
                val barHeight = size.height * value / max
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(index * slot + (slot - barWidth) / 2, size.height - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(6f, 6f),
                )
            }
            drawLine(baseColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)
        }
        Row {
            labels.forEach { label ->
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Two badges per row (a LazyColumn item can't hold a lazy grid). */
@Composable
private fun BadgeGrid(badges: List<Badge>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        badges.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                pair.forEach { BadgeTile(it, Modifier.weight(1f).fillMaxHeight()) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CategoryBars(counts: List<Pair<Category, Int>>) {
    val max = (counts.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        counts.forEach { (category, count) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(category.labelRes()),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(96.dp),
                )
                Box(modifier = Modifier.weight(1f).height(16.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(count.toFloat() / max)
                            .background(MaterialTheme.colorScheme.tertiary, RoundedCornerShape(4.dp)),
                    )
                }
                Text(
                    count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(32.dp),
                )
            }
        }
    }
}

@Composable
private fun TopSightingRow(sighting: TopSighting, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = sighting.thumbUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(sighting.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(
                    R.string.dashboard_top_line,
                    sighting.viewCount,
                    sighting.likeCount,
                    "%.1f".format(sighting.ratingAvg),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "2026-07" → "Jul" in the phone's language. */
internal fun monthLabel(month: String): String =
    month.substringAfter('-').toIntOrNull()?.takeIf { it in 1..12 }
        ?.let { Month.of(it).getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
        ?: month

@Preview(showBackground = true, heightDp = 1200)
@Composable
private fun DashboardPreview() {
    SightingsTheme {
        DashboardScreen(
            state = DashboardUiState(
                isLoading = false,
                stats = DashboardStats(
                    totals = StatsTotals(12, 8, 4, 340, 41, 17, 30, 4.3f),
                    perCategory = listOf(Category.BIRD to 5, Category.PLANT to 4, Category.FUNGI to 3),
                    perMonth = listOf(
                        MonthCount("2026-07", 0), MonthCount("2026-08", 1), MonthCount("2026-09", 2),
                        MonthCount("2026-10", 1), MonthCount("2026-11", 3), MonthCount("2026-12", 5),
                    ),
                    topSightings = listOf(TopSighting(1, "Hoopoe", Category.BIRD, "", 120, 14, 4.8f)),
                    ratingHistogram = listOf(0, 1, 2, 5, 10, 12),
                    given = GivenCounts(22, 15, 9),
                    unavailable = emptyList(),
                    generatedAtMillis = System.currentTimeMillis(),
                    badges = listOf(
                        Badge("FIRST_SIGHTING", "First sighting", "Publish your first sighting", 1, 12, true),
                        Badge("BIRDER", "Birder", "Publish 5 bird sightings", 5, 5, true),
                        Badge("CRITIC", "Critic", "Rate 10 sightings", 10, 7, false),
                    ),
                ),
            ),
            onBack = {}, onRefresh = {}, onSightingClick = {},
        )
    }
}
