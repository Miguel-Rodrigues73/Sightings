package pt.sightings.core.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.error.errorKind
import pt.sightings.core.data.local.SightingDao
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.LatLng
import pt.sightings.core.data.model.MapArea
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SortOrder
import pt.sightings.core.data.network.SightingsApi

interface SightingRepository {
    /** Cached sightings filtered and sorted locally; emits again whenever the cache changes. */
    /** [near] = your position; needed for [SortOrder.NEARBY] (empty list without it). */
    fun observeExplore(query: String, category: Category?, sort: SortOrder, near: LatLng? = null): Flow<List<Sighting>>

    /** Last downloaded "For you" feed (or the popular feed, for visitors), in server order. */
    fun observeForYou(): Flow<List<Sighting>>

    /** The map's pins from the cache: located sightings in [area], most popular first. */
    fun observeInArea(area: MapArea, category: Category?): Flow<List<Sighting>>

    /**
     * Fetches the sightings in [area] into the cache. Success holds true when the server had
     * more there than it sent (zooming in shows the rest).
     */
    suspend fun refreshArea(area: MapArea, category: Category?): Result<Boolean>

    fun observeSighting(id: Long): Flow<Sighting?>

    /** One user's sightings from the cache, newest first (profile screen). */
    fun observeByAuthor(authorId: Long): Flow<List<Sighting>>

    /** Downloads one user's sightings into the cache. */
    suspend fun refreshByAuthor(authorId: Long): Result<Unit>

    /** Downloads matching sightings into the cache. Failure leaves the cache untouched. */
    suspend fun refreshExplore(query: String, category: Category?, sort: SortOrder, near: LatLng? = null): Result<Unit>

    /** Downloads the feed. Success value: true if personalised, false if popular fallback. */
    suspend fun refreshForYou(): Result<Boolean>

    /** Downloads one sighting into the cache (fresh counters for the detail screen). */
    suspend fun refreshSighting(id: Long): Result<Unit>

    /** Counts a view. Best effort: failures are ignored. */
    suspend fun registerView(id: Long)

    /** Sightings with these ids from the cache, in the given order (favourite lists). */
    fun observeByIds(ids: List<Long>): Flow<List<Sighting>>

    /** Downloads the ones not cached yet. */
    suspend fun ensureCached(ids: List<Long>): Result<Unit>

    /** Deletes your own sighting on the server and from the cache. */
    suspend fun delete(id: Long): Result<Unit>
}

class OfflineFirstSightingRepository(
    private val api: SightingsApi,
    private val dao: SightingDao,
    private val baseUrl: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SightingRepository {

    override fun observeExplore(query: String, category: Category?, sort: SortOrder, near: LatLng?): Flow<List<Sighting>> {
        val rows = when {
            sort != SortOrder.NEARBY -> dao.observeExplore(query.trim(), category?.name, sort.apiValue, LOCAL_LIMIT)
            near == null -> flowOf(emptyList())
            else -> dao.observeNearby(
                query.trim(),
                category?.name,
                near.latitude,
                near.longitude,
                Math.cos(Math.toRadians(near.latitude)),
                LOCAL_LIMIT,
            )
        }
        return rows.map { list -> list.map { it.toDomain() } }
    }

    override fun observeForYou(): Flow<List<Sighting>> =
        dao.observeForYou().map { rows -> rows.map { it.toDomain() } }

    override fun observeInArea(area: MapArea, category: Category?): Flow<List<Sighting>> =
        dao.observeInArea(area.south, area.west, area.north, area.east, category?.name, MAP_LIMIT)
            .map { rows -> rows.map { it.toDomain() } }

    override suspend fun refreshArea(area: MapArea, category: Category?): Result<Boolean> =
        withContext(ioDispatcher) {
            apiCall {
                val result = api.area(area.south, area.west, area.north, area.east, category?.name, MAP_LIMIT)
                dao.upsertAll(result.items.map { it.toEntity(baseUrl) })
                result.truncated
            }
        }

    override fun observeSighting(id: Long): Flow<Sighting?> =
        dao.observe(id).map { it?.toDomain() }

    override fun observeByAuthor(authorId: Long): Flow<List<Sighting>> =
        dao.observeByAuthor(authorId).map { rows -> rows.map { it.toDomain() } }

    override suspend fun refreshByAuthor(authorId: Long): Result<Unit> = withContext(ioDispatcher) {
        apiCall {
            val page = api.list(authorId = authorId, sort = "recent", size = 50)
            dao.upsertAll(page.items.map { it.toEntity(baseUrl) })
        }
    }

    override suspend fun refreshExplore(query: String, category: Category?, sort: SortOrder, near: LatLng?): Result<Unit> =
        withContext(ioDispatcher) {
            apiCall {
                val page = api.list(
                    query = query.trim().ifBlank { null },
                    category = category?.name,
                    sort = sort.apiValue,
                    lat = near?.latitude,
                    lng = near?.longitude,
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
            // Deleted on the server: drop our cached copy so it disappears from every list.
            .onFailure { if (it.errorKind == ErrorKind.NOT_FOUND) dao.delete(id) }
    }

    override suspend fun registerView(id: Long) {
        withContext(ioDispatcher) { apiCall { api.registerView(id) } }
    }

    override fun observeByIds(ids: List<Long>): Flow<List<Sighting>> =
        dao.observeByIds(ids).map { rows ->
            val byId = rows.associateBy { it.id }
            ids.mapNotNull { byId[it]?.toDomain() }
        }

    override suspend fun ensureCached(ids: List<Long>): Result<Unit> = withContext(ioDispatcher) {
        apiCall {
            val missing = ids - dao.cachedIds(ids).toSet()
            missing.forEach { id -> refreshSighting(id) } // deleted ones are simply skipped
        }
    }

    override suspend fun delete(id: Long): Result<Unit> = withContext(ioDispatcher) {
        apiCall {
            val response = api.delete(id)
            if (!response.isSuccessful && response.code() != 404) throw retrofit2.HttpException(response)
            dao.delete(id)
        }
    }

    private companion object {
        const val PAGE_SIZE = 30
        const val LOCAL_LIMIT = 200
        const val MAP_LIMIT = 300 // the server's maximum per area
    }
}
