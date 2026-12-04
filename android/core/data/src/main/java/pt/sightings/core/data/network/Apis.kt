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
        @Query("page") page: Int = 0,
        @Query("size") size: Int = 30,
    ): SightingPageDto

    @GET("api/feed")
    suspend fun feed(
        @Query("page") page: Int = 0,
        @Query("size") size: Int = 30,
    ): FeedDto

    @GET("api/sightings/{id}")
    suspend fun sighting(@Path("id") id: Long): SightingDto

    @POST("api/sightings/{id}/views")
    suspend fun registerView(@Path("id") id: Long): Response<Unit>

    /** multipart/form-data: the photo file plus one text part per field (only fields that are set). */
    @Multipart
    @POST("api/sightings")
    suspend fun create(
        @Part photo: MultipartBody.Part,
        @PartMap fields: Map<String, @JvmSuppressWildcards RequestBody>,
    ): SightingDto
}

/** engagement-service: comments, ratings, likes. */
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

    @PUT("api/engagement/sightings/{id}/like")
    suspend fun like(@Path("id") sightingId: Long): EngagementDto

    @DELETE("api/engagement/sightings/{id}/like")
    suspend fun unlike(@Path("id") sightingId: Long): EngagementDto
}
