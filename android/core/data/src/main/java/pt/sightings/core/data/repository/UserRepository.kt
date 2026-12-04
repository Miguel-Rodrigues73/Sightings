package pt.sightings.core.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.User
import pt.sightings.core.data.model.UserSummary
import pt.sightings.core.data.network.UpdateMeRequest
import pt.sightings.core.data.network.UsersApi
import retrofit2.HttpException
import retrofit2.Response

/** Profiles and the follow graph (users-service). Online-only: profiles change often. */
interface UserRepository {
    suspend fun user(id: Long): Result<User>
    suspend fun search(query: String): Result<List<UserSummary>>
    suspend fun followers(userId: Long): Result<List<UserSummary>>
    suspend fun following(userId: Long): Result<List<UserSummary>>
    suspend fun setFollowing(userId: Long, follow: Boolean): Result<Unit>
    suspend fun updateMe(bio: String, interests: Set<Category>): Result<User>
}

class DefaultUserRepository(
    private val api: UsersApi,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : UserRepository {

    override suspend fun user(id: Long) = io { api.user(id).toDomain() }

    override suspend fun search(query: String) = io { api.search(query.trim()).map { it.toDomain() } }

    override suspend fun followers(userId: Long) = io { api.followers(userId).map { it.toDomain() } }

    override suspend fun following(userId: Long) = io { api.following(userId).map { it.toDomain() } }

    override suspend fun setFollowing(userId: Long, follow: Boolean) = io {
        (if (follow) api.follow(userId) else api.unfollow(userId)).orThrow()
    }

    override suspend fun updateMe(bio: String, interests: Set<Category>) = io {
        api.updateMe(UpdateMeRequest(bio = bio.trim(), interests = interests.map { it.name })).toDomain()
    }

    private fun Response<Unit>.orThrow() {
        if (!isSuccessful) throw HttpException(this)
    }

    private suspend inline fun <T> io(crossinline block: suspend () -> T): Result<T> =
        withContext(ioDispatcher) { apiCall { block() } }
}
