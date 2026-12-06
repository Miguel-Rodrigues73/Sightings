package pt.sightings.core.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.model.AppNotification
import pt.sightings.core.data.model.NotificationType
import pt.sightings.core.data.network.NotificationDto
import pt.sightings.core.data.network.NotificationsApi
import retrofit2.HttpException
import retrofit2.Response

data class UnreadNotifications(val count: Int, val latestId: Long)

/** The activity inbox (notifications-service). */
interface NotificationsRepository {
    /** Newest first. With [afterId], only newer ones (used by the poller). */
    suspend fun list(afterId: Long? = null): Result<List<AppNotification>>
    suspend fun unread(): Result<UnreadNotifications>
    suspend fun markAllRead(): Result<Unit>
    suspend fun markRead(id: Long): Result<Unit>
}

class DefaultNotificationsRepository(
    private val api: NotificationsApi,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : NotificationsRepository {

    override suspend fun list(afterId: Long?) = io { api.list(afterId).map { it.toDomain() } }

    override suspend fun unread() = io { api.unreadCount().let { UnreadNotifications(it.count, it.latestId) } }

    override suspend fun markAllRead() = io { api.markAllRead().orThrow() }

    override suspend fun markRead(id: Long) = io { api.markRead(id).orThrow() }

    private fun NotificationDto.toDomain() = AppNotification(
        id = id,
        type = NotificationType.from(type),
        actorId = actorId,
        actorUsername = actorUsername,
        text = text,
        sightingId = sightingId,
        createdAtMillis = parseInstant(createdAt),
        read = read,
    )

    private fun Response<Unit>.orThrow() {
        if (!isSuccessful) throw HttpException(this)
    }

    private suspend inline fun <T> io(crossinline block: suspend () -> T): Result<T> =
        withContext(ioDispatcher) { apiCall { block() } }
}
