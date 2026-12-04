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
)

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
)

data class FavoriteList(
    val id: Long,
    val name: String,
    val itemCount: Int,
    /** Whether it contains a given sighting (only filled for the "save to list" picker). */
    val contains: Boolean?,
)

data class FavoriteListDetail(val id: Long, val name: String, val sightingIds: List<Long>)
