package pt.sightings.core.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.model.Comment
import pt.sightings.core.data.model.Engagement
import pt.sightings.core.data.model.ReportReason
import pt.sightings.core.data.network.CommentRequest
import pt.sightings.core.data.network.EngagementApi
import pt.sightings.core.data.network.RatingRequest
import pt.sightings.core.data.network.ReportRequest

/**
 * Comments, ratings, likes and reports. Online-only by design: these are social actions that only make
 * sense against the server's current state, so the screen disables them while offline.
 */
interface EngagementRepository {
    suspend fun summary(sightingId: Long): Result<Engagement>
    suspend fun comments(sightingId: Long): Result<List<Comment>>
    suspend fun addComment(sightingId: Long, text: String): Result<Comment>
    suspend fun deleteComment(commentId: Long): Result<Unit>
    suspend fun rate(sightingId: Long, stars: Int): Result<Engagement>
    /** Takes your rating away (unlike a 0★ rating, it no longer counts anywhere). */
    suspend fun removeRating(sightingId: Long): Result<Engagement>
    suspend fun setLiked(sightingId: Long, liked: Boolean): Result<Engagement>
    /** Flags the sighting; reporting again only changes the reason. */
    suspend fun report(sightingId: Long, reason: ReportReason): Result<Engagement>
    suspend fun withdrawReport(sightingId: Long): Result<Engagement>
}

class DefaultEngagementRepository(
    private val api: EngagementApi,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : EngagementRepository {

    override suspend fun summary(sightingId: Long) = io { api.summary(sightingId).toDomain() }

    override suspend fun comments(sightingId: Long) = io { api.comments(sightingId).map { it.toDomain() } }

    override suspend fun addComment(sightingId: Long, text: String) =
        io { api.addComment(sightingId, CommentRequest(text.trim())).toDomain() }

    override suspend fun deleteComment(commentId: Long) = io {
        val response = api.deleteComment(commentId)
        if (!response.isSuccessful) throw retrofit2.HttpException(response)
    }

    override suspend fun rate(sightingId: Long, stars: Int) =
        io { api.rate(sightingId, RatingRequest(stars.coerceIn(0, 5))).toDomain() }

    override suspend fun removeRating(sightingId: Long) = io { api.removeRating(sightingId).toDomain() }

    override suspend fun setLiked(sightingId: Long, liked: Boolean) = io {
        (if (liked) api.like(sightingId) else api.unlike(sightingId)).toDomain()
    }

    override suspend fun report(sightingId: Long, reason: ReportReason) =
        io { api.report(sightingId, ReportRequest(reason.name)).toDomain() }

    override suspend fun withdrawReport(sightingId: Long) = io { api.withdrawReport(sightingId).toDomain() }

    private suspend inline fun <T> io(crossinline block: suspend () -> T): Result<T> =
        withContext(ioDispatcher) { apiCall { block() } }
}
