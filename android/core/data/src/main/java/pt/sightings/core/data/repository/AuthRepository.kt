package pt.sightings.core.data.repository

import kotlinx.coroutines.flow.StateFlow
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.Session
import pt.sightings.core.data.network.LoginRequest
import pt.sightings.core.data.network.RegisterRequest
import pt.sightings.core.data.network.UsersApi
import pt.sightings.core.data.session.SessionStore

interface AuthRepository {
    /** null = visitor. */
    val session: StateFlow<Session?>

    suspend fun login(username: String, password: String): Result<Unit>

    suspend fun register(
        username: String,
        password: String,
        bio: String,
        interests: Set<Category>,
    ): Result<Unit>

    suspend fun logout()
}

class DefaultAuthRepository(
    private val api: UsersApi,
    private val sessionStore: SessionStore,
) : AuthRepository {

    override val session: StateFlow<Session?> = sessionStore.session

    override suspend fun login(username: String, password: String): Result<Unit> = apiCall {
        val response = api.login(LoginRequest(username.trim(), password))
        sessionStore.save(Session(response.token, response.user.id, response.user.username))
    }

    override suspend fun register(
        username: String,
        password: String,
        bio: String,
        interests: Set<Category>,
    ): Result<Unit> = apiCall {
        val response = api.register(
            RegisterRequest(
                username = username.trim(),
                password = password,
                bio = bio.trim(),
                interests = interests.map { it.name },
            ),
        )
        sessionStore.save(Session(response.token, response.user.id, response.user.username))
    }

    override suspend fun logout() = sessionStore.clear()
}
