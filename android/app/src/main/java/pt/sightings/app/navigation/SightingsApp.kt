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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import pt.sightings.feature.auth.LoginRoute
import pt.sightings.feature.capture.CaptureRoute
import pt.sightings.feature.capture.CaptureViewModel
import pt.sightings.feature.capture.FieldSensors
import pt.sightings.feature.capture.LocationReader
import pt.sightings.feature.auth.LoginViewModel
import pt.sightings.feature.auth.RegisterRoute
import pt.sightings.feature.auth.RegisterViewModel
import pt.sightings.feature.feed.FeedRoute
import pt.sightings.feature.feed.FeedViewModel
import pt.sightings.feature.lists.ListDetailRoute
import pt.sightings.feature.lists.ListDetailViewModel
import pt.sightings.feature.lists.MyListsRoute
import pt.sightings.feature.lists.MyListsViewModel
import pt.sightings.feature.lists.SaveToListRoute
import pt.sightings.feature.lists.SaveToListViewModel
import pt.sightings.feature.profile.EditProfileRoute
import pt.sightings.feature.profile.EditProfileViewModel
import pt.sightings.feature.profile.PeopleMode
import pt.sightings.feature.profile.PeopleRoute
import pt.sightings.feature.profile.PeopleViewModel
import pt.sightings.feature.profile.ProfileRoute
import pt.sightings.feature.profile.ProfileViewModel
import pt.sightings.feature.sighting.SightingDetailRoute
import pt.sightings.feature.sighting.SightingDetailViewModel

// Type-safe routes: arguments are checked by the compiler instead of parsed from strings.
@Serializable data object FeedDestination
@Serializable data object CaptureDestination
@Serializable data object ProfileDestination // the "my profile" tab
@Serializable data object LoginDestination
@Serializable data object RegisterDestination
@Serializable data object EditProfileDestination
@Serializable data object PeopleSearchDestination
@Serializable data class SightingDestination(val id: Long)
@Serializable data class UserProfileDestination(val userId: Long)
@Serializable data class FollowersDestination(val userId: Long)
@Serializable data class FollowingDestination(val userId: Long)
@Serializable data object MyListsDestination
@Serializable data class ListDetailDestination(val listId: Long)
@Serializable data class SaveToListDestination(val sightingId: Long)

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

    val openSighting: (Long) -> Unit = { id -> navController.navigate(SightingDestination(id)) }
    val openUser: (Long) -> Unit = { id -> navController.navigate(UserProfileDestination(id)) }
    val openLogin: () -> Unit = { navController.navigate(LoginDestination) }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    topLevelItems.forEach { item ->
                        NavigationBarItem(
                            selected = destination?.hierarchy?.any { it.hasRoute(item.route::class) } == true,
                            onClick = {
                                if (item.requiresLogin && session == null) {
                                    openLogin()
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
                    onSightingClick = openSighting,
                    onFindPeople = { navController.navigate(PeopleSearchDestination) },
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
                    onLoginRequired = openLogin,
                    onAuthorClick = openUser,
                    onSaveToList = { sightingId -> navController.navigate(SaveToListDestination(sightingId)) },
                )
            }
            composable<CaptureDestination> {
                val appContext = LocalContext.current.applicationContext
                val sensors = remember { FieldSensors(appContext) }
                val locationReader = remember { LocationReader(appContext) }
                CaptureRoute(
                    viewModel = viewModel(
                        factory = CaptureViewModel.factory(
                            uploads = container.uploadRepository,
                            sensors = sensors,
                            locationReader = locationReader,
                            networkStatus = container.connectivity.status,
                        ),
                    ),
                )
            }

            // --- profiles ---------------------------------------------------------------------
            composable<ProfileDestination> {
                ProfileRoute(
                    viewModel = profileViewModel(container, targetUserId = null),
                    showBack = false,
                    onBack = {},
                    onSightingClick = openSighting,
                    onFollowersClick = { id -> navController.navigate(FollowersDestination(id)) },
                    onFollowingClick = { id -> navController.navigate(FollowingDestination(id)) },
                    onEditProfile = { navController.navigate(EditProfileDestination) },
                    onMyLists = { navController.navigate(MyListsDestination) },
                    onLogin = openLogin,
                    onCreateAccount = { navController.navigate(RegisterDestination) },
                )
            }
            composable<UserProfileDestination> { entry ->
                val userId = entry.toRoute<UserProfileDestination>().userId
                ProfileRoute(
                    viewModel = profileViewModel(container, targetUserId = userId),
                    showBack = true,
                    onBack = { navController.navigateUp() },
                    onSightingClick = openSighting,
                    onFollowersClick = { id -> navController.navigate(FollowersDestination(id)) },
                    onFollowingClick = { id -> navController.navigate(FollowingDestination(id)) },
                    onEditProfile = { navController.navigate(EditProfileDestination) },
                    onMyLists = { navController.navigate(MyListsDestination) },
                    onLogin = openLogin,
                    onCreateAccount = { navController.navigate(RegisterDestination) },
                )
            }
            composable<EditProfileDestination> {
                EditProfileRoute(
                    viewModel = viewModel(
                        factory = EditProfileViewModel.factory(container.userRepository, container.authRepository),
                    ),
                    onDone = { navController.navigateUp() },
                )
            }
            composable<PeopleSearchDestination> {
                PeopleRoute(
                    viewModel = viewModel(factory = PeopleViewModel.factory(PeopleMode.SEARCH, null, container.userRepository)),
                    onBack = { navController.navigateUp() },
                    onUserClick = openUser,
                )
            }
            composable<FollowersDestination> { entry ->
                val userId = entry.toRoute<FollowersDestination>().userId
                PeopleRoute(
                    viewModel = viewModel(factory = PeopleViewModel.factory(PeopleMode.FOLLOWERS, userId, container.userRepository)),
                    onBack = { navController.navigateUp() },
                    onUserClick = openUser,
                )
            }
            composable<FollowingDestination> { entry ->
                val userId = entry.toRoute<FollowingDestination>().userId
                PeopleRoute(
                    viewModel = viewModel(factory = PeopleViewModel.factory(PeopleMode.FOLLOWING, userId, container.userRepository)),
                    onBack = { navController.navigateUp() },
                    onUserClick = openUser,
                )
            }

            // --- favourite lists ----------------------------------------------------------------
            composable<MyListsDestination> {
                MyListsRoute(
                    viewModel = viewModel(factory = MyListsViewModel.factory(container.listsRepository)),
                    onBack = { navController.navigateUp() },
                    onOpenList = { id -> navController.navigate(ListDetailDestination(id)) },
                )
            }
            composable<ListDetailDestination> { entry ->
                val listId = entry.toRoute<ListDetailDestination>().listId
                ListDetailRoute(
                    viewModel = viewModel(
                        factory = ListDetailViewModel.factory(listId, container.listsRepository, container.sightingRepository),
                    ),
                    onBack = { navController.navigateUp() },
                    onSightingClick = openSighting,
                )
            }
            composable<SaveToListDestination> { entry ->
                val sightingId = entry.toRoute<SaveToListDestination>().sightingId
                SaveToListRoute(
                    viewModel = viewModel(factory = SaveToListViewModel.factory(sightingId, container.listsRepository)),
                    onDone = { navController.navigateUp() },
                )
            }

            // --- auth -------------------------------------------------------------------------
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

@Composable
private fun profileViewModel(container: AppContainer, targetUserId: Long?): ProfileViewModel = viewModel(
    factory = ProfileViewModel.factory(
        targetUserId = targetUserId,
        users = container.userRepository,
        sightings = container.sightingRepository,
        auth = container.authRepository,
        networkStatus = container.connectivity.status,
    ),
)

/** Standard bottom-bar behaviour: one copy of each tab, state saved when switching. */
private fun NavHostController.navigateTopLevel(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
