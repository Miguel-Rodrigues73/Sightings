package pt.sightings.app.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import pt.sightings.app.AppContainer
import pt.sightings.app.R
import pt.sightings.app.help.HelpPrefs
import pt.sightings.app.help.HelpScreen
import pt.sightings.core.data.model.DeepLink
import pt.sightings.core.data.model.InboxCounts
import pt.sightings.core.ui.isCompactHeight
import pt.sightings.core.ui.theme.SightingsGreen
import pt.sightings.feature.auth.LoginRoute
import pt.sightings.feature.capture.CaptureRoute
import pt.sightings.feature.capture.CaptureViewModel
import pt.sightings.feature.capture.FieldSensors
import pt.sightings.feature.capture.MicRecorder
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
import pt.sightings.feature.dashboard.DashboardRoute
import pt.sightings.feature.dashboard.DashboardViewModel
import pt.sightings.feature.lists.SaveToListViewModel
import pt.sightings.feature.map.MapRoute
import pt.sightings.feature.map.MapViewModel
import pt.sightings.feature.messages.ChatRoute
import pt.sightings.feature.messages.ChatViewModel
import pt.sightings.feature.messages.ConversationsRoute
import pt.sightings.feature.messages.ConversationsViewModel
import pt.sightings.feature.messages.ShareSightingRoute
import pt.sightings.feature.messages.ShareSightingViewModel
import pt.sightings.feature.notifications.NotificationsRoute
import pt.sightings.feature.notifications.NotificationsViewModel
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
@Serializable data object HelpDestination
@Serializable data class SightingDestination(val id: Long)
@Serializable data class UserProfileDestination(val userId: Long)
@Serializable data class FollowersDestination(val userId: Long)
@Serializable data class FollowingDestination(val userId: Long)
@Serializable data object MyListsDestination
@Serializable data class ListDetailDestination(val listId: Long)
@Serializable data class SaveToListDestination(val sightingId: Long)
@Serializable data object MessagesDestination
@Serializable data object ActivityDestination
@Serializable data object DashboardDestination
/** The sightings map; [focusSightingId] > 0 opens it centred on that sighting (0 = none). */
@Serializable data class MapDestination(val focusSightingId: Long = 0)
@Serializable data class ChatDestination(val userId: Long, val username: String)
@Serializable data class ShareSightingDestination(val sightingId: Long, val title: String)

/** How often the badges are refreshed while the app is open (InboxWorker covers closed). */
private const val INBOX_POLL_MS = 15_000L

private data class TopLevelItem(
    val route: Any,
    val icon: ImageVector,
    @StringRes val label: Int,
    val requiresLogin: Boolean,
    val badge: (InboxCounts) -> Int = { 0 },
)

private val topLevelItems = listOf(
    // Feed, Map, Post, Messages, Profile. Activity (notifications) opens from the bell on the Feed.
    TopLevelItem(FeedDestination, Icons.Default.Home, R.string.nav_feed, requiresLogin = false),
    TopLevelItem(MapDestination(), Icons.Default.LocationOn, R.string.nav_map, requiresLogin = false),
    TopLevelItem(CaptureDestination, Icons.Default.AddCircle, R.string.nav_capture, requiresLogin = true),
    TopLevelItem(MessagesDestination, Icons.Default.Email, R.string.nav_messages, requiresLogin = true) { it.messages },
    TopLevelItem(ProfileDestination, Icons.Default.Person, R.string.nav_profile, requiresLogin = false),
)

/**
 * App shell: bottom navigation + NavHost. Feature modules know nothing about navigation; they
 * expose lambdas (onSightingClick, onLoggedIn...) and this file connects them.
 */
@Composable
fun SightingsApp(container: AppContainer, deepLink: DeepLink?, onDeepLinkHandled: () -> Unit) {
    val navController = rememberNavController()
    val session by container.authRepository.session.collectAsStateWithLifecycle()
    val inboxCounts by container.inboxSync.counts.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val showBottomBar = topLevelItems.any { item -> destination?.hierarchy?.any { it.hasRoute(item.route::class) } == true }

    val openSighting: (Long) -> Unit = { id -> navController.navigate(SightingDestination(id)) }
    val openUser: (Long) -> Unit = { id -> navController.navigate(UserProfileDestination(id)) }
    val openChat: (Long, String) -> Unit = { id, name -> navController.navigate(ChatDestination(id, name)) }
    val openLogin: () -> Unit = { navController.navigate(LoginDestination) }
    val refreshInbox: () -> Unit = { container.applicationScope.launch { container.inboxSync.refresh() } }

    // Badges: refresh every 15 s while the app is in the foreground and someone is logged in.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(session?.userId, lifecycleOwner) {
        container.inboxSync.refresh() // also clears the badges after logout
        if (session == null) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                container.inboxSync.refresh()
                delay(INBOX_POLL_MS)
            }
        }
    }

    // Logged out while on a members-only tab (or the token expired): back to the feed. Only on
    // a real logout: at app start the saved session takes a moment to load and is briefly null.
    var wasLoggedIn by remember { mutableStateOf(false) }
    LaunchedEffect(session) {
        if (session != null) {
            wasLoggedIn = true
        } else if (wasLoggedIn) {
            wasLoggedIn = false
            val current = navController.currentDestination
            val onMembersOnlyTab = topLevelItems.filter { it.requiresLogin }
                .any { item -> current?.hierarchy?.any { it.hasRoute(item.route::class) } == true }
            if (onMembersOnlyTab) navController.navigateTopLevel(FeedDestination)
        }
    }

    // Opened from a notification: go to what it is about.
    LaunchedEffect(deepLink) {
        if (deepLink == null) return@LaunchedEffect
        // On a cold start the NavHost (inside the Scaffold) may not have its graph yet.
        navController.currentBackStackEntryFlow.first()
        when (deepLink) {
            is DeepLink.OpenSighting -> openSighting(deepLink.sightingId)
            is DeepLink.OpenUser -> openUser(deepLink.userId)
            is DeepLink.OpenChat -> openChat(deepLink.userId, deepLink.username)
            DeepLink.OpenActivity -> navController.navigate(ActivityDestination) { launchSingleTop = true }
        }
        onDeepLinkHandled()
    }

    // Phone held sideways: the bar moves to a rail on the left, so screens keep their height.
    val useRail = isCompactHeight()
    val selectTab: (TopLevelItem) -> Unit = { item ->
        if (item.requiresLogin && session == null) openLogin() else navController.navigateTopLevel(item.route)
    }
    val isSelected: (TopLevelItem) -> Boolean = { item ->
        destination?.hierarchy?.any { it.hasRoute(item.route::class) } == true
    }
    val badgeOf: (TopLevelItem) -> Int = { item -> if (session == null) 0 else item.badge(inboxCounts) }

    Scaffold(
        bottomBar = {
            if (showBottomBar && !useRail) {
                NavigationBar {
                    topLevelItems.forEach { item ->
                        // Icons only, in the app icon's green; the tab's name is read out by TalkBack.
                        NavigationBarItem(
                            selected = isSelected(item),
                            onClick = { selectTab(item) },
                            icon = { TabIcon(item, badgeOf(item)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = SightingsGreen,
                                unselectedIconColor = SightingsGreen,
                                indicatorColor = SightingsGreen.copy(alpha = 0.18f),
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Row(modifier = Modifier.padding(innerPadding)) {
            if (showBottomBar && useRail) {
                NavigationRail {
                    topLevelItems.forEach { item ->
                        NavigationRailItem(
                            selected = isSelected(item),
                            onClick = { selectTab(item) },
                            icon = { TabIcon(item, badgeOf(item)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = SightingsGreen,
                                unselectedIconColor = SightingsGreen,
                                indicatorColor = SightingsGreen.copy(alpha = 0.18f),
                            ),
                        )
                    }
                }
            }
            NavHost(
                navController = navController,
                startDestination = FeedDestination,
                modifier = Modifier.weight(1f),
            ) {
                composable<FeedDestination> {
                    // First start: "How Sightings works" opens by itself, once. Done here, inside
                    // the NavHost, so the graph is surely set when navigate() runs.
                    val context = LocalContext.current
                    LaunchedEffect(Unit) {
                        if (HelpPrefs.firstTime(context)) navController.navigate(HelpDestination) { launchSingleTop = true }
                    }
                    FeedRoute(
                        viewModel = viewModel(
                            factory = FeedViewModel.factory(
                                repository = container.sightingRepository,
                                session = container.authRepository.session,
                                networkStatus = container.connectivity.status,
                                locate = { container.currentLatLng() },
                                searchPeople = { query -> container.userRepository.search(query) },
                            ),
                        ),
                        onSightingClick = openSighting,
                        onUserClick = openUser,
                        onOpenActivity = {
                            if (session == null) openLogin() else navController.navigate(ActivityDestination) { launchSingleTop = true }
                        },
                        onOpenHelp = { navController.navigate(HelpDestination) { launchSingleTop = true } },
                        unreadActivity = if (session == null) 0 else inboxCounts.notifications,
                    )
                }
                composable<HelpDestination> {
                    HelpScreen(onBack = { navController.navigateUp() })
                }
                composable<MapDestination> { entry ->
                    val focus = entry.toRoute<MapDestination>().focusSightingId.takeIf { it > 0 }
                    MapRoute(
                        viewModel = viewModel(
                            factory = MapViewModel.factory(
                                focusSightingId = focus,
                                repository = container.sightingRepository,
                                networkStatus = container.connectivity.status,
                                locate = { container.currentLatLng() },
                            ),
                        ),
                        hasFocus = focus != null,
                        // As a tab it has no back arrow; opened from a sighting it does.
                        showBack = focus != null,
                        onBack = { navController.navigateUp() },
                        onSightingClick = openSighting,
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
                        onSendToUser = { sightingId, title -> navController.navigate(ShareSightingDestination(sightingId, title)) },
                        onShowOnMap = { sightingId -> navController.navigate(MapDestination(sightingId)) },
                    )
                }
                composable<CaptureDestination> {
                    val appContext = LocalContext.current.applicationContext
                    val sensors = remember { FieldSensors(appContext) }
                    val recorder = remember { MicRecorder(appContext) }
                    CaptureRoute(
                        viewModel = viewModel(
                            factory = CaptureViewModel.factory(
                                uploads = container.uploadRepository,
                                sensors = sensors,
                                locationReader = container.locationReader,
                                networkStatus = container.connectivity.status,
                                recorder = recorder,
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
                        onMyStats = { navController.navigate(DashboardDestination) },
                        onMessage = openChat,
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
                        onMyStats = { navController.navigate(DashboardDestination) },
                        onMessage = openChat,
                        onLogin = openLogin,
                        onCreateAccount = { navController.navigate(RegisterDestination) },
                    )
                }
                composable<EditProfileDestination> {
                    EditProfileRoute(
                        viewModel = viewModel(
                            factory = EditProfileViewModel.factory(
                                container.userRepository,
                                container.authRepository,
                                container.profilePhotoRepository,
                            ),
                        ),
                        onDone = { navController.navigateUp() },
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

                // --- dashboard -----------------------------------------------------------------------
                composable<DashboardDestination> {
                    DashboardRoute(
                        viewModel = viewModel(
                            factory = DashboardViewModel.factory(container.statsRepository, container.connectivity.status),
                        ),
                        onBack = { navController.navigateUp() },
                        onSightingClick = openSighting,
                    )
                }

                // --- messages and notifications ----------------------------------------------------
                composable<MessagesDestination> {
                    ConversationsRoute(
                        viewModel = viewModel(
                            factory = ConversationsViewModel.factory(container.messagesRepository, container.connectivity.status),
                        ),
                        onOpenChat = openChat,
                    )
                }
                composable<ChatDestination> { entry ->
                    val route = entry.toRoute<ChatDestination>()
                    // While this chat is open its messages don't need a system notification; when it
                    // closes, the unread badge is refreshed (opening the chat marked them read).
                    DisposableEffect(route.userId) {
                        container.inboxSync.activeChatUserId = route.userId
                        onDispose {
                            if (container.inboxSync.activeChatUserId == route.userId) container.inboxSync.activeChatUserId = null
                            refreshInbox()
                        }
                    }
                    ChatRoute(
                        viewModel = viewModel(
                            factory = ChatViewModel.factory(
                                otherUserId = route.userId,
                                otherUsername = route.username,
                                messages = container.messagesRepository,
                                session = container.authRepository.session,
                                networkStatus = container.connectivity.status,
                            ),
                        ),
                        onBack = { navController.navigateUp() },
                        onOpenProfile = { openUser(route.userId) },
                        onSightingClick = openSighting,
                    )
                }
                composable<ShareSightingDestination> { entry ->
                    val route = entry.toRoute<ShareSightingDestination>()
                    ShareSightingRoute(
                        viewModel = viewModel(
                            factory = ShareSightingViewModel.factory(
                                sightingId = route.sightingId,
                                users = container.userRepository,
                                messages = container.messagesRepository,
                                session = container.authRepository.session,
                            ),
                        ),
                        sightingTitle = route.title,
                        onDone = { navController.navigateUp() },
                    )
                }
                composable<ActivityDestination> {
                    NotificationsRoute(
                        viewModel = viewModel(
                            factory = NotificationsViewModel.factory(
                                repository = container.notificationsRepository,
                                networkStatus = container.connectivity.status,
                                onInboxChanged = refreshInbox,
                            ),
                        ),
                        onOpen = { link ->
                            when (link) {
                                is DeepLink.OpenSighting -> openSighting(link.sightingId)
                                is DeepLink.OpenUser -> openUser(link.userId)
                                is DeepLink.OpenChat -> openChat(link.userId, link.username)
                                DeepLink.OpenActivity -> Unit
                            }
                        },
                        onBack = { navController.navigateUp() },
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
}

@Composable
private fun TabIcon(item: TopLevelItem, count: Int) {
    BadgedBox(badge = { if (count > 0) Badge { Text(if (count > 99) "99+" else count.toString()) } }) {
        Icon(item.icon, contentDescription = stringResource(item.label)) // no text label under it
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
        loadBadges = { userId -> container.statsRepository.badges(userId) },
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
