package pt.sightings.core.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import pt.sightings.core.data.error.AppException
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.model.Badge
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.DashboardStats
import pt.sightings.core.data.model.GivenCounts
import pt.sightings.core.data.model.MonthCount
import pt.sightings.core.data.model.Session
import pt.sightings.core.data.model.StatsTotals
import pt.sightings.core.data.model.TopSighting
import pt.sightings.core.data.network.BadgeDto
import pt.sightings.core.data.network.StatsApi
import pt.sightings.core.data.network.StatsDto
import java.io.IOException

private val Context.statsDataStore by preferencesDataStore(name = "stats")

/** The personal dashboard. */
interface StatsRepository {
    /**
     * Fresh numbers from the server. If it can't be reached, the last saved copy (marked
     * `fromCache`) so the dashboard still opens offline; failure only if there is none.
     */
    suspend fun myStats(): Result<DashboardStats>

    /** Someone's badges, for their profile (earned first). */
    suspend fun badges(userId: Long): Result<List<Badge>>
}

class DefaultStatsRepository(
    context: Context,
    private val api: StatsApi,
    private val session: StateFlow<Session?>,
    private val baseUrl: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : StatsRepository {

    private val store = context.applicationContext.statsDataStore
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun myStats(): Result<DashboardStats> = withContext(ioDispatcher) {
        val userId = session.value?.userId ?: return@withContext Result.failure(AppException(ErrorKind.UNAUTHORIZED))
        val key = stringPreferencesKey("last_stats_$userId")
        val fresh = apiCall { api.myStats() }
        fresh.fold(
            onSuccess = { dto ->
                store.edit { it[key] = json.encodeToString(StatsDto.serializer(), dto) }
                Result.success(dto.toDomain())
            },
            onFailure = { error ->
                val saved = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }
                    .first()[key]
                    ?.let { runCatching { json.decodeFromString(StatsDto.serializer(), it) }.getOrNull() }
                if (saved != null) Result.success(saved.toDomain().copy(fromCache = true)) else Result.failure(error)
            },
        )
    }

    override suspend fun badges(userId: Long): Result<List<Badge>> = withContext(ioDispatcher) {
        apiCall { api.userBadges(userId).badges.map { it.toDomain() } }
    }

    private fun BadgeDto.toDomain() = Badge(id, title, description, target, current, earned)

    private fun StatsDto.toDomain() = DashboardStats(
        totals = totals?.let {
            StatsTotals(it.sightings, it.live, it.imported, it.views, it.likes, it.comments, it.ratings, it.avgRating)
        },
        perCategory = perCategory.map { Category.fromCode(it.category) to it.count },
        perMonth = perMonth.map { MonthCount(it.month, it.count) },
        topSightings = topSightings.map {
            TopSighting(
                id = it.id,
                title = it.title,
                category = Category.fromCode(it.category),
                thumbUrl = absoluteUrl(baseUrl, it.thumbUrl),
                viewCount = it.viewCount,
                likeCount = it.likeCount,
                ratingAvg = it.ratingAvg,
            )
        },
        ratingHistogram = ratingHistogram,
        given = given?.let { GivenCounts(it.likes, it.ratings, it.comments) },
        unavailable = unavailable,
        generatedAtMillis = parseInstant(generatedAt),
        badges = badges.map { it.toDomain() },
    )
}
