package pt.sightings.core.data.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Wire format of the backend (snake_case JSON). Kept separate from the domain models. */

@Serializable
data class LoginRequest(val username: String, val password: String)

@Serializable
data class RegisterRequest(
    val username: String,
    val password: String,
    val bio: String,
    val interests: List<String>,
)

@Serializable
data class UserDto(
    val id: Long,
    val username: String,
    val bio: String = "",
    val interests: List<String> = emptyList(),
    @SerialName("followers_count") val followersCount: Int = 0,
    @SerialName("following_count") val followingCount: Int = 0,
    @SerialName("is_following") val isFollowing: Boolean? = null,
)

@Serializable
data class AuthResponseDto(val token: String, val user: UserDto)

@Serializable
data class UserSummaryDto(val id: Long, val username: String, val bio: String = "")

/** Only the fields that are set are sent (Json explicitNulls = false). */
@Serializable
data class UpdateMeRequest(val bio: String? = null, val interests: List<String>? = null)

@Serializable
data class SightingDto(
    val id: Long,
    @SerialName("author_id") val authorId: Long,
    @SerialName("author_username") val authorUsername: String,
    val title: String,
    val description: String = "",
    val category: String,
    val source: String,
    @SerialName("photo_url") val photoUrl: String,
    @SerialName("thumb_url") val thumbUrl: String,
    @SerialName("audio_url") val audioUrl: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("heading_deg") val headingDeg: Double? = null,
    @SerialName("light_lux") val lightLux: Double? = null,
    @SerialName("pressure_hpa") val pressureHpa: Double? = null,
    @SerialName("taken_at") val takenAt: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("view_count") val viewCount: Int = 0,
    @SerialName("comment_count") val commentCount: Int = 0,
    @SerialName("like_count") val likeCount: Int = 0,
    @SerialName("rating_count") val ratingCount: Int = 0,
    @SerialName("rating_avg") val ratingAvg: Double = 0.0,
    val popularity: Int = 0,
)

@Serializable
data class SightingPageDto(
    val items: List<SightingDto>,
    val page: Int,
    @SerialName("has_more") val hasMore: Boolean,
)

@Serializable
data class SightingAreaDto(val items: List<SightingDto>, val truncated: Boolean = false)

@Serializable
data class FeedDto(
    val items: List<SightingDto>,
    val page: Int,
    @SerialName("has_more") val hasMore: Boolean,
    val personalized: Boolean,
)

@Serializable
data class EngagementDto(
    @SerialName("sighting_id") val sightingId: Long,
    @SerialName("comment_count") val commentCount: Int = 0,
    @SerialName("like_count") val likeCount: Int = 0,
    @SerialName("rating_count") val ratingCount: Int = 0,
    @SerialName("rating_avg") val ratingAvg: Double = 0.0,
    @SerialName("my_rating") val myRating: Int? = null,
    @SerialName("liked_by_me") val likedByMe: Boolean? = null,
    @SerialName("report_counts") val reportCounts: Map<String, Int> = emptyMap(),
    @SerialName("my_report") val myReport: String? = null,
)

@Serializable
data class CommentDto(
    val id: Long,
    @SerialName("sighting_id") val sightingId: Long,
    @SerialName("author_id") val authorId: Long,
    @SerialName("author_username") val authorUsername: String,
    val text: String,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class CommentRequest(val text: String)

@Serializable
data class RatingRequest(val stars: Int)

@Serializable
data class ReportRequest(val reason: String)

@Serializable
data class ListSummaryDto(
    val id: Long,
    val name: String,
    @SerialName("item_count") val itemCount: Int = 0,
    val contains: Boolean? = null,
)

@Serializable
data class ListDetailDto(
    val id: Long,
    val name: String,
    @SerialName("sighting_ids") val sightingIds: List<Long> = emptyList(),
)

@Serializable
data class ListNameRequest(val name: String)

// --- messages-service ----------------------------------------------------------------------

@Serializable
data class ConversationDto(
    @SerialName("user_id") val userId: Long,
    val username: String,
    @SerialName("last_body") val lastBody: String,
    @SerialName("last_from_me") val lastFromMe: Boolean,
    @SerialName("last_at") val lastAt: String,
    val unread: Int = 0,
)

@Serializable
data class MessageDto(
    val id: Long,
    @SerialName("sender_id") val senderId: Long,
    @SerialName("sender_username") val senderUsername: String,
    @SerialName("recipient_id") val recipientId: Long,
    val body: String = "",
    @SerialName("sighting_id") val sightingId: Long? = null,
    @SerialName("sighting_title") val sightingTitle: String? = null,
    @SerialName("created_at") val createdAt: String,
    val read: Boolean = false,
)

@Serializable
data class SendMessageRequest(
    val body: String,
    @SerialName("sighting_id") val sightingId: Long? = null,
    @SerialName("recipient_username") val recipientUsername: String? = null,
)

@Serializable
data class CountDto(val count: Int)

// --- notifications-service -----------------------------------------------------------------

@Serializable
data class NotificationDto(
    val id: Long,
    val type: String,
    @SerialName("actor_id") val actorId: Long? = null,
    @SerialName("actor_username") val actorUsername: String,
    val text: String,
    @SerialName("sighting_id") val sightingId: Long? = null,
    @SerialName("created_at") val createdAt: String,
    val read: Boolean = false,
)

@Serializable
data class NotificationUnreadDto(val count: Int, @SerialName("latest_id") val latestId: Long = 0)

// --- stats-service -------------------------------------------------------------------------

@Serializable
data class StatsTotalsDto(
    val sightings: Int,
    val live: Int,
    val imported: Int,
    val views: Int,
    val likes: Int,
    val comments: Int,
    val ratings: Int,
    @SerialName("avg_rating") val avgRating: Float,
)

@Serializable
data class CategoryCountDto(val category: String, val count: Int)

@Serializable
data class MonthCountDto(val month: String, val count: Int)

@Serializable
data class TopSightingDto(
    val id: Long,
    val title: String,
    val category: String,
    @SerialName("thumb_url") val thumbUrl: String,
    @SerialName("view_count") val viewCount: Int = 0,
    @SerialName("like_count") val likeCount: Int = 0,
    @SerialName("rating_avg") val ratingAvg: Float = 0f,
)

@Serializable
data class GivenDto(val likes: Int, val ratings: Int, val comments: Int)

@Serializable
data class BadgeDto(
    val id: String,
    val title: String,
    val description: String,
    val target: Int,
    val current: Int? = null,
    val earned: Boolean = false,
)

@Serializable
data class BadgesDto(val badges: List<BadgeDto> = emptyList(), val partial: Boolean = false)

@Serializable
data class StatsDto(
    val totals: StatsTotalsDto? = null,
    @SerialName("per_category") val perCategory: List<CategoryCountDto> = emptyList(),
    @SerialName("per_month") val perMonth: List<MonthCountDto> = emptyList(),
    @SerialName("top_sightings") val topSightings: List<TopSightingDto> = emptyList(),
    @SerialName("rating_histogram") val ratingHistogram: List<Int>? = null,
    val given: GivenDto? = null,
    val unavailable: List<String> = emptyList(),
    @SerialName("generated_at") val generatedAt: String,
    val badges: List<BadgeDto> = emptyList(),
)
