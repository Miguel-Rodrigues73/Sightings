package pt.sightings.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import pt.sightings.core.data.connectivity.ConnectivityObserver
import pt.sightings.core.data.inbox.InboxSync
import pt.sightings.core.data.location.LocationReader
import pt.sightings.core.data.model.LatLng
import pt.sightings.core.data.local.SightingsDatabase
import pt.sightings.core.data.network.NetworkModule
import pt.sightings.core.data.repository.AuthRepository
import pt.sightings.core.data.repository.DefaultAuthRepository
import pt.sightings.core.data.repository.DefaultEngagementRepository
import pt.sightings.core.data.repository.DefaultListsRepository
import pt.sightings.core.data.repository.DefaultMessagesRepository
import pt.sightings.core.data.repository.DefaultNotificationsRepository
import pt.sightings.core.data.repository.DefaultProfilePhotoRepository
import pt.sightings.core.data.repository.DefaultStatsRepository
import pt.sightings.core.data.repository.MessagesRepository
import pt.sightings.core.data.repository.NotificationsRepository
import pt.sightings.core.data.repository.ProfilePhotoRepository
import pt.sightings.core.data.repository.StatsRepository
import pt.sightings.core.data.repository.ListsRepository
import pt.sightings.core.data.repository.DefaultUserRepository
import pt.sightings.core.data.repository.EngagementRepository
import pt.sightings.core.data.repository.OfflineFirstSightingRepository
import pt.sightings.core.data.repository.SightingRepository
import pt.sightings.core.data.repository.UserRepository
import pt.sightings.core.data.session.SessionStore
import pt.sightings.core.data.upload.OfflineFirstUploadRepository
import pt.sightings.core.data.upload.UploadRepository

/**
 * Manual dependency injection: one instance of each long-lived object for the whole app.
 * Same idea as the labs' TaskRepositoryProvider, in one place. ViewModels receive repository
 * interfaces through their factories, so tests can pass fakes.
 */
class AppContainer(context: Context) {

    /** Lives as long as the process: for work that must not stop when a screen closes. */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val sessionStore = SessionStore(context, applicationScope)
    private val network = NetworkModule(sessionStore)
    private val database = SightingsDatabase.build(context)

    val connectivity = ConnectivityObserver(context, applicationScope)

    val authRepository: AuthRepository = DefaultAuthRepository(network.usersApi, sessionStore)

    val sightingRepository: SightingRepository = OfflineFirstSightingRepository(
        api = network.sightingsApi,
        dao = database.sightingDao(),
        baseUrl = network.baseUrl,
    )

    val engagementRepository: EngagementRepository = DefaultEngagementRepository(network.engagementApi)

    val userRepository: UserRepository = DefaultUserRepository(network.usersApi)

    val uploadRepository: UploadRepository = OfflineFirstUploadRepository(
        context = context.applicationContext,
        uploadDao = database.uploadDao(),
        sightingDao = database.sightingDao(),
        api = network.sightingsApi,
        baseUrl = network.baseUrl,
    )

    val listsRepository: ListsRepository = DefaultListsRepository(network.listsApi)

    val messagesRepository: MessagesRepository = DefaultMessagesRepository(network.messagesApi)

    val notificationsRepository: NotificationsRepository = DefaultNotificationsRepository(network.notificationsApi)

    val profilePhotoRepository: ProfilePhotoRepository = DefaultProfilePhotoRepository(network.usersApi)

    val statsRepository: StatsRepository =
        DefaultStatsRepository(context, network.statsApi, authRepository.session, network.baseUrl)

    /** One-shot GPS fix: live captures and the feed's nearby sort. */
    val locationReader = LocationReader(context)

    suspend fun currentLatLng(): LatLng? = locationReader.current()?.let { LatLng(it.latitude, it.longitude) }

    /** Unread badges + system notifications for new activity. */
    val inboxSync = InboxSync(context, messagesRepository, notificationsRepository, authRepository.session)
}
