package pt.sightings.feature.feed

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.SortOrder
import pt.sightings.core.ui.components.EmptyState
import pt.sightings.core.ui.components.ErrorBanner
import pt.sightings.core.ui.components.OfflineBanner
import pt.sightings.core.ui.components.SightingCard
import pt.sightings.core.ui.isCompactHeight
import pt.sightings.core.ui.labelRes
import pt.sightings.core.ui.messageRes
import pt.sightings.core.ui.theme.SightingsTheme

/** Stateful entry point used by the navigation graph. */
@Composable
fun FeedRoute(
    viewModel: FeedViewModel,
    onSightingClick: (Long) -> Unit,
    onFindPeople: () -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // Nearby needs your location: asked here, the moment you tap it (approximate is enough).
    val context = LocalContext.current
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) viewModel.onSortSelected(SortOrder.NEARBY) else viewModel.onLocationDenied()
    }
    val onSortSelected: (SortOrder) -> Unit = { sort ->
        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (sort == SortOrder.NEARBY && !granted) {
            locationPermission.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        } else {
            viewModel.onSortSelected(sort)
        }
    }

    FeedScreen(
        state = state,
        onTabSelected = viewModel::onTabSelected,
        onQueryChange = viewModel::onQueryChange,
        onCategorySelected = viewModel::onCategorySelected,
        onSortSelected = onSortSelected,
        onRefresh = viewModel::refresh,
        onSightingClick = onSightingClick,
        onFindPeople = onFindPeople,
        onOpenMap = onOpenMap,
        modifier = modifier,
    )
}

/** Stateless: renders FeedUiState and reports events. Previewable and UI-testable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    state: FeedUiState,
    onTabSelected: (FeedTab) -> Unit,
    onQueryChange: (String) -> Unit,
    onCategorySelected: (Category?) -> Unit,
    onSortSelected: (SortOrder) -> Unit,
    onRefresh: () -> Unit,
    onSightingClick: (Long) -> Unit,
    onFindPeople: () -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // One scroll position per tab. Changing filters jumps Explore to the top, but coming back
    // from a sighting keeps the position (the handled signal survives leaving the screen).
    val forYouListState = rememberLazyGridState()
    val exploreListState = rememberLazyGridState()
    // Phone held sideways: no title bar ("Find people" moves next to the tabs), so the list
    // keeps most of the little height there is.
    val compact = isCompactHeight()
    var handledScrollSignal by rememberSaveable { mutableIntStateOf(state.scrollToTopSignal) }
    LaunchedEffect(state.scrollToTopSignal) {
        if (state.scrollToTopSignal != handledScrollSignal) {
            exploreListState.scrollToItem(0)
            handledScrollSignal = state.scrollToTopSignal
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (!compact) {
            TopAppBar(
                title = { Text(stringResource(R.string.feed_title)) },
                actions = {
                    TextButton(onClick = onOpenMap) {
                        Icon(Icons.Default.LocationOn, contentDescription = null)
                        Text(stringResource(R.string.action_map), modifier = Modifier.padding(start = 4.dp))
                    }
                    TextButton(onClick = onFindPeople) {
                        Icon(Icons.Default.Search, contentDescription = null)
                        Text(stringResource(R.string.action_find_people), modifier = Modifier.padding(start = 4.dp))
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0), // the app Scaffold already handles insets
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TabRow(selectedTabIndex = state.tab.ordinal, modifier = Modifier.weight(1f)) {
                Tab(
                    selected = state.tab == FeedTab.FOR_YOU,
                    onClick = { onTabSelected(FeedTab.FOR_YOU) },
                    text = { Text(stringResource(if (state.isLoggedIn) R.string.tab_for_you else R.string.tab_popular)) },
                )
                Tab(
                    selected = state.tab == FeedTab.EXPLORE,
                    onClick = { onTabSelected(FeedTab.EXPLORE) },
                    text = { Text(stringResource(R.string.tab_explore)) },
                )
            }
            if (compact) {
                IconButton(onClick = onOpenMap) {
                    Icon(Icons.Default.LocationOn, contentDescription = stringResource(R.string.action_map))
                }
                IconButton(onClick = onFindPeople) {
                    Icon(Icons.Default.Person, contentDescription = stringResource(R.string.action_find_people))
                }
            }
        }
        if (!state.isOnline) OfflineBanner()
        state.error?.let { ErrorBanner(stringResource(it.messageRes()), onRetry = onRefresh) }
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f),
        ) {
            // One column on a phone held upright, two or more when the screen is wide.
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 320.dp),
                state = if (state.tab == FeedTab.FOR_YOU) forYouListState else exploreListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // The filters scroll away with the list, so they never block it (landscape).
                if (state.tab == FeedTab.EXPLORE) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        ExploreFilters(
                            filters = state.filters,
                            isLocating = state.isLocating,
                            locationUnavailable = state.locationUnavailable,
                            onQueryChange = onQueryChange,
                            onCategorySelected = onCategorySelected,
                            onSortSelected = onSortSelected,
                        )
                    }
                }
                if (state.tab == FeedTab.FOR_YOU && !state.isPersonalized) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            stringResource(if (state.isLoggedIn) R.string.feed_hint_not_personalized else R.string.feed_hint_visitor),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.items.isEmpty() && !state.isRefreshing) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(top = 48.dp)) {
                            EmptyState(
                                stringResource(
                                    if (state.tab == FeedTab.EXPLORE) R.string.feed_empty_explore
                                    else R.string.feed_empty_for_you,
                                ),
                            )
                        }
                    }
                }
                // No item keys on purpose: when the order changes, the list keeps its index (top)
                // instead of following the post you were looking at.
                items(state.items.size) { index ->
                    val sighting = state.items[index]
                    // Distance labels only while sorting by distance (the position is fresh then).
                    val here = state.filters.near.takeIf { state.filters.sort == SortOrder.NEARBY }
                    val lat = sighting.latitude
                    val lng = sighting.longitude
                    SightingCard(
                        sighting,
                        onClick = { onSightingClick(sighting.id) },
                        distanceMeters = if (here != null && lat != null && lng != null) here.distanceTo(lat, lng) else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExploreFilters(
    filters: FeedFilters,
    isLocating: Boolean,
    locationUnavailable: Boolean,
    onQueryChange: (String) -> Unit,
    onCategorySelected: (Category?) -> Unit,
    onSortSelected: (SortOrder) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = filters.query,
            onValueChange = onQueryChange,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (filters.query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.cd_clear_search))
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // Category filter.
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChip(
                    selected = filters.category == null,
                    onClick = { onCategorySelected(null) },
                    label = { Text(stringResource(R.string.filter_all)) },
                )
            }
            items(Category.entries) { category ->
                FilterChip(
                    selected = filters.category == category,
                    onClick = { onCategorySelected(if (filters.category == category) null else category) },
                    label = { Text(stringResource(category.labelRes())) },
                )
            }
        }
        // Sort order: always visible, one tap (no popup menu).
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(SortOrder.entries) { order ->
                val locating = order == SortOrder.NEARBY && isLocating
                FilterChip(
                    selected = filters.sort == order,
                    onClick = { onSortSelected(order) },
                    label = { Text(stringResource(order.labelRes())) },
                    leadingIcon = when {
                        locating -> {
                            { CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp) }
                        }
                        filters.sort == order -> {
                            { Icon(Icons.Default.Check, contentDescription = null) }
                        }
                        order == SortOrder.NEARBY -> {
                            { Icon(Icons.Default.Place, contentDescription = null) }
                        }
                        else -> null
                    },
                )
            }
        }
        if (locationUnavailable) {
            Text(
                stringResource(R.string.nearby_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun FeedScreenEmptyPreview() {
    SightingsTheme {
        FeedScreen(
            state = FeedUiState(tab = FeedTab.EXPLORE, isOnline = false),
            onTabSelected = {}, onQueryChange = {}, onCategorySelected = {}, onSortSelected = {},
            onRefresh = {}, onSightingClick = {}, onFindPeople = {}, onOpenMap = {},
        )
    }
}
