package pt.sightings.core.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.model.ChatMessage
import pt.sightings.core.data.model.Conversation
import pt.sightings.core.data.network.ConversationDto
import pt.sightings.core.data.network.MessageDto
import pt.sightings.core.data.network.MessagesApi
import pt.sightings.core.data.network.SendMessageRequest

/**
 * Direct messages (messages-service). Online-only: a chat is live data and sending needs the
 * server anyway, so screens show an offline hint instead of a stale cache.
 */
interface MessagesRepository {
    suspend fun conversations(): Result<List<Conversation>>

    /** Oldest first. With [afterId], only messages newer than that one (used for polling). */
    suspend fun chat(userId: Long, afterId: Long? = null): Result<List<ChatMessage>>

    /**
     * Sends text and/or shares a sighting. [usernameHint] is only used by the server as the
     * recipient's name if users-service can't be reached.
     */
    suspend fun send(userId: Long, body: String, sightingId: Long? = null, usernameHint: String? = null): Result<ChatMessage>

    suspend fun unreadCount(): Result<Int>
}

class DefaultMessagesRepository(
    private val api: MessagesApi,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : MessagesRepository {

    override suspend fun conversations() = io { api.conversations().map { it.toDomain() } }

    override suspend fun chat(userId: Long, afterId: Long?) = io { api.chat(userId, afterId).map { it.toDomain() } }

    override suspend fun send(userId: Long, body: String, sightingId: Long?, usernameHint: String?) = io {
        api.send(userId, SendMessageRequest(body.trim(), sightingId, usernameHint)).toDomain()
    }

    override suspend fun unreadCount() = io { api.unreadCount().count }

    private fun ConversationDto.toDomain() =
        Conversation(userId, username, lastBody, lastFromMe, parseInstant(lastAt), unread)

    private fun MessageDto.toDomain() = ChatMessage(
        id = id,
        senderId = senderId,
        senderUsername = senderUsername,
        recipientId = recipientId,
        body = body,
        sightingId = sightingId,
        sightingTitle = sightingTitle,
        createdAtMillis = parseInstant(createdAt),
        read = read,
    )

    private suspend inline fun <T> io(crossinline block: suspend () -> T): Result<T> =
        withContext(ioDispatcher) { apiCall { block() } }
}
