package pt.sightings.core.data.network

import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import pt.sightings.core.data.BuildConfig
import pt.sightings.core.data.session.SessionStore
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/** Builds the HTTP stack once; the AppContainer keeps a single instance. */
class NetworkModule(sessionStore: SessionStore) {

    val baseUrl: String = BuildConfig.BASE_URL

    private val json = Json {
        ignoreUnknownKeys = true // the backend may add fields without breaking old app versions
        explicitNulls = false
    }

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor(sessionStore))
        .addInterceptor(
            HttpLoggingInterceptor().apply {
                level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC
                else HttpLoggingInterceptor.Level.NONE
            },
        )
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS) // photo uploads on slow networks
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    val usersApi: UsersApi = retrofit.create(UsersApi::class.java)
    val sightingsApi: SightingsApi = retrofit.create(SightingsApi::class.java)
    val engagementApi: EngagementApi = retrofit.create(EngagementApi::class.java)
    val listsApi: ListsApi = retrofit.create(ListsApi::class.java)
    val messagesApi: MessagesApi = retrofit.create(MessagesApi::class.java)
    val notificationsApi: NotificationsApi = retrofit.create(NotificationsApi::class.java)
    val statsApi: StatsApi = retrofit.create(StatsApi::class.java)
}

/** Adds the JWT to every request; an expired/invalid token turns the user back into a visitor. */
private class AuthInterceptor(private val sessionStore: SessionStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = sessionStore.currentToken()
        val request = if (token == null) {
            chain.request()
        } else {
            chain.request().newBuilder().header("Authorization", "Bearer $token").build()
        }
        val response = chain.proceed(request)
        if (response.code == 401 && token != null) {
            sessionStore.clearBlocking()
        }
        return response
    }
}
