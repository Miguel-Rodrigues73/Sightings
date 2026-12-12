package pt.sightings.core.data.model

/** Domain models: plain Kotlin, no Android, Room or network types. */

enum class Category {
    BIRD, PLANT, INSECT, FUNGI, MAMMAL, HERP, OTHER;

    companion object {
        fun fromCode(code: String?): Category = entries.firstOrNull { it.name == code } ?: OTHER
    }
}

enum class SightingSource { LIVE, IMPORTED }

enum class SortOrder(val apiValue: String) {
    RECENT("recent"),
    POPULAR("popular"),
    RATING("rating"),
    VIEWS("views"),
    INTERACTIONS("interactions"),
    /** Closest to you first; only sightings with a location. Needs your position. */
    NEARBY("nearby"),
}

/** A position on Earth (your location for the nearby sort). */
/**
 * The part of the map on screen, as a latitude/longitude box. When [west] is greater than
 * [east] the box crosses the 180° meridian.
 */
data class MapArea(val south: Double, val west: Double, val north: Double, val east: Double)

data class LatLng(val latitude: Double, val longitude: Double) {
    /** Great-circle distance in metres (haversine), for the "1.2 km away" labels. */
    fun distanceTo(latitude: Double, longitude: Double): Double {
        val earthRadius = 6_371_000.0
        val dLat = Math.toRadians(latitude - this.latitude)
        val dLng = Math.toRadians(longitude - this.longitude)
        val a = Math.sin(dLat / 2).let { it * it } +
            Math.cos(Math.toRadians(this.latitude)) * Math.cos(Math.toRadians(latitude)) *
            Math.sin(dLng / 2).let { it * it }
        return 2 * earthRadius * Math.asin(Math.sqrt(a.coerceIn(0.0, 1.0)))
    }
}

data class Sighting(
    val id: Long,
    val authorId: Long,
    val authorUsername: String,
    val title: String,
    val description: String,
    val category: Category,
    val source: SightingSource,
    val photoUrl: String,
    val thumbUrl: String,
    val latitude: Double?,
    val longitude: Double?,
    val headingDeg: Double?,
    val lightLux: Double?,
    val pressureHpa: Double?,
    val takenAtMillis: Long,
    val createdAtMillis: Long,
    val viewCount: Int,
    val commentCount: Int,
    val likeCount: Int,
    val ratingCount: Int,
    val ratingAvg: Double,
    val popularity: Int,
    /** A sound recorded with the microphone (e.g. a bird song), if any. */
    val audioUrl: String? = null,
)

data class User(
    val id: Long,
    val username: String,
    val bio: String,
    val interests: List<Category>,
    val followersCount: Int,
    val followingCount: Int,
    /** null for visitors and for your own profile. */
    val isFollowing: Boolean?,
)

/** A user in a list (search results, followers, following). */
data class UserSummary(val id: Long, val username: String, val bio: String)

data class Session(val token: String, val userId: Long, val username: String)

data class NetworkStatus(val isOnline: Boolean, val isMetered: Boolean)

data class Engagement(
    val commentCount: Int,
    val likeCount: Int,
    val ratingCount: Int,
    val ratingAvg: Double,
    /** null for visitors, or if this user hasn't rated. */
    val myRating: Int?,
    /** null for visitors. */
    val likedByMe: Boolean?,
    /** Reports per reason, public (reasons nobody used are left out). */
    val reportCounts: Map<ReportReason, Int> = emptyMap(),
    /** Your own report's reason; null for visitors or if you haven't reported it. */
    val myReport: ReportReason? = null,
)

/** Why someone flags a sighting. Reports are anonymous to the author. */
enum class ReportReason {
    INAPPROPRIATE, WRONG_LOCATION, WRONG_CATEGORY, SPAM;

    companion object {
        /** null for a reason this app version doesn't know (ignored rather than misread). */
        fun from(value: String): ReportReason? = entries.firstOrNull { it.name == value }
    }
}

data class Comment(
    val id: Long,
    val authorId: Long,
    val authorUsername: String,
    val text: String,
    val createdAtMillis: Long,
)

/** Everything the capture screen collects before publishing. */
data class SightingDraft(
    /** content:// or file:// URI of the photo (camera output or gallery pick). */
    val photoUri: String,
    val title: String,
    val description: String,
    val category: Category,
    val source: SightingSource,
    val latitude: Double?,
    val longitude: Double?,
    val headingDeg: Double?,
    val lightLux: Double?,
    val pressureHpa: Double?,
    val takenAtMillis: Long,
    /** Optional sound recorded in the app (a file in the app's cache). */
    val audioPath: String? = null,
)

enum class UploadState { QUEUED, UPLOADING, FAILED }

/** A sighting saved on the phone and waiting to be (or failing to be) uploaded. */
data class PendingUpload(
    val id: Long,
    val title: String,
    val category: Category,
    val photoPath: String,
    val state: UploadState,
    val attempts: Int,
    val lastError: String?,
    val createdAtMillis: Long,
    val hasAudio: Boolean = false,
)

data class FavoriteList(
    val id: Long,
    val name: String,
    val itemCount: Int,
    /** Whether it contains a given sighting (only filled for the "save to list" picker). */
    val contains: Boolean?,
)

data class FavoriteListDetail(val id: Long, val name: String, val sightingIds: List<Long>)

// --- messages (messages-service) ------------------------------------------------------------

/** One row of the inbox: everything exchanged with one person. */
data class Conversation(
    val userId: Long,
    val username: String,
    /** The latest message, or "Shared: <title>" when it was a shared sighting. */
    val lastBody: String,
    val lastFromMe: Boolean,
    val lastAtMillis: Long,
    val unread: Int,
)

data class ChatMessage(
    val id: Long,
    val senderId: Long,
    val senderUsername: String,
    val recipientId: Long,
    val body: String,
    /** Set when the message shares a sighting. */
    val sightingId: Long?,
    /** Copied when sent; null if sightings-service was down at the time. */
    val sightingTitle: String?,
    val createdAtMillis: Long,
    val read: Boolean,
)

// --- notifications (notifications-service) --------------------------------------------------

enum class NotificationType {
    FOLLOW, LIKE, COMMENT, RATING, NEW_SIGHTING, MESSAGE, REPORT, OTHER;

    companion object {
        fun from(value: String): NotificationType = entries.firstOrNull { it.name == value } ?: OTHER
    }
}

data class AppNotification(
    val id: Long,
    val type: NotificationType,
    val actorId: Long?,
    val actorUsername: String,
    val text: String,
    val sightingId: Long?,
    val createdAtMillis: Long,
    val read: Boolean,
)

/** Unread counts for the bottom-bar badges. */
data class InboxCounts(val notifications: Int = 0, val messages: Int = 0)

/** Where tapping a notification (in the app or in the system tray) leads. */
sealed interface DeepLink {
    data class OpenSighting(val sightingId: Long) : DeepLink
    data class OpenUser(val userId: Long) : DeepLink
    data class OpenChat(val userId: Long, val username: String) : DeepLink
    data object OpenActivity : DeepLink
}

fun AppNotification.deepLink(): DeepLink = when {
    type == NotificationType.MESSAGE && actorId != null -> DeepLink.OpenChat(actorId, actorUsername)
    type == NotificationType.FOLLOW && actorId != null -> DeepLink.OpenUser(actorId)
    sightingId != null -> DeepLink.OpenSighting(sightingId)
    actorId != null -> DeepLink.OpenUser(actorId)
    else -> DeepLink.OpenActivity
}

// --- personal dashboard (stats-service) -----------------------------------------------------

data class StatsTotals(
    val sightings: Int,
    val live: Int,
    val imported: Int,
    val views: Int,
    val likes: Int,
    val comments: Int,
    val ratings: Int,
    val avgRating: Float,
)

data class MonthCount(val month: String, val count: Int) // month = "2026-12"

data class TopSighting(
    val id: Long,
    val title: String,
    val category: Category,
    val thumbUrl: String,
    val viewCount: Int,
    val likeCount: Int,
    val ratingAvg: Float,
)

/** What you gave others: your engagement history. */
data class GivenCounts(val likes: Int, val ratings: Int, val comments: Int)

/** An achievement, worked out by stats-service from what you've done. */
data class Badge(
    val id: String,
    val title: String,
    val description: String,
    val target: Int,
    /** Progress towards [target]; null when it can't be checked right now (a service is down). */
    val current: Int?,
    val earned: Boolean,
)

data class DashboardStats(
    /** null when sightings-service was down. */
    val totals: StatsTotals?,
    val perCategory: List<Pair<Category, Int>>,
    val perMonth: List<MonthCount>,
    val topSightings: List<TopSighting>,
    /** Index = stars (0..5); null when engagement-service was down. */
    val ratingHistogram: List<Int>?,
    val given: GivenCounts?,
    /** Services that couldn't be reached, e.g. ["engagement"]: the dashboard is partial. */
    val unavailable: List<String>,
    val generatedAtMillis: Long,
    /** True when this is the last saved copy, shown because the server couldn't be reached. */
    val fromCache: Boolean = false,
    /** Earned first, then the closest to being earned. */
    val badges: List<Badge> = emptyList(),
)
