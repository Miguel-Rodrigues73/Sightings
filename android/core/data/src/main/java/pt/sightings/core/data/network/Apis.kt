package pt.sightings.core.data.network

import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.Part
import retrofit2.http.PartMap
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** users-service, reached through the gateway. */
interface UsersApi {
    @POST("api/auth/register")
    suspend fun register(@Body body: RegisterRequest): AuthResponseDto

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): AuthResponseDto

    @GET("api/users/me")
    suspend fun me(): UserDto

    @PATCH("api/users/me")
    suspend fun updateMe(@Body body: UpdateMeRequest): UserDto

    @Multipart
    @PUT("api/users/me/avatar")
    suspend fun uploadAvatar(@Part photo: MultipartBody.Part): Response<Unit>

    @DELETE("api/users/me/avatar")
    suspend fun deleteAvatar(): Response<Unit>

    @GET("api/users/{id}")
    suspend fun user(@Path("id") id: Long): UserDto

    @GET("api/users")
    suspend fun search(@Query("q") query: String, @Query("limit") limit: Int = 30): List<UserSummaryDto>

    @GET("api/users/{id}/followers")
    suspend fun followers(@Path("id") id: Long): List<UserSummaryDto>

    @GET("api/users/{id}/following")
    suspend fun following(@Path("id") id: Long): List<UserSummaryDto>

    @POST("api/users/{id}/follow")
    suspend fun follow(@Path("id") id: Long): Response<Unit>

    @DELETE("api/users/{id}/follow")
    suspend fun unfollow(@Path("id") id: Long): Response<Unit>
}

/** sightings-service, reached through the gateway. Null query values are left out. */
interface SightingsApi {
    @GET("api/sightings")
    suspend fun list(
        @Query("q") query: String? = null,
        @Query("category") category: String? = null,
        @Query("author_id") authorId: Long? = null,
        @Query("sort") sort: String = "recent",
        @Query("lat") lat: Double? = null,
        @Query("lng") lng: Double? = null,
        @Query("page") page: Int = 0,
        @Query("size") size: Int = 30,
    ): SightingPageDto

    /** For the map: located sightings inside a box, most popular first (at most [limit]). */
    @GET("api/sightings/area")
    suspend fun area(
        @Query("south") south: Double,
        @Query("west") west: Double,
        @Query("north") north: Double,
        @Query("east") east: Double,
        @Query("category") category: String? = null,
        @Query("limit") limit: Int = 300,
    ): SightingAreaDto

    @GET("api/feed")
    suspend fun feed(
        @Query("page") page: Int = 0,
        @Query("size") size: Int = 30,
    ): FeedDto

    @GET("api/sightings/{id}")
    suspend fun sighting(@Path("id") id: Long): SightingDto

    @POST("api/sightings/{id}/views")
    suspend fun registerView(@Path("id") id: Long): Response<Unit>

    @DELETE("api/sightings/{id}")
    suspend fun delete(@Path("id") id: Long): Response<Unit>

    /** multipart/form-data: the photo file plus one text part per field (only fields that are set). */
    @Multipart
    @POST("api/sightings")
    suspend fun create(
        @Part photo: MultipartBody.Part,
        /** Optional recorded sound; Retrofit leaves a null part out. */
        @Part audio: MultipartBody.Part?,
        @PartMap fields: Map<String, @JvmSuppressWildcards RequestBody>,
    ): SightingDto
}

/** engagement-service: comments, ratings, likes, reports. */
interface EngagementApi {
    @GET("api/engagement/sightings/{id}")
    suspend fun summary(@Path("id") sightingId: Long): EngagementDto

    @GET("api/engagement/sightings/{id}/comments")
    suspend fun comments(@Path("id") sightingId: Long): List<CommentDto>

    @POST("api/engagement/sightings/{id}/comments")
    suspend fun addComment(@Path("id") sightingId: Long, @Body body: CommentRequest): CommentDto

    @DELETE("api/engagement/comments/{id}")
    suspend fun deleteComment(@Path("id") commentId: Long): Response<Unit>

    @PUT("api/engagement/sightings/{id}/rating")
    suspend fun rate(@Path("id") sightingId: Long, @Body body: RatingRequest): EngagementDto

    @DELETE("api/engagement/sightings/{id}/rating")
    suspend fun removeRating(@Path("id") sightingId: Long): EngagementDto

    @PUT("api/engagement/sightings/{id}/like")
    suspend fun like(@Path("id") sightingId: Long): EngagementDto

    @DELETE("api/engagement/sightings/{id}/like")
    suspend fun unlike(@Path("id") sightingId: Long): EngagementDto

    @PUT("api/engagement/sightings/{id}/report")
    suspend fun report(@Path("id") sightingId: Long, @Body body: ReportRequest): EngagementDto

    @DELETE("api/engagement/sightings/{id}/report")
    suspend fun withdrawReport(@Path("id") sightingId: Long): EngagementDto
}

/** lists-service: private, named favourite lists. */
interface ListsApi {
    @GET("api/lists")
    suspend fun myLists(@Query("sighting_id") sightingId: Long? = null): List<ListSummaryDto>

    @POST("api/lists")
    suspend fun create(@Body body: ListNameRequest): ListSummaryDto

    @GET("api/lists/{id}")
    suspend fun detail(@Path("id") id: Long): ListDetailDto

    @PATCH("api/lists/{id}")
    suspend fun rename(@Path("id") id: Long, @Body body: ListNameRequest): ListSummaryDto

    @DELETE("api/lists/{id}")
    suspend fun delete(@Path("id") id: Long): Response<Unit>

    @PUT("api/lists/{id}/items/{sightingId}")
    suspend fun addItem(@Path("id") id: Long, @Path("sightingId") sightingId: Long): Response<Unit>

    @DELETE("api/lists/{id}/items/{sightingId}")
    suspend fun removeItem(@Path("id") id: Long, @Path("sightingId") sightingId: Long): Response<Unit>
}

/** messages-service: direct messages and shared sightings. */
interface MessagesApi {
    @GET("api/messages/conversations")
    suspend fun conversations(): List<ConversationDto>

    @GET("api/messages/with/{userId}")
    suspend fun chat(@Path("userId") userId: Long, @Query("after_id") afterId: Long? = null): List<MessageDto>

    @POST("api/messages/with/{userId}")
    suspend fun send(@Path("userId") userId: Long, @Body body: SendMessageRequest): MessageDto

    @GET("api/messages/unread-count")
    suspend fun unreadCount(): CountDto
}

/** notifications-service: the activity inbox. */
interface NotificationsApi {
    @GET("api/notifications")
    suspend fun list(@Query("after_id") afterId: Long? = null, @Query("limit") limit: Int = 50): List<NotificationDto>

    @GET("api/notifications/unread-count")
    suspend fun unreadCount(): NotificationUnreadDto

    @POST("api/notifications/read")
    suspend fun markAllRead(): Response<Unit>

    @POST("api/notifications/{id}/read")
    suspend fun markRead(@Path("id") id: Long): Response<Unit>
}

/** stats-service: the personal history and statistics dashboard. */
interface StatsApi {
    @GET("api/stats/me")
    suspend fun myStats(): StatsDto

    /** Anyone's badges (public): shown on profiles. */
    @GET("api/stats/users/{userId}/badges")
    suspend fun userBadges(@Path("userId") userId: Long): BadgesDto
}
