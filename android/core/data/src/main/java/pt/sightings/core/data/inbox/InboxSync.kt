package pt.sightings.core.data.inbox

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.sightings.core.data.model.InboxCounts
import pt.sightings.core.data.model.NotificationType
import pt.sightings.core.data.model.Session
import pt.sightings.core.data.repository.MessagesRepository
import pt.sightings.core.data.repository.NotificationsRepository
import java.io.IOException

private val Context.inboxDataStore by preferencesDataStore(name = "inbox")

/**
 * Keeps the unread badges up to date and turns new server notifications into system
 * notifications. Called every ~15 s while the app is open, and every 15 min by [InboxWorker]
 * when it is closed. (Real push would need Firebase Cloud Messaging; polling keeps the backend
 * self-contained and works the same on the emulator and the phone.)
 *
 * Each service is asked separately: if messages-service is down the notification badge still
 * updates, and the other badge keeps its last known value (graceful degradation).
 */
class InboxSync(
    context: Context,
    private val messages: MessagesRepository,
    private val notifications: NotificationsRepository,
    private val session: StateFlow<Session?>,
) {
    private val appContext = context.applicationContext
    private val store = appContext.inboxDataStore
    private val mutex = Mutex()

    private val _counts = MutableStateFlow(InboxCounts())
    val counts: StateFlow<InboxCounts> = _counts.asStateFlow()

    /** The chat on screen right now: its messages don't need a system notification. */
    @Volatile
    var activeChatUserId: Long? = null

    suspend fun refresh(): Unit = mutex.withLock {
        val user = session.value
        if (user == null) {
            _counts.value = InboxCounts()
            return@withLock
        }
        val unreadMessages = messages.unreadCount().getOrNull()
        val unread = notifications.unread().getOrNull()
        _counts.update {
            InboxCounts(
                notifications = unread?.count ?: it.notifications,
                messages = unreadMessages ?: it.messages,
            )
        }
        if (unread == null) return@withLock

        val key = longPreferencesKey("last_notified_${user.userId}")
        val lastNotified = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .first()[key]
        if (lastNotified != null && unread.latestId > lastNotified) {
            val fresh = notifications.list(afterId = lastNotified).getOrNull() ?: return@withLock
            // Only what the user hasn't seen: opening Activity marks everything read and then
            // refreshes the badges through here, which used to pop up what was just on screen.
            InboxNotifications.show(
                appContext,
                fresh.filterNot { it.read || (it.type == NotificationType.MESSAGE && it.actorId == activeChatUserId) },
            )
        }
        // First run for this user: remember where the inbox is, but don't replay old history.
        if (lastNotified == null || unread.latestId > lastNotified) {
            store.edit { it[key] = unread.latestId }
        }
        Unit
    }
}
