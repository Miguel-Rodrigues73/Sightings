package pt.sightings.core.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.network.UsersApi
import pt.sightings.core.data.profile.Avatars
import retrofit2.HttpException

/** Your profile photo (users-service). The server crops it to a square. */
interface ProfilePhotoRepository {
    /** [image] = the bytes of a JPEG/PNG/HEIC file as picked; the server fixes its rotation. */
    suspend fun upload(image: ByteArray, mimeType: String = "image/jpeg"): Result<Unit>
    suspend fun remove(): Result<Unit>
}

class DefaultProfilePhotoRepository(
    private val api: UsersApi,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ProfilePhotoRepository {

    override suspend fun upload(image: ByteArray, mimeType: String): Result<Unit> = withContext(ioDispatcher) {
        apiCall {
            val part = MultipartBody.Part.createFormData("photo", "avatar.jpg", image.toRequestBody(mimeType.toMediaType()))
            val response = api.uploadAvatar(part)
            if (!response.isSuccessful) throw HttpException(response)
            Avatars.changed()
        }
    }

    override suspend fun remove(): Result<Unit> = withContext(ioDispatcher) {
        apiCall {
            val response = api.deleteAvatar()
            if (!response.isSuccessful) throw HttpException(response)
            Avatars.changed()
        }
    }
}
