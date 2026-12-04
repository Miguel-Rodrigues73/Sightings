package pt.sightings.core.data.session

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import pt.sightings.core.data.model.Session
import java.io.IOException

private val Context.sessionDataStore by preferencesDataStore(name = "session")

/** The logged-in user, persisted with DataStore so it survives process death. */
class SessionStore(context: Context, scope: CoroutineScope) {

    private val dataStore = context.applicationContext.sessionDataStore

    private val preferences = dataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val session: StateFlow<Session?> = preferences
        .map { it.toSession() }
        .stateIn(scope, SharingStarted.Eagerly, initialValue = null)

    /** Called from OkHttp's background threads. Blocking is fine there, never on the main thread. */
    fun currentToken(): String? =
        session.value?.token ?: runBlocking { preferences.first()[TOKEN] }

    suspend fun save(session: Session) {
        dataStore.edit {
            it[TOKEN] = session.token
            it[USER_ID] = session.userId
            it[USERNAME] = session.username
        }
    }

    suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    fun clearBlocking() = runBlocking { clear() }

    private fun Preferences.toSession(): Session? {
        val token = this[TOKEN] ?: return null
        val userId = this[USER_ID] ?: return null
        val username = this[USERNAME] ?: return null
        return Session(token, userId, username)
    }

    private companion object {
        val TOKEN = stringPreferencesKey("token")
        val USER_ID = longPreferencesKey("user_id")
        val USERNAME = stringPreferencesKey("username")
    }
}
