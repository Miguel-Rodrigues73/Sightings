package pt.sightings.core.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.local.SightingDao
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SortOrder
import pt.sightings.core.data.network.SightingsApi

interface SightingRepository {
    /** Cached sightings filtered and sorted locally; emits again whenever the cache changes. */
    fun observeExplore(query: String, category: Category?, sort: SortOrder): Flow<List<Sighting>>

    /** Last downloaded "For you" feed (or the popular feed, for visitors), in server order. */
    fun observeForYou(): Flow<List<Sighting>>

    fun observeSighting(id: Long): Flow<Sighting?>

    /** Downloads matching sightings into the cache. Failure leaves the cache untouched. */
    suspend fun refreshExplore(query: String, category: Category?, sort: SortOrder): Result<Unit>

    /** Downloads the feed. Success value: true if personalised, false if popular fallback. */
    suspend fun refreshForYou(): Result<Boolean>

    /** Downloads one sighting into the cache (fresh counters for the detail screen). */
    suspend fun refreshSighting(id: Long): Result<Unit>

    /** Counts a view. Best effort: failures are ignored. */
    suspend fun registerView(id: Long)
}

class OfflineFirstSightingRepository(
    private val api: SightingsApi,
    private val dao: SightingDao,
    private val baseUrl: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SightingRepository {

    override fun observeExplore(query: String, category: Category?, sort: SortOrder): Flow<List<Sighting>> =
        dao.observeExplore(query.trim(), category?.name, sort.apiValue, LOCAL_LIMIT)
            .map { rows -> rows.map { it.toDomain() } }

    override fun observeForYou(): Flow<List<Sighting>> =
        dao.observeForYou().map { rows -> rows.map { it.toDomain() } }

    override fun observeSighting(id: Long): Flow<Sighting?> =
        dao.observe(id).map { it?.toDomain() }

    override suspend fun refreshExplore(query: String, category: Category?, sort: SortOrder): Result<Unit> =
        withContext(ioDispatcher) {
            apiCall {
                val page = api.list(
                    query = query.trim().ifBlank { null },
                    category = category?.name,
                    sort = sort.apiValue,
                    size = PAGE_SIZE,
                )
                dao.upsertAll(page.items.map { it.toEntity(baseUrl) })
            }
        }

    override suspend fun refreshForYou(): Result<Boolean> = withContext(ioDispatcher) {
        apiCall {
            val feed = api.feed(size = PAGE_SIZE)
            dao.replaceForYou(feed.items.map { it.toEntity(baseUrl) })
            feed.personalized
        }
    }

    override suspend fun refreshSighting(id: Long): Result<Unit> = withContext(ioDispatcher) {
        apiCall { dao.upsertAll(listOf(api.sighting(id).toEntity(baseUrl))) }
    }

    override suspend fun registerView(id: Long) {
        withContext(ioDispatcher) { apiCall { api.registerView(id) } }
    }

    private companion object {
        const val PAGE_SIZE = 30
        const val LOCAL_LIMIT = 200
    }
}
