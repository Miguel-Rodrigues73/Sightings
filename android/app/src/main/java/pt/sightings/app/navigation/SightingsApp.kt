package pt.sightings.app.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import pt.sightings.app.AppContainer
import pt.sightings.app.R
import pt.sightings.app.ui.CapturePlaceholder
import pt.sightings.app.ui.ProfilePlaceholder
import pt.sightings.feature.auth.LoginRoute
import pt.sightings.feature.auth.LoginViewModel
import pt.sightings.feature.auth.RegisterRoute
import pt.sightings.feature.auth.RegisterViewModel
import pt.sightings.feature.feed.FeedRoute
import pt.sightings.feature.feed.FeedViewModel
import pt.sightings.feature.sighting.SightingDetailRoute
import pt.sightings.feature.sighting.SightingDetailViewModel

// Type-safe routes: arguments are checked by the compiler instead of parsed from strings.
@Serializable data object FeedDestination
@Serializable data object CaptureDestination
@Serializable data object ProfileDestination
@Serializable data object LoginDestination
@Serializable data object RegisterDestination
@Serializable data class SightingDestination(val id: Long)

private data class TopLevelItem(
    val route: Any,
    val icon: ImageVector,
    @StringRes val label: Int,
    val requiresLogin: Boolean,
)

private val topLevelItems = listOf(
    TopLevelItem(FeedDestination, Icons.Default.Home, R.string.nav_feed, requiresLogin = false),
    TopLevelItem(CaptureDestination, Icons.Default.AddCircle, R.string.nav_capture, requiresLogin = true),
    TopLevelItem(ProfileDestination, Icons.Default.Person, R.string.nav_profile, requiresLogin = false),
)

/**
 * App shell: bottom navigation + NavHost. Feature modules know nothing about navigation; they
 * expose lambdas (onSightingClick, onLoggedIn...) and this file connects them.
 */
@Composable
fun SightingsApp(container: AppContainer) {
    val navController = rememberNavController()
    val session by container.authRepository.session.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val showBottomBar = topLevelItems.any { item -> destination?.hierarchy?.any { it.hasRoute(item.route::class) } == true }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    topLevelItems.forEach { item ->
                        NavigationBarItem(
                            selected = destination?.hierarchy?.any { it.hasRoute(item.route::class) } == true,
                            onClick = {
                                if (item.requiresLogin && session == null) {
                                    navController.navigate(LoginDestination)
                                } else {
                                    navController.navigateTopLevel(item.route)
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(stringResource(item.label)) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = FeedDestination,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable<FeedDestination> {
                FeedRoute(
                    viewModel = viewModel(
                        factory = FeedViewModel.factory(
                            repository = container.sightingRepository,
                            session = container.authRepository.session,
                            networkStatus = container.connectivity.status,
                        ),
                    ),
                    onSightingClick = { id -> navController.navigate(SightingDestination(id)) },
                )
            }
            composable<SightingDestination> { entry ->
                val id = entry.toRoute<SightingDestination>().id
                SightingDetailRoute(
                    viewModel = viewModel(
                        factory = SightingDetailViewModel.factory(
                            sightingId = id,
                            sightings = container.sightingRepository,
                            engagement = container.engagementRepository,
                            session = container.authRepository.session,
                            networkStatus = container.connectivity.status,
                        ),
                    ),
                    onBack = { navController.navigateUp() },
                    onLoginRequired = { navController.navigate(LoginDestination) },
                    onAuthorClick = { /* user profiles arrive in step 3 */ },
                )
            }
            composable<CaptureDestination> {
                CapturePlaceholder()
            }
            composable<ProfileDestination> {
                ProfilePlaceholder(
                    authRepository = container.authRepository,
                    onLogin = { navController.navigate(LoginDestination) },
                )
            }
            composable<LoginDestination> {
                LoginRoute(
                    viewModel = viewModel(factory = LoginViewModel.factory(container.authRepository)),
                    onLoggedIn = { navController.popBackStack() },
                    onCreateAccount = { navController.navigate(RegisterDestination) },
                    onContinueAsVisitor = { navController.popBackStack() },
                )
            }
            composable<RegisterDestination> {
                RegisterRoute(
                    viewModel = viewModel(factory = RegisterViewModel.factory(container.authRepository)),
                    // Leave both auth screens and land on the (now personalised) feed.
                    onRegistered = { navController.popBackStack(FeedDestination, inclusive = false) },
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

/** Standard bottom-bar behaviour: one copy of each tab, state saved when switching. */
private fun NavHostController.navigateTopLevel(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
