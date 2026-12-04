package pt.sightings.core.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.model.FavoriteList
import pt.sightings.core.data.model.FavoriteListDetail
import pt.sightings.core.data.network.ListDetailDto
import pt.sightings.core.data.network.ListNameRequest
import pt.sightings.core.data.network.ListSummaryDto
import pt.sightings.core.data.network.ListsApi
import retrofit2.HttpException
import retrofit2.Response

/** Favourite lists (lists-service). Online-only; the sightings inside come from the cache. */
interface ListsRepository {
    suspend fun myLists(markSightingId: Long? = null): Result<List<FavoriteList>>
    suspend fun create(name: String): Result<FavoriteList>
    suspend fun rename(listId: Long, name: String): Result<FavoriteList>
    suspend fun delete(listId: Long): Result<Unit>
    suspend fun detail(listId: Long): Result<FavoriteListDetail>
    suspend fun setContains(listId: Long, sightingId: Long, contains: Boolean): Result<Unit>
}

class DefaultListsRepository(
    private val api: ListsApi,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ListsRepository {

    override suspend fun myLists(markSightingId: Long?) = io { api.myLists(markSightingId).map { it.toDomain() } }

    override suspend fun create(name: String) = io { api.create(ListNameRequest(name.trim())).toDomain() }

    override suspend fun rename(listId: Long, name: String) = io { api.rename(listId, ListNameRequest(name.trim())).toDomain() }

    override suspend fun delete(listId: Long) = io { api.delete(listId).orThrow() }

    override suspend fun detail(listId: Long) = io { api.detail(listId).toDomain() }

    override suspend fun setContains(listId: Long, sightingId: Long, contains: Boolean) = io {
        (if (contains) api.addItem(listId, sightingId) else api.removeItem(listId, sightingId)).orThrow()
    }

    private fun ListSummaryDto.toDomain() = FavoriteList(id, name, itemCount, contains)

    private fun ListDetailDto.toDomain() = FavoriteListDetail(id, name, sightingIds)

    private fun Response<Unit>.orThrow() {
        if (!isSuccessful) throw HttpException(this)
    }

    private suspend inline fun <T> io(crossinline block: suspend () -> T): Result<T> =
        withContext(ioDispatcher) { apiCall { block() } }
}
